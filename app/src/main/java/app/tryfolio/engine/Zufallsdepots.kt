package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlin.math.pow
import kotlin.random.Random

// Random portfolios as a comparison in the stock finder's backtest (0.78): for each reference date, portfolios of equal size are drawn
// at random from the same securities (universe), equal-weighted and, like the finder's selection, refilled every
// month. From the chained months a return per year results for each random portfolio; the distribution shows how much
// is attributable to the selection beyond the universe. Fixed seed: same inputs, same result.
// Without costs, compared with the selection before costs.
object Zufallsdepots {

    const val ANZAHL = 1_000
    const val STARTWERT = 78L
    // Levels of the stored distribution: 0 %, 5 %, ... 100 %
    const val STUFEN = 20

    // auswahl: return per year of the selection in the same period; besserAls: share of the random portfolios with a lower return
    // (0 to 1); quantile: return per year at the levels, ascending.
    // auswahlNetto and besserAlsNetto (0.81): the same for the selection after costs. Older files do not have the
    // fields (null); then netPercentile() computes the share from the levels.
    @Serializable
    data class Verteilung(
        val anzahl: Int, val groesse: Int, val startwert: Long, val monate: Int, val auswahl: Double, val besserAls: Double,
        val quantile: List<Double>,
        val auswahlNetto: Double? = null, val besserAlsNetto: Double? = null,
    ) {
        val median: Double get() = quantile[quantile.size / 2]
        fun quantileOfSorted(anteil: Double): Double = quantile[Math.round(anteil * (quantile.size - 1)).toInt().coerceIn(0, quantile.size - 1)]

        // Share of the random portfolios with a lower return than the selection after costs (0 to 1). If it is in the file, it
        // applies. Otherwise an approximation: linear interpolation between the stored levels (the 1,000 individual values are not
        // included). netto is the return per year after costs (from the file or auswahlNetto).
        fun netPercentile(netto: Double? = auswahlNetto): Double? = besserAlsNetto ?: netto?.let { shareUnder(quantile, it) }
    }

    // Share of values below wert (0 to 1), estimated from evenly graded quantiles (ascending, first level 0 %,
    // last 100 %) by linear interpolation between the levels. Outside the range 0 or 1.
    fun shareUnder(quantile: List<Double>, wert: Double): Double {
        if (quantile.size < 2) return 0.0
        val schritte = quantile.size - 1
        if (wert <= quantile.first()) return 0.0
        if (wert >= quantile.last()) return 1.0
        var i = 0
        while (i < schritte - 1 && quantile[i + 1] <= wert) i++
        val a = quantile[i]
        val b = quantile[i + 1]
        val bruch = if (b > a) (wert - a) / (b - a) else 0.0
        return ((i + bruch) / schritte).coerceIn(0.0, 1.0)
    }

    // Return per year per random portfolio. renditen: per month the monthly returns of all securities of the universe. Months with
    // fewer securities than groesse take all securities.
    fun annualReturns(renditen: List<List<Double>>, groesse: Int, anzahl: Int = ANZAHL, startwert: Long = STARTWERT): DoubleArray {
        if (renditen.isEmpty() || groesse <= 0 || anzahl <= 0 || renditen.any { it.isEmpty() }) return DoubleArray(0)
        val zufall = Random(startwert)
        val felder = renditen.map { it.toDoubleArray() }
        val aus = DoubleArray(anzahl)
        for (d in 0 until anzahl) {
            var wert = 1.0
            for (feld in felder) {
                val n = minOf(groesse, feld.size)
                // Drawing without replacement: swap the first n positions with random values from the rest
                var summe = 0.0
                for (i in 0 until n) {
                    val j = i + zufall.nextInt(feld.size - i)
                    val x = feld[j]; feld[j] = feld[i]; feld[i] = x
                    summe += x
                }
                wert *= 1 + summe / n
            }
            aus[d] = if (wert > 0) wert.pow(12.0 / felder.size) - 1 else -1.0
        }
        return aus
    }

    // Distribution of the random portfolios against the selection. auswahlMonate: monthly returns of the selection in the same months,
    // nettoMonate the same after costs (optional). null with fewer than twelve months or unequal length.
    fun distributionOf(
        renditen: List<List<Double>>, auswahlMonate: List<Double>, groesse: Int, anzahl: Int = ANZAHL, startwert: Long = STARTWERT,
        nettoMonate: List<Double>? = null,
    ): Verteilung? {
        if (renditen.size < 12 || renditen.size != auswahlMonate.size) return null
        val r = annualReturns(renditen, groesse, anzahl, startwert)
        if (r.isEmpty()) return null
        r.sort()
        val auswahl = auswahlMonate.fold(1.0) { a, x -> a * (1 + x) }.pow(12.0 / auswahlMonate.size) - 1
        val quantile = (0..STUFEN).map { s -> r[Math.round(s.toDouble() / STUFEN * (r.size - 1)).toInt()] }
        val netto = nettoMonate?.takeIf { it.size == auswahlMonate.size }?.let { l -> l.fold(1.0) { a, x -> a * (1 + x) }.pow(12.0 / l.size) - 1 }
        return Verteilung(
            anzahl, groesse, startwert, renditen.size, auswahl, r.count { it < auswahl }.toDouble() / r.size, quantile,
            netto, netto?.let { n -> r.count { it < n }.toDouble() / r.size },
        )
    }
}
