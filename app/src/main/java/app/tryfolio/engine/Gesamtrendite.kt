package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle

// Total return (price with dividends reinvested on the ex-date), shared calculation for leverage simulator, efficient frontier,
// factors, crash test, risk, correlation, paper portfolios, metric comparison and the return of a security.
object Gesamtrendite {
    private const val TAG = 86_400_000L

    // a dividend above this share of the previous day's price counts as a source error and does not count
    const val MAX_ANTEIL = 0.5

    // Total return series from candles and dividends: the dividend (ex-date in ms, amount per share in the currency of the candles)
    // is reinvested on the ex-date, daily return = (price + dividend) / previous day's price. The history begins at the first price, so the
    // series is an index and not a price (high, low and open coincide with the close). Without dividends
    // the candles stay unchanged (only without invalid prices, sorted).
    fun seriesOf(kerzen: List<Candle>, dividenden: List<Pair<Long, Double>>): List<Candle> {
        val k = kerzen.filter { it.close.isFinite() && it.close > 0.0 }.sortedBy { it.t }
        if (k.size < 2 || dividenden.isEmpty()) return k
        val je = DoubleArray(k.size)
        for ((t, d) in dividenden) {
            if (!d.isFinite() || d <= 0.0) continue
            // first candle from the ex-date (candles carry the time of the open, also the ex-date)
            val i = k.binarySearchBy(t - TAG / 2) { it.t }.let { if (it >= 0) it else -it - 1 }
            if (i in 1 until k.size) je[i] += d
        }
        var wert = k[0].close
        val aus = ArrayList<Candle>(k.size)
        aus += Candle(k[0].t, wert, wert, wert, wert, k[0].volume)
        for (i in 1 until k.size) {
            val davor = k[i - 1].close
            val d = je[i].takeIf { it <= MAX_ANTEIL * davor } ?: 0.0
            wert *= (k[i].close + d) / davor
            aus += Candle(k[i].t, wert, wert, wert, wert, k[i].volume)
        }
        return aus
    }

    // inflation-adjusted series (real, in purchasing power of the first day): every value divided by the price increase since the first
    // day with a price index. Days before the start of the index are dropped; null if fewer than two points remain. Like the series itself
    // an index, high, low and open coincide with the close.
    fun realValue(reihe: List<Candle>, preise: Kaufkraft.Index): List<Candle>? {
        val mit = reihe.mapNotNull { c -> preise.valueFor(c.t)?.takeIf { it > 0.0 }?.let { c to it } }
        if (mit.size < 2) return null
        val basis = mit.first().second
        return mit.map { (c, p) -> (c.close * basis / p).let { v -> Candle(c.t, v, v, v, v, c.volume) } }
    }

    // metrics of a series: largest drawdown from the high (percent, negative) and the return per year (percent) over all rolling
    // 10-year windows, median and weakest window. Each value null where the series is not long enough (windows from MIN_FENSTER start days).
    class Kennwerte(val maxRueckgang: Double?, val rendite10Median: Double?, val rendite10Schlecht: Double?)

    const val MIN_FENSTER_10J = 120

    // price index for the series' currency: dollars with US consumer prices, euros with those of the euro area, otherwise none
    fun priceIndexFor(waehrung: String?, usa: Kaufkraft.Index?, euro: Kaufkraft.Index?): Kaufkraft.Index? = when (waehrung?.trim()?.uppercase()) {
        "USD" -> usa
        "EUR" -> euro
        else -> null
    }?.takeIf { !it.leer }

    // metrics nominal or real; real without a price index for the currency or without overlap is null
    fun returnKeyFigures(reihe: List<Candle>, real: Boolean, waehrung: String?, usa: Kaufkraft.Index?, euro: Kaufkraft.Index?): Kennwerte? {
        if (!real) return returnKeyFigures(reihe)
        val index = priceIndexFor(waehrung, usa, euro) ?: return null
        return realValue(reihe, index)?.let { returnKeyFigures(it) }
    }

    fun returnKeyFigures(reihe: List<Candle>): Kennwerte {
        val p = reihe.map { it.t to it.close }
        val r = PortfolioBacktest.declineOf(p)?.tiefe?.times(100.0)
        val h = PortfolioBacktest.holdingPeriodStats(p, 10, MIN_FENSTER_10J)
        return Kennwerte(r, h?.median?.times(100.0), h?.min?.times(100.0))
    }

    // yields something only where there can be dividends: stocks and ETFs. Crypto, FX, indices, commodities and bonds
    // stay with their prices, without a dividend fetch being needed.
    fun paysDividends(art: AssetType): Boolean = art == AssetType.STOCK || art == AssetType.ETF
}
