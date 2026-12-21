package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

// Round 9b (analytics, tools, stock finder): small calculations of the corrections, testable without network. Texts: i18n/Runde9bTexte.kt.
object Runde9bLogik {

    // ------------------------------------------------------------ Source of the price history in the chart's image export

    private val verlaufQuellen = ConcurrentHashMap<String, String>()

    private fun historyKey(symbol: String, art: Quellenrang.Datenart) = art.name + "|" + symbol

    // The chain of price sources reports which level delivered a ticker's history (null: level with several providers, such as
    // Kraken and Binance; then the security's price applies)
    fun cacheHistorySource(symbol: String, art: Quellenrang.Datenart, schluessel: String?) {
        val k = historyKey(symbol, art)
        if (schluessel == null) verlaufQuellen.remove(k) else verlaufQuellen[k] = schluessel
    }

    fun historySource(symbol: String, intraday: Boolean): String? =
        verlaufQuellen[historyKey(symbol, if (intraday) Quellenrang.Datenart.HISTORIE_INTRADAY else Quellenrang.Datenart.HISTORIE_TAGE)]

    fun clearHistorySources() = verlaufQuellen.clear()

    // Name of the source that really delivered the chart's price history: first the remembered level of the chain, then the source of the
    // price (Quote.exchange names it if it is not the main source), then the exchange behind the ticker (MOEX:...), finally the
    // main source. With an own price file it is listed after it, because it fills gaps.
    fun chartSourceLabel(gemerkt: String?, exchange: String?, symbol: String, eigeneDatei: Boolean, deutsch: Boolean): String {
        val basis = when {
            gemerkt != null && Quellenrang.quelle(gemerkt) != null -> Quellenrang.name(gemerkt, deutsch)
            Quellenrang.sourceByDisplayName(exchange)?.takeIf { it.schluessel != Quellenrang.Q.EIGENE } != null ->
                Quellenrang.sourceByDisplayName(exchange)!!.displayOf(deutsch)
            symbol.startsWith("MOEX:") -> Quellenrang.name(Quellenrang.Q.MOEX, deutsch)
            else -> Quellenrang.name(Quellenrang.Q.YAHOO, deutsch)
        }
        return if (eigeneDatei) basis + ", " + Quellenrang.name(Quellenrang.Q.EIGENE, deutsch) else basis
    }

    // ------------------------------------------------------------ Portfolio history: markers (1407)

    const val VIERTELSTUNDE = 15 * 60_000L
    private const val TAG = 86_400_000L

    // For the curves of the first days (fine points) every quarter hour gets its own marker, after that one per day is enough
    // (-1 = summarized by day).
    fun markerSlot(ts: Long, jetzt: Long): Long = if (jetzt - ts <= 7 * TAG) Math.floorDiv(ts, VIERTELSTUNDE) else -1L

    // Time at which a marker is drawn: within the curve's range where it lies; shortly before (purchase before the first price of the
    // series) on the first point; otherwise not.
    fun timeOfMarker(t: Long, t0: Long, t1: Long, toleranz: Long = 2 * 3_600_000L): Long? = when {
        t in t0..t1 -> t
        t < t0 && t0 - t <= toleranz -> t0
        else -> null
    }

    // Header of the day explanation: a day with a purchase calculates from the purchase price
    fun dayHeaderKey(zufluss: Double): String = if (zufluss > 0.0) "dv.tagKauf" else "dv.tagGanz"

    // ------------------------------------------------------------ Analytics (1411)

    // Start of the calculation of the largest drawdown if it is to be named: if the oldest bookings are missing (unvollstaendigAb), otherwise
    // for a young portfolio (first purchase less than 30 days ago). Otherwise null.
    fun calculationStart(unvollstaendigAb: Long?, ersterKauf: Long, jetzt: Long): Long? =
        unvollstaendigAb ?: ersterKauf.takeIf { it > 0 && jetzt - it < 30 * TAG }

    // Volatility and risk metrics only exist from Runde2Logik.MIN_TAGE_KENNZAHL days of history (von, bis in ms)
    fun hasEnoughDays(von: Long, bis: Long): Boolean = (bis - von) / TAG.toDouble() >= Runde2Logik.MIN_TAGE_KENNZAHL

    // Name of a sold option in lists: direction, underlying (omitted if missing), option and expiry
    fun optionDisplayName(richtung: String, basiswert: String?, option: String, verfall: String?): String =
        richtung + "  " + listOfNotNull(basiswert?.takeIf { it.isNotBlank() }, option).joinToString(" ") +
            (verfall?.takeIf { it.isNotBlank() }?.let { "  $it" } ?: "")

    // Holding period in days that rounds to 0 days
    fun isUnderOneDay(tage: Double): Boolean = tage.isFinite() && Math.round(tage) <= 0L

    // ------------------------------------------------------------ Target fields (1505)

    // Number for an input field: rounded to one place, a whole number without decimals, with the decimal separator of the language
    fun numberAsInput(z: Double, trenner: Char): String {
        if (!z.isFinite()) return ""
        val r = Math.round(z * 10.0) / 10.0
        return (if (r == Math.floor(r)) r.toLong().toString() else r.toString()).replace('.', trenner)
    }

    // Amount for an input field: whole units without decimals, otherwise with two, without thousands separators
    fun amountInputText(b: Double, trenner: Char): String {
        val c = Math.round(b * 100)
        return if (c % 100 == 0L) (c / 100).toString() else "${c / 100}$trenner${(c % 100).toString().padStart(2, '0')}"
    }

    // ------------------------------------------------------------ Factors (1520)

    // The decomposition is uncertain: the model explains less than half of the volatility, a loading is above 3 (the USA values are
    // between -1 and +1) or a range is wider than 6 units
    fun isFactorUncertain(r2: Double, ladungen: List<Double>, breiten: List<Double>): Boolean =
        r2 < 0.5 || ladungen.any { abs(it) > 3.0 } || breiten.any { it > 6.0 }

    // ------------------------------------------------------------ Money slider (1522)

    // Rounded to a multiple of schritt (schritt 0 or smaller: unchanged)
    fun snapToStep(v: Double, schritt: Double): Double = if (schritt > 0 && v.isFinite()) Math.round(v / schritt) * schritt else v

    // ------------------------------------------------------------ Foreign currency (1512)

    // Currency shares of an item for crash test and what-if: as in the portfolio check a currency pair counts as the side that is not
    // the home currency (DepotStreuung.itemCurrency), everything else in its trading currency, funds by the currencies of their countries.
    fun currencyDistribution(symbol: String, handel: String, heim: String, etf: (String) -> Map<String, Double>?): Map<String, Double> =
        Waehrungsschock.distributionOf(symbol, DepotStreuung.itemCurrency(symbol, Waehrungsschock.code(handel), Waehrungsschock.code(heim)), etf)

    // ------------------------------------------------------------ Index comparison (1403, 1409, 1415)

    // Result in percent: value against money invested. null without a stake.
    fun resultPercent(wert: Double, eingesetzt: Double): Double? =
        if (eingesetzt > 0.0 && eingesetzt.isFinite() && wert.isFinite()) (wert / eingesetzt - 1.0) * 100.0 else null

    // Difference in percentage points that rounded to one place is zero: neither ahead of nor behind the index
    fun isTie(abstand: Double): Boolean = abs(abstand) < 0.05

    // Comparison line up to the last price: if the series is older than the live price, the latter is appended (with the exchange open) as last point.
    // A much older series (remembered state), a price without a time and a faulty price (over 20 %) are left out.
    fun seriesWithLivePoint(reihe: List<Pair<Long, Double>>, preis: Double, kursZeit: Long, jetzt: Long, offen: Boolean): List<Pair<Long, Double>> {
        val letzte = reihe.lastOrNull() ?: return reihe
        if (!offen || !(preis > 0.0) || !preis.isFinite()) return reihe
        val t = minOf(if (kursZeit > 0) kursZeit else jetzt, jetzt)
        if (t <= letzte.first || t - letzte.first > 30 * 60_000L) return reihe
        if (letzte.second > 0 && abs(preis / letzte.second - 1.0) > 0.2) return reihe
        return reihe + (t to preis)
    }

    // Price at the time of a fine candle: its open (the candle stands for the time after it, its close would be a later price)
    fun candleAsPricePoint(c: Candle): Candle = if (c.open > 0.0 && c.open.isFinite()) c.copy(close = c.open) else c
}
