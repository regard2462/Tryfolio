package app.tryfolio.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

// Fair P/E (0.78, extended 0.85): which P/E suits the company, from stability, market position, profitability and
// steady earnings growth. The levels are the app's own definitions.
//   fair P/E = min(upperCap(growth), (base + stability premium + market position premium + growth premium) × profitability factor)
//  - Base 8: the P/E of a company without particular strengths.
//  - Stability, 0.5 to 2 points: growth-adjusted volatility of annual earnings (relative deviation from the non-negative
//    exponential trend, at least three years). Steady growth is not penalized as instability. Up to 0.15 gives 2,
//    up to 0.30 gives 1.5, up to 0.50 gives 1, above that or with a loss year 0.5.
//  - Market position, 0 to 3 points: market power score (0 to 100, from two building blocks) times 3 divided by 100.
//    Alternatively the return on sales in five levels: up to 3 % gives 0, up to 5 % 0.75, up to 7 % 1.5, up to 12 % 2.25,
//    above that 3.
//  - Growth: from 5 % stable earnings growth per year (volatility up to 0.30) up to 25 % a premium of 0.5 points per
//    percentage point of excess growth; the cap thereby rises with growth from 18.2 up to 35.0.
//  - Profitability: return on equity divided by 12 %, limited to 0.7 to 1.4.
// If one of the three basic inputs is missing, there is no result. Pure calculation.
object FairesKgv {

    const val SOCKEL = 8.0
    const val MIN_JAHRE = 3

    // growth-adjusted earnings volatility (relative spread around the trend) up to this limit gives the premium next to it.
    val STABIL_STUFEN = listOf(0.15 to 2.0, 0.30 to 1.5, 0.50 to 1.0)
    const val STABIL_MIN = 0.5

    // return on sales in percent up to this limit gives the premium next to it.
    val MARGE_STUFEN = listOf(3.0 to 0.0, 5.0 to 0.75, 7.0 to 1.5, 12.0 to 2.25)
    const val MARKT_MAX = 3.0

    const val RENDITE_NORMAL = 12.0
    const val FAKTOR_MIN = 0.7
    const val FAKTOR_MAX = 1.4

    // growth premium and growth-dependent cap (0.85): from 5 % stable earnings growth per year up to 25 %
    const val WACHSTUM_SCHWELLE = 5.0
    const val WACHSTUM_MAX = 25.0
    const val WACHSTUM_FAKTOR = 0.5
    const val WACHSTUM_STABIL_MAX = 0.30
    const val OBERGRENZE_BASIS = (SOCKEL + 2.0 + MARKT_MAX) * FAKTOR_MAX // 18.2
    const val OBERGRENZE_MAX = 35.0

    // schwankung: growth-adjusted spread of earnings around the trend, null with a loss year. ausMarktmacht: the
    // market position comes from market power, otherwise from return on sales. marktWert: market power score or
    // return on sales in percent. wachstum: historical earnings growth in percent per year (null without a positive series).
    data class Ergebnis(
        val fair: Double,
        val stabil: Double, val schwankung: Double?, val jahre: Int,
        val markt: Double, val ausMarktmacht: Boolean, val marktWert: Double,
        val faktor: Double, val rendite: Double,
        val wachstum: Double? = null,
        val wachstumAufschlag: Double = 0.0,
    )

    // premium for stable earnings with the growth-adjusted volatility; null with fewer than three years.
    // Computes the relative spread around the non-negative exponential trend (slope b >= 0): steadily growing earnings
    // give a spread near 0 (full stability 2.0), shrinking or strongly fluctuating earnings remain penalized.
    fun earningsStability(gewinne: List<Double>): Pair<Double, Double?>? {
        val g = gewinne.filter { it.isFinite() }
        if (g.size < MIN_JAHRE) return null
        if (g.any { it <= 0 }) return STABIL_MIN to null
        val n = g.size
        val y = DoubleArray(n) { ln(g[it]) }
        val xMean = (n - 1) / 2.0
        val yMean = y.average()
        var sxy = 0.0
        var sxx = 0.0
        for (i in 0 until n) {
            val dx = i - xMean
            sxy += dx * (y[i] - yMean)
            sxx += dx * dx
        }
        // subtract only non-negative growth as trend; steady shrinking does not count as stable
        val b = if (sxx > 0.0) maxOf(0.0, sxy / sxx) else 0.0
        val a = yMean - b * xMean
        var sumSq = 0.0
        for (i in 0 until n) {
            val trend = exp(a + b * i)
            val rel = (g[i] - trend) / trend
            sumSq += rel * rel
        }
        val vk = sqrt(sumSq / n)
        return (STABIL_STUFEN.firstOrNull { vk <= it.first }?.second ?: STABIL_MIN) to vk
    }

    // growth-dependent cap for the fair P/E: 18.2 at 0 to 5 % growth, above that linear up to 35.0 at 25 %+.
    fun upperCap(wachstumProzent: Double?): Double {
        if (wachstumProzent == null || !wachstumProzent.isFinite() || wachstumProzent <= WACHSTUM_SCHWELLE) return OBERGRENZE_BASIS
        val anteil = ((wachstumProzent - WACHSTUM_SCHWELLE) / (WACHSTUM_MAX - WACHSTUM_SCHWELLE)).coerceIn(0.0, 1.0)
        return OBERGRENZE_BASIS + anteil * (OBERGRENZE_MAX - OBERGRENZE_BASIS)
    }

    // premium from steady earnings growth (percent per year) and the measured growth itself.
    fun growthPremium(gewinne: List<Double>, schwankung: Double?): Pair<Double, Double?> {
        val g = gewinne.filter { it.isFinite() }
        if (g.size < MIN_JAHRE || g.any { it <= 0 }) return 0.0 to null
        val cagr = ReverseDcf.pastGrowth(g)?.takeIf { it.isFinite() } ?: return 0.0 to null
        if (schwankung == null || schwankung > WACHSTUM_STABIL_MAX || cagr <= WACHSTUM_SCHWELLE) return 0.0 to cagr
        val ueber = (cagr - WACHSTUM_SCHWELLE).coerceIn(0.0, WACHSTUM_MAX - WACHSTUM_SCHWELLE)
        return (ueber * WACHSTUM_FAKTOR) to cagr
    }

    // premium from return on sales in percent.
    fun marketScoreFromMargin(marge: Double): Double = MARGE_STUFEN.firstOrNull { marge <= it.first }?.second ?: MARKT_MAX

    // premium from the market power score (0 to 100).
    fun marketScoreFromPoints(punkte: Double): Double = punkte.coerceIn(0.0, 100.0) / 100.0 * MARKT_MAX

    fun factorOf(ekRendite: Double): Double = (ekRendite / RENDITE_NORMAL).coerceIn(FAKTOR_MIN, FAKTOR_MAX)

    // gewinne: annual earnings, oldest first. marktmacht: score 0 to 100, only if it has a level.
    // umsatzrendite and ekRendite in percent; null if not given.
    fun computeFrom(gewinne: List<Double>, marktmacht: Double?, umsatzrendite: Double?, ekRendite: Double?): Ergebnis? {
        val (stabil, vk) = earningsStability(gewinne) ?: return null
        val roe = ekRendite?.takeIf { it.isFinite() } ?: return null
        val mm = marktmacht?.takeIf { it.isFinite() }
        val marge = umsatzrendite?.takeIf { it.isFinite() }
        val markt = mm?.let { marketScoreFromPoints(it) } ?: marge?.let { marketScoreFromMargin(it) } ?: return null
        val f = factorOf(roe)
        val (wAufschlag, cagr) = growthPremium(gewinne, vk)
        val roh = (SOCKEL + stabil + markt + wAufschlag) * f
        val fair = minOf(roh, upperCap(if (wAufschlag > 0.0) cagr else null))
        return Ergebnis(fair, stabil, vk, gewinne.count { it.isFinite() }, markt, mm != null, mm ?: marge!!, f, roe, cagr, wAufschlag)
    }

    // current P/E against the fair one in percent (positive: more expensive than fair); null without a positive P/E.
    fun gapOf(kgv: Double?, fair: Double): Double? = if (kgv != null && kgv > 0 && fair > 0) (kgv / fair - 1.0) * 100.0 else null

    // traffic light of the row (app display): green up to the fair P/E, yellow up to 25 % above, otherwise red.
    const val SPIELRAUM = 25.0

    fun trafficLightOf(abstand: Double?): Bewertungsblick.Ampel? = when {
        abstand == null -> null
        abstand <= 0.0 -> Bewertungsblick.Ampel.GRUEN
        abstand <= SPIELRAUM -> Bewertungsblick.Ampel.GELB
        else -> Bewertungsblick.Ampel.ROT
    }
}
