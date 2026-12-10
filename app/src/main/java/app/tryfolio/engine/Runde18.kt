package app.tryfolio.engine

import kotlin.math.abs

// Runde 18: Plausibilitaet von Kennzahlen der Quelle gegen die Abschluesse, die daneben stehen (3712). Eine Zahl, die der Rechnung aus den
// angezeigten Betraegen deutlich widerspricht, bleibt weg, statt neben ihnen zu stehen. Reine Rechnung.
object Runde18 {
    // Erlaubte Abweichung einer Marge von der aus Umsatz und Betrag gerechneten, in Prozentpunkten
    const val MARGE_TOLERANZ = 4.0

    // Aktienzahl der Quelle gegen Boersenwert durch Kurs: hoechstens dieser Faktor Abstand
    const val AKTIEN_FAKTOR = 1.25

    // angegeben in Prozent; betrag und umsatz aus demselben Zeitraum. Ohne Umsatz oder Betrag gilt die Marge als brauchbar.
    fun margeOk(angegeben: Double, betrag: Double?, umsatz: Double?): Boolean {
        if (betrag == null || umsatz == null || !(umsatz > 0.0) || !betrag.isFinite()) return true
        return abs(angegeben - betrag / umsatz * 100.0) <= MARGE_TOLERANZ
    }

    // EBITDA liegt nie ueber dem Bruttogewinn (Betriebsgewinn plus Abschreibungen, die Betriebskosten sind groesser als die Abschreibungen)
    // und nie ueber dem Umsatz. Ohne Umsatz gilt es als brauchbar.
    fun ebitdaOk(ebitda: Double, umsatz: Double?, bruttogewinn: Double?): Boolean {
        if (!ebitda.isFinite()) return false
        if (umsatz != null && umsatz > 0.0 && ebitda > umsatz) return false
        if (bruttogewinn != null && bruttogewinn > 0.0 && ebitda > bruttogewinn * 1.02) return false
        return true
    }

    // boersenwert und kurs in derselben Waehrung; fehlt eine Angabe, gilt die Aktienzahl als brauchbar
    fun aktienOk(aktien: Double, boersenwert: Double?, kurs: Double?): Boolean {
        if (boersenwert == null || kurs == null || !(boersenwert > 0.0) || !(kurs > 0.0) || !(aktien > 0.0)) return true
        val q = aktien / (boersenwert / kurs)
        return q in (1.0 / AKTIEN_FAKTOR)..AKTIEN_FAKTOR
    }

    // Freier Cashflow eines Jahres: der Wert der Quelle, sonst operativer Cashflow minus Investitionen. Eine Rechnung fuer Block und Jahrestabelle (3702).
    fun freierCashflow(freier: Double?, operativ: Double?, investitionen: Double?): Double? =
        freier?.takeIf { it.isFinite() } ?: operativ?.let { c -> investitionen?.let { k -> c - abs(k) } }?.takeIf { it.isFinite() }
}
