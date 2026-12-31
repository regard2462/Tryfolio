package app.tryfolio.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

// Expected price range (since 5.91): price times exp(plus/minus sigma times square root of t/365) for one standard deviation.
// In about two out of three cases the price ends up in this range after t days if the fluctuation stays as it is; it
// does not predict the direction. Sigma from the implied volatility of the options, otherwise from the fluctuation of the
// last 60 trading days.
object Kursspanne {

    enum class Quelle { IMPLIZIT, HISTORISCH }

    // Limits after tage calendar days from today.
    data class Punkt(val tage: Int, val unten: Double, val oben: Double)

    data class Spanne(val kurs: Double, val sigma: Double, val quelle: Quelle, val punkte: List<Punkt>) {
        val unten: Double get() = punkte.last().unten
        val oben: Double get() = punkte.last().oben
        val tage: Int get() = punkte.last().tage
    }

    // Annual fluctuation from the last tage daily returns (logarithmic, 252 trading days per year, for
    // crypto assets 365); null with fewer than 20 returns.
    fun historicalSigma(schluss: List<Double>, tage: Int = 60, tageProJahr: Double = 252.0): Double? {
        val r = schluss.takeLast(tage + 1).zipWithNext { a, b -> if (a > 0 && b > 0) ln(b / a) else null }.filterNotNull()
        if (r.size < 20) return null
        val m = r.average()
        val v = r.sumOf { (it - m) * (it - m) } / (r.size - 1)
        return (sqrt(v) * sqrt(tageProJahr)).takeIf { it.isFinite() && it > 0 }
    }

    // Trading days per year: crypto assets trade every day, all others on about 252.
    fun tradingDaysPerYear(krypto: Boolean): Double = if (krypto) 365.0 else 252.0

    // Implied volatility if it exists at a usable level, otherwise the historical one.
    fun chooseSigma(implizit: Double?, historisch: Double?): Pair<Double, Quelle>? = when {
        implizit != null && implizit in 0.01..5.0 -> implizit to Quelle.IMPLIZIT
        historisch != null && historisch > 0 -> historisch to Quelle.HISTORISCH
        else -> null
    }

    // Range for every calendar day from 0 to tage.
    fun spreadOf(kurs: Double, sigma: Double, quelle: Quelle, tage: Int = 30): Spanne? {
        if (!(kurs > 0) || !(sigma > 0) || tage < 1) return null
        val punkte = (0..tage).map { t ->
            val s = sigma * sqrt(t / 365.0)
            Punkt(t, kurs * exp(-s), kurs * exp(s))
        }
        return Spanne(kurs, sigma, quelle, punkte)
    }
}
