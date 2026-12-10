package app.tryfolio.engine

// [0812, Punkt 14] Trendregime in sieben Stufen aus dem Kurs, den Durchschnitten der letzten 20, 50 und 200 Tage und der
// Lage von 50 zu 200 Tagen (steigend, wenn der 50er ueber dem 200er liegt). Es beschreibt die Lage, es sagt nichts voraus.
// Eigene Verzweigung: Zuerst entscheidet die Lage von 50 zu 200 Tagen, dann der Kurs gegen den 50er, 200er und 20er.
object Trendregime {

    enum class Regime { STARK_AUF, AUF, RUECKSETZER, SEITWAERTS, GEGENBEWEGUNG, AB, STARK_AB }

    const val MIN_TAGE = 200

    fun regime(kurs: Double, s20: Double, s50: Double, s200: Double): Regime {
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

    // Aus Schlusskursen (aelteste zuerst); null unter 200 Werten.
    fun aus(schluesse: List<Double>): Regime? {
        if (schluesse.size < MIN_TAGE) return null
        fun sma(n: Int) = schluesse.takeLast(n).average()
        val kurs = schluesse.last()
        if (!kurs.isFinite()) return null
        return regime(kurs, sma(20), sma(50), sma(200))
    }

    // Vorzeichen fuer die Farbe: 1 steigend, -1 fallend, 0 gemischt
    fun richtung(r: Regime): Int = when (r) {
        Regime.STARK_AUF, Regime.AUF -> 1
        Regime.STARK_AB, Regime.AB -> -1
        else -> 0
    }
}
