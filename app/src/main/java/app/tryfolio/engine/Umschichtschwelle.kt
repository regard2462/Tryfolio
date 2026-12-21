package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Threshold for rebalancing: only when a building block (position or category) is further from the target than the threshold
// is rebalancing done, then of the whole portfolio. Shares of the portfolio from 0 to 1.
object Umschichtschwelle {

    // Deviation in percentage points from which rebalancing is done.
    const val PUNKTE = 0.10

    // Small building blocks: target up to this share.
    const val KLEIN_BIS = 0.20

    // Small building blocks: deviation relative to the target.
    const val RELATIV = 0.50

    // Permitted deviation of a building block with target share ziel: 10 points, for small building blocks 10 points or
    // half of the target, whichever is smaller.
    fun quantileThreshold(ziel: Double): Double {
        val z = max(0.0, ziel)
        return if (z <= KLEIN_BIS) min(PUNKTE, z * RELATIV) else PUNKTE
    }

    fun isWithinBand(ist: Double, ziel: Double): Boolean = abs(ist - ziel) <= quantileThreshold(ziel) + 1e-9

    // Actual and target shares per building block from values and weights (any non-negative numbers). Empty if the
    // lists do not match or a sum is missing.
    fun sharesOf(werte: List<Double>, gewichte: List<Double>): List<Pair<Double, Double>> {
        val summe = werte.sumOf { max(0.0, it) }
        val sumW = gewichte.sumOf { max(0.0, it) }
        if (werte.size != gewichte.size || summe <= 0 || sumW <= 0) return emptyList()
        return werte.indices.map { i -> max(0.0, werte[i]) / summe to max(0.0, gewichte[i]) / sumW }
    }

    // Per building block (actual, target): is it within range.
    fun isWithinBand(bausteine: List<Pair<Double, Double>>): List<Boolean> = bausteine.map { (ist, ziel) -> isWithinBand(ist, ziel) }

    // Rebalancing is needed as soon as one building block is outside the threshold.
    fun isNeeded(bausteine: List<Pair<Double, Double>>): Boolean = bausteine.any { (ist, ziel) -> !isWithinBand(ist, ziel) }

    // Orders with threshold: unchanged if rebalancing is done, otherwise none.
    fun orders(trades: List<PortfolioTools.Trade>, noetig: Boolean): List<PortfolioTools.Trade> =
        if (noetig) trades else trades.map { it.copy(amount = 0.0) }
}
