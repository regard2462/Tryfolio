package app.tryfolio.ui

import app.tryfolio.engine.Abhaengigkeiten.Zeile
import app.tryfolio.engine.Abhaengigkeiten.Zeilentyp
import app.tryfolio.engine.Empfindlichkeit
import app.tryfolio.i18n.S
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

// [0.84] Explanation when tapping a row of the price sensitivity. The numbers come from the calculation
// (Empfindlichkeit): weekly returns as logarithms, the market and up to three further variables in a joint
// regression. The slope therefore says how the stock moved on average in the same week when the variable moved
// and the other variables of the calculation stayed the same. Interest rates enter as a change in percentage points, all others
// as percent.
internal object EmpfErklaerung {
    // Movement of the variable (eingabe) and the movement of the stock that the slope makes of it (ausgabe), with percent sign
    class Wirkung(val eingabe: String, val ausgabe: String)

    private const val ZEHN_PROZENT = 0.10

    // Between number and percent sign there is a non-breaking space: values never wrap
    private fun fest(s: String) = s.replace(' ', ' ')

    fun wirkung(faktor: Empfindlichkeit.Faktor, steigung: Double): Wirkung {
        val betrag = abs(steigung)
        val eingabe: String
        val prozent: Double
        if (faktor.differenz) {
            eingabe = fest(S.abhErkProzentpunkt)
            prozent = (exp(betrag) - 1.0) * 100.0
        } else {
            eingabe = fest(Fmt.pct(ZEHN_PROZENT * 100.0, 0))
            prozent = (exp(betrag * ln(1.0 + ZEHN_PROZENT)) - 1.0) * 100.0
        }
        // From two percent whole numbers, below that one decimal ("etwa 4 %", "etwa 0,6 %")
        return Wirkung(eingabe, fest(Fmt.pct(prozent, if (prozent >= 2.0) 0 else 1)))
    }

    private fun faktorVon(z: Zeile): Empfindlichkeit.Faktor? = Empfindlichkeit.Faktor.entries.firstOrNull { it.name == z.schluessel }

    private fun vorzeichen(v: Double): String = (if (v >= 0) "+" else "−") + Fmt.num(abs(v), if (abs(v) < 0.1) 2 else 1)

    private fun zeitraum(z: Zeile): String = S.abhErkZeitraum(z.ganz ?: 0, z.stand?.let { monatJahr(it) }.orEmpty())

    // Title of the sheet: name of the variable with the row's statement ("Kupfer läuft mit +0,4")
    fun titel(z: Zeile): String = when (z.typ) {
        Zeilentyp.EMPF_OHNE -> S.abhEmpfOhne
        else -> {
            val a = z.aussage ?: Empfindlichkeit.Aussage.KEIN_BELEG
            val wort = if ((a == Empfindlichkeit.Aussage.LAEUFT_MIT || a == Empfindlichkeit.Aussage.LAEUFT_GEGEN) && z.zahl != null) S.abhAussage(a.name) + " " + vorzeichen(z.zahl) else S.abhAussage(a.name)
            S.abhFaktor(z.schluessel) + " " + wort
        }
    }

    // Text of the sheet. weitere: besides the market the calculation contains further confirmed variables.
    fun text(z: Zeile, weitere: Boolean): String {
        val unten = zeitraum(z) + "\n" + S.abhErkGrenze
        return when (z.typ) {
            Zeilentyp.EMPF_OHNE -> S.abhErkOhne(z.liste.joinToString(", ") { fest(S.abhFaktor(it)) }) + "\n\n" + unten
            else -> {
                val name = S.abhFaktor(z.schluessel)
                when (z.aussage) {
                    Empfindlichkeit.Aussage.LAEUFT_MIT, Empfindlichkeit.Aussage.LAEUFT_GEGEN -> {
                        val gleich = z.aussage == Empfindlichkeit.Aussage.LAEUFT_MIT
                        val f = faktorVon(z)
                        val w = wirkung(f ?: Empfindlichkeit.Faktor.MARKT, z.zahl ?: 0.0)
                        val nebenher = if (z.typ == Zeilentyp.EMPF_MARKT) (if (weitere) S.abhErkMarktWeitere else null) else S.abhErkNebenMarkt
                        listOfNotNull(S.abhErkWirkung(name, w.eingabe, w.ausgabe, gleich), nebenher, S.abhErkAnleger(name, gleich)).joinToString("\n") + "\n\n" + unten
                    }
                    Empfindlichkeit.Aussage.WECHSELT -> {
                        val h = z.haelften
                        val erste = h?.let { fest(vorzeichen(it.first)) }.orEmpty()
                        val zweite = h?.let { fest(vorzeichen(it.second)) }.orEmpty()
                        S.abhErkWechselt(name, erste, zweite) + "\n\n" + unten
                    }
                    else -> S.abhErkOhne(fest(name)) + "\n\n" + unten
                }
            }
        }
    }

    // Sheet for the header of the price sensitivity: what R² means
    fun kopfText(z: Zeile): String {
        val r2 = z.zahl2 ?: 0.0
        val anteil = Math.round(r2 * 100.0).toInt().coerceIn(0, 100)
        return S.abhErkR2(Fmt.num(r2, 2), fest(Fmt.pct(anteil.toDouble(), 0)), fest(Fmt.pct((100 - anteil).toDouble(), 0))) +
            "\n\n" + zeitraum(z) + "\n" + S.abhErkGrenze
    }
}
