package app.tryfolio.engine

import kotlin.math.min
import kotlin.math.pow

// [0.88] Dividends in 5, 10 and 20 years: projection of the expected annual dividend per security with its dividend growth.
// Pure computation, no price forecast. Assumptions the display states openly:
//  - Growth per security as in recent years (wachstum, percent per year), capped upward at WACHSTUM_MAX, downward at
//    WACHSTUM_MIN. If the payout ratio is above QUOTE_HOCH, the dividend does not grow faster than earnings
//    (earnings growth), without data on that not at all.
//  - With reinvestment: the share of the dividend invested after tax (anlageAnteil) buys units of the same security at a price
//    that grows like the dividend (the yield on the price stays the same). Without reinvestment the unit count stays.
//  - All amounts before tax (like the yield rows in the dividend calendar); the yield refers to today's purchase price.
object DividendenSchneeball {

    const val WACHSTUM_MAX = 15.0
    const val WACHSTUM_MIN = -10.0
    const val QUOTE_HOCH = 80.0

    // jahresDividende: expected dividend of the next twelve months (holding, gross). wert: today's market value of the holding.
    // wachstum, quote, gewinnWachstum in percent, null if not stated.
    class Wert(
        val jahresDividende: Double, val wert: Double, val wachstum: Double?, val quote: Double?, val gewinnWachstum: Double?,
    )

    // Growth per year in percent by the rules above; second part: whether a rule has limited it
    fun wachstumGedeckelt(wachstum: Double?, quote: Double?, gewinnWachstum: Double?): Pair<Double, Boolean> {
        val roh = wachstum?.takeIf { it.isFinite() } ?: 0.0
        var g = roh.coerceIn(WACHSTUM_MIN, WACHSTUM_MAX)
        if (quote != null && quote.isFinite() && quote > QUOTE_HOCH) {
            val grenze = gewinnWachstum?.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
            g = min(g, grenze)
        }
        return g to (g != roh)
    }

    // Annual dividend of the twelve-month window starting n years from today (n = 0: the expected dividend today)
    class Punkt(val jahre: Int, val ohneWiederanlage: Double, val mitWiederanlage: Double)

    class Ergebnis(val punkte: List<Punkt>, val heute: Double, val begrenzt: Int, val werte: Int)

    // anlageAnteil: share of the gross dividend that is reinvested (net divided by gross, 1 without tax)
    fun rechnen(werte: List<Wert>, jahre: List<Int>, anlageAnteil: Double = 1.0): Ergebnis? {
        val ok = werte.filter { it.jahresDividende > 0.0 && it.jahresDividende.isFinite() }
        if (ok.isEmpty()) return null
        val f = anlageAnteil.coerceIn(0.0, 1.0)
        var begrenzt = 0
        val je = ok.map { w ->
            val (g, b) = wachstumGedeckelt(w.wachstum, w.quote, w.gewinnWachstum)
            if (b) begrenzt++
            g / 100.0 to w
        }
        val punkte = jahre.map { n ->
            var ohne = 0.0
            var mit = 0.0
            for ((g, w) in je) {
                val wachs = (1.0 + g).pow(n)
                ohne += w.jahresDividende * wachs
                // Yield on the co-growing price stays y0: unit count times (1 + f * y0 / (1 + g)) per year
                val y0 = if (w.wert > 0.0) w.jahresDividende / w.wert else 0.0
                val stueck = (1.0 + f * y0 / (1.0 + g)).pow(n)
                mit += w.jahresDividende * wachs * stueck
            }
            Punkt(n, ohne, mit)
        }
        return Ergebnis(punkte, ok.sumOf { it.jahresDividende }, begrenzt, ok.size)
    }

    // Yield on today's purchase price in percent; null without a purchase price
    fun renditeAufKaufpreis(dividende: Double, kaufpreis: Double): Double? =
        if (kaufpreis > 0.0 && dividende.isFinite()) dividende / kaufpreis * 100.0 else null
}
