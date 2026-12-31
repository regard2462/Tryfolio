package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Fallback behind Yahoo for crypto (BTC-USD, ETH-EUR), without key: Kraken, behind it Binance (only
// data-api.binance.vision, the provider's market data address). Both offer public market data without an account. Here are the mapping of tickers, addresses, readers and the choice of stage as pure functions, below them
// the stage with cache and minimum interval and the source that asks the stages in order.
object KryptoFreiKurse {
    private const val TAG = 86_400_000L

    // seitenGroesse: candles per fetch, maxSeiten: this many fetches for one
    // history, blaettern: false = the provider only keeps the last seitenGroesse candles (Kraken), paging brings nothing.
    // waehrungen: quote currencies the provider offers as a pair (Binance has no pair in dollars, only in USDT; that does not
    // count as dollar and is left out).
    enum class Anbieter(
        val anzeige: String, val seite: String, val gruppe: String, val seitenGroesse: Int, val maxSeiten: Int,
        val blaettern: Boolean, val waehrungen: Set<String>,
    ) {
        KRAKEN("Kraken", "https://www.kraken.com", Abrufkontingent.KRAKEN, 720, 1, false, setOf("USD", "EUR", "GBP")),
        BINANCE("Binance", "https://www.binance.com", Abrufkontingent.BINANCE, 1000, 5, true, setOf("EUR", "GBP")),
    }

    private val KRYPTO = Regex("([A-Z0-9]{2,10})-(USD|EUR|GBP)")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Base and quote currency of a crypto ticker of the app; null for any other ticker
    class Paar(val basis: String, val gegen: String)

    fun pairOf(symbol: String): Paar? = KRYPTO.matchEntire(symbol)?.let { Paar(it.groupValues[1], it.groupValues[2]) }

    // Stages for a pair in the order Kraken, Binance; only providers that offer the quote currency as a pair
    fun sourceRank(p: Paar): List<Anbieter> = Anbieter.values().filter { p.gegen in it.waehrungen }

    // Provider for the name a price carries in Quote.exchange; null for other names
    fun providerFor(exchange: String?): Anbieter? = Anbieter.values().firstOrNull { it.anzeige == exchange }

    // Identifier of the pair at the provider: Kraken calls Bitcoin XBT and Dogecoin XDG, Binance writes without a dash
    fun productCode(a: Anbieter, p: Paar): String = when (a) {
        Anbieter.KRAKEN -> (when (p.basis) { "BTC" -> "XBT"; "DOGE" -> "XDG"; else -> p.basis }) + p.gegen
        Anbieter.BINANCE -> p.basis + p.gegen
    }

    fun quoteUrl(a: Anbieter, p: Paar): String = when (a) {
        Anbieter.KRAKEN -> "https://api.kraken.com/0/public/Ticker?pair=${productCode(a, p)}"
        Anbieter.BINANCE -> "https://data-api.binance.vision/api/v3/ticker/24hr?symbol=${productCode(a, p)}"
    }

    // Candle interval at the provider. code: value in the address, ms: duration of one candle, verdichten: interval of the app
    // (1wk, 1mo) if the provider does not offer it and the candles are built from daily candles.
    class Abstand(val code: String, val ms: Long, val verdichten: String? = null)

    private const val MIN = 60_000L

    // Interval of the app (Yahoo spelling) at the provider; null if it cannot deliver it. Neither of the two has two minutes,
    // instead five-minute candles are used (same period, coarser candles).
    fun gapOf(a: Anbieter, interval: String): Abstand? = when (a) {
        Anbieter.KRAKEN -> when (interval) {
            "1m" -> Abstand("1", MIN); "2m", "5m" -> Abstand("5", 5 * MIN); "15m" -> Abstand("15", 15 * MIN)
            "30m" -> Abstand("30", 30 * MIN); "60m", "1h" -> Abstand("60", 60 * MIN)
            "1d" -> Abstand("1440", TAG); "1wk" -> Abstand("10080", 7 * TAG)
            "1mo" -> Abstand("1440", TAG, "1mo")
            else -> null
        }
        Anbieter.BINANCE -> when (interval) {
            "1m" -> Abstand("1m", MIN); "2m", "5m" -> Abstand("5m", 5 * MIN); "15m" -> Abstand("15m", 15 * MIN)
            "30m" -> Abstand("30m", 30 * MIN); "60m", "1h" -> Abstand("1h", 60 * MIN)
            "1d" -> Abstand("1d", TAG); "1wk" -> Abstand("1w", 7 * TAG); "1mo" -> Abstand("1M", 30 * TAG)
            else -> null
        }
    }

    // Days that a range of the app reaches back; null for max and unknown ranges
    fun rangeInDays(range: String): Long? = when (range) {
        "1d" -> 1L; "5d" -> 5L; "1mo" -> 31L; "3mo" -> 92L; "6mo" -> 183L; "ytd", "1y" -> 366L; "2y" -> 731L
        "5y" -> 1_830L; "6y" -> 2_200L; "10y" -> 3_660L
        else -> null
    }

    // Address of a page of candles from startMs. Kraken delivers the last 720 candles after since, Binance up to 1000 from startTime.
    fun candleUrl(a: Anbieter, p: Paar, ab: Abstand, startMs: Long, bisMs: Long): String = when (a) {
        Anbieter.KRAKEN -> "https://api.kraken.com/0/public/OHLC?pair=${productCode(a, p)}&interval=${ab.code}&since=${maxOf(0L, startMs / 1000L - 1L)}"
        Anbieter.BINANCE -> "https://data-api.binance.vision/api/v3/klines?symbol=${productCode(a, p)}&interval=${ab.code}&startTime=$startMs&endTime=$bisMs&limit=${a.seitenGroesse}"
    }

    // Start of the next page; null if there is nothing more to fetch (short page, provider without paging)
    fun nextPageStart(a: Anbieter, seite: List<Candle>, startMs: Long, schrittMs: Long): Long? = when {
        !a.blaettern || seite.size < a.seitenGroesse -> null
        else -> seite.last().t + 1L
    }

    // Status of the response: Kraken reports limits with status 200 and an error text in the body
    fun effectiveStatus(a: Anbieter, code: Int, text: String?): Int =
        if (a == Anbieter.KRAKEN && code in 200..299 && text != null && ("EAPI:Rate limit" in text || "Temporary lockout" in text)) 429 else code

    // These responses end the use of the provider for the session: repeat nothing
    fun isBlockingStatus(code: Int): Boolean = code == 403 || code == 418 || code == 429 || code == 451

    private fun asObject(text: String?): JsonObject? = text?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.content
    private fun JsonObject.numberFrom(k: String): Double? = text(k)?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun JsonPrimitive.numberFrom(): Double? = content.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun JsonArray.numberFrom(i: Int): Double? = (getOrNull(i) as? JsonPrimitive)?.numberFrom()

    private fun hasKrakenError(o: JsonObject): Boolean = (o["error"] as? JsonArray)?.isNotEmpty() == true

    // Current price with change since the reference price. Kraken: last price c and opening of the day o (UTC, for
    // crypto the previous day's close); Binance: lastPrice
    // and openPrice of the last 24 hours (ticker/24hr). Prices in the pair's quote currency. The volume is missing because the
    // providers report it in the base and Yahoo in the quote currency. null on errors, unknown pair or other shape.
    fun parseQuote(a: Anbieter, p: Paar, symbol: String, text: String, jetzt: Long): Quote? {
        val o = asObject(text) ?: return null
        // Order: price, reference price, high, low
        val w: List<Double?> = when (a) {
            Anbieter.KRAKEN -> {
                if (hasKrakenError(o)) return null
                val r = (o["result"] as? JsonObject)?.values?.firstOrNull() as? JsonObject ?: return null
                listOf((r["c"] as? JsonArray)?.numberFrom(0), r.numberFrom("o"), (r["h"] as? JsonArray)?.numberFrom(0), (r["l"] as? JsonArray)?.numberFrom(0))
            }
            Anbieter.BINANCE -> listOf(o.numberFrom("lastPrice"), o.numberFrom("openPrice"), o.numberFrom("highPrice"), o.numberFrom("lowPrice"))
        }
        val preis = w[0]; val vor = w[1]; val hoch = w[2]; val tief = w[3]
        val p0 = preis?.takeIf { it > 0 } ?: return null
        return Quote(
            symbol = symbol, name = Symbols.name(symbol), price = p0, prevClose = vor?.takeIf { it > 0 } ?: p0, open = vor?.takeIf { it > 0 } ?: p0,
            dayHigh = maxOf(hoch ?: p0, p0), dayLow = minOf(tief?.takeIf { it > 0 } ?: p0, p0),
            nativeCurrency = p.gegen, nativePrice = p0, exchange = a.anzeige, marketState = "REGULAR", updatedAt = jetzt,
            regularPrice = p0, marketTime = jetzt,
        )
    }

    // Candles of a page, oldest first; null on error or other shape, empty without candles.
    // Kraken: result.PAAR = [[time in s, o, h, l, c, vwap, quantity, count]], Binance: [[start in ms, o, h, l, c, quantity, ...]]
    fun parseCandles(a: Anbieter, text: String): List<Candle>? {
        val zeilen: List<JsonArray> = when (a) {
            Anbieter.KRAKEN -> {
                val o = asObject(text) ?: return null
                if (hasKrakenError(o)) return null
                val r = o["result"] as? JsonObject ?: return null
                (r.values.firstOrNull { it is JsonArray } as? JsonArray ?: return null).mapNotNull { it as? JsonArray }
            }
            else -> (runCatching { json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return null).mapNotNull { it as? JsonArray }
        }
        return zeilen.mapNotNull { z ->
            val t = z.numberFrom(0)?.toLong() ?: return@mapNotNull null
            when (a) {
                Anbieter.KRAKEN -> candleAt(t * 1000L, z.numberFrom(1), z.numberFrom(2), z.numberFrom(3), z.numberFrom(4), z.numberFrom(6))
                Anbieter.BINANCE -> candleAt(t, z.numberFrom(1), z.numberFrom(2), z.numberFrom(3), z.numberFrom(4), z.numberFrom(5))
            }
        }.sortedBy { it.t }
    }

    private fun candleAt(t: Long, o: Double?, h: Double?, l: Double?, c: Double?, v: Double?): Candle? {
        val schluss = c?.takeIf { it > 0 } ?: return null
        return Candle(t, o?.takeIf { it > 0 } ?: schluss, h?.takeIf { it > 0 } ?: schluss, l?.takeIf { it > 0 } ?: schluss, schluss, v ?: 0.0)
    }

    // Completeness of a history: providers without paging (Kraken) only keep the last candles; if the page was full and
    // starts after the window, the beginning is missing and the next stage takes its turn. Truncated series distort
    // calculations, therefore it counts as not delivered.
    fun isTruncatedText(a: Anbieter, kerzen: List<Candle>, letzteSeiteVoll: Boolean, vonMs: Long, schrittMs: Long): Boolean =
        !a.blaettern && letzteSeiteVoll && (kerzen.firstOrNull()?.t ?: Long.MAX_VALUE) > vonMs + 2 * schrittMs
}

// A stage of the chain: a provider with its own minimum interval and quota (Abrufkontingent.KRAKEN, BINANCE),
// without key. Prices stay in memory for 30 seconds, histories one minute (intervals under a day) or ten
// minutes, a pair the provider does not know ten minutes as missing. After 403, 418, 429 or 451 the stage does not ask
// again in this session; network errors pause five minutes (RueckfallKern).
class KryptoFreiStufe(
    val anbieter: KryptoFreiKurse.Anbieter,
    abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort,
    kontingent: () -> Abrufkontingent? = { null },
    uhr: () -> Long = System::currentTimeMillis,
) : RueckfallKern<Unit>(abruf, { "frei" }, kontingent, uhr, anbieter.gruppe) {

    private companion object {
        const val QUOTE_HALTEN_MS = 30_000L
        const val FEHLT_HALTEN_MS = 10 * 60_000L
        const val KURZ_HALTEN_MS = 60_000L
        const val LANG_HALTEN_MS = 10 * 60_000L
    }

    // true if the provider has blocked in this session
    @Volatile var gesperrt = false
        private set

    // Last fetch without response (network, quota), only used inside mitSchluessel
    private var ohneAntwort = false

    private val quotes = HashMap<String, Eintrag<Quote?>>()
    private val reihen = HashMap<String, Eintrag<List<Candle>?>>()

    override fun headerOf(schluessel: String): Map<String, String> = emptyMap()

    override fun status(a: MarketApi.Antwort): Int {
        val c = KryptoFreiKurse.effectiveStatus(anbieter, a.code, a.text)
        if (KryptoFreiKurse.isBlockingStatus(c)) gesperrt = true
        return c
    }

    suspend fun quote(symbol: String, p: KryptoFreiKurse.Paar): Quote? {
        if (gesperrt) return null
        return keyedSources { s ->
            val jetzt = uhr()
            quotes[symbol]?.takeIf { jetzt - it.zeit < (if (it.wert == null) FEHLT_HALTEN_MS else QUOTE_HALTEN_MS) }
                ?.let { return@keyedSources it.wert }
            if (gesperrt) return@keyedSources null
            val e = fetchOrGet(KryptoFreiKurse.quoteUrl(anbieter, p), s)
            if (e.fest) { quotes[symbol] = Eintrag(jetzt, null); return@keyedSources null }
            val text = e.text ?: return@keyedSources null
            val q = KryptoFreiKurse.parseQuote(anbieter, p, symbol, text, jetzt)
            quotes[symbol] = Eintrag(jetzt, q)
            q
        }
    }

    // Candles from vonMs to bisMs at interval; null if the provider does not offer the interval, delivers nothing or only
    // a part of the window. merke: key for the cache (range or window).
    suspend fun candlesFor(symbol: String, p: KryptoFreiKurse.Paar, interval: String, vonMs: Long, bisMs: Long, merke: String): List<Candle>? {
        val ab = KryptoFreiKurse.gapOf(anbieter, interval) ?: return null
        if (gesperrt || bisMs <= vonMs) return null
        return keyedSources { s ->
            val jetzt = uhr()
            val frist = if (ab.ms < TAG && ab.verdichten == null) KURZ_HALTEN_MS else LANG_HALTEN_MS
            reihen[merke]?.takeIf { jetzt - it.zeit < (if (it.wert == null) FEHLT_HALTEN_MS else frist) }?.let { return@keyedSources it.wert }
            ohneAntwort = false
            val r = loadFrom(s, p, ab, interval, vonMs, bisMs)
            // Without a response (network, quota) nothing is remembered, a definite failure or an empty series is
            if (r != null || !gesperrt && !ohneAntwort) reihen[merke] = Eintrag(jetzt, r)
            r
        }
    }

    private suspend fun loadFrom(s: String, p: KryptoFreiKurse.Paar, ab: KryptoFreiKurse.Abstand, interval: String, vonMs: Long, bisMs: Long): List<Candle>? {
        val alle = ArrayList<Candle>()
        var start = vonMs
        var seiten = 0
        var voll = false
        var fertig = false
        while (seiten < anbieter.maxSeiten) {
            val e = fetchOrGet(KryptoFreiKurse.candleUrl(anbieter, p, ab, start, bisMs), s)
            if (e.text == null && !e.fest) ohneAntwort = true
            val seite = e.text?.let { KryptoFreiKurse.parseCandles(anbieter, it) } ?: return null
            seiten++
            alle += seite
            voll = seite.size >= anbieter.seitenGroesse
            val n = KryptoFreiKurse.nextPageStart(anbieter, seite, start, ab.ms)
            if (n == null || n >= bisMs) { fertig = true; break }
            start = n
        }
        if (!fertig) return null
        val sortiert = alle.distinctBy { it.t }.sortedBy { it.t }.filter { it.t >= vonMs - ab.ms && it.t <= bisMs }
        if (sortiert.isEmpty() || KryptoFreiKurse.isTruncatedText(anbieter, sortiert, voll, vonMs, ab.ms)) return null
        return if (ab.verdichten != null) MassiveKurse.densify(sortiert, ab.verdichten) else sortiert
    }
}

// The source in the chain behind Yahoo: for tickers like BTC-USD asks the stages Kraken, Binance in order,
// the first response wins; for everything else it is silent. A stage that delivers nothing (unknown pair, block, only
// a part of the history) passes on to the next one. There are no dividends, splits or search.
class KryptoFreiQuelle(
    private val stufen: List<KryptoFreiStufe>,
    private val uhr: () -> Long = System::currentTimeMillis,
) : KursQuelle {
    override val praefix: String = ""
    override val waehrung: String = ""

    // Network back: the pauses after line errors are dropped
    fun clearNetworkPause() = stufen.forEach { it.clearNetworkPause() }

    private fun eligibleStages(p: KryptoFreiKurse.Paar): List<KryptoFreiStufe> {
        val r = KryptoFreiKurse.sourceRank(p)
        // [0.81] A disabled provider (user or source bundle) is skipped
        return stufen.filter { it.anbieter in r && app.tryfolio.engine.Quellenwahl.allowed(it.anbieter.name.lowercase()) }.sortedBy { r.indexOf(it.anbieter) }
    }

    override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> {
        val aus = HashMap<String, Quote>()
        for (k in kennungen) {
            val p = KryptoFreiKurse.pairOf(k) ?: continue
            for (st in eligibleStages(p)) {
                val q = st.quote(k, p)
                if (q != null) { aus[k] = q; app.tryfolio.engine.Quellenstand.recordAnswer(app.tryfolio.engine.Quellenrang.Datenart.KURS, st.anbieter.name.lowercase()); break }
            }
        }
        return aus
    }

    private suspend fun seriesOf(kennung: String, interval: String, von: Long, bis: Long, merke: String): Series {
        val p = KryptoFreiKurse.pairOf(kennung) ?: return Series(emptyList())
        for (st in eligibleStages(p)) {
            val l = st.candlesFor(kennung, p, interval, von, bis, merke)
            if (!l.isNullOrEmpty()) {
                val art = if (interval.endsWith("m") || interval.endsWith("h")) app.tryfolio.engine.Quellenrang.Datenart.HISTORIE_INTRADAY else app.tryfolio.engine.Quellenrang.Datenart.HISTORIE_TAGE
                app.tryfolio.engine.Quellenstand.recordAnswer(art, st.anbieter.name.lowercase())
                return Series(l)
            }
        }
        return Series(emptyList())
    }

    override suspend fun candlesFor(kennung: String, range: String, interval: String): Series {
        val tage = KryptoFreiKurse.rangeInDays(range) ?: return Series(emptyList())
        val bis = uhr()
        return seriesOf(kennung, interval, bis - tage * 86_400_000L, bis, "$kennung|$interval|$range")
    }

    override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series =
        seriesOf(kennung, interval, vonMs, minOf(bisMs, uhr()), "$kennung|$interval|$vonMs|$bisMs")

    override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<app.tryfolio.engine.Splits.Split> = emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    override suspend fun exchangeRates(): Map<String, Double> = emptyMap()
}
