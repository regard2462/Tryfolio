package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.Quote

// Round 12: outage test without network and with Yahoo switched off. One rule for every trade, reasons instead of empty displays,
// never more favorable verdicts from missing data. Pure calculation, testable without network.
object Runde12 {

    // ------------------------------------------------------------ Trading price (2150)

    // Maximum age of a price for trading at it. The only place: Trading.isQuoteFresh takes this value,
    // and every order path (stock, ETF, crypto, currencies, derivative, option, bond, savings plan, limit, stop, rolling, writer) asks there.
    const val HANDEL_MAX_ALTER_MS = 300_000L

    // Is this price valid for a trade? Remembered prices from the last start are never in the app's price list and do not count.
    // For derivatives the price is that of the underlying (the product's price is computed from it).
    // The page's clock (rememberTradingNow) only ticks every few seconds and thus lags behind the fetch: a price that arrived after the last
    // tick has a fetch date later than this clock. Its age then counts as zero, not as invalid (round 13, 2563: buy was
    // greyed out while a fetch was running, because price loop and page clock ran on the same 15-second cycle).
    fun isTradableQuote(quote: Quote?, jetzt: Long): Boolean = Trading.isQuoteFresh(quote, maxOf(jetzt, quote?.updatedAt ?: 0L))

    // Price for a ticket: the computed price only with a current price of the underlying, otherwise 0 (the ticket then says "ohne Kurs" (no price)).
    fun ticketPrice(quote: Quote?, jetzt: Long, preis: Double): Double = if (isTradableQuote(quote, jetzt)) preis else 0.0

    // ------------------------------------------------------------ Reasons for empty displays (2152, 2157)

    enum class Grund { NETZ, QUELLE_AUS, UNBEKANNT }

    // Why is a price, history or list missing? Without a connection first the network; otherwise a switched-off main source.
    fun groundFor(ohneVerbindung: Boolean, hauptquelleAus: Boolean): Grund = when {
        ohneVerbindung -> Grund.NETZ
        hauptquelleAus -> Grund.QUELLE_AUS
        else -> Grund.UNBEKANNT
    }

    // ------------------------------------------------------------ Metrics fetch (stock finder, 2155)

    // For large lists (more than the enrichment per call manages), neither without network nor with Yahoo switched off is the per-security
    // enrichment worthwhile if the bulk fetch returned nothing: return immediately, the page reports the outage instead of loading endlessly.
    fun shouldAbortMetrics(sammelLeer: Boolean, ohneVerbindung: Boolean, yahooAus: Boolean, anzahl: Int, ergaenzungMax: Int): Boolean =
        sammelLeer && (ohneVerbindung || (yahooAus && anzahl > ergaenzungMax))

    // ------------------------------------------------------------ Loading deadline (2155)

    // A loading indicator does not last forever: after the deadline the reason is shown.
    const val LADEFRIST_MS = 20_000L

    fun isDeadlineExpired(seitMs: Long, jetzt: Long, frist: Long = LADEFRIST_MS): Boolean = jetzt - seitMs >= frist || jetzt < seitMs

    // ------------------------------------------------------------ Heatmap (2156, 2158)

    // How many tiles have no reference price (grey like 0 %)? For portfolio and watchlist without network that is some or all.
    fun unchangedCount(aenderungen: List<Double?>): Int = aenderungen.count { it == null }

    // ------------------------------------------------------------ Asset class from remembered master data (2162)

    const val ART_PRAEFIX = "art|"

    fun assetTypeKey(symbol: String): String = ART_PRAEFIX + symbol

    // Entry of the price store: key "art|SYMBOL", value the name of the asset class.
    fun parseAssetType(schluessel: String, wert: String): Pair<String, AssetType>? {
        if (!schluessel.startsWith(ART_PRAEFIX)) return null
        val symbol = schluessel.removePrefix(ART_PRAEFIX).takeIf { it.isNotBlank() } ?: return null
        val art = runCatching { AssetType.valueOf(wert.trim()) }.getOrNull() ?: return null
        return symbol to art
    }

    // ------------------------------------------------------------ Sources in the header (2166)

    // Does one remain as main source after switching off a source? Otherwise no name is shown.
    fun primarySource(stufen: List<String>, erlaubt: (String) -> Boolean): String? = stufen.firstOrNull(erlaubt)

    // ------------------------------------------------------------ Valuation with missing data (2159)

    // A verdict from x of y points: firm only if it does not change however the missing criteria turned out. Every missing
    // criterion can be between -1 and +1. If the same verdict results in the worst as in the best case, it applies; otherwise there is none.
    // stufe: maps a point sum to a verdict.
    fun <T> fixedVerdict(punkte: Int, fehlend: Int, stufe: (Int) -> T): T? {
        if (fehlend <= 0) return stufe(punkte)
        val schlecht = stufe(punkte - fehlend)
        val gut = stufe(punkte + fehlend)
        return if (schlecht == gut) schlecht else null
    }
}
