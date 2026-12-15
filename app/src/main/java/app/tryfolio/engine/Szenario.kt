package app.tryfolio.engine

import kotlin.math.pow
import kotlin.math.sqrt

// [0812, Punkt 13] Drei Faelle (Bear, Base, Bull) zum Reverse-DCF: Gewinn je Aktie waechst jahre Jahre mit dem Fallwachstum,
// danach gilt das Ziel-KGV. Gerechnet wird ueber das KGV, damit Kurs und Gewinn in verschiedenen Waehrungen nichts stoeren.
// Die Spanne zwischen den Faellen kommt aus eigenen Daten: der Streuung des bisherigen Gewinnwachstums (Standardabweichung der
// Jahreswachstumsraten). Ohne genug Jahre gibt es keine Faelle, feste Faktoren gibt es nicht.
object Szenario {

    // wachstum in Prozent je Jahr, kursFaktor = Kurs in jahre Jahren geteilt durch Kurs heute (ohne Dividenden),
    // rendite = jaehrliche Kursrendite in Prozent
    class Fall(val wachstum: Double, val kursFaktor: Double, val rendite: Double)

    // hoechstFaktor: Hoechstkurs fuer die Wunschrendite (Base, mit Dividenden wie der Reverse-DCF) geteilt durch den Kurs heute
    class Ergebnis(val bear: Fall, val base: Fall, val bull: Fall, val spanne: Double, val hoechstFaktor: Double)

    const val MIN_RATEN = 3

    // [0.90] Grenzen der Faelle: Das Wachstum der Mitte liegt zwischen BASIS_MIN und BASIS_MAX Prozent je Jahr, die Spanne darunter und darueber hoechstens
    // SPANNE_MAX Punkte. Ein Jahr Analystenwachstum nach einem schwachen Gewinn (Nestle +65 %) oder die Streuung weniger Jahre (Toyota 38 Punkte) laufen
    // sonst zehn Jahre fort und ergeben Hoechstkurse beim 40-Fachen des Kurses.
    const val BASIS_MIN = -5.0
    const val BASIS_MAX = 15.0
    const val SPANNE_MAX = 10.0

    // Basiswachstum und Spanne in den Grenzen
    fun begrenzt(basis: Double, spanne: Double): Pair<Double, Double> = basis.coerceIn(BASIS_MIN, BASIS_MAX) to spanne.coerceIn(0.0, SPANNE_MAX)

    // Standardabweichung (Stichprobe) der Jahreswachstumsraten in Prozentpunkten aus Jahresgewinnen, aelteste zuerst. Es zaehlen nur
    // Jahre mit positivem Gewinn am Anfang und Ende der Rate. null unter MIN_RATEN Raten.
    fun spanneAusStreuung(gewinne: List<Double>): Double? {
        val raten = (1 until gewinne.size).mapNotNull { i ->
            val a = gewinne[i - 1]
            val b = gewinne[i]
            if (a > 0 && b > 0 && a.isFinite() && b.isFinite()) (b / a - 1.0) * 100.0 else null
        }
        if (raten.size < MIN_RATEN) return null
        val m = raten.average()
        return sqrt(raten.sumOf { (it - m) * (it - m) } / (raten.size - 1))
    }

    fun fall(wachstum: Double, kgv: Double, zielKgv: Double, jahre: Int): Fall {
        val g = wachstum.coerceIn(ReverseDcf.MIN_WACHSTUM, ReverseDcf.MAX_WACHSTUM)
        val faktor = (1.0 + g / 100.0).pow(jahre) * zielKgv / kgv
        val rendite = if (faktor > 0) (faktor.pow(1.0 / jahre) - 1.0) * 100.0 else -100.0
        return Fall(g, faktor, rendite)
    }

    fun rechnen(
        kgv: Double, zielKgv: Double, jahre: Int, basisWachstum: Double, spanne: Double, wunschRendite: Double, dividendenrendite: Double = 0.0,
    ): Ergebnis? {
        if (!(kgv > 0) || !(zielKgv > 0) || jahre <= 0 || !basisWachstum.isFinite() || !(spanne >= 0)) return null
        val base = fall(basisWachstum, kgv, zielKgv, jahre)
        val aus = ReverseDcf.ausschuettung(kgv, dividendenrendite)
        val hoechst = ReverseDcf.wertHeute(base.wachstum, jahre, zielKgv, wunschRendite, aus) / kgv
        return Ergebnis(fall(basisWachstum - spanne, kgv, zielKgv, jahre), base, fall(basisWachstum + spanne, kgv, zielKgv, jahre), spanne, hoechst)
    }
}
