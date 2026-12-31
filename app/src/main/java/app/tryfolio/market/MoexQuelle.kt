package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

// [0.73] Price source Moscow exchange via the public ISS interface (iss.moex.com, free, without login, prices delayed by 15
// minutes): stocks on the board TQBR in rubles. Candles: candles.json (intervals 1, 10, 60 minutes, day,
// week, month), dividends and splits from the statistics blocks, ruble rate from the central bank fixing (MOEX, otherwise cbr.ru).
class MoexQuelle(private val abruf: suspend (String) -> String?) : KursQuelle {
    override val praefix = KursQuellen.MOEX
    override val waehrung = "RUB"

    private var stand: Pair<Long, Map<String, Quote>>? = null

    // Last successful candles per range: if a fetch breaks off, this state applies instead of an empty page
    private val letzteKerzen = HashMap<String, Series>()

    // The connection often breaks off after the time limit, the next attempt answers immediately: up to three attempts with a short
    // pause, only then failure (null). A failure is not cached anywhere.
    // The search only supplements the hit list and asks once (versuche = 1), otherwise it would take up to 30 seconds.
    private suspend fun fetchOrGet(url: String, versuche: Int = VERSUCHE): String? {
        repeat(versuche) { i ->
            abruf(url)?.let { misserfolge = 0; return it }
            if (i < versuche - 1) delay(PAUSE_MS)
        }
        misserfolge++
        return null
    }

    // Fetches in a row that failed even after the retries
    @Volatile private var misserfolge = 0

    override val antwortetNicht: Boolean get() = misserfolge >= AUSFALL_AB

    override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> {
        val jetzt = System.currentTimeMillis()
        val alle = stand?.takeIf { jetzt - it.first < KURS_GUELTIG_MS }?.second
            ?: fetchOrGet(Iss.KURSE_ADRESSE)?.let { Iss.pricesOf(it, jetzt) }?.takeIf { it.isNotEmpty() }?.also { stand = jetzt to it }
            ?: stand?.second
            ?: return emptyMap()
        return kennungen.mapNotNull { k -> alle[k]?.let { KursQuellen.symbolFor(praefix, k) to it.copy(symbol = KursQuellen.symbolFor(praefix, k)) } }.toMap()
    }

    override suspend fun candlesFor(kennung: String, range: String, interval: String): Series {
        val jetzt = System.currentTimeMillis()
        val tage = Iss.daysOf(range)
        val schluessel = "$kennung|$range|$interval"
        val serie = fetchPages(kennung, jetzt - tage * TAG_MS, jetzt, interval)
        if (serie.isEmpty()) return letzteKerzen[schluessel] ?: Series(emptyList())
        // Day and week chart: only the last trading days, not everything since the window
        val letzteTage = when (range) { "1d" -> 1; "5d" -> 5; else -> 0 }
        val kerzen = if (letzteTage == 0) serie else {
            val tageListe = serie.map { Iss.moscowDay(it.t) }.distinct().takeLast(letzteTage).toSet()
            serie.filter { Iss.moscowDay(it.t) in tageListe }
        }
        return windowedSeries(kerzen, Iss.intraday(interval)).also { if (kerzen.isNotEmpty()) letzteKerzen[schluessel] = it }
    }

    override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series {
        // Queried since 1970 (entire history): only the latest 25 years, the exchange starts in 1997
        val von = maxOf(vonMs, bisMs - 25 * 366 * TAG_MS)
        val kerzen = fetchPages(kennung, von, bisMs, interval).filter { it.t in vonMs..bisMs }
        return windowedSeries(kerzen, Iss.intraday(interval))
    }

    // One query delivers at most 500 candles; further pages via start. If a page fails, the result is empty: the pages are
    // sorted ascending, the beginning that was read would otherwise end years ago and count as the whole series
    private suspend fun fetchPages(kennung: String, vonMs: Long, bisMs: Long, interval: String): List<Candle> {
        val iss = Iss.intervalOf(interval)
        val aus = ArrayList<Candle>()
        var start = 0
        repeat(MAX_SEITEN) {
            val text = fetchOrGet(Iss.candleUrl(kennung, iss, Iss.dateOf(vonMs), Iss.dateOf(bisMs + TAG_MS), start)) ?: return emptyList()
            val seite = Iss.candlesFor(text)
            aus += seite
            if (seite.size < Iss.SEITE) return aus
            start += seite.size
        }
        return aus
    }

    // Trading window of the last day in Moscow time: morning session from 6:50, main session 9:50 to 18:50, evening session until 23:50.
    // The window reaches as far as there are candles on that day.
    private fun windowedSeries(kerzen: List<Candle>, intraday: Boolean): Series {
        if (kerzen.isEmpty() || !intraday) return Series(kerzen)
        val tag = Iss.moscowDay(kerzen.last().t)
        val tagBeginn = tag * TAG_MS - MSK_MS
        fun ab(h: Int, m: Int) = tagBeginn + (h * 60 + m) * 60_000L
        val amTag = kerzen.filter { Iss.moscowDay(it.t) == tag }
        val morgen = amTag.any { it.t < ab(9, 50) }
        val abend = amTag.any { it.t >= ab(19, 5) }
        return Series(kerzen, if (morgen) ab(6, 50) else ab(9, 50), if (abend) ab(23, 50) else ab(18, 50))
    }

    // The interface carries no dividends: without data (cleanly empty)
    override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> =
        fetchOrGet(Iss.SPLITS_ADRESSE)?.let { Iss.splits(it, kennung) }.orEmpty()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> {
        val q = text.trim()
        if (q.length < 2) return emptyList()
        return fetchOrGet(Iss.searchAddress(q), 1)?.let { Iss.suche(it) }.orEmpty()
    }

    override suspend fun exchangeRates(): Map<String, Double> {
        fetchOrGet(Iss.FIXING_ADRESSE)?.let { Iss.eurFixingRate(it) }?.let { return mapOf(waehrung to it) }
        fetchOrGet(Iss.ZENTRALBANK_ADRESSE)?.let { Iss.eurCentralBankRate(it) }?.let { return mapOf(waehrung to it) }
        return emptyMap()
    }

    private companion object {
        const val KURS_GUELTIG_MS = 30_000L
        const val TAG_MS = 86_400_000L
        const val MSK_MS = 3 * 3_600_000L
        const val MAX_SEITEN = 16
        const val VERSUCHE = 3
        const val AUSFALL_AB = 3
        const val PAUSE_MS = 400L
    }
}

// Addresses and readers of the ISS responses; pure functions without network.
object Iss {
    private const val BASIS = "https://iss.moex.com/iss"
    const val SEITE = 500
    const val KURSE_ADRESSE = "$BASIS/engines/stock/markets/shares/boards/TQBR/securities.json?iss.meta=off&iss.only=securities,marketdata" +
        "&securities.columns=SECID,SHORTNAME,SECNAME,PREVPRICE,LOTSIZE,CURRENCYID" +
        "&marketdata.columns=SECID,LAST,OPEN,HIGH,LOW,VOLTODAY,LASTCHANGEPRCNT,ISSUECAPITALIZATION,SYSTIME,TRADINGSTATUS"
    const val SPLITS_ADRESSE = "$BASIS/statistics/engines/stock/splits.json?iss.meta=off"
    const val FIXING_ADRESSE = "$BASIS/statistics/engines/currency/markets/selt/rates.json?iss.meta=off"
    const val ZENTRALBANK_ADRESSE = "https://www.cbr.ru/scripts/XML_daily.asp"

    fun candleUrl(kennung: String, intervall: Int, von: String, bis: String, start: Int): String =
        "$BASIS/engines/stock/markets/shares/boards/TQBR/securities/$kennung/candles.json?iss.meta=off&interval=$intervall&from=$von&till=$bis&start=$start"

    fun searchAddress(q: String) = "$BASIS/securities.json?iss.meta=off&limit=20&securities.columns=secid,shortname,name,isin,is_traded,primary_boardid,group&q=" +
        java.net.URLEncoder.encode(q, "UTF-8")

    private val json = Json { ignoreUnknownKeys = true }

    // Rows of a block as column-to-value; empty if the block is missing
    fun tableOf(text: String, block: String): List<Map<String, JsonElement>> = runCatching {
        val b = json.parseToJsonElement(text).jsonObject[block] as? JsonObject ?: return@runCatching emptyList()
        val spalten = (b["columns"] as? JsonArray)?.map { (it as? JsonPrimitive)?.contentOrNull.orEmpty() } ?: return@runCatching emptyList()
        (b["data"] as? JsonArray).orEmpty().mapNotNull { z ->
            val a = z as? JsonArray ?: return@mapNotNull null
            spalten.indices.associate { i -> spalten[i] to (a.getOrNull(i) ?: JsonNull) }
        }
    }.getOrDefault(emptyList())

    private fun JsonElement?.numberFrom(): Double? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull?.takeIf { it.isFinite() }
    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    // "2026-11-09 18:39:55" in Moscow time (UTC+3, without daylight saving time) in milliseconds since 1970
    fun moscowMillis(text: String?): Long? {
        if (text == null || text.length < 10) return null
        val tag = runCatching { java.time.LocalDate.parse(text.substring(0, 10)).toEpochDay() }.getOrNull() ?: return null
        val z = if (text.length >= 19) text.substring(11, 19).split(':').mapNotNull { it.toIntOrNull() } else emptyList()
        val s = if (z.size == 3) z[0] * 3600 + z[1] * 60 + z[2] else 0
        return tag * 86_400_000L + s * 1000L - 3 * 3_600_000L
    }

    // Day since 1970 in Moscow time
    fun moscowDay(ms: Long): Long = (ms + 3 * 3_600_000L).floorDiv(86_400_000L)

    fun dateOf(ms: Long): String = java.time.LocalDate.ofEpochDay(moscowDay(ms)).toString()

    // Yahoo range in days, with reserve for weekends and holidays
    fun daysOf(range: String): Long = when (range) {
        "1d" -> 6; "5d" -> 9; "1mo" -> 32; "3mo" -> 95; "6mo" -> 185; "1y" -> 370; "2y" -> 735; "5y" -> 1830; "6y" -> 2200
        else -> 3660
    }

    // Yahoo interval in ISS minutes or identifier: 1 minute, 10 minutes, 60 minutes, 24 day, 7 week, 31 month
    fun intervalOf(interval: String): Int = when (interval) {
        "1m", "2m", "5m", "15m" -> 10
        "30m", "60m", "1h", "90m" -> 60
        "1wk", "5d" -> 7
        "1mo", "3mo" -> 31
        else -> 24
    }

    fun intraday(interval: String): Boolean = intervalOf(interval) in setOf(1, 10, 60)

    fun pricesOf(text: String, jetzt: Long): Map<String, Quote> {
        val wp = tableOf(text, "securities").associateBy { it["SECID"].text() }
        val aus = HashMap<String, Quote>()
        for (m in tableOf(text, "marketdata")) {
            val id = m["SECID"].text() ?: continue
            val s = wp[id] ?: continue
            val waehrung = s["CURRENCYID"].text()
            if (waehrung != null && waehrung != "SUR" && waehrung != "RUB") continue
            val vortag = s["PREVPRICE"].numberFrom() ?: 0.0
            val preis = (m["LAST"].numberFrom()?.takeIf { it > 0 } ?: vortag).takeIf { it > 0 } ?: continue
            val bezug = if (vortag > 0) vortag else m["LASTCHANGEPRCNT"].numberFrom()?.let { preis / (1 + it / 100.0) } ?: preis
            aus[id] = Quote(
                symbol = id, name = s["LATNAME"].text()?.takeIf { it.isNotBlank() } ?: s["SECNAME"].text() ?: s["SHORTNAME"].text() ?: id, price = preis, prevClose = bezug,
                open = m["OPEN"].numberFrom() ?: 0.0, dayHigh = m["HIGH"].numberFrom() ?: 0.0, dayLow = m["LOW"].numberFrom() ?: 0.0,
                marketCap = m["ISSUECAPITALIZATION"].numberFrom() ?: 0.0, volume = m["VOLTODAY"].numberFrom() ?: 0.0,
                currency = "RUB", nativeCurrency = "RUB", nativePrice = preis, exchange = "MOEX",
                marketState = if (m["TRADINGSTATUS"].text() == "T") "REGULAR" else "CLOSED",
                updatedAt = jetzt, regularPrice = preis, marketTime = moscowMillis(m["SYSTIME"].text()) ?: 0L,
            )
        }
        return aus
    }

    fun candlesFor(text: String): List<Candle> = tableOf(text, "candles").mapNotNull { z ->
        val t = moscowMillis(z["begin"].text()) ?: return@mapNotNull null
        val c = z["close"].numberFrom()?.takeIf { it > 0 } ?: return@mapNotNull null
        Candle(t, z["open"].numberFrom() ?: c, z["high"].numberFrom() ?: c, z["low"].numberFrom() ?: c, c, z["volume"].numberFrom() ?: 0.0)
    }.sortedBy { it.t }

    // Splits: before shares become after (1:10 means one becomes ten)
    fun splits(text: String, kennung: String): List<Splits.Split> = tableOf(text, "splits").mapNotNull { z ->
        if (z["secid"].text() != kennung) return@mapNotNull null
        val vorher = z["before"].numberFrom()?.takeIf { it > 0 } ?: return@mapNotNull null
        val nachher = z["after"].numberFrom()?.takeIf { it > 0 } ?: return@mapNotNull null
        val tag = runCatching { java.time.LocalDate.parse(z["tradedate"].text()!!.take(10)).toEpochDay() }.getOrNull() ?: return@mapNotNull null
        Splits.Split(tag * 86_400_000L, nachher, vorher)
    }.sortedBy { it.t }

    // Search: only traded stocks on the main board TQBR
    fun suche(text: String): List<MarketApi.SearchHit> = tableOf(text, "securities").mapNotNull { z ->
        val id = z["secid"].text() ?: return@mapNotNull null
        if (z["group"].text() != "stock_shares" || z["primary_boardid"].text() != "TQBR") return@mapNotNull null
        if (z["is_traded"].numberFrom() != 1.0) return@mapNotNull null
        val symbol = KursQuellen.symbolFor(KursQuellen.MOEX, id)
        if (!KursQuellen.isExternalSymbol(symbol)) return@mapNotNull null
        MarketApi.SearchHit(symbol, z["name"].text() ?: z["shortname"].text() ?: id, "EQUITY", app.tryfolio.i18n.S.boerseMoskau)
    }

    // Central bank fixing in the block cbrf: rubles per euro
    fun eurFixingRate(text: String): Double? = tableOf(text, "cbrf").firstNotNullOfOrNull { it["CBRF_EUR_LAST"].numberFrom()?.takeIf { v -> v > 0 } }

    // Central bank daily rates (XML, decimal comma): rubles per euro
    fun eurCentralBankRate(text: String): Double? {
        val i = text.indexOf("<CharCode>EUR</CharCode>")
        if (i < 0) return null
        val rest = text.substring(i)
        val nenner = Regex("<Nominal>\\s*([0-9]+)\\s*</Nominal>").find(rest)?.groupValues?.get(1)?.toDoubleOrNull() ?: 1.0
        val wert = Regex("<Value>\\s*([0-9]+(?:[.,][0-9]+)?)\\s*</Value>").find(rest)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull() ?: return null
        return (wert / nenner).takeIf { it > 0 }
    }
}
