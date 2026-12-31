package app.tryfolio.engine

import app.tryfolio.engine.Optionsanalyse.Kontrakt

// Option levels from the option chain (0.76): open interest per strike, put and call wall and an approximation
// of the gamma exposure. Gamma from Black-Scholes with the implied volatility of the contract, exposure per contract
// = open interest x gamma x price^2 x 0.01; calls count positive, puts negative. Without knowing who bought and
// who sold, it remains an approximation.
object OptionsEbenen {

    // echt and schaetz: contracts with open interest whose gamma comes from Nasdaq or is approximated from Black-Scholes
    data class Strike(
        val strike: Double, val calls: Long, val puts: Long, val gexCalls: Double, val gexPuts: Double,
        val echt: Int = 0, val schaetz: Int = 0,
    ) {
        val offen: Long get() = calls + puts
        val gexNetto: Double get() = gexCalls + gexPuts
    }

    // kumuliert: sum of the net exposure from the bottom up to the respective strike, same order as strikes.
    data class Ergebnis(
        val strikes: List<Strike>,
        val kumuliert: List<Double>,
        val callWand: Double?,
        val putWand: Double?,
        val maxPain: Double?,
        val nettoGex: Double,
        val nullpunkt: Double?,
    ) {
        // Strikes whose gamma comes entirely from Nasdaq, and strikes with at least one approximated contract
        val strikesEcht: Int get() = strikes.count { it.echt > 0 && it.schaetz == 0 }
        val strikesNaeherung: Int get() = strikes.count { it.schaetz > 0 }
    }

    private const val TAG_S = 86_400L
    private const val JAHR_S = 365.0 * TAG_S

    // Only strikes from 70 to 130 % of the price; expiries more than one day past do not count.
    // nasdaq: gamma per contract from Nasdaq (NasdaqGriechen); where missing, Black-Scholes computes it with the implied volatility.
    fun calculate(
        kurs: Double, kontrakte: List<Kontrakt>, jetztS: Long, maxPain: Double?,
        nasdaq: Map<NasdaqGriechen.Schluessel, Double> = emptyMap(),
    ): Ergebnis? {
        if (kurs <= 0) return null
        val gueltig = kontrakte.filter { it.verfall > jetztS - TAG_S && it.strike in kurs * 0.7..kurs * 1.3 }
        if (gueltig.none { it.offen > 0 }) return null
        val strikes = gueltig.map { it.strike }.distinct().sorted().map { s ->
            val am = gueltig.filter { it.strike == s }
            var echt = 0
            var schaetz = 0
            fun gex(call: Boolean) = am.filter { it.call == call && it.offen > 0 }.sumOf { k ->
                val n = nasdaq[NasdaqGriechen.keyOf(k.verfall, k.strike, k.call)]
                val g = if (n != null) { echt++; n } else if (k.iv in 0.01..5.0) {
                    schaetz++
                    val t = ((k.verfall - jetztS) / JAHR_S).coerceAtLeast(0.5 / 365.0)
                    Pricing.blackScholes(kurs, k.strike, t, k.iv, k.call).gamma
                } else 0.0
                k.offen * g * kurs * kurs * 0.01
            }
            val gc = gex(true)
            val gp = gex(false)
            Strike(s, am.filter { it.call }.sumOf { it.offen }, am.filter { !it.call }.sumOf { it.offen }, gc, -gp, echt, schaetz)
        }
        val kum = ArrayList<Double>(strikes.size)
        var summe = 0.0
        strikes.forEach { summe += it.gexNetto; kum += summe }
        val callWand = (strikes.filter { it.strike >= kurs }.ifEmpty { strikes }).maxByOrNull { it.calls }?.takeIf { it.calls > 0 }?.strike
        val putWand = (strikes.filter { it.strike <= kurs }.ifEmpty { strikes }).maxByOrNull { it.puts }?.takeIf { it.puts > 0 }?.strike
        return Ergebnis(strikes, kum, callWand, putWand, maxPain, summe, zeroCrossing(strikes.map { it.strike }, kum, kurs))
    }

    // Sign changes of the cumulative line, linear between two strikes. Changes where the line barely deviates from
    // zero (below 5 % of its largest magnitude, noise at the edges) do not count; of several the one closest to
    // the price applies (without a price the first).
    fun zeroCrossing(strikes: List<Double>, kum: List<Double>, kurs: Double? = null): Double? {
        val schwelle = (kum.maxOfOrNull { kotlin.math.abs(it) } ?: 0.0) * 0.05
        val punkte = ArrayList<Double>()
        for (i in 1 until kum.size) {
            val a = kum[i - 1]
            val b = kum[i]
            if (maxOf(kotlin.math.abs(a), kotlin.math.abs(b)) < schwelle) continue
            if (a == 0.0) punkte += strikes[i - 1]
            else if ((a < 0 && b > 0) || (a > 0 && b < 0)) punkte += strikes[i - 1] + (strikes[i] - strikes[i - 1]) * (-a / (b - a))
        }
        if (kurs == null) return punkte.firstOrNull()
        return punkte.minByOrNull { kotlin.math.abs(it - kurs) }
    }

    // The rows for the chart: at most maxZeilen strikes, those with the most open interest, ordered by
    // strike. The strike closest to the price always stays.
    fun rowsForDisplay(e: Ergebnis, kurs: Double, maxZeilen: Int = 21): List<Strike> {
        val nah = e.strikes.filter { it.strike in kurs * 0.85..kurs * 1.15 }
        if (nah.size <= maxZeilen) return nah
        val naechster = nah.minByOrNull { kotlin.math.abs(it.strike - kurs) }
        return (nah.sortedByDescending { it.offen }.take(maxZeilen - 1) + listOfNotNull(naechster)).distinct().sortedBy { it.strike }
    }
}
