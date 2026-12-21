package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Series
import app.tryfolio.engine.KursDatei
import app.tryfolio.plattform.SichereDatei
import java.io.File

// [0.86] Recording of the daily closing prices: for securities in the portfolio and watchlist the app remembers the closing prices it
// has loaded itself, so that the history is preserved after a failure of the sources. One small text file per security in the folder
// "kursspur" (day and closing price per line), new days are added with every load of a daily history.
//
// Rules:
//  - Only completed days (before the current UTC day), never a running daily price.
//  - Only prices from the sources of the chain. What comes from the own price file, from the EIA spot prices or from the recording
//    itself is not written back. Securities with their own price file and securities of further exchanges (prefix) stay out.
//  - Never invent prices: no interpolation, gaps stay gaps. When supplementing, the scale check of the own price files applies
//    (after a split an older series does not fit, then nothing is added).
//  - Limits: at most MAX_SYMBOLE securities and MAX_TAGE days per security (the oldest are dropped first). Whatever is no longer in the
//    portfolio and watchlist is cleaned up after 90 days (aufraeumen).
object Kursspur {
    const val ORDNER = "kursspur"
    const val MAX_SYMBOLE = 300
    const val MAX_TAGE = 1_830
    const val BEHALTEN_TAGE = 90

    private const val TAG = 86_400_000L

    // Sources of the chain whose prices are not recorded: the own price file and the EIA spot prices (a different price
    // than the futures contract of the ticker)
    private val NICHT_AUFZEICHNEN = setOf(app.tryfolio.engine.Quellenrang.Q.EIGENE, app.tryfolio.engine.Quellenrang.Q.EIA, app.tryfolio.engine.Quellenrang.Q.PINKSHEET)

    private val sperre = Any()
    @Volatile private var ordner: File? = null
    private val zwischen = HashMap<String, List<Candle>>()

    // Which securities are recorded (portfolio and watchlist); the app sets it at startup. Default: none.
    @Volatile var erlaubt: (String) -> Boolean = { false }

    // For tests only: limit of securities and number of writes
    @Volatile internal var maxSymbole = MAX_SYMBOLE
    @Volatile internal var schreibungen = 0

    fun einrichten(dir: File?) {
        synchronized(sperre) { ordner = dir; zwischen.clear() }
    }

    // Discard the cache after clearing in the storage management
    fun neuLaden() {
        synchronized(sperre) { zwischen.clear() }
        Intradayspur.neuLaden()
    }

    private fun datei(dir: File, symbol: String) =
        File(dir, "spur-" + symbol.map { it.code.toString(16).padStart(2, '0') }.joinToString("") + ".txt")

    private fun symbolVon(f: File): String? {
        val hex = f.name.removePrefix("spur-").removeSuffix(".txt")
        if (hex.length % 2 != 0 || hex.isEmpty()) return null
        return runCatching { hex.chunked(2).map { it.toInt(16).toChar() }.joinToString("") }.getOrNull()
    }

    private fun dateien(dir: File): List<File> = dir.listFiles { f -> f.name.startsWith("spur-") && f.name.endsWith(".txt") }?.toList().orEmpty()

    private fun lesen(f: File): List<Candle> = runCatching {
        SichereDatei(f).lesen().decodeToString().split('\n').drop(1).mapNotNull { z ->
            val p = z.trim().split(';')
            if (p.size < 2) return@mapNotNull null
            val d = p[0].toLongOrNull() ?: return@mapNotNull null
            val c = p[1].toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            Candle(d * TAG, c, c, c, c)
        }
    }.getOrDefault(emptyList())

    private fun schreiben(f: File, symbol: String, k: List<Candle>) {
        val b = StringBuilder("v1;").append(symbol).append('\n')
        for (c in k) b.append(Math.floorDiv(c.t, TAG)).append(';').append(c.close).append('\n')
        SichereDatei(f).schreiben(b.toString().encodeToByteArray())
        schreibungen++
    }

    // ------------------------------------------------------------ Pure rules

    // New daily prices for the stored series: only completed days (before heuteTag, days since 1970) with a closing price above zero.
    // Per day the new price wins. If the scale of the old series no longer fits (stock split), the older days are converted with the
    // common ratio. If the ratios are inconsistent, only the new series remains (old prices are not
    // guessed). Without common days the old series stays as is. Result ascending, at most maxTage days.
    fun zusammen(alt: List<Candle>, neu: List<Candle>, heuteTag: Long, maxTage: Int = MAX_TAGE): List<Candle> {
        val frisch = LinkedHashMap<Long, Double>()
        for (c in neu.sortedBy { it.t }) {
            val d = Math.floorDiv(c.t, TAG)
            if (d >= heuteTag || !(c.close > 0) || !c.close.isFinite()) continue
            frisch[d] = c.close
        }
        val gespeichert = LinkedHashMap<Long, Double>()
        for (c in alt) gespeichert[Math.floorDiv(c.t, TAG)] = c.close
        if (frisch.isEmpty()) return gespeichert.entries.sortedBy { it.key }.takeLast(maxTage).map { Candle(it.key * TAG, it.value, it.value, it.value, it.value) }
        val verhaeltnis = frisch.mapNotNull { (d, c) -> gespeichert[d]?.let { it / c } }.sorted()
        var faktor = 1.0
        var alteBehalten = true
        if (verhaeltnis.isNotEmpty()) {
            val med = verhaeltnis[verhaeltnis.size / 2]
            val eng = verhaeltnis.all { kotlin.math.abs(it / med - 1.0) < 0.02 }
            when {
                // Same scale (rounding and small deviations of the sources)
                kotlin.math.abs(med - 1.0) < 0.05 && eng -> faktor = 1.0
                // Uniform different ratio on at least three common days: split, convert old days
                eng && verhaeltnis.size >= 3 -> faktor = 1.0 / med
                // Otherwise the series contradict each other: only the new one remains
                else -> alteBehalten = false
            }
        }
        val aus = LinkedHashMap<Long, Double>()
        if (alteBehalten) for ((d, c) in gespeichert) aus[d] = if (faktor == 1.0) c else c * faktor
        for ((d, c) in frisch) aus[d] = c
        return aus.entries.sortedBy { it.key }.takeLast(maxTage).map { Candle(it.key * TAG, it.value, it.value, it.value, it.value) }
    }

    // ------------------------------------------------------------ Recording and reading

    private fun gespeichertLesen(dir: File, symbol: String): List<Candle> {
        zwischen[symbol]?.let { return it }
        val k = lesen(datei(dir, symbol))
        if (zwischen.size >= 12) zwischen.clear()
        zwischen[symbol] = k
        return k
    }

    // Records the daily candles of a security. quelle: key of the source that answered (null: unknown, is
    // recorded). Empty series, other securities and sources without recording change nothing. Returns: number of new or
    // changed days.
    fun aufzeichnen(symbol: String, kerzen: List<Candle>, interval: String, quelle: String?, jetzt: Long = System.currentTimeMillis()): Int {
        if (interval != "1d" || kerzen.isEmpty() || !erlaubt(symbol)) return 0
        if (KursQuellen.istExtern(symbol) || EigeneKurse.hat(symbol)) return 0
        if (quelle != null && quelle in NICHT_AUFZEICHNEN) return 0
        // The EIA delivers spot prices for tickers that Yahoo carries as futures contracts: only the main source itself counts
        if (EiaSpotKurse.reihe(symbol) != null && quelle != app.tryfolio.engine.Quellenrang.Q.YAHOO) return 0
        synchronized(sperre) {
            val dir = ordner ?: return 0
            val alt = gespeichertLesen(dir, symbol)
            val neu = zusammen(alt, kerzen, Math.floorDiv(jetzt, TAG))
            val geaendert = neu.size != alt.size || neu.indices.any { neu[it].t != alt[it].t || kotlin.math.abs(neu[it].close - alt[it].close) > 1e-9 * alt[it].close }
            if (!geaendert) return 0
            if (!datei(dir, symbol).exists()) begrenzen(dir)
            if (runCatching { schreiben(datei(dir, symbol), symbol, neu) }.isFailure) return 0
            zwischen[symbol] = neu
            val vorher = alt.associate { Math.floorDiv(it.t, TAG) to it.close }
            return neu.count { c -> vorher[Math.floorDiv(c.t, TAG)]?.let { kotlin.math.abs(it - c.close) > 1e-9 * it } != false }
        }
    }

    // At most maxSymbole securities: before a new one, the one unchanged the longest is dropped
    private fun begrenzen(dir: File) {
        val d = dateien(dir)
        if (d.size < maxSymbole) return
        for (f in d.sortedBy { it.lastModified() }.take(d.size - maxSymbole + 1)) {
            runCatching { f.delete() }
            symbolVon(f)?.let { zwischen.remove(it) }
        }
    }

    fun hat(symbol: String): Boolean = synchronized(sperre) { ordner?.let { datei(it, symbol).exists() } == true }

    // Stored closing prices of a security, oldest first; empty without recording
    fun reihe(symbol: String): List<Candle> = synchronized(sperre) {
        val dir = ordner ?: return emptyList()
        if (!datei(dir, symbol).exists()) return emptyList()
        gespeichertLesen(dir, symbol)
    }

    // Fill gaps of a price series with recorded closing prices (days, weeks, months as with the own price files), in the
    // window from abMs to bisMs. Without recording, for other securities or a non-matching scale the series stays as is.
    fun ergaenzt(symbol: String, s: Series, abMs: Long, bisMs: Long, interval: String): Series {
        if (interval !in MassiveKurse.ABSTAENDE || KursQuellen.istExtern(symbol) || !erlaubt(symbol)) return s
        val spur = reihe(symbol).takeIf { it.isNotEmpty() } ?: return s
        val neu = KursDatei.ergaenzenMitAbstand(s.candles, spur, abMs, bisMs, interval)
        return if (neu === s.candles) s else s.copy(candles = neu)
    }

    // Like ergaenzt, with the window of a range of the security page
    fun ergaenzt(symbol: String, s: Series, range: String, interval: String, jetzt: Long = System.currentTimeMillis()): Series {
        val ab = when (range) {
            "max" -> 0L
            "ytd" -> (KursDatei.tageSeit1970(KursDatei.datumAusTagen(Math.floorDiv(jetzt, TAG)).first, 1, 1) ?: 0L) * TAG
            else -> jetzt - Kursarchiv.tage(range) * TAG
        }
        return ergaenzt(symbol, s, ab, jetzt, interval)
    }

    // ------------------------------------------------------------ Cleanup

    // Deletes recordings of securities that are neither in the portfolio nor in the watchlist and have not been changed for
    // BEHALTEN_TAGE days. Returns: number of deleted securities.
    fun aufraeumen(behalten: Set<String>, jetzt: Long = System.currentTimeMillis()): Int = synchronized(sperre) {
        val dir = ordner ?: return 0
        var n = 0
        for (f in dateien(dir)) {
            val s = symbolVon(f) ?: continue
            if (s in behalten || jetzt - f.lastModified() < BEHALTEN_TAGE * TAG) continue
            if (runCatching { f.delete() }.getOrDefault(false)) { zwischen.remove(s); n++ }
        }
        n
    }
}
