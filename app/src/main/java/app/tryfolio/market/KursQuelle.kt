package app.tryfolio.market

import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits

// [0.73] Further price source per security: securities of exchanges without Yahoo coverage carry the source in the ticker ("MOEX:GAZP",
// prefix, colon, identifier on the exchange). MarketApi routes price, candles, dividends, splits and search of such securities to
// the source; everything else on the security page that needs Yahoo stays empty for them. New exchanges only need a
// further KursQuelle and its prefix in KursQuellen.PRAEFIXE.
interface KursQuelle {
    // Prefix in the ticker, e.g. "MOEX"
    val praefix: String

    // Trading currency of the securities (ISO), e.g. "RUB"
    val waehrung: String

    // Prices for identifiers (without prefix); the key of the response is the full ticker with prefix. Prices in trading currency.
    suspend fun pricesOf(kennungen: List<String>): Map<String, Quote>

    // Candles in the format of the app's Yahoo queries (range like "1d", "5d", "1mo", "1y", "10y"; interval like "2m", "15m", "1d", "1wk")
    suspend fun candlesFor(kennung: String, range: String, interval: String): Series

    // Candles between two times in milliseconds
    suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series

    // Paid dividends (ex date in milliseconds, amount per share in trading currency); empty if there are none
    suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent>

    suspend fun splits(kennung: String): List<Splits.Split>

    suspend fun suche(text: String): List<MarketApi.SearchHit>

    // Units of the trading currency per euro, empty without response
    suspend fun exchangeRates(): Map<String, Double>

    // true if the source has not answered several times in a row (network filter, VPN, outage); a response resets it
    val antwortetNicht: Boolean get() = false
}

object KursQuellen {
    const val MOEX = "MOEX"

    // Prefixes of known further price sources
    val PRAEFIXE: Set<String> = setOf(MOEX)

    fun symbolFor(praefix: String, kennung: String): String = "$praefix:$kennung"

    // Prefix and identifier of a ticker of this kind; null for any other ticker (also for an unknown prefix)
    fun partsOf(symbol: String): Pair<String, String>? {
        val i = symbol.indexOf(':')
        if (i <= 0) return null
        val p = symbol.substring(0, i)
        val k = symbol.substring(i + 1)
        if (p !in PRAEFIXE || k.isEmpty() || k.length > 24 || !k.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' }) return null
        return p to k
    }

    fun isExternalSymbol(symbol: String): Boolean = partsOf(symbol) != null

    // Ticker for a company of the country list: only countries with a price source, otherwise null
    fun symbolForCountry(a2: String, kennung: String): String? = when {
        kennung.isBlank() -> null
        a2 == "RU" -> partsOf(symbolFor(MOEX, kennung))?.let { symbolFor(MOEX, kennung) }
        else -> null
    }
}
