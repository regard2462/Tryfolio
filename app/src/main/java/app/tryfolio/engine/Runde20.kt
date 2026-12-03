package app.tryfolio.engine

import kotlin.math.abs

// Runde 20: Regeln, die zur Anzeigezeit gelten, auch fuer gemerkte Profile. Reine Rechnung, ohne Netz testbar.
object Runde20 {

    // ------------------------------------------------------------ Urteil (Michelin 1802, 3801)

    // Ein Modellmedian ausserhalb dieser Faktoren gegen den Kurs gilt bei fehlenden Kennzahlen als Zeichen falscher Eingaben
    const val MEDIAN_OBEN = 1.8
    const val MEDIAN_UNTEN = 0.45

    // Fehlt der Gewinn je Aktie, der Boersenwert oder das KGV, fehlen der Seite die Kennzahlen, an denen sich ein Modellwert messen laesst
    fun kennzahlenFehlen(eps: Double, boersenwert: Double?, kgv: Double?, gesperrt: Boolean): Boolean =
        gesperrt || eps == 0.0 || !(boersenwert != null && boersenwert > 0.0) || !(kgv != null && kgv > 0.0)

    // Der Median traegt kein Urteil: bei fehlenden Kennzahlen mehr als das 1,8-Fache oder weniger als das 0,45-Fache des Kurses
    fun medianUnplausibel(median: Double, kurs: Double?, kennzahlenFehlen: Boolean): Boolean {
        if (!kennzahlenFehlen || kurs == null || !(kurs > 0.0) || !kurs.isFinite()) return false
        val q = median / kurs
        return q > MEDIAN_OBEN || q < MEDIAN_UNTEN
    }

    // ------------------------------------------------------------ Je-Aktie-Zahlen ohne Gewinn je Aktie (Michelin)

    // Zeigt die Seite keinen Gewinn je Aktie (Wert 0 = fehlt), gilt fuer Aktien kein KGV, kein Modell mit Gewinn je Aktie und kein Urteil
    fun epsFehlt(eps: Double, aktie: Boolean): Boolean = aktie && eps == 0.0

    // ------------------------------------------------------------ EBITDA (NVIDIA 3953)

    // EBITDA ueber dem Bruttogewinn ist unplausibel. Der Bruttogewinn kommt aus dem Abschluss, sonst aus Umsatz mal Bruttomarge (Prozent).
    fun ebitdaFalsch(ebitda: Double, umsatz: Double?, bruttomargeProzent: Double?, bruttogewinnAbschluss: Double?): Boolean {
        if (!ebitda.isFinite() || ebitda == 0.0) return false
        val brutto = bruttogewinnAbschluss?.takeIf { it > 0.0 }
            ?: if (umsatz != null && umsatz > 0.0 && bruttomargeProzent != null && bruttomargeProzent > 0.0) umsatz * bruttomargeProzent / 100.0 else null
        return !Runde18.ebitdaOk(ebitda, umsatz, brutto)
    }

    // ------------------------------------------------------------ Gewinn je Aktie gegen Aktienzahl (NVIDIA 3953)

    const val EPS_TOLERANZ = 0.35

    enum class EpsZeile { NORMAL, ZWOELF_MONATE, WEG }

    private fun passt(eps: Double, aktien: Double, netto: Double): Boolean {
        val s = eps * aktien
        if (!s.isFinite() || !netto.isFinite() || netto == 0.0) return false
        if ((s > 0.0) != (netto > 0.0)) return false
        return abs(s / netto - 1.0) <= EPS_TOLERANZ
    }

    // Gewinn je Aktie neben einem Nettogewinn: passt eps mal Aktienzahl (Abweichung hoechstens 35 %) zum angezeigten Nettogewinn, steht er
    // normal da. Sonst bekommt er den Zeitraum (12 Monate), wenn er zum Gewinn der letzten zwoelf Monate passt, und entfaellt anderenfalls.
    // Ohne Aktienzahl oder ohne Nettogewinn gibt es nichts zu pruefen.
    fun epsZeile(eps: Double, aktien: Double?, nettoAngezeigt: Double?, nettoZwoelf: Double?, zeitraumSchonGenannt: Boolean): EpsZeile {
        if (eps == 0.0 || aktien == null || !(aktien > 0.0) || nettoAngezeigt == null || nettoAngezeigt == 0.0) return EpsZeile.NORMAL
        if (passt(eps, aktien, nettoAngezeigt)) return EpsZeile.NORMAL
        if (!zeitraumSchonGenannt && nettoZwoelf != null && passt(eps, aktien, nettoZwoelf)) return EpsZeile.ZWOELF_MONATE
        return EpsZeile.WEG
    }

    // ------------------------------------------------------------ KGV und Nettomarge gegen die Gesamtgroessen (NVIDIA 4002)

    const val KGV_ABWEICHUNG = 0.35
    const val MARGE_ABWEICHUNG = 3.0

    // kgv, eps, aktien: gerechnete Werte, null = Wert der Quelle bleibt. marge in Prozent.
    class Abgleich(val kgv: Double?, val eps: Double?, val aktien: Double?, val marge: Double?)

    private fun pos(x: Double?): Boolean = x != null && x.isFinite() && x > 0.0

    // Weicht das gelieferte KGV um mehr als 35 % von Boersenwert durch Nettogewinn (letzte zwoelf Monate) ab, zaehlt das gerechnete KGV und der
    // Gewinn je Aktie ist Nettogewinn durch Aktienzahl. Weicht die gelieferte Nettomarge um mehr als 3 Prozentpunkte von Nettogewinn durch Umsatz
    // ab, zaehlt die gerechnete. Boersenwert und Kurs in derselben Hauptwaehrung wie der Abschluss (waehrungGleich), der Boersenwert muss zur
    // Aktienzahl der Quelle passen (sonst gilt er selbst als falsch und es wird nichts geaendert).
    fun abgleich(
        kgvGeliefert: Double?, boersenwert: Double?, kurs: Double?, aktienQuelle: Double?,
        netto: Double?, umsatz: Double?, margeGeliefert: Double?, waehrungGleich: Boolean,
    ): Abgleich {
        var kgv: Double? = null; var eps: Double? = null; var aktienNeu: Double? = null
        if (waehrungGleich && pos(kgvGeliefert) && pos(boersenwert) && pos(netto)) {
            val rechnet = boersenwert!! / netto!!
            val implizit = if (pos(kurs)) boersenwert / kurs!! else null
            val bwOk = !pos(aktienQuelle) || implizit == null || implizit / aktienQuelle!! in 0.5..2.0
            if (bwOk && abs(kgvGeliefert!! / rechnet - 1.0) > KGV_ABWEICHUNG) {
                val quelleOk = pos(aktienQuelle) && (implizit == null || Runde18.aktienOk(aktienQuelle!!, boersenwert, kurs))
                val aktien = if (quelleOk) aktienQuelle else implizit ?: aktienQuelle
                if (pos(aktien)) { kgv = rechnet; eps = netto / aktien!!; aktienNeu = aktien }
            }
        }
        var marge: Double? = null
        if (margeGeliefert != null && margeGeliefert != 0.0 && netto != null && netto.isFinite() && pos(umsatz)) {
            val rechnet = netto / umsatz!! * 100.0
            if (abs(margeGeliefert - rechnet) > MARGE_ABWEICHUNG) marge = rechnet
        }
        return Abgleich(kgv, eps, aktienNeu, marge)
    }
    // ------------------------------------------------------------ Einheit der Bilanzzahlen (SAP 4050, 4051)

    // Eine Bilanzsumme, die mehr als 500 mal unter dem Umsatz oder dem Boersenwert liegt, ist eine Einheitenverwechslung (Quelle liefert
    // Millionen oder Tausend der Berichtswaehrung). Faktor 1.000 oder 1.000.000, der die Bilanzsumme in die Naehe des Umsatzes
    // (Verhaeltnis 1/100 bis 100, sonst des Boersenwerts 1/50 bis 50) rueckt und mit dem anderen Bezug vereinbar bleibt; 1.0 = in Ordnung.
    // null = verwechselt, aber kein Faktor stellt den Abgleich her (Zeile weglassen).
    const val EINHEIT_UNPLAUSIBEL = 500.0

    fun bilanzFaktor(bilanzsumme: Double?, umsatz: Double?, boersenwert: Double?): Double? {
        val ta = bilanzsumme?.takeIf { it.isFinite() && it > 0.0 } ?: return 1.0
        val u = umsatz?.takeIf { it.isFinite() && it > 0.0 }
        val mv = boersenwert?.takeIf { it.isFinite() && it > 0.0 }
        if (u == null && mv == null) return 1.0
        val zuKlein = (u != null && ta * EINHEIT_UNPLAUSIBEL < u) || (mv != null && ta * EINHEIT_UNPLAUSIBEL < mv)
        if (!zuKlein) return 1.0
        fun nah(x: Double, ref: Double, band: Double) = x / ref in (1.0 / band)..band
        var best: Double? = null
        var bestAbstand = Double.MAX_VALUE
        for (f in doubleArrayOf(1_000.0, 1_000_000.0)) {
            val x = ta * f
            val ok = if (u != null) nah(x, u, 100.0) && (mv == null || x * EINHEIT_UNPLAUSIBEL >= mv)
            else nah(x, mv!!, 50.0)
            if (!ok) continue
            val ref = u ?: mv!!
            val abstand = abs(kotlin.math.ln(x / ref))
            if (abstand < bestAbstand) { best = f; bestAbstand = abstand }
        }
        return best
    }

    // ------------------------------------------------------------ Altman-Z ausserhalb des Moeglichen (4051)

    const val ALTMAN_MIN = -20.0
    const val ALTMAN_MAX = 50.0

    fun altmanBrauchbar(z: Double): Boolean = z.isFinite() && z >= ALTMAN_MIN && z <= ALTMAN_MAX
}
