package app.tryfolio.engine

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

// Gompertz survival curve from the start age based on the Destatis further life expectancy e65
// (period life table: men 18.0 / women 21.1 / mixed 19.55 years from age 65).
// No external file needed: modal age m is determined from e65 and dispersion b.
object Lebensdauer {

    enum class Geschlecht { MAENNER, FRAUEN, GEMISCHT }

    const val E65_MAENNER = 18.0
    const val E65_FRAUEN = 21.1
    const val E65_GEMISCHT = 19.55
    const val STREUUNG_B = 9.5
    const val MAX_ALTER = 120

    private val modalAlter: Map<Geschlecht, Double> = Geschlecht.entries.associateWith { g ->
        calibrateModalAge(e65(g), STREUUNG_B)
    }

    fun e65(g: Geschlecht): Double = when (g) {
        Geschlecht.MAENNER -> E65_MAENNER
        Geschlecht.FRAUEN -> E65_FRAUEN
        Geschlecht.GEMISCHT -> E65_GEMISCHT
    }

    fun modalAgeOf(g: Geschlecht): Double = modalAlter.getValue(g)

    // Survival probability from `startAlter` to `zielAlter` after Gompertz:
    // S(x + t | x) = exp(-exp((x - m) / b) * (exp(t / b) - 1))
    private fun survivalWithMode(startAlter: Double, zielAlter: Double, m: Double, b: Double): Double {
        if (zielAlter <= startAlter) return 1.0
        val t = zielAlter - startAlter
        val exponent = -exp((startAlter - m) / b) * (exp(t / b) - 1.0)
        return if (exponent < -700.0) 0.0 else exp(exponent).coerceIn(0.0, 1.0)
    }

    // Numerical integration (midpoint rule, 4 steps per year) for the remaining life expectancy from `alter`
    private fun expectancyWithMode(alter: Double, m: Double, b: Double): Double {
        val schritteProJahr = 4
        val h = 1.0 / schritteProJahr
        val jahre = max(0, MAX_ALTER - alter.toInt())
        var summe = 0.0
        for (i in 0 until jahre * schritteProJahr) {
            val t = (i + 0.5) * h
            summe += survivalWithMode(alter, alter + t, m, b) * h
        }
        return summe
    }

    private fun calibrateModalAge(zielE65: Double, b: Double): Double {
        var lo = 65.0
        var hi = 115.0
        repeat(50) {
            val mid = (lo + hi) / 2.0
            if (expectancyWithMode(65.0, mid, b) < zielE65) lo = mid else hi = mid
        }
        return (lo + hi) / 2.0
    }

    // Probability of reaching `zielAlter` starting from `startAlter`
    fun survivalProbability(startAlter: Int, zielAlter: Int, geschlecht: Geschlecht): Double =
        survivalWithMode(startAlter.toDouble(), zielAlter.toDouble(), modalAgeOf(geschlecht), STREUUNG_B)

    // Probability of dying in year `jahrIndex` (from 0, i.e. between startAlter + jahrIndex and startAlter + jahrIndex + 1),
    // conditional on being alive at `startAlter`
    fun deathProbabilityInYear(startAlter: Int, jahrIndex: Int, geschlecht: Geschlecht): Double {
        if (jahrIndex < 0) return 0.0
        val s0 = survivalProbability(startAlter, startAlter + jahrIndex, geschlecht)
        val s1 = survivalProbability(startAlter, startAlter + jahrIndex + 1, geschlecht)
        return max(0.0, s0 - s1)
    }

    // Remaining life expectancy from `alter` in years
    fun remainingLifeExpectancy(alter: Int, geschlecht: Geschlecht): Double =
        expectancyWithMode(alter.toDouble(), modalAgeOf(geschlecht), STREUUNG_B)

    // Success rate weighted by probability of death:
    // reichtJeJahr[k] is the share of paths in which the money lasts at least until the end of year k + 1.
    // Whoever dies in year k only needs the money to last until year k + 1; whoever lives beyond the end of planning
    // is weighted with the final value reichtJeJahr.last().
    fun mortalityWeightedRate(reichtJeJahr: DoubleArray, startAlter: Int, geschlecht: Geschlecht): Double {
        if (reichtJeJahr.isEmpty()) return 0.0
        val n = reichtJeJahr.size
        var gewichteteSumme = 0.0
        for (k in 0 until n) {
            val d = deathProbabilityInYear(startAlter, k, geschlecht)
            gewichteteSumme += d * reichtJeJahr[k].coerceIn(0.0, 1.0)
        }
        val ueberlebtEnde = survivalProbability(startAlter, startAlter + n, geschlecht)
        gewichteteSumme += ueberlebtEnde * reichtJeJahr[n - 1].coerceIn(0.0, 1.0)
        return min(1.0, max(0.0, gewichteteSumme))
    }
}
