package app.tryfolio.engine

import kotlin.math.pow

// Reverse valuation (reverse DCF): instead of computing a fair value from a growth assumption (Analysis.fairValue),
// it searches for the annual earnings growth priced into today's price. Assumption as for the fair value: EPS
// grows evenly for jahre years, after that the stock is valued at the target P/E, and the buyer wants
// to earn the return rendite (percent) per year. Only the P/E counts: price and earnings cancel out.
object ReverseDcf {

    // Search range of the bisection: -50 % to +150 % per year.
    const val MIN_WACHSTUM = -50.0
    const val MAX_WACHSTUM = 150.0

    // Result: growth in percent per year; ausserhalb says that the solution is at the edge of the search range.
    data class Ergebnis(val wachstum: Double, val ausserhalb: Boolean)

    // [RM-5] Share of earnings paid out as dividend (0 to 1): dividend yield in percent times P/E; 0 without dividend.
    fun payoutShareFor(kgv: Double, dividendenrendite: Double): Double =
        if (dividendenrendite > 0.0 && dividendenrendite.isFinite() && kgv > 0.0 && kgv.isFinite()) (dividendenrendite / 100.0 * kgv).coerceIn(0.0, 1.0) else 0.0

    // Value today if EPS (1) grows at wachstum percent: price in jahre years, discounted, plus the
    // discounted dividends of the years (ausschuettung times earnings of the respective year, [RM-5]).
    fun presentValue(wachstum: Double, jahre: Int, zielKgv: Double, rendite: Double, ausschuettung: Double = 0.0): Double {
        val g = 1.0 + wachstum / 100.0
        val r = 1.0 + rendite / 100.0
        var wert = g.pow(jahre) * zielKgv / r.pow(jahre)
        if (ausschuettung > 0.0) for (t in 1..jahre) wert += ausschuettung * g.pow(t) / r.pow(t)
        return wert
    }

    // Growth priced in for a current P/E kgv. null for negative or missing earnings (P/E not
    // positive) and for invalid assumptions.
    // [RM-5] dividendenrendite in percent (0 without dividend): the dividends of the ten years lower the required growth.
    fun growthOf(kgv: Double, rendite: Double, zielKgv: Double, jahre: Int = 10, dividendenrendite: Double = 0.0): Ergebnis? {
        if (!(kgv > 0) || !kgv.isFinite() || !(zielKgv > 0) || jahre <= 0 || rendite <= -100.0) return null
        val aus = payoutShareFor(kgv, dividendenrendite)
        var lo = MIN_WACHSTUM
        var hi = MAX_WACHSTUM
        if (presentValue(lo, jahre, zielKgv, rendite, aus) >= kgv) return Ergebnis(lo, true)
        if (presentValue(hi, jahre, zielKgv, rendite, aus) <= kgv) return Ergebnis(hi, true)
        repeat(100) {
            val mid = (lo + hi) / 2
            if (presentValue(mid, jahre, zielKgv, rendite, aus) < kgv) lo = mid else hi = mid
        }
        return Ergebnis((lo + hi) / 2, false)
    }

    // Start value of the fair value calculator: the growth priced into the price, rounded to whole percent and placed in the range
    // of the slider (0 to 25). With this growth the fair value is at the price; null without a result.
    fun impliedGrowth(kgv: Double, zielKgv: Double, rendite: Double = 8.0, jahre: Int = 10): Int? =
        growthOf(kgv, rendite, zielKgv, jahre)?.wachstum?.let { Math.round(it).toInt().coerceIn(0, 25) }

    // Like startWachstum, but unrounded: the fair value then lies exactly at the price (rounded, it deviated by several percent).
    // With the dividend yield, because the calculator includes the dividends of the years.
    fun exactImpliedGrowth(kgv: Double, zielKgv: Double, rendite: Double = 8.0, jahre: Int = 10, dividendenrendite: Double = 0.0): Double? =
        growthOf(kgv, rendite, zielKgv, jahre, dividendenrendite)?.wachstum?.coerceIn(0.0, 25.0)

    // Average growth per year (percent) from a series of annual earnings, oldest first. null if
    // start or end are not positive or fewer than two years are available.
    fun pastGrowth(gewinne: List<Double>): Double? {
        if (gewinne.size < 2) return null
        val a = gewinne.first()
        val b = gewinne.last()
        if (!(a > 0) || !(b > 0)) return null
        return ((b / a).pow(1.0 / (gewinne.size - 1)) - 1.0) * 100.0
    }

    // [RM-2] Days since a fixed zero point from "JJJJ-MM-TT" (approximation, only for distances); null for a different format.
    private fun daysOf(datum: String): Double? {
        if (datum.length < 10) return null
        val j = datum.substring(0, 4).toIntOrNull() ?: return null
        val m = datum.substring(5, 7).toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        val t = datum.substring(8, 10).toIntOrNull() ?: return null
        val vor = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        return j * 365.25 + vor[m - 1] + t
    }

    // [RM-2] Growth per year in percent from annual values with reference date (pairs of date and value, oldest first): the
    // exponent is the actual distance in years between the first and last reference date, not the number of entries minus one.
    // If an intermediate year is missing, the growth stays correct. null for a non-positive start or end, a distance under
    // half a year or an unreadable reference date.
    fun pastGrowthWithDates(werte: List<Pair<String, Double>>): Double? {
        if (werte.size < 2) return null
        val a = werte.first()
        val b = werte.last()
        if (!(a.second > 0) || !(b.second > 0)) return null
        // Without a readable reference date the number of entries counts, as in pastGrowth()
        val von = daysOf(a.first)
        val bis = daysOf(b.first)
        if (von == null || bis == null) return pastGrowth(werte.map { it.second })
        val jahre = (bis - von) / 365.25
        if (!(jahre >= 0.5)) return null
        return ((b.second / a.second).pow(1.0 / jahre) - 1.0) * 100.0
    }

    // Average P/E of a sector from the P/Es of its securities (only 3 to 100, at least five securities); otherwise null.
    fun sectorPe(kgvs: List<Double>): Double? {
        val s = kgvs.filter { it in 3.0..100.0 }.sorted()
        if (s.size < 5) return null
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }
}
