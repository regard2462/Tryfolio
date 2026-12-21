package app.tryfolio.market

import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits

// [0.78] Last known state for securities whose price source no longer (or does not) deliver: suspended and no longer traded
// securities and securities of an exchange whose interface is not answering right now. Pure rules without network.
object Kursarchiv {
    // From this many days without a new price a security counts as having no current price.
    const val VERALTET_TAGE = 10
    private const val TAG_MS = 86_400_000L

    // kursZeitMs: time of the last price according to the source, 0 unknown (then never outdated).
    fun isOutdated(kursZeitMs: Long, jetztMs: Long): Boolean = kursZeitMs > 0 && jetztMs - kursZeitMs > VERALTET_TAGE * TAG_MS

    // Ticker under which the general price query carries the last state of a security of a further price source
    // (Moscow exchange: identifier with suffix .ME); null for any other ticker.
    fun fallbackSymbol(symbol: String): String? {
        val (praefix, kennung) = KursQuellen.partsOf(symbol) ?: return null
        return fallbackSymbol(praefix, kennung)
    }

    fun fallbackSymbol(praefix: String, kennung: String): String? = when (praefix) {
        KursQuellen.MOEX -> "$kennung.ME"
        else -> null
    }

    // Days that a range of the security page reaches back to the last state. Day and week chart show without
    // a current price the last trading days as daily prices.
    fun daysOf(range: String): Long = when (range) {
        "1d" -> 7; "5d" -> 14; "1mo" -> 31; "3mo" -> 92; "6mo" -> 183; "1y" -> 366; "2y" -> 731; "5y" -> 1827; "6y" -> 2192
        else -> 3653
    }

    // Window of a range ending at the last state: first and last day (days since 1970).
    fun windowDays(range: String, letzterMs: Long): Pair<Long, Long> {
        val bis = letzterMs.floorDiv(TAG_MS)
        return (bis - daysOf(range)) to bis
    }

    // The same in seconds for the price query, the end one day behind the last state.
    fun windowSeconds(range: String, letzterMs: Long): Pair<Long, Long> {
        val (von, bis) = windowDays(range, letzterMs)
        return von * 86_400L to (bis + 1) * 86_400L
    }

    // Older prices only exist as daily, weekly or monthly prices: intraday intervals become daily prices.
    fun intervalOf(interval: String): String = when (interval) {
        "1wk", "5d" -> "1wk"
        "1mo", "3mo" -> "1mo"
        else -> "1d"
    }

    // Price of the substitute ticker as price of the security: under its ticker, market closed. Without time or price no state.
    // An outdated state (exchange without current price) keeps carrying its market time, the page shows "Letzter Stand <Datum>";
    // the daily change of back then is dropped so that lists do not show it as today's movement.
    fun asCachedQuote(symbol: String, q: Quote?, jetztMs: Long = System.currentTimeMillis()): Quote? =
        q?.takeIf { it.price > 0 && it.marketTime > 0 }?.copy(symbol = symbol, marketState = "CLOSED")?.let {
            if (isOutdated(it.marketTime, jetztMs)) it.copy(prevClose = 0.0, schlussDavor = 0.0, letzteSitzung = false) else it
        }
}

// Price source from the last known state: goes into the chain behind the exchange itself (KursQuellenKette) and delivers
// if that one does not answer. kurseAbruf: general price query for tickers; kerzenAbruf: candles between two times
// in seconds with interval ("1d", "1wk", "1mo").
class ArchivQuelle(
    override val praefix: String,
    override val waehrung: String,
    private val kurseAbruf: suspend (List<String>) -> Map<String, Quote>,
    private val kerzenAbruf: suspend (String, Long, Long, String) -> Series,
) : KursQuelle {
    // Time of the last state per identifier, for the windows of the candles
    private val letzter = java.util.concurrent.ConcurrentHashMap<String, Long>()

    override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> {
        val ersatz = kennungen.mapNotNull { k -> Kursarchiv.fallbackSymbol(praefix, k)?.let { it to k } }.toMap()
        if (ersatz.isEmpty()) return emptyMap()
        val q = kurseAbruf(ersatz.keys.toList())
        val aus = HashMap<String, Quote>()
        for ((s, k) in ersatz) Kursarchiv.asCachedQuote(KursQuellen.symbolFor(praefix, k), q[s])?.let { aus[it.symbol] = it; letzter[k] = it.marketTime }
        return aus
    }

    private suspend fun latestQuoteTime(kennung: String): Long? = letzter[kennung] ?: pricesOf(listOf(kennung)).values.firstOrNull()?.marketTime

    override suspend fun candlesFor(kennung: String, range: String, interval: String): Series {
        val s = Kursarchiv.fallbackSymbol(praefix, kennung) ?: return Series(emptyList())
        val ende = latestQuoteTime(kennung) ?: return Series(emptyList())
        val (von, bis) = Kursarchiv.windowSeconds(range, ende)
        return Series(kerzenAbruf(s, von, bis, Kursarchiv.intervalOf(interval)).candles)
    }

    override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series {
        val s = Kursarchiv.fallbackSymbol(praefix, kennung) ?: return Series(emptyList())
        return Series(kerzenAbruf(s, vonMs / 1000L, bisMs / 1000L, Kursarchiv.intervalOf(interval)).candles.filter { it.t in vonMs..bisMs })
    }

    override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = emptyList()

    override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()

    override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()

    // Exchange rate of the trading currency from the general price query (units per euro)
    override suspend fun exchangeRates(): Map<String, Double> {
        val paar = "EUR$waehrung=X"
        val k = kurseAbruf(listOf(paar))[paar]?.price?.takeIf { it.isFinite() && it > 0 } ?: return emptyMap()
        return mapOf(waehrung to k)
    }
}
