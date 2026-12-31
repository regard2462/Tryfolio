package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Series
import app.tryfolio.plattform.SichereDatei
import java.io.File

// [0.87] Recording of the intraday candles (chart 1T, 5T, 1M): like the daily closing prices (Kursspur), the app records the candles it
// has loaded itself, so that the history is preserved if the source fails or the response has gaps. One small text file per security and
// interval in the Kursspur folder (name prefix "intra-"), the storage management counts it as recording.
//
// Rules:
//  - Only completed candles (start plus interval is before now), never the running one. Only responses with pre- and post-market
//    trading (the charts of the security page), only securities in portfolio and watchlist, only sources of the chain (as with Kursspur).
//  - Limited: at most MAX_TAGE trading days (days with candles) and MAX_KERZEN candles per file, at most MAX_DATEIEN files
//    (the one unchanged the longest is dropped first). Whatever is no longer in the portfolio or watchlist is cleaned up after
//    BEHALTEN_TAGE days.
//  - Never invent prices: filling is only done with stored candles at times missing in the fresh response, within one
//    trading day (short gap between two fresh candles) or on a whole missing day between fresh days. A candle
//    at the edge of the response, overnight or on the weekend is never added. If the scale does not fit (stock split), the response stays as is.
//  - If the fresh response is missing entirely, the stored candles only replace the multi-day ranges (5T, 1M) and only if the last candle
//    is at most ALTER_MAX_TAGE days old. The day chart is left to the stored state of the page (with date).
object Intradayspur {
    const val MAX_TAGE = 10
    const val MAX_KERZEN = 6_000
    const val MAX_DATEIEN = 150
    const val BEHALTEN_TAGE = 30
    const val ALTER_MAX_TAGE = 3
    // Longest gap between two fresh candles that counts as a gap within a trading day (night and weekend are longer)
    const val LUECKE_MAX_MS = 6 * 3_600_000L
    // Minimum interval between two writes per file (the memory is up to date immediately)
    const val SCHREIB_PAUSE_MS = 3 * 60_000L

    private const val TAG = 86_400_000L

    private val ABSTAENDE = mapOf("1m" to 60_000L, "2m" to 120_000L, "5m" to 300_000L, "15m" to 900_000L, "30m" to 1_800_000L, "60m" to 3_600_000L, "1h" to 3_600_000L)

    private val NICHT_AUFZEICHNEN = setOf(app.tryfolio.engine.Quellenrang.Q.EIGENE, app.tryfolio.engine.Quellenrang.Q.EIA, app.tryfolio.engine.Quellenrang.Q.PINKSHEET)

    private val sperre = Any()
    @Volatile private var ordner: File? = null
    private val zwischen = HashMap<String, List<Candle>>()
    private val letzteSchreibung = HashMap<String, Long>()
    private val offen = HashSet<String>()

    // For tests only: limit of files and number of writes; pause 0 writes every time
    @Volatile internal var maxDateien = MAX_DATEIEN
    @Volatile internal var schreibungen = 0
    @Volatile internal var schreibPause = SCHREIB_PAUSE_MS

    fun setUp(dir: File?) {
        synchronized(sperre) { ordner = dir; zwischen.clear(); letzteSchreibung.clear(); offen.clear() }
    }

    // Discard the cache after clearing in the storage management
    fun reloadIntent() {
        synchronized(sperre) { zwischen.clear(); letzteSchreibung.clear(); offen.clear() }
    }

    fun intervalSpacingMs(interval: String): Long? = ABSTAENDE[interval]

    private fun keyOf(symbol: String, interval: String) = "$symbol|$interval"

    private fun fileOf(dir: File, symbol: String, interval: String) =
        File(dir, "intra-" + symbol.map { it.code.toString(16).padStart(2, '0') }.joinToString("") + "-" + interval + ".txt")

    private fun listedFiles(dir: File): List<File> = dir.listFiles { f -> f.name.startsWith("intra-") && f.name.endsWith(".txt") }?.toList().orEmpty()

    private fun symbolFromCode(f: File): Pair<String, String>? {
        val teile = f.name.removePrefix("intra-").removeSuffix(".txt").split('-')
        if (teile.size != 2 || teile[0].isEmpty() || teile[0].length % 2 != 0) return null
        val s = runCatching { teile[0].chunked(2).map { it.toInt(16).toChar() }.joinToString("") }.getOrNull() ?: return null
        return s to teile[1]
    }

    private fun readFrom(f: File): List<Candle> = runCatching {
        SichereDatei(f).readFrom().decodeToString().split('\n').drop(1).mapNotNull { z ->
            val p = z.trim().split(';')
            if (p.size < 6) return@mapNotNull null
            val t = p[0].toLongOrNull() ?: return@mapNotNull null
            val c = p[4].toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            Candle(t * 1000L, p[1].toDoubleOrNull() ?: c, p[2].toDoubleOrNull() ?: c, p[3].toDoubleOrNull() ?: c, c, p[5].toDoubleOrNull() ?: 0.0)
        }
    }.getOrDefault(emptyList())

    private fun writeOut(f: File, symbol: String, interval: String, k: List<Candle>) {
        val b = StringBuilder("v1;").append(symbol).append(';').append(interval).append('\n')
        for (c in k) b.append(c.t / 1000L).append(';').append(c.open).append(';').append(c.high).append(';').append(c.low).append(';')
            .append(c.close).append(';').append(c.volume).append('\n')
        SichereDatei(f).writeOut(b.toString().encodeToByteArray())
        schreibungen++
    }

    // ------------------------------------------------------------ Pure rules

    private fun validated(c: Candle) = c.close.isFinite() && c.close > 0 && c.t > 0

    // Average ratio of old to new over common times; null without common times
    private fun ratioOf(alt: Map<Long, Candle>, neu: List<Candle>): Double? {
        val v = neu.mapNotNull { n -> alt[n.t]?.let { it.close / n.close } }.sorted()
        return if (v.isEmpty()) null else v[v.size / 2]
    }

    // New candles for the stored series: only completed candles with a closing price above zero; per time the new one wins. If the
    // scale of the old series does not fit (stock split: common times shifted by more than 5 %, without common times a
    // jump of more than 25 % between the last old and first new candle), only the new series remains. Result ascending, at most
    // maxTage days with candles and maxKerzen candles (the oldest are dropped first).
    fun joinTogether(alt: List<Candle>, neu: List<Candle>, abstandMs: Long, jetzt: Long, maxTage: Int = MAX_TAGE, maxKerzen: Int = MAX_KERZEN): List<Candle> {
        val frisch = neu.filter { validated(it) && it.t + abstandMs <= jetzt }.sortedBy { it.t }
            .map { Candle(it.t, it.open.takeIf { v -> v > 0 && v.isFinite() } ?: it.close, it.high.takeIf { v -> v > 0 && v.isFinite() } ?: it.close,
                it.low.takeIf { v -> v > 0 && v.isFinite() } ?: it.close, it.close, it.volume.takeIf { v -> v >= 0 && v.isFinite() } ?: 0.0) }
        val gespeichert = LinkedHashMap<Long, Candle>()
        for (c in alt) if (validated(c)) gespeichert[c.t] = c
        var behalten = gespeichert.isNotEmpty() && frisch.isNotEmpty()
        if (behalten) {
            val v = ratioOf(gespeichert, frisch)
            behalten = if (v != null) kotlin.math.abs(v - 1.0) < 0.05
            else {
                val letzteAlt = gespeichert.values.maxByOrNull { it.t }!!
                val ersteNeu = frisch.first()
                if (ersteNeu.t < letzteAlt.t) false else kotlin.math.abs(ersteNeu.close / letzteAlt.close - 1.0) < 0.25
            }
        }
        val aus = LinkedHashMap<Long, Candle>()
        if (behalten || frisch.isEmpty()) aus.putAll(gespeichert)
        for (c in frisch) aus[c.t] = c
        val sortiert = aus.values.sortedBy { it.t }
        val tage = sortiert.map { Math.floorDiv(it.t, TAG) }.distinct().takeLast(maxTage).toSet()
        return sortiert.filter { Math.floorDiv(it.t, TAG) in tage }.takeLast(maxKerzen)
    }

    // Fill gaps of the fresh response with stored candles. Filling only happens if the time lies on the grid of the fresh candles
    // and either two fresh candles are at most LUECKE_MAX_MS apart (gap within a trading day) or the whole
    // UTC day is missing in the response and lies between two fresh days. Without common times or with a different scale the response
    // stays. Without a change the same list is returned.
    fun mergeByPriority(frisch: List<Candle>, archiv: List<Candle>, abstandMs: Long): List<Candle> {
        if (frisch.size < 2 || archiv.isEmpty() || abstandMs <= 0) return frisch
        val f = frisch.sortedBy { it.t }
        val ft = f.map { it.t }
        val von = ft.first()
        val bis = ft.last()
        val vorhanden = ft.toHashSet()
        val gemeinsam = archiv.associateBy { it.t }
        val v = ratioOf(gemeinsam, f) ?: return frisch
        if (kotlin.math.abs(v - 1.0) >= 0.05) return frisch
        val frischeTage = ft.map { Math.floorDiv(it, TAG) }.toHashSet()
        val raster = Math.floorMod(von, abstandMs)
        val dazu = ArrayList<Candle>()
        for (c in archiv) {
            if (c.t <= von || c.t >= bis || c.t in vorhanden || !validated(c)) continue
            if (Math.floorMod(c.t, abstandMs) != raster) continue
            // Neighbors in the fresh response (search for the first candle after c)
            var lo = 0
            var hi = ft.size - 1
            while (lo < hi) { val m = (lo + hi) ushr 1; if (ft[m] > c.t) hi = m else lo = m + 1 }
            val danach = ft[lo]
            val davor = ft[lo - 1]
            val imTag = danach - davor <= LUECKE_MAX_MS
            val ganzerTag = Math.floorDiv(c.t, TAG) !in frischeTage
            if (imTag || ganzerTag) dazu.add(c)
        }
        if (dazu.isEmpty()) return frisch
        return (f + dazu).sortedBy { it.t }
    }

    // Window of a range from the archive if the fresh response is missing entirely: only 5d (the last five days with candles) and 1mo (everything
    // from the last month); empty for the day chart, for old candles (last one older than ALTER_MAX_TAGE days) or without archive.
    fun fallbackFor(archiv: List<Candle>, yahooRange: String, jetzt: Long): List<Candle> {
        if (archiv.isEmpty() || yahooRange !in setOf("5d", "1mo")) return emptyList()
        val k = archiv.sortedBy { it.t }
        if (jetzt - k.last().t > ALTER_MAX_TAGE * TAG) return emptyList()
        return if (yahooRange == "5d") {
            val tage = k.map { Math.floorDiv(it.t, TAG) }.distinct().takeLast(5).toSet()
            k.filter { Math.floorDiv(it.t, TAG) in tage }
        } else k.filter { jetzt - it.t <= 31 * TAG }
    }

    // ------------------------------------------------------------ Recording and reading

    private fun readRecordedCandles(dir: File, symbol: String, interval: String): List<Candle> {
        val s = keyOf(symbol, interval)
        zwischen[s]?.let { return it }
        val k = readFrom(fileOf(dir, symbol, interval))
        if (zwischen.size >= 12) zwischen.clear()
        zwischen[s] = k
        return k
    }

    // Records the candles of a security. quelle: key of the source that answered (null: unknown, is recorded).
    // Other securities, sources without recording and daily intervals change nothing. Returns: number of new or changed candles.
    fun recordIntraday(symbol: String, kerzen: List<Candle>, interval: String, quelle: String?, jetzt: Long = System.currentTimeMillis()): Int {
        val abstand = ABSTAENDE[interval] ?: return 0
        if (kerzen.isEmpty() || !Kursspur.erlaubt(symbol) || KursQuellen.isExternalSymbol(symbol)) return 0
        if (quelle != null && quelle in NICHT_AUFZEICHNEN) return 0
        synchronized(sperre) {
            val dir = ordner ?: return 0
            val alt = readRecordedCandles(dir, symbol, interval)
            val neu = joinTogether(alt, kerzen, abstand, jetzt)
            val vorher = alt.associateBy { it.t }
            val geaendert = neu.count { c -> vorher[c.t]?.let { kotlin.math.abs(it.close - c.close) > 1e-9 * it.close || it.high != c.high || it.low != c.low } != false }
            if (geaendert == 0 && neu.size == alt.size) return 0
            val f = fileOf(dir, symbol, interval)
            if (!f.exists()) clampValue(dir)
            zwischen[keyOf(symbol, interval)] = neu
            val s = keyOf(symbol, interval)
            // The first file immediately, then at most every SCHREIB_PAUSE_MS (the chart fetches the day every minute)
            if (!f.exists() || jetzt - (letzteSchreibung[s] ?: 0L) >= schreibPause) {
                if (runCatching { writeOut(f, symbol, interval, neu) }.isFailure) return 0
                letzteSchreibung[s] = jetzt
                offen.remove(s)
            } else offen.add(s)
            return geaendert
        }
    }

    // Writes held-back states (when leaving the app)
    fun backUp() {
        synchronized(sperre) {
            val dir = ordner ?: return
            for (s in offen.toList()) {
                val k = zwischen[s] ?: continue
                val (symbol, interval) = s.substringBeforeLast('|') to s.substringAfterLast('|')
                if (k.isNotEmpty() && runCatching { writeOut(fileOf(dir, symbol, interval), symbol, interval, k) }.isSuccess) offen.remove(s)
            }
        }
    }

    // At most maxDateien files: before a new one, the one unchanged the longest is dropped
    private fun clampValue(dir: File) {
        val d = listedFiles(dir)
        if (d.size < maxDateien) return
        for (f in d.sortedBy { it.lastModified() }.take(d.size - maxDateien + 1)) {
            runCatching { f.delete() }
            symbolFromCode(f)?.let { (s, i) -> zwischen.remove(keyOf(s, i)) }
        }
    }

    // Stored candles of a security with interval, oldest first; empty without recording
    fun seriesOf(symbol: String, interval: String): List<Candle> = synchronized(sperre) {
        val dir = ordner ?: return emptyList()
        zwischen[keyOf(symbol, interval)] ?: run {
            if (!fileOf(dir, symbol, interval).exists()) return emptyList()
            readRecordedCandles(dir, symbol, interval)
        }
    }

    fun hasEntry(symbol: String, interval: String): Boolean = seriesOf(symbol, interval).isNotEmpty()

    // Supplement the response of the price query with the recording (see fuellen and ersatz). Without recording, for other securities or
    // a different interval the series stays as is.
    fun supplemented(symbol: String, s: Series, yahooRange: String, interval: String, jetzt: Long = System.currentTimeMillis()): Series {
        val abstand = ABSTAENDE[interval] ?: return s
        if (KursQuellen.isExternalSymbol(symbol) || !Kursspur.erlaubt(symbol)) return s
        val archiv = seriesOf(symbol, interval).takeIf { it.isNotEmpty() } ?: return s
        if (s.candles.isEmpty()) {
            val e = fallbackFor(archiv, yahooRange, jetzt)
            return if (e.isEmpty()) s else s.copy(candles = e)
        }
        val neu = mergeByPriority(s.candles, archiv, abstand)
        return if (neu === s.candles) s else s.copy(candles = neu)
    }

    // ------------------------------------------------------------ Cleanup

    // Deletes recordings of securities that are neither in the portfolio nor in the watchlist and have not been changed for
    // BEHALTEN_TAGE days. Returns: number of deleted files.
    fun cleanUp(behalten: Set<String>, jetzt: Long = System.currentTimeMillis()): Int = synchronized(sperre) {
        val dir = ordner ?: return 0
        var n = 0
        for (f in listedFiles(dir)) {
            val (s, i) = symbolFromCode(f) ?: continue
            if (s in behalten || jetzt - f.lastModified() < BEHALTEN_TAGE * TAG) continue
            if (runCatching { f.delete() }.getOrDefault(false)) { zwischen.remove(keyOf(s, i)); n++ }
        }
        n
    }
}
