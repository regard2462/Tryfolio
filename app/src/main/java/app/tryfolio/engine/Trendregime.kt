package app.tryfolio.engine

// [0812, item 14] Trend regime in seven levels from the price, the averages of the last 20, 50 and 200 days and the
// position of 50 to 200 days (rising if the 50 is above the 200). It describes the situation, it predicts nothing.
// Own branching: first the position of 50 to 200 days decides, then the price against the 50, 200 and 20.
object Trendregime {

    enum class Regime { STARK_AUF, AUF, RUECKSETZER, SEITWAERTS, GEGENBEWEGUNG, AB, STARK_AB }

    const val MIN_TAGE = 200

    fun regimeOf(kurs: Double, s20: Double, s50: Double, s200: Double): Regime {
        val steigend = s50 > s200
        val ueber200 = kurs > s200
        val ueber50 = kurs > s50
        val ueber20 = kurs > s20
        return if (steigend) when {
            ueber50 && ueber20 && s20 > s50 -> Regime.STARK_AUF
            ueber50 -> Regime.AUF
            ueber200 -> Regime.RUECKSETZER
            else -> Regime.SEITWAERTS
        } else when {
            ueber200 -> Regime.SEITWAERTS
            ueber50 -> Regime.GEGENBEWEGUNG
            !ueber20 && s20 < s50 -> Regime.STARK_AB
            else -> Regime.AB
        }
    }

    // From closing prices (oldest first); null below 200 values.
    fun aus(schluesse: List<Double>): Regime? {
        if (schluesse.size < MIN_TAGE) return null
        fun sma(n: Int) = schluesse.takeLast(n).average()
        val kurs = schluesse.last()
        if (!kurs.isFinite()) return null
        return regimeOf(kurs, sma(20), sma(50), sma(200))
    }

    // Sign for the colour: 1 rising, -1 falling, 0 mixed
    fun directionOf(r: Regime): Int = when (r) {
        Regime.STARK_AUF, Regime.AUF -> 1
        Regime.STARK_AB, Regime.AB -> -1
        else -> 0
    }
}
