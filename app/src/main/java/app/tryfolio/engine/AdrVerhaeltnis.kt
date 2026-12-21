package app.tryfolio.engine

import kotlin.math.abs

// Conversion ratio of a depositary receipt (ADR) to the home share, from the two prices in the same currency.
// Common ratios are rounded, otherwise there is no statement.
object AdrVerhaeltnis {

    private val GAENGIG = listOf(0.1, 0.2, 0.25, 0.5, 1.0, 2.0, 3.0, 4.0, 5.0, 10.0, 20.0, 25.0, 50.0, 100.0, 150.0, 200.0, 500.0, 1000.0)

    // Home shares per ADR; null for an equal price (ratio 1), without prices or if no common ratio fits within 8 %.
    fun sharesPerAdr(adr: Double, heimat: Double): Double? {
        if (!(adr > 0.0) || !(heimat > 0.0) || !adr.isFinite() || !heimat.isFinite()) return null
        val r = adr / heimat
        val n = GAENGIG.minByOrNull { abs(it / r - 1.0) } ?: return null
        if (abs(n / r - 1.0) > 0.08 || n == 1.0) return null
        return n
    }
}
