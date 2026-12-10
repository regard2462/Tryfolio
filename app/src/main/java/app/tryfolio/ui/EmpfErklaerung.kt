package app.tryfolio.ui

import app.tryfolio.engine.Abhaengigkeiten.Zeile
import app.tryfolio.engine.Abhaengigkeiten.Zeilentyp
import app.tryfolio.engine.Empfindlichkeit
import app.tryfolio.i18n.S
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

// [0.84] Erklaerung beim Antippen einer Zeile der Kursempfindlichkeit. Die Zahlen kommen aus der Rechnung
// (Empfindlichkeit): Wochenrenditen als Logarithmen, der Markt und bis zu drei weitere Groessen in einer gemeinsamen
// Regression. Die Steigung sagt daher, wie sich die Aktie in derselben Woche im Schnitt bewegte, wenn die Groesse sich bewegte
// und die anderen Groessen der Rechnung gleich blieben. Zinsen gehen als Aenderung in Prozentpunkten ein, alle anderen
// als Prozent.
internal object EmpfErklaerung {
    // Bewegung der Groesse (eingabe) und die Bewegung der Aktie, die die Steigung daraus macht (ausgabe), mit Prozentzeichen
    class Wirkung(val eingabe: String, val ausgabe: String)

    private const val ZEHN_PROZENT = 0.10

    // Zwischen Zahl und Prozentzeichen steht ein geschuetztes Leerzeichen: Werte brechen nie um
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
        // Ab zwei Prozent ganze Zahlen, darunter eine Nachkommastelle ("etwa 4 %", "etwa 0,6 %")
        return Wirkung(eingabe, fest(Fmt.pct(prozent, if (prozent >= 2.0) 0 else 1)))
    }

    private fun faktorVon(z: Zeile): Empfindlichkeit.Faktor? = Empfindlichkeit.Faktor.entries.firstOrNull { it.name == z.schluessel }

    private fun vorzeichen(v: Double): String = (if (v >= 0) "+" else "−") + Fmt.num(abs(v), if (abs(v) < 0.1) 2 else 1)

    private fun zeitraum(z: Zeile): String = S.abhErkZeitraum(z.ganz ?: 0, z.stand?.let { monatJahr(it) }.orEmpty())

    // Titel des Blatts: Name der Groesse mit der Aussage der Zeile ("Kupfer läuft mit +0,4")
    fun titel(z: Zeile): String = when (z.typ) {
        Zeilentyp.EMPF_OHNE -> S.abhEmpfOhne
        else -> {
            val a = z.aussage ?: Empfindlichkeit.Aussage.KEIN_BELEG
            val wort = if ((a == Empfindlichkeit.Aussage.LAEUFT_MIT || a == Empfindlichkeit.Aussage.LAEUFT_GEGEN) && z.zahl != null) S.abhAussage(a.name) + " " + vorzeichen(z.zahl) else S.abhAussage(a.name)
            S.abhFaktor(z.schluessel) + " " + wort
        }
    }

    // Text des Blatts. weitere: Die Rechnung enthaelt neben dem Markt weitere belegte Groessen.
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

    // Blatt zum Kopf der Kursempfindlichkeit: was R² heisst
    fun kopfText(z: Zeile): String {
        val r2 = z.zahl2 ?: 0.0
        val anteil = Math.round(r2 * 100.0).toInt().coerceIn(0, 100)
        return S.abhErkR2(Fmt.num(r2, 2), fest(Fmt.pct(anteil.toDouble(), 0)), fest(Fmt.pct((100 - anteil).toDouble(), 0))) +
            "\n\n" + zeitraum(z) + "\n" + S.abhErkGrenze
    }
}
