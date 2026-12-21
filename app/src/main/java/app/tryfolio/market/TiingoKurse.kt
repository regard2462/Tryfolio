package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs

// Fallback source for prices of US securities: Tiingo with the person's own key. The free plan (Starter)
// delivers daily candles with around 30 years of history, splits and dividends in the same response; 50 fetches per hour and
// 1,000 per day. The app does not get live prices and intraday candles there. The key is sent only as a header to the
// provider, never in an address. Here are addresses and readers as pure functions, below them the source.
object TiingoKurse {
    const val NAME = "Tiingo"
    const val SEITE = "https://www.tiingo.com"
    const val ANMELDUNG = "https://www.tiingo.com/account/api/token"
    const val BASIS = "https://api.tiingo.com"
    const val WAEHRUNG = "USD"

    // History per fetch: twenty years (around one megabyte per security; the plan limits the data volume per month)
    const val VERLAUF_TAGE = 7_300L
    private const val TAG = 86_400_000L

    // Start of the candle: New York midnight (05:00 UTC), so that the date is right in every time zone
    private const val KERZE_VERSATZ = 5 * 3_600_000L

    val ABSTAENDE = MassiveKurse.ABSTAENDE

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val US = Regex("[A-Z]{1,5}(-[A-Z])?")

    // Ticker at the provider; null for everything except US securities without an exchange suffix. Tiingo writes share classes with
    // a hyphen like the app (BRK-B).
    fun ticker(symbol: String): String? = symbol.takeIf { US.matches(it) }

    fun headerOf(schluessel: String): Map<String, String> = mapOf("Authorization" to "Token $schluessel")

    private fun dayOf(epochTag: Long): String = java.time.LocalDate.ofEpochDay(epochTag).toString()

    // Daily candles with splits and dividends between two days (days since 1970), oldest first
    fun candleUrl(ticker: String, vonTag: Long, bisTag: Long): String =
        "$BASIS/tiingo/daily/$ticker/prices?startDate=${dayOf(vonTag)}&endDate=${dayOf(bisTag)}"

    // One row of the response
    class Zeile(val tag: Long, val open: Double, val high: Double, val low: Double, val close: Double, val volume: Double, val dividende: Double, val split: Double)

    // Everything from one response: candles adjusted for splits (prices divided by the split ratio of later splits, share count
    // multiplied), distributions calculated to today's share count, splits with numerator and denominator
    class Reihe(val kerzen: List<Candle>, val dividenden: List<MarketApi.DividendEvent>, val splits: List<Splits.Split>)

    private fun JsonObject.numberFrom(k: String): Double? = (this[k] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

    // null if the response is not a list (error message as an object, page); empty series if the provider knows the
    // security but delivers nothing
    fun readFrom(text: String): Reihe? {
        val a = runCatching { json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return null
        val zeilen = a.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val t = o.text("date")?.take(10)?.let(MassiveKurse::dayFromIso) ?: return@mapNotNull null
            val c = o.numberFrom("close")?.takeIf { it > 0 } ?: return@mapNotNull null
            Zeile(
                t, o.numberFrom("open") ?: c, o.numberFrom("high") ?: c, o.numberFrom("low") ?: c, c, o.numberFrom("volume") ?: 0.0,
                o.numberFrom("divCash")?.takeIf { it > 0 } ?: 0.0, o.numberFrom("splitFactor")?.takeIf { it > 0 } ?: 1.0,
            )
        }.sortedBy { it.tag }
        // Factor of all splits after the day of the row: Tiingo delivers unadjusted prices
        val danach = DoubleArray(zeilen.size)
        var f = 1.0
        for (i in zeilen.indices.reversed()) { danach[i] = f; f *= zeilen[i].split }
        val kerzen = zeilen.mapIndexed { i, z ->
            val d = danach[i]
            Candle(z.tag * TAG + KERZE_VERSATZ, z.open / d, z.high / d, z.low / d, z.close / d, z.volume * d)
        }
        val dividenden = zeilen.mapIndexedNotNull { i, z ->
            if (z.dividende > 0) MarketApi.DividendEvent(z.tag * TAG, z.dividende / danach[i]) else null
        }
        val splits = zeilen.mapNotNull { z ->
            val s = z.split
            when {
                abs(s - 1.0) < 1e-9 -> null
                s > 1.0 -> Splits.Split(z.tag * TAG, s, 1.0)
                else -> Splits.Split(z.tag * TAG, 1.0, 1.0 / s)
            }
        }
        return Reihe(kerzen, dividenden, splits)
    }

    // Price from the daily candles as with Massive (close of the last trading day), origin Tiingo
    fun quoteFromCandles(symbol: String, kerzen: List<Candle>, jetzt: Long): Quote? =
        MassiveKurse.quoteFromCandles(symbol, kerzen, jetzt)?.copy(exchange = NAME)

    // Days that a period of the app reaches back if the source covers it completely; null for the day and week charts
    // and for everything beyond the history of one fetch
    fun rangeInDays(range: String): Long? = when (range) {
        "5y" -> 1_830L; "10y" -> 3_660L
        else -> MassiveKurse.rangeInDays(range)
    }
}

// The source itself. One fetch of the daily candles of twenty years per security; price, all periods, splits
// and dividends are derived from it. Quota 50 per hour and 1,000 per day; once used up, the source does not respond.
class TiingoQuelle(
    abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort,
    schluessel: () -> String,
    kontingent: () -> Abrufkontingent? = { null },
    uhr: () -> Long = System::currentTimeMillis,
) : RueckfallKern<TiingoKurse.Reihe>(abruf, schluessel, kontingent, uhr, Abrufkontingent.TIINGO), KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = TiingoKurse.WAEHRUNG

    override fun headerOf(schluessel: String): Map<String, String> = TiingoKurse.headerOf(schluessel)

    // Series of the last twenty years; null without a key, without an equivalent, without quota or without a response.
    // Empty series: the provider does not know the security.
    private suspend fun seriesOf(symbol: String): TiingoKurse.Reihe? {
        val t = TiingoKurse.ticker(symbol) ?: return null
        return daten(t) { s ->
            val heute = Math.floorDiv(uhr(), TAG)
            val e = fetchOrGet(TiingoKurse.candleUrl(t, heute - TiingoKurse.VERLAUF_TAGE, heute), s)
            if (e.fest) TiingoKurse.Reihe(emptyList(), emptyList(), emptyList()) else e.text?.let(TiingoKurse::readFrom)
        }
    }

    override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> {
        val aus = HashMap<String, Quote>()
        for (k in kennungen) seriesOf(k)?.let { TiingoKurse.quoteFromCandles(k, it.kerzen, uhr()) }?.let { aus[k] = it }
        return aus
    }

    override suspend fun candlesFor(kennung: String, range: String, interval: String): Series {
        val tage = TiingoKurse.rangeInDays(range)?.takeIf { interval in TiingoKurse.ABSTAENDE } ?: return Series(emptyList())
        val reihe = seriesOf(kennung)?.kerzen.orEmpty()
        val ab = uhr() - tage * TAG
        return Series(MassiveKurse.densify(reihe.filter { it.t >= ab }, interval))
    }

    // Only windows that lie entirely within the history of one fetch
    override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series {
        if (interval !in TiingoKurse.ABSTAENDE || vonMs < uhr() - TiingoKurse.VERLAUF_TAGE * TAG || bisMs < vonMs) return Series(emptyList())
        return Series(MassiveKurse.densify(seriesOf(kennung)?.kerzen.orEmpty().filter { it.t in vonMs..bisMs }, interval))
    }

    override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = seriesOf(kennung)?.dividenden.orEmpty()

    override suspend fun splits(kennung: String): List<Splits.Split> = seriesOf(kennung)?.splits.orEmpty()

    // Like splits, but null without a key or response (for the fallback when the main source delivers nothing)
    suspend fun splitsOrNull(kennung: String): List<Splits.Split>? = seriesOf(kennung)?.splits

    // Search stays with the main source, it would use up the price quota
    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    override suspend fun exchangeRates(): Map<String, Double> = emptyMap()
}
