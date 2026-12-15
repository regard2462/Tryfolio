package app.tryfolio.engine

// [0.90] Aktienbasierte Verguetung (SBC) im freien Cashflow. Der Cashflow-Bericht fuehrt SBC als nicht zahlungswirksamen Aufwand zurueck, die Aktionaere
// tragen sie aber ueber Verwaesserung oder Rueckkaeufe, die sie ausgleichen. Ein Wert, der den freien Cashflow ohne Abzug kapitalisiert, ueberschaetzt
// Firmen mit hoher SBC. Mohanram, White und Zhao (Review of Accounting Studies 25(3), 2020): Wer SBC ignoriert, bewertet zu hoch, Analysten mit SBC-Aufschlag
// sind unverzerrt (https://ideas.repec.org/a/spr/reaccs/v25y2020i3d10.1007_s11142-020-09541-0.html). Eine Groessenordnung nennt die Studie nicht, die App
// nennt keine.
//
// Schalter in den Einstellungen: automatisch (Vorgabe), immer, nie. Automatisch zieht SBC ab, wenn sie im letzten Jahr ueber SCHWELLE Prozent des
// operativen Cashflows liegt; ohne SBC-Angabe der Quelle (Yahoo fuehrt sie nicht bei allen) gibt es keinen Abzug.
// Handrechnung: Cashflow 1000, SBC 80 gleich 8 Prozent (ueber 5): automatisch an, freier Cashflow 700 wird 620. Bei SBC 30 (3 Prozent) bleibt er 700.
object Aktienverguetung {
    const val AUTO = 0
    const val IMMER = 1
    const val NIE = 2

    // SBC ab diesem Anteil am operativen Cashflow (Prozent) zieht der Automatikmodus sie ab (Wahl der App, Vorgabe des Auftrags)
    const val SCHWELLE = 5.0

    private fun ok(x: Double?): Double? = x?.takeIf { it.isFinite() }

    // SBC durch operativen Cashflow in Prozent; null ohne beide Werte oder bei Cashflow nicht positiv
    fun anteilAmCashflow(j: Qualitaet.Jahr): Double? {
        val s = ok(j.aktienVerguetung)?.takeIf { it >= 0.0 } ?: return null
        val cf = ok(j.cashflow)?.takeIf { it > 0.0 } ?: return null
        return s / cf * 100.0
    }

    // Soll SBC abgezogen werden? Entscheidung nach dem letzten Jahr mit SBC-Angabe
    fun abziehen(jahre: List<Qualitaet.Jahr>, modus: Int): Boolean {
        if (modus == NIE) return false
        val l = Qualitaet.einheitBereinigt(jahre).sortedBy { it.ende }.lastOrNull { ok(it.aktienVerguetung)?.let { s -> s > 0.0 } == true } ?: return false
        if (modus == IMMER) return true
        return (anteilAmCashflow(l) ?: return false) > SCHWELLE
    }

    // Abzug dieses Jahres (positiv), 0 ohne Abzug
    fun abzug(j: Qualitaet.Jahr, abziehen: Boolean): Double =
        if (abziehen) ok(j.aktienVerguetung)?.takeIf { it > 0.0 } ?: 0.0 else 0.0
}
