package app.tryfolio.engine

import kotlin.math.abs

// Alarm auf eine ungewoehnliche Tagesbewegung: der Kurs liegt mindestens prozent Prozent und mindestens sigma mal ueber der
// ueblichen Tagesschwankung des Werts. Die uebliche Schwankung rechnet ChartEreignisse.streuung (Tagesveraenderungen der
// bis zu 60 Schlusskurse davor, mindestens 20), dieselbe Rechnung wie der Sprung-Erklaerer im Chart. Reine Rechnung ohne Abruf.
object SigmaAlarm {

    // Voreinstellungen der Schwellen (Prozent, Vielfaches der ueblichen Schwankung); fuer die Einzelwert-Glocke und das Radar.
    enum class Stufe(val prozent: Double, val sigma: Double) {
        RUHIG(5.0, 2.5), AUSGEWOGEN(3.0, 2.0), AKTIV(2.0, 1.5);

        companion object {
            fun von(prozent: Double, sigma: Double): Stufe? =
                values().firstOrNull { abs(it.prozent - prozent) < 1e-9 && abs(it.sigma - sigma) < 1e-9 }
        }
    }

    const val FENSTER = ChartEreignisse.FENSTER
    const val MIN_HISTORIE = ChartEreignisse.MIN_HISTORIE
    const val TREFFER_TAGE = 250

    // Wahl der Abkuehlzeit in Minuten; 0 = einmal je Handelstag
    val ABKUEHL_STUFEN = listOf(0, 60, 120, 240)

    // Tagesveraenderungen als Anteil (0,02 = 2 %) aus Schlusskursen, aelteste zuerst; ungueltige Tage als NaN.
    fun veraenderungen(schluesse: List<Double>): DoubleArray = DoubleArray(schluesse.size) { i ->
        if (i == 0 || schluesse[i - 1] <= 0.0 || schluesse[i] <= 0.0) Double.NaN else schluesse[i] / schluesse[i - 1] - 1.0
    }

    // Uebliche Tagesschwankung nach den abgeschlossenen Schlusskursen (ohne den heutigen); null ohne genug Verlauf oder
    // bei einem Wert ohne Bewegung.
    fun streuung(schluesse: List<Double>): Double? {
        val r = veraenderungen(schluesse)
        return streuungVor(r, r.size)
    }

    // Schwankung der Veraenderungen vor Index bis (hoechstens FENSTER, ohne die ungueltigen)
    private fun streuungVor(r: DoubleArray, bis: Int): Double? {
        val davor = (maxOf(1, bis - FENSTER) until bis).map { r[it] }.filter { !it.isNaN() }
        if (davor.size < MIN_HISTORIE) return null
        return ChartEreignisse.streuung(davor).takeIf { it > 0.0 }
    }

    // Ob die Bewegung (Prozent, mit Vorzeichen) beide Schwellen erreicht.
    fun ausgeloest(aenderungPct: Double, streuung: Double?, prozent: Double, sigma: Double): Boolean =
        streuung != null && streuung > 0.0 && abs(aenderungPct) >= prozent && abs(aenderungPct) / 100.0 >= sigma * streuung

    // Wie viele ueblichen Tagesschwankungen die Bewegung (Prozent) misst.
    fun vielfaches(aenderungPct: Double, streuung: Double): Double = abs(aenderungPct) / 100.0 / streuung

    class Treffer(val anzahl: Int, val tage: Int)

    // Wie oft die Schwellen in den letzten tage Handelstagen erreicht waren (nach Schlusskursen). sigma null = nur die
    // Prozentschwelle (Tagesbewegung); mit sigma zaehlt ein Tag nur, wenn davor genug Verlauf fuer die Schwankung lag.
    fun treffer(schluesse: List<Double>, prozent: Double, sigma: Double?, tage: Int = TREFFER_TAGE): Treffer {
        val r = veraenderungen(schluesse)
        var anzahl = 0
        var geprueft = 0
        for (j in maxOf(1, r.size - tage) until r.size) {
            if (r[j].isNaN()) continue
            val s = if (sigma == null) null else (streuungVor(r, j) ?: continue)
            geprueft++
            val pct = r[j] * 100.0
            if (sigma == null) { if (abs(pct) >= prozent) anzahl++ } else if (ausgeloest(pct, s, prozent, sigma)) anzahl++
        }
        return Treffer(anzahl, geprueft)
    }

    // Ob ein Tagesalarm jetzt erneut melden darf. Neuer Handelstag: immer. Am selben Tag nur mit Abkuehlzeit: sie muss um sein
    // und die Bewegung seit der letzten Meldung um mindestens die halbe Schwelle gewachsen oder gefallen sein.
    fun wiederholungFaellig(
        abkuehlMin: Int, letzteMeldung: Long, gemeldetAm: Long, heute: Long, jetzt: Long,
        letzterWert: Double?, neuerWert: Double, schwelle: Double,
    ): Boolean {
        if (gemeldetAm != heute) return true
        if (abkuehlMin <= 0 || jetzt - letzteMeldung < abkuehlMin * 60_000L) return false
        val letzter = letzterWert ?: return true
        return abs(neuerWert - letzter) >= schwelle / 2.0
    }
}
