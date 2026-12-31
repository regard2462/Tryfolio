package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.KursDatei
import app.tryfolio.engine.Splits
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

// [0.78] Price series read in by the person (engine/KursDatei.kt). One small text file per symbol in the app's folder,
// plus a list with period and number of days. The series serve as the last source behind Yahoo and Massive
// (EigeneQuelle) and close gaps in the past (ergaenzt). The app fetches nothing for this.
object EigeneKurse {
    // Origin on prices from these files (Quote.exchange); the source appendix shows „Eigene Datei“ based on it
    const val NAME = "Eigene Datei"

    private const val TAG = 86_400_000L
    private const val INDEX = "liste.txt"

    class Eintrag(val symbol: String, val vonTag: Long, val bisTag: Long, val anzahl: Int, val waehrung: String)

    private val sperre = Any()
    @Volatile private var ordner: File? = null
    private val liste = HashMap<String, Eintrag>()
    private val zwischen = HashMap<String, List<Candle>>()
    private val _eintraege = MutableStateFlow<List<Eintrag>>(emptyList())

    // All stored series, ordered by symbol
    val eintraege: StateFlow<List<Eintrag>> = _eintraege

    // Set the folder and read the list; if it is missing, it is rebuilt from the files.
    fun setUp(dir: File?) {
        synchronized(sperre) {
            ordner = dir
            liste.clear(); zwischen.clear()
            if (dir != null) loadCustomList(dir)
            reportIt()
        }
    }

    // Allowed characters of a symbol: letters, digits and . ^ = -, at most 24
    fun cleanSymbol(s: String): String =
        s.trim().uppercase().filter { it in 'A'..'Z' || it in '0'..'9' || it == '.' || it == '^' || it == '=' || it == '-' }.take(24)

    private fun fileOf(dir: File, symbol: String) =
        File(dir, "reihe-" + symbol.map { it.code.toString(16).padStart(2, '0') }.joinToString("") + ".txt")

    private fun reportIt() { _eintraege.value = liste.values.sortedBy { it.symbol } }

    private fun entryFor(symbol: String, waehrung: String, k: List<Candle>) =
        Eintrag(symbol, Math.floorDiv(k.first().t, TAG), Math.floorDiv(k.last().t, TAG), k.size, waehrung)

    private fun readFrom(f: File): Pair<String, List<Candle>>? = runCatching {
        val z = SichereDatei(f).readFrom().decodeToString().split('\n')
        val kopf = z.firstOrNull()?.trim()?.split(';') ?: return null
        if (kopf.size < 3 || kopf[0] != "v1") return null
        val k = ArrayList<Candle>(z.size)
        for (i in 1 until z.size) {
            val p = z[i].trim().split(';')
            if (p.size < 6) continue
            val d = p[0].toLongOrNull() ?: continue
            val c = p[4].toDoubleOrNull() ?: continue
            k.add(Candle(d * TAG, p[1].toDoubleOrNull() ?: c, p[2].toDoubleOrNull() ?: c, p[3].toDoubleOrNull() ?: c, c, p[5].toDoubleOrNull() ?: 0.0))
        }
        (kopf[2]) to k
    }.getOrNull()

    private fun writeOut(dir: File, symbol: String, waehrung: String, k: List<Candle>) {
        val b = StringBuilder("v1;").append(symbol).append(';').append(waehrung).append('\n')
        for (c in k) b.append(Math.floorDiv(c.t, TAG)).append(';').append(c.open).append(';').append(c.high).append(';')
            .append(c.low).append(';').append(c.close).append(';').append(c.volume).append('\n')
        SichereDatei(fileOf(dir, symbol)).writeOut(b.toString().encodeToByteArray())
    }

    private fun writeCustomList(dir: File) {
        val b = StringBuilder()
        for (e in liste.values.sortedBy { it.symbol }) b.append(e.symbol).append(';').append(e.vonTag).append(';').append(e.bisTag)
            .append(';').append(e.anzahl).append(';').append(e.waehrung).append('\n')
        SichereDatei(File(dir, INDEX)).writeOut(b.toString().encodeToByteArray())
    }

    private fun loadCustomList(dir: File) {
        val gelesen = runCatching { SichereDatei(File(dir, INDEX)).readFrom().decodeToString() }.getOrNull()
        if (gelesen != null) {
            for (z in gelesen.split('\n')) {
                val p = z.trim().split(';')
                if (p.size < 5) continue
                val von = p[1].toLongOrNull() ?: continue
                val bis = p[2].toLongOrNull() ?: continue
                val n = p[3].toIntOrNull() ?: continue
                liste[p[0]] = Eintrag(p[0], von, bis, n, p[4])
            }
            return
        }
        // List missing: build it from the files
        val dateien = dir.listFiles { f -> f.name.startsWith("reihe-") && f.name.endsWith(".txt") } ?: return
        for (f in dateien) {
            val kopf = runCatching { SichereDatei(f).readFrom().decodeToString().substringBefore('\n').trim().split(';') }.getOrNull() ?: continue
            if (kopf.size < 3 || kopf[0] != "v1") continue
            val (w, k) = readFrom(f) ?: continue
            if (k.isNotEmpty()) liste[kopf[1]] = entryFor(kopf[1], w, k)
        }
        if (liste.isNotEmpty()) runCatching { writeCustomList(dir) }
    }

    fun hasEntry(symbol: String): Boolean = synchronized(sperre) { liste.containsKey(symbol.uppercase()) }

    // Daily candles of a symbol, oldest first; empty without a stored series
    fun seriesOf(symbol: String): List<Candle> {
        synchronized(sperre) {
            val s = symbol.uppercase()
            if (!liste.containsKey(s)) return emptyList()
            zwischen[s]?.let { return it }
            val dir = ordner ?: return emptyList()
            val k = readFrom(fileOf(dir, s))?.second.orEmpty()
            if (zwischen.size >= 6) zwischen.clear()
            zwischen[s] = k
            return k
        }
    }

    fun currencyOf(symbol: String): String = synchronized(sperre) { liste[symbol.uppercase()]?.waehrung ?: "USD" }

    // Saves series; an existing symbol is overwritten day by day with the new prices. Return value: number of
    // series saved. umbenennen applies only with exactly one series.
    fun persist(reihen: List<KursDatei.Reihe>, umbenennen: String? = null): Int {
        synchronized(sperre) {
        val dir = ordner ?: return 0
        var n = 0
        for (r in reihen) {
            val symbol = cleanSymbol(if (reihen.size == 1 && !umbenennen.isNullOrBlank()) umbenennen else r.symbol)
            if (symbol.isEmpty() || r.kerzen.isEmpty()) continue
            val alt = if (liste.containsKey(symbol)) readFrom(fileOf(dir, symbol))?.second.orEmpty() else emptyList()
            val neu = KursDatei.joinTogether(alt, r.kerzen)
            val w = if (alt.isEmpty()) r.waehrung else liste[symbol]?.waehrung ?: r.waehrung
            if (runCatching { writeOut(dir, symbol, w, neu) }.isFailure) continue
            liste[symbol] = entryFor(symbol, w, neu)
            zwischen.remove(symbol)
            n++
        }
        if (n > 0) { runCatching { writeCustomList(dir) }; reportIt() }
        return n
        }
    }

    fun deleteItem(symbol: String) {
        synchronized(sperre) {
            val dir = ordner ?: return
            val s = symbol.uppercase()
            if (liste.remove(s) == null) return
            zwischen.remove(s)
            runCatching { fileOf(dir, s).delete() }
            runCatching { writeCustomList(dir) }
            reportIt()
        }
    }

    private fun rangeStartMillis(range: String, jetzt: Long): Long = when (range) {
        "max" -> 0L
        "ytd" -> (KursDatei.daysSince1970(KursDatei.dateFromDays(Math.floorDiv(jetzt, TAG)).first, 1, 1) ?: 0L) * TAG
        else -> jetzt - Kursarchiv.daysOf(range) * TAG
    }

    // Fill gaps of a price series from one's own files (only daily, weekly and monthly candles); without a stored
    // series or if the scale does not match, the series stays as it is.
    fun supplemented(symbol: String, s: Series, range: String, interval: String, jetzt: Long = System.currentTimeMillis()): Series =
        supplemented(symbol, s, rangeStartMillis(range, jetzt), jetzt, interval)

    fun supplemented(symbol: String, s: Series, abMs: Long, bisMs: Long, interval: String): Series {
        if (interval !in MassiveKurse.ABSTAENDE || KursQuellen.isExternalSymbol(symbol) || !hasEntry(symbol)) return s
        val neu = KursDatei.supplementWithGap(s.candles, seriesOf(symbol), abMs, bisMs, interval)
        return if (neu === s.candles) s else s.copy(candles = neu)
    }
}

// Last source of the chain: the series read in. Answers only for symbols with a stored series. Candles exist
// only as daily, weekly and monthly candles; a period reaches back from the last stored day. Kurs is the
// close of the last day (market closed), the origin is in Quote.exchange.
class EigeneQuelle(private val uhr: () -> Long = System::currentTimeMillis) : KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = ""

    override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> {
        val aus = HashMap<String, Quote>()
        for (k in kennungen) {
            val r = EigeneKurse.seriesOf(k).takeIf { it.isNotEmpty() } ?: continue
            MassiveKurse.quoteFromCandles(k, r, uhr())?.copy(nativeCurrency = EigeneKurse.currencyOf(k), exchange = EigeneKurse.NAME)?.let { aus[k] = it }
        }
        return aus
    }

    override suspend fun candlesFor(kennung: String, range: String, interval: String): Series {
        if (interval !in MassiveKurse.ABSTAENDE) return Series(emptyList())
        val r = EigeneKurse.seriesOf(kennung).takeIf { it.isNotEmpty() } ?: return Series(emptyList())
        val ab = if (range == "max") 0L else r.last().t - Kursarchiv.daysOf(range) * 86_400_000L
        return Series(KursDatei.densify(r.filter { it.t >= ab }, interval))
    }

    override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series {
        if (interval !in MassiveKurse.ABSTAENDE) return Series(emptyList())
        return Series(KursDatei.densify(EigeneKurse.seriesOf(kennung).filter { it.t in vonMs..bisMs }, interval))
    }

    override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    override suspend fun exchangeRates(): Map<String, Double> = emptyMap()
}
