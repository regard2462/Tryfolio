package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Second fallback for prices of US securities: Twelve Data with the person's own key. The free plan
// (Basic) allows 8 fetches per minute and 800 per day; whether it delivers securities outside the USA is open, so
// the app requests only US symbols there. The key is sent only as a header to the provider. Errors often come as a response
// with status 200 and status "error" in the text; they are treated like an HTTP error. Dividends and splits are not
// part of this source.
object TwelveDataKurse {
    const val NAME = "Twelve Data"
    const val SEITE = "https://twelvedata.com"
    const val ANMELDUNG = "https://twelvedata.com/register"
    const val BASIS = "https://api.twelvedata.com"
    const val WAEHRUNG = "USD"

    // 5,000 daily candles per fetch (around twenty years), one fetch counts one credit
    const val AUSGABE = 5_000
    const val VERLAUF_TAGE = 7_300L
    private const val TAG = 86_400_000L
    private const val KERZE_VERSATZ = 5 * 3_600_000L

    val ABSTAENDE = MassiveKurse.ABSTAENDE

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val US = Regex("[A-Z]{1,5}(-[A-Z])?")

    // Ticker at the provider; null for everything except US securities without an exchange suffix. BRK-B becomes BRK.B.
    fun ticker(symbol: String): String? = symbol.takeIf { US.matches(it) }?.replace('-', '.')

    fun kopf(schluessel: String): Map<String, String> = mapOf("Authorization" to "apikey $schluessel")

    fun reiheAdresse(ticker: String): String =
        "$BASIS/time_series?symbol=$ticker&interval=1day&outputsize=$AUSGABE&order=ASC&adjust=splits"

    fun quoteAdresse(ticker: String): String = "$BASIS/quote?symbol=$ticker"

    private fun JsonObject.zahl(k: String): Double? = (this[k] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.content

    private fun objekt(text: String?): JsonObject? = text?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }

    // Error code from a response with status 200: {"code":401,"message":"...","status":"error"}; null if there is no error.
    // If the code is missing, 500 applies (outage).
    fun fehlerCode(text: String?): Int? {
        val o = objekt(text) ?: return null
        if (o.text("status") != "error") return null
        return o.zahl("code")?.toInt() ?: 500
    }

    // Daily candles from the response of time_series (values with datetime, open, high, low, close, volume; numbers as
    // text), oldest first; null on error or another form, empty if the provider knows the security but delivers nothing
    fun kerzenLesen(text: String): List<Candle>? {
        val o = objekt(text) ?: return null
        if (fehlerCode(text) != null) return null
        val v = o["values"] ?: return emptyList()
        if (v !is JsonArray) return null
        return v.mapNotNull { e ->
            val k = e as? JsonObject ?: return@mapNotNull null
            val t = k.text("datetime")?.take(10)?.let(MassiveKurse::tagAus) ?: return@mapNotNull null
            val c = k.zahl("close")?.takeIf { it > 0 } ?: return@mapNotNull null
            Candle(t * TAG + KERZE_VERSATZ, k.zahl("open") ?: c, k.zahl("high") ?: c, k.zahl("low") ?: c, c, k.zahl("volume") ?: 0.0)
        }.sortedBy { it.t }
    }

    // Price from the response of quote; null on error, without a price or with another form. Price time: timestamp, otherwise
    // the market close of the day in datetime.
    fun quoteLesen(symbol: String, text: String, jetzt: Long): Quote? {
        val o = objekt(text) ?: return null
        if (fehlerCode(text) != null) return null
        val p = o.zahl("close")?.takeIf { it > 0 } ?: return null
        val vor = o.zahl("previous_close")?.takeIf { it > 0 } ?: p
        val spanne = o["fifty_two_week"] as? JsonObject
        val zeit = o.zahl("timestamp")?.toLong()?.takeIf { it > 0 }?.let { it * 1000L }
            ?: o.text("datetime")?.take(10)?.let(MassiveKurse::tagAus)?.let { it * TAG + 21 * 3_600_000L }
            ?: jetzt
        return Quote(
            symbol = symbol, name = o.text("name")?.takeIf { it.isNotBlank() } ?: Symbols.name(symbol), price = p, prevClose = vor,
            open = o.zahl("open") ?: p, dayHigh = o.zahl("high") ?: p, dayLow = o.zahl("low") ?: p,
            weekHigh52 = spanne?.zahl("high") ?: p, weekLow52 = spanne?.zahl("low") ?: p, volume = o.zahl("volume") ?: 0.0,
            nativeCurrency = WAEHRUNG, nativePrice = p, exchange = NAME, marketState = "CLOSED", updatedAt = jetzt,
            regularPrice = p, marketTime = zeit,
        )
    }

    fun kursAus(symbol: String, kerzen: List<Candle>, jetzt: Long): Quote? =
        MassiveKurse.kursAus(symbol, kerzen, jetzt)?.copy(exchange = NAME)

    fun zeitraumTage(range: String): Long? = TiingoKurse.zeitraumTage(range)
}

// The source itself: price via quote (one credit, five minutes in memory), candles via one fetch of time_series
// per security. Quota 8 per minute and 800 per day; once used up, the source does not respond.
class TwelveDataQuelle(
    abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort,
    schluessel: () -> String,
    kontingent: () -> Abrufkontingent? = { null },
    uhr: () -> Long = System::currentTimeMillis,
) : RueckfallKern<List<Candle>>(abruf, schluessel, kontingent, uhr, Abrufkontingent.TWELVEDATA), KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = TwelveDataKurse.WAEHRUNG

    private companion object {
        const val QUOTE_HALTEN_MS = 5 * 60_000L
    }

    private val quotes = HashMap<String, Eintrag<Quote>>()

    override fun kopf(schluessel: String): Map<String, String> = TwelveDataKurse.kopf(schluessel)

    // Errors in a response with status 200 count like the HTTP status in the text
    override fun status(a: MarketApi.Antwort): Int = (if (a.code in 200..299) TwelveDataKurse.fehlerCode(a.text) else null) ?: a.code

    override fun verwerfen() { quotes.clear() }

    private suspend fun tagesreihe(symbol: String): List<Candle>? {
        val t = TwelveDataKurse.ticker(symbol) ?: return null
        return daten(t) { s ->
            val e = holen(TwelveDataKurse.reiheAdresse(t), s)
            if (e.fest) emptyList() else e.text?.let(TwelveDataKurse::kerzenLesen)
        }
    }

    private suspend fun quote(symbol: String): Quote? {
        val t = TwelveDataKurse.ticker(symbol) ?: return null
        return mitSchluessel { s ->
            val jetzt = uhr()
            quotes[t]?.takeIf { jetzt - it.zeit < QUOTE_HALTEN_MS }?.let { return@mitSchluessel it.wert }
            val e = holen(TwelveDataKurse.quoteAdresse(t), s)
            if (e.fest) null else e.text?.let { TwelveDataKurse.quoteLesen(symbol, it, jetzt) }?.also { quotes[t] = Eintrag(jetzt, it) }
        }
    }

    // The current price from quote; without it the close from the daily candles
    override suspend fun kurse(kennungen: List<String>): Map<String, Quote> {
        val aus = HashMap<String, Quote>()
        for (k in kennungen) {
            val q = quote(k) ?: tagesreihe(k)?.let { TwelveDataKurse.kursAus(k, it, uhr()) }
            if (q != null) aus[k] = q
        }
        return aus
    }

    override suspend fun kerzen(kennung: String, range: String, interval: String): Series {
        val tage = TwelveDataKurse.zeitraumTage(range)?.takeIf { interval in TwelveDataKurse.ABSTAENDE } ?: return Series(emptyList())
        val ab = uhr() - tage * TAG
        return Series(MassiveKurse.verdichten(tagesreihe(kennung).orEmpty().filter { it.t >= ab }, interval))
    }

    override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series {
        if (interval !in TwelveDataKurse.ABSTAENDE || vonMs < uhr() - TwelveDataKurse.VERLAUF_TAGE * TAG || bisMs < vonMs) return Series(emptyList())
        return Series(MassiveKurse.verdichten(tagesreihe(kennung).orEmpty().filter { it.t in vonMs..bisMs }, interval))
    }

    override suspend fun dividenden(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    override suspend fun wechselkurse(): Map<String, Double> = emptyMap()
}
