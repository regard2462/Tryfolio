package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Fallback source for prices of US stocks: Massive (formerly Polygon.io) with the user's own key. The
// free plan delivers daily candles after market close, two years of history and five fetches per minute; current prices
// and intraday candles are not available there. The key only goes as a header to the provider, never into an address.
// Here are addresses and readers as pure functions, below them the source with quota and cache.
object MassiveKurse {
    const val NAME = "Massive"
    const val SEITE = "https://massive.com"
    const val BASIS = "https://api.massive.com"
    const val WAEHRUNG = "USD"

    // History in the free plan: two years. The app asks for one day less.
    const val VERLAUF_TAGE = 729L
    private const val TAG = 86_400_000L

    // Intervals that can be built from daily candles; the plan has no intraday candles
    val ABSTAENDE = setOf("1d", "1wk", "1mo")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val US = Regex("[A-Z]{1,5}(-[A-Z])?")

    // Provider ticker for an app ticker; null for everything except US stocks without exchange suffix (indices,
    // currencies, crypto, futures contracts, securities of other exchanges). Share classes: BRK-B becomes BRK.B.
    fun ticker(symbol: String): String? = symbol.takeIf { US.matches(it) }?.replace('-', '.')

    fun headerOf(schluessel: String): Map<String, String> = mapOf("Authorization" to "Bearer $schluessel")

    private fun dayOf(epochTag: Long): String = java.time.LocalDate.ofEpochDay(epochTag).toString()

    // Daily candles between two days (days since 1970), split-adjusted, oldest first
    fun candleUrl(ticker: String, vonTag: Long, bisTag: Long): String =
        "$BASIS/v2/aggs/ticker/$ticker/range/1/day/${dayOf(vonTag)}/${dayOf(bisTag)}?adjusted=true&sort=asc&limit=5000"

    // Distributions from an ex date, oldest first
    fun dividendsUrl(ticker: String, abTag: Long): String =
        "$BASIS/stocks/v1/dividends?ticker=$ticker&ex_dividend_date.gte=${dayOf(abTag)}&limit=1000&sort=ex_dividend_date.asc"

    private fun JsonObject.numberFrom(k: String): Double? = (this[k] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun rootOf(text: String): JsonObject? {
        val o = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        // OK and DELAYED are responses with data; everything else (ERROR, NOT_AUTHORIZED) is none
        val status = o.text("status")
        return o.takeIf { status == null || status == "OK" || status == "DELAYED" }
    }

    // Daily candles from the response (results with t, o, h, l, c, v), oldest first; null if the response does not have the
    // expected shape, empty if the provider knows the security but has no candles.
    fun parseCandles(text: String): List<Candle>? {
        val o = rootOf(text) ?: return null
        val r = o["results"] ?: return emptyList()
        if (r !is JsonArray) return null
        return r.mapNotNull { e ->
            val k = e as? JsonObject ?: return@mapNotNull null
            val t = k.numberFrom("t")?.toLong()?.takeIf { it > 0 } ?: return@mapNotNull null
            val c = k.numberFrom("c")?.takeIf { it > 0 } ?: return@mapNotNull null
            Candle(t, k.numberFrom("o") ?: c, k.numberFrom("h") ?: c, k.numberFrom("l") ?: c, c, k.numberFrom("v") ?: 0.0)
        }.sortedBy { it.t }
    }

    // Distributions in US dollars (ex date, amount per share converted to today's share count); null on unexpected shape
    fun parseDividendEvents(text: String): List<MarketApi.DividendEvent>? {
        val o = rootOf(text) ?: return null
        val r = o["results"] ?: return emptyList()
        if (r !is JsonArray) return null
        return r.mapNotNull { e ->
            val d = e as? JsonObject ?: return@mapNotNull null
            if ((d.text("currency") ?: WAEHRUNG).uppercase() != WAEHRUNG) return@mapNotNull null
            val betrag = (d.numberFrom("split_adjusted_cash_amount") ?: d.numberFrom("cash_amount"))?.takeIf { it > 0 } ?: return@mapNotNull null
            val ex = d.text("ex_dividend_date")?.let(::dayFromIso) ?: return@mapNotNull null
            MarketApi.DividendEvent(ex * TAG, betrag)
        }.sortedBy { it.exDate }
    }

    // Days since 1970 from YYYY-MM-DD; null on other shape
    internal fun dayFromIso(s: String): Long? {
        val t = s.split('-').mapNotNull { it.toIntOrNull() }
        if (t.size != 3 || s.length != 10) return null
        return runCatching { java.time.LocalDate.of(t[0], t[1], t[2]).toEpochDay() }.getOrNull()
    }

    // Price from the daily candles: close of the last trading day, previous day from the candle before, yearly range from the
    // last 365 days. The market counts as closed, the price time is the trading close of that day (16 o'clock after
    // the start of the candle's day). exchange names the source, by which the security page recognizes the closing price.
    fun quoteFromCandles(symbol: String, kerzen: List<Candle>, jetzt: Long): Quote? {
        val l = kerzen.lastOrNull()?.takeIf { it.close > 0 } ?: return null
        val vor = kerzen.getOrNull(kerzen.size - 2)?.close?.takeIf { it > 0 } ?: l.close
        val jahr = kerzen.filter { it.t >= l.t - 365 * TAG }
        return Quote(
            symbol = symbol, name = Symbols.name(symbol), price = l.close, prevClose = vor, open = l.open,
            dayHigh = l.high, dayLow = l.low, weekHigh52 = jahr.maxOf { it.high }, weekLow52 = jahr.minOf { it.low },
            volume = l.volume, nativeCurrency = WAEHRUNG, nativePrice = l.close, exchange = NAME, marketState = "CLOSED",
            updatedAt = jetzt, regularPrice = l.close, marketTime = l.t + 16 * 3_600_000L,
        )
    }

    // Daily candles condensed into weeks (Monday to Sunday) or months; any other interval stays with days.
    fun densify(kerzen: List<Candle>, interval: String): List<Candle> {
        val schluessel: (Candle) -> Long = when (interval) {
            "1wk" -> { c -> Math.floorDiv(Math.floorDiv(c.t, TAG) + 3, 7L) }
            "1mo" -> { c -> java.time.LocalDate.ofEpochDay(Math.floorDiv(c.t, TAG)).let { it.year * 12L + it.monthValue } }
            else -> return kerzen
        }
        return kerzen.groupBy(schluessel).values.map { g ->
            Candle(g.first().t, g.first().open, g.maxOf { it.high }, g.minOf { it.low }, g.last().close, g.sumOf { it.volume })
        }.sortedBy { it.t }
    }

    // Days that a range of the app reaches back if the source covers it completely; null for day and week chart
    // and for everything over two years (truncated series distort calculations).
    fun rangeInDays(range: String): Long? = when (range) {
        "1mo" -> 31L; "3mo" -> 92L; "6mo" -> 183L; "ytd", "1y" -> 366L; "2y" -> VERLAUF_TAGE
        else -> null
    }
}

// The source itself. Silent without key and for every ticker that is not a US stock. Per security one fetch of the daily candles
// of two years; from them price and all ranges arise, the response stays in memory for six hours (the
// data changes once a day). Counting is via the fetch quota (four per minute, five are allowed); if it
// is used up, the source does not answer instead of waiting. abruf: address and headers, response with status.
class MassiveQuelle(
    private val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort,
    private val schluessel: () -> String,
    private val kontingent: () -> Abrufkontingent? = { null },
    private val uhr: () -> Long = System::currentTimeMillis,
) : KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = MassiveKurse.WAEHRUNG

    private companion object {
        const val TAG = 86_400_000L
        const val HALTEN_MS = 6 * 3_600_000L
        const val NETZ_PAUSE_MS = 5 * 60_000L
        const val LIMIT_PAUSE_MS = 60_000L
    }

    private class Eintrag<T>(val zeit: Long, val wert: T)

    private val sperre = Mutex()
    private val eigenes by lazy { Abrufkontingent(null, uhr) }
    private val reihen = HashMap<String, Eintrag<List<Candle>>>()
    // Fetch time per ticker: the closing price from the cache carries it, not the time of access
    private val abrufZeit = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val ausschuettungen = HashMap<String, Eintrag<List<MarketApi.DividendEvent>>>()
    private var gemerktFuer = ""
    private var abgelehnt = ""
    private var pauseBis = 0L
    @Volatile private var netzPauseBis = 0L

    // Network back: only the pause after a line error is dropped, the one after 429 stays
    fun clearNetworkPause() { netzPauseBis = 0L }

    // Last message for the page Zugaenge: NewsRepository.SCHLUESSEL, NewsRepository.LIMIT or null
    @Volatile var meldung: String? = null
        private set

    // Response of a fetch: text on success; fest = the provider has answered, but without data for this request
    // (unknown security, not in the plan), this is remembered like an empty result
    private class Ergebnis(val text: String?, val fest: Boolean)

    // Only valid under the lock. A different or removed key discards everything remembered.
    private fun currentKey(): String? {
        val s = schluessel().trim()
        if (s != gemerktFuer) {
            reihen.clear(); ausschuettungen.clear(); gemerktFuer = s; pauseBis = 0L; netzPauseBis = 0L; meldung = null
        }
        return s.takeIf { it.isNotEmpty() && it != abgelehnt }
    }

    private suspend fun fetchOrGet(adresse: String, s: String): Ergebnis {
        val jetzt = uhr()
        if (jetzt < pauseBis || jetzt < netzPauseBis) return Ergebnis(null, false)
        val k = kontingent() ?: eigenes
        if (!k.allowed(Abrufkontingent.MASSIVE)) return Ergebnis(null, false)
        k.bookEntry(Abrufkontingent.MASSIVE)
        val a = try { abruf(adresse, MassiveKurse.headerOf(s)) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        return when {
            a == null || a.code == 0 -> { netzPauseBis = jetzt + NETZ_PAUSE_MS; Ergebnis(null, false) }
            a.code == 401 -> { abgelehnt = s; meldung = NewsRepository.SCHLUESSEL; Ergebnis(null, false) }
            a.code == 429 -> { pauseBis = jetzt + LIMIT_PAUSE_MS; meldung = NewsRepository.LIMIT; Ergebnis(null, false) }
            a.code == 403 || a.code == 404 -> { meldung = null; Ergebnis(null, true) }
            a.ok -> { meldung = null; Ergebnis(a.text, false) }
            else -> { netzPauseBis = jetzt + NETZ_PAUSE_MS; Ergebnis(null, false) }
        }
    }

    // Daily candles of the last two years for an app ticker; null without key, without equivalent, without
    // quota or without response. An empty list means: the provider has nothing for this security.
    private suspend fun dailySeries(symbol: String): List<Candle>? {
        val t = MassiveKurse.ticker(symbol) ?: return null
        return sperre.withLock {
            val s = currentKey() ?: return@withLock null
            val jetzt = uhr()
            reihen[t]?.takeIf { jetzt - it.zeit < HALTEN_MS }?.let { return@withLock it.wert }
            val heute = Math.floorDiv(jetzt, TAG)
            val e = fetchOrGet(MassiveKurse.candleUrl(t, heute - MassiveKurse.VERLAUF_TAGE, heute), s)
            val kerzen: List<Candle>? = if (e.fest) emptyList() else e.text?.let(MassiveKurse::parseCandles)
            kerzen?.also { reihen[t] = Eintrag(jetzt, it); abrufZeit[t] = jetzt }
        }
    }

    override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> {
        val aus = HashMap<String, Quote>()
        for (k in kennungen) dailySeries(k)?.let { MassiveKurse.quoteFromCandles(k, it, MassiveKurse.ticker(k)?.let { t -> abrufZeit[t] } ?: uhr()) }?.let { aus[k] = it }
        return aus
    }

    override suspend fun candlesFor(kennung: String, range: String, interval: String): Series {
        val tage = MassiveKurse.rangeInDays(range)?.takeIf { interval in MassiveKurse.ABSTAENDE } ?: return Series(emptyList())
        val reihe = dailySeries(kennung).orEmpty()
        val ab = uhr() - tage * TAG
        return Series(MassiveKurse.densify(reihe.filter { it.t >= ab }, interval))
    }

    // Only windows that lie completely within the plan's history; otherwise the source does not answer
    override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series {
        if (interval !in MassiveKurse.ABSTAENDE || vonMs < uhr() - MassiveKurse.VERLAUF_TAGE * TAG || bisMs < vonMs) return Series(emptyList())
        return Series(MassiveKurse.densify(dailySeries(kennung).orEmpty().filter { it.t in vonMs..bisMs }, interval))
    }

    // Distributions of the last two years
    override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> {
        val t = MassiveKurse.ticker(kennung) ?: return emptyList()
        return sperre.withLock {
            val s = currentKey() ?: return@withLock emptyList()
            val jetzt = uhr()
            ausschuettungen[t]?.takeIf { jetzt - it.zeit < HALTEN_MS }?.let { return@withLock it.wert }
            val e = fetchOrGet(MassiveKurse.dividendsUrl(t, Math.floorDiv(jetzt, TAG) - MassiveKurse.VERLAUF_TAGE), s)
            val liste: List<MarketApi.DividendEvent>? = if (e.fest) emptyList() else e.text?.let(MassiveKurse::parseDividendEvents)
            liste?.also { ausschuettungen[t] = Eintrag(jetzt, it) }.orEmpty()
        }
    }

    // In the plan splits only reach back two years; an incomplete list would convert older purchases wrongly
    override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()

    // Search stays with the main source, it would use up the price quota
    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    override suspend fun exchangeRates(): Map<String, Double> = emptyMap()
}
