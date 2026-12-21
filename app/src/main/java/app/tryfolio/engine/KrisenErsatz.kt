package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.exp
import kotlin.math.ln

// [0912] Crash test: movement of a position in a historical crisis with a ranking of the sources.
// 1. Own price, if the series covers the crisis (total return).
// 2. Sector substitute: the sector ETF of the industry, if the stock was not yet listed then and the ETF covers the crisis.
//    The Select Sector SPDR sector ETFs have existed since the end of 1998 (real estate since 2015, communication since 2018). Whether they
//    cover a crisis is decided solely by the series (windowReturn), not by an assumption.
// 3. Estimate: market movement times beta to the S&P 500.
// Every movement names its kind so that the display can mark the substitute. Pure calculation without network.
object KrisenErsatz {

    enum class Art { EIGEN, BRANCHE, BETA }

    class Bewegung(val bewegung: Double, val art: Art, val ersatz: String? = null)

    // Sector name (Yahoo, English, lowercase) -> sector ETF
    private val SEKTOR_ETF = mapOf(
        "technology" to "XLK",
        "financial services" to "XLF", "financial" to "XLF", "financials" to "XLF",
        "healthcare" to "XLV", "health care" to "XLV",
        "consumer cyclical" to "XLY", "consumer discretionary" to "XLY",
        "communication services" to "XLC", "communications" to "XLC",
        "industrials" to "XLI",
        "consumer defensive" to "XLP", "consumer staples" to "XLP",
        "energy" to "XLE",
        "utilities" to "XLU",
        "real estate" to "XLRE",
        "basic materials" to "XLB", "materials" to "XLB",
    )

    fun sectorEtfFor(sektor: String?): String? = sektor?.trim()?.lowercase()?.let { SEKTOR_ETF[it] }

    // All sector ETFs that come into question as a substitute
    val ETFS: Set<String> = SEKTOR_ETF.values.toSet()

    fun crisisOwnReturn(symbol: String, crash: PortfolioTools.Crash, daily: Map<String, List<Candle>>, long: Map<String, List<Candle>>): Double? =
        PortfolioTools.windowReturn(daily[symbol].orEmpty(), crash.from, crash.to)
            ?: PortfolioTools.windowReturn(long[symbol].orEmpty(), crash.from, crash.to)

    // Is the stock's own price missing in at least one of the crises? Only then is it worth searching for the industry.
    fun hasHistoryGap(symbol: String, daily: Map<String, List<Candle>>, long: Map<String, List<Candle>>): Boolean =
        PortfolioTools.CRASHES.any { crisisOwnReturn(symbol, it, daily, long) == null }

    fun reviewMove(
        symbol: String, crash: PortfolioTools.Crash, daily: Map<String, List<Candle>>, long: Map<String, List<Candle>>,
        etf: String?, refMove: Double, beta: Double,
    ): Bewegung {
        crisisOwnReturn(symbol, crash, daily, long)?.let { return Bewegung(it, Art.EIGEN) }
        if (etf != null && etf != symbol) crisisOwnReturn(etf, crash, daily, long)?.let { return Bewegung(it, Art.BRANCHE, etf) }
        val b = beta.coerceIn(0.0, 3.0)
        return Bewegung(exp(b * ln(1.0 + refMove)) - 1.0, Art.BETA)
    }
}
