package app.tryfolio.engine

import kotlin.math.pow
import kotlin.math.sqrt

// [0812, item 13] Three cases (Bear, Base, Bull) for the reverse DCF: EPS grows for jahre years at the case growth rate,
// after that the target P/E applies. The calculation goes via the P/E, so that price and earnings in different currencies do not interfere.
// The spread between the cases comes from the company's own data: the dispersion of past earnings growth (standard deviation of the
// annual growth rates). Without enough years there are no cases, there are no fixed factors.
object Szenario {

    // wachstum in percent per year, kursFaktor = price in jahre years divided by price today (without dividends),
    // rendite = annual price return in percent
    class Fall(val wachstum: Double, val kursFaktor: Double, val rendite: Double)

    // hoechstFaktor: maximum price for the desired return (Base, with dividends like the reverse DCF) divided by the price today
    class Ergebnis(val bear: Fall, val base: Fall, val bull: Fall, val spanne: Double, val hoechstFaktor: Double)

    const val MIN_RATEN = 3

    // [0.90] Limits of the cases: the middle growth lies between BASIS_MIN and BASIS_MAX percent per year, the spread below and above at most
    // SPANNE_MAX points. One year of analyst growth after weak earnings (Nestle +65 %) or the dispersion of a few years (Toyota 38 points) would otherwise
    // run on for ten years and yield maximum prices of 40 times the price.
    const val BASIS_MIN = -5.0
    const val BASIS_MAX = 15.0
    const val SPANNE_MAX = 10.0

    // Base growth and spread within the limits
    fun limited(basis: Double, spanne: Double): Pair<Double, Double> = basis.coerceIn(BASIS_MIN, BASIS_MAX) to spanne.coerceIn(0.0, SPANNE_MAX)

    // Standard deviation (sample) of the annual growth rates in percentage points from annual earnings, oldest first. Only
    // years with positive earnings at the start and end of the rate count. null below MIN_RATEN rates.
    fun rangeFromDispersion(gewinne: List<Double>): Double? {
        val raten = (1 until gewinne.size).mapNotNull { i ->
            val a = gewinne[i - 1]
            val b = gewinne[i]
            if (a > 0 && b > 0 && a.isFinite() && b.isFinite()) (b / a - 1.0) * 100.0 else null
        }
        if (raten.size < MIN_RATEN) return null
        val m = raten.average()
        return sqrt(raten.sumOf { (it - m) * (it - m) } / (raten.size - 1))
    }

    fun caseOf(wachstum: Double, kgv: Double, zielKgv: Double, jahre: Int): Fall {
        val g = wachstum.coerceIn(ReverseDcf.MIN_WACHSTUM, ReverseDcf.MAX_WACHSTUM)
        val faktor = (1.0 + g / 100.0).pow(jahre) * zielKgv / kgv
        val rendite = if (faktor > 0) (faktor.pow(1.0 / jahre) - 1.0) * 100.0 else -100.0
        return Fall(g, faktor, rendite)
    }

    fun calculateIt(
        kgv: Double, zielKgv: Double, jahre: Int, basisWachstum: Double, spanne: Double, wunschRendite: Double, dividendenrendite: Double = 0.0,
    ): Ergebnis? {
        if (!(kgv > 0) || !(zielKgv > 0) || jahre <= 0 || !basisWachstum.isFinite() || !(spanne >= 0)) return null
        val base = caseOf(basisWachstum, kgv, zielKgv, jahre)
        val aus = ReverseDcf.payoutShareFor(kgv, dividendenrendite)
        val hoechst = ReverseDcf.presentValue(base.wachstum, jahre, zielKgv, wunschRendite, aus) / kgv
        return Ergebnis(caseOf(basisWachstum - spanne, kgv, zielKgv, jahre), base, caseOf(basisWachstum + spanne, kgv, zielKgv, jahre), spanne, hoechst)
    }
}
