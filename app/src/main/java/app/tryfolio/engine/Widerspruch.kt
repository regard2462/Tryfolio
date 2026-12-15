package app.tryfolio.engine

import app.tryfolio.engine.Bewertungsblick.Ampel
import kotlin.math.abs
import kotlin.math.pow

// Widersprueche auf der Wertpapierseite einer Aktie (0.81): Wo Kennzahlen auseinanderlaufen, sagt die Seite den Grund.
// Reine Rechnung ohne Netz, die Texte stehen in i18n/Widerspruch081Texte.kt.
//  - Sondersituation: Verlust oder Einbruch des letzten Jahresgewinns nach Gewinnjahren, auch durch hohe Abschreibungen.
//    Kennzahlen zum letzten Jahr (Gewinn, Piotroski, Wachstum) sehen den Einbruch, Mehrjahreswerte nicht.
//  - Wachstum in zwei Lesarten: ein einzelnes Ausreisserjahr verzerrt das Wachstum pro Jahr, dann stehen beide Zahlen da.
//  - Urteil der Finanzen-Zeile mit genanntem Grund; ein Ausreisserjahr allein setzt kein rotes Kreuz.
//  - Bilanz-Zeile: nennt, welche Messung sie traegt (Piotroski, Altman, Schulden), mit denselben Stufen wie die Karte darunter.
object Widerspruch {

    // ------------------------------------------------------------------ Sondersituation

    // Mindestens so viele Gewinnjahre vor dem letzten Jahr, hoechstens so viele Vorjahre im Vergleich.
    const val MIN_GEWINNJAHRE = 2
    const val MAX_VORJAHRE = 4

    // Der letzte Jahresgewinn liegt unter diesem Anteil des Medians der Gewinnjahre davor: Einbruch.
    const val EINBRUCH_ANTEIL = 0.5

    // Abschreibungen im letzten Jahr mindestens so hoch wie das Doppelte des Schnitts davor und mindestens so hoch
    // wie dieser Anteil der Bilanzsumme: grosser Einmalposten.
    const val ABSCHREIBUNG_FAKTOR = 2.0
    const val ABSCHREIBUNG_BILANZ = 0.02

    enum class Art { VERLUSTJAHR, EINBRUCH, EINMALPOSTEN }

    // letzter: Jahresgewinn des letzten Jahres, median: Median der Gewinnjahre davor, unterMedian: wie weit der letzte
    // Gewinn unter dem Median liegt (Anteil, 0,62 = 62 Prozent; ueber 1 bei Verlust). abschreibungen: hohe
    // Abschreibungen im letzten Jahr, betriebsgewinn: Verlust trotz positivem Betriebsergebnis (Sonderposten darunter).
    class Sonder(
        val arten: Set<Art>, val jahr: Int, val letzter: Double, val median: Double, val unterMedian: Double,
        val abschreibungen: Boolean, val betriebsgewinn: Boolean,
        // Zahl der Vorjahre, aus denen der Median stammt (hoechstens MAX_VORJAHRE)
        val vorjahre: Int = 0,
    ) {
        val verlust: Boolean get() = Art.VERLUSTJAHR in arten
    }

    private fun zahl(v: Double?): Double? = v?.takeIf { it.isFinite() }

    private fun median(l: List<Double>): Double {
        val s = l.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    fun jahrVon(j: Qualitaet.Jahr): Int = j.ende.take(4).toIntOrNull() ?: 0

    // Sondersituation des letzten Jahres; null ohne Gewinnjahre davor oder bei normalem Jahr.
    fun sondersituation(jahre: List<Qualitaet.Jahr>): Sonder? {
        val mit = jahre.sortedBy { it.ende }.filter { zahl(it.nettogewinn) != null }.takeLast(MAX_VORJAHRE + 1)
        if (mit.size < MIN_GEWINNJAHRE + 1) return null
        val letztes = mit.last()
        val vor = mit.dropLast(1)
        val gewinne = vor.mapNotNull { zahl(it.nettogewinn) }.filter { it > 0 }
        if (gewinne.size < MIN_GEWINNJAHRE || gewinne.size * 2 <= vor.size) return null
        val med = median(gewinne)
        val l = zahl(letztes.nettogewinn) ?: return null
        val arten = LinkedHashSet<Art>()
        if (l < 0) arten.add(Art.VERLUSTJAHR)
        else if (l < EINBRUCH_ANTEIL * med) arten.add(Art.EINBRUCH)
        // Grosser Einmalposten: Abschreibungen springen, oder das Betriebsergebnis ist positiv und das Jahr trotzdem im Minus
        val schnittAbschr = vor.mapNotNull { zahl(it.abschreibungen)?.takeIf { a -> a > 0 } }.let { if (it.isEmpty()) null else it.average() }
        val abschr = zahl(letztes.abschreibungen)
        val bilanz = zahl(letztes.bilanzsumme)?.takeIf { it > 0 }
        val sprung = schnittAbschr != null && abschr != null && abschr >= ABSCHREIBUNG_FAKTOR * schnittAbschr &&
            (bilanz == null || abschr >= ABSCHREIBUNG_BILANZ * bilanz)
        val betrieb = l < 0 && (zahl(letztes.ebit) ?: 0.0) > 0
        if ((sprung && l < med) || betrieb) arten.add(Art.EINMALPOSTEN)
        if (arten.isEmpty()) return null
        return Sonder(arten, jahrVon(letztes), l, med, (1.0 - l / med), sprung && l < med, betrieb, vor.size)
    }

    // ------------------------------------------------------------------ Wachstum in zwei Lesarten

    // Ein Jahr weicht vom Median der Reihe um mehr als diesen Anteil des Medians ab: Ausreisser.
    const val AUSREISSER_ABWEICHUNG = 1.0
    const val LESART_MIN_JAHRE = 4
    const val LESART_MAX_JAHRE = 6

    // jahr: das Ausreisserjahr, median: Median der Reihe ohne dieses Jahr. mit und ohne: Wachstum pro Jahr in Prozent
    // aus erstem und letztem Gewinn der ganzen Reihe bzw. der Reihe ohne das Ausreisserjahr; null, wo Anfang oder Ende
    // nicht positiv sind.
    class Lesarten(val jahr: Int, val medianOhne: Double, val mit: Double?, val ohne: Double?) {
        // Liegt das Ausreisserjahr zwischen erstem und letztem Jahr, haben beide Reihen denselben Anfang und dasselbe Ende:
        // das Wachstum pro Jahr aus Anfang und Ende ist dann gleich, zwei Zahlen waeren eine Scheinaussage.
        val gleich: Boolean get() = mit != null && ohne != null && abs(mit - ohne) < 0.05
    }

    private fun jahresRate(punkte: List<Pair<Int, Double>>): Double? {
        if (punkte.size < 2) return null
        val (j0, a) = punkte.first()
        val (j1, b) = punkte.last()
        val n = j1 - j0
        if (n < 1 || !(a > 0) || !(b > 0)) return null
        return ((b / a).pow(1.0 / n) - 1.0) * 100.0
    }

    // Beide Lesarten, wenn genau ein Jahr der letzten Jahre Ausreisser ist; sonst null (dann zaehlt das gewohnte Wachstum).
    fun lesarten(jahre: List<Qualitaet.Jahr>): Lesarten? {
        val reihe = jahre.sortedBy { it.ende }.mapNotNull { j -> zahl(j.nettogewinn)?.let { jahrVon(j) to it } }.takeLast(LESART_MAX_JAHRE)
        if (reihe.size < LESART_MIN_JAHRE) return null
        val med = median(reihe.map { it.second })
        if (!(med > 0)) return null
        val aus = reihe.filter { abs(it.second - med) > AUSREISSER_ABWEICHUNG * med }
        if (aus.size != 1) return null
        val ohne = reihe.filter { it !== aus[0] }
        return Lesarten(aus[0].first, median(ohne.map { it.second }), jahresRate(reihe), jahresRate(ohne))
    }

    // ------------------------------------------------------------------ Saetze im Ueberblick der Einschaetzungen

    // Eine Einstufung der Modelle ohne Vorbehalt braucht mindestens so viele Modelle mit Wert; ein Analystenkonsens mindestens
    // so viele Analysten. Darunter steht der Hinweis auf die duenne Datenbasis.
    const val MIN_MODELLE_URTEIL = Bewertungsmodelle.SPANNE_MIN_MODELLE
    const val MIN_ANALYSTEN = 3

    // Erholung (Turnaround): das vorletzte Jahr lag im Verlust, das letzte im Gewinn. Gibt das Verlustjahr zurueck.
    fun erholung(jahre: List<Qualitaet.Jahr>): Int? {
        val mit = jahre.sortedBy { it.ende }.filter { zahl(it.nettogewinn) != null }
        if (mit.size < 2) return null
        val letzt = zahl(mit.last().nettogewinn) ?: return null
        val davor = zahl(mit[mit.size - 2].nettogewinn) ?: return null
        return if (davor < 0 && letzt > 0) jahrVon(mit[mit.size - 2]) else null
    }

    enum class Zusatz { ERHOLUNG, AUSREISSER }

    // zusatz und jahr: Sondersatz ausser Einbruch und Verlust des letzten Jahres (die hat Sonder); keineModelleVerlust: Verlustfirma
    // ohne Modelle; duennModelle und duennAnalysten: Zahl, wo sie unter der Mindestzahl liegt.
    class Hinweise(
        val zusatz: Zusatz?, val jahr: Int, val keineModelleVerlust: Boolean, val duennModelle: Int?, val duennAnalysten: Int?,
    ) {
        val leer: Boolean get() = zusatz == null && !keineModelleVerlust && duennModelle == null && duennAnalysten == null
    }

    // Welche Saetze der Block „Einschaetzungen im Ueberblick“ ausser dem Sondersatz zeigt, damit er etwas sagt und nur dort, wo es
    // etwas zu sagen gibt: ohne Sondersituation, Ausreisser, Verlust ohne Modelle und duenne Basis steht nichts.
    // modelle: Zahl der Modelle mit Wert, null ohne Modellzeile; analysten: Zahl der Analysten der Zeile (0 ohne Zeile).
    fun hinweise(sonder: Sonder?, lesarten: Lesarten?, jahre: List<Qualitaet.Jahr>?, modelle: Int?, analysten: Int, verlust: Boolean): Hinweise {
        var zusatz: Zusatz? = null
        var jahr = 0
        if (sonder == null && jahre != null) {
            val e = erholung(jahre)
            if (e != null) { zusatz = Zusatz.ERHOLUNG; jahr = e }
            else if (lesarten != null) { zusatz = Zusatz.AUSREISSER; jahr = lesarten.jahr }
        }
        return Hinweise(
            zusatz, jahr, modelle == null && verlust,
            modelle?.takeIf { it < MIN_MODELLE_URTEIL }, analysten.takeIf { it in 1 until MIN_ANALYSTEN },
        )
    }

    // Der Standardsatz zu Modellen und Analysten steht nur, wo eine Sondersituation, ein Ausreisser oder eine Erholung vorliegt
    fun modAnSatz(sonder: Sonder?, hinweise: Hinweise): Boolean = sonder != null || hinweise.zusatz != null

    // ------------------------------------------------------------------ Urteil der Finanzen-Zeile mit Grund

    // Ein Jahreswert, der in den Daten fehlt, kommt als 0,0 an (nie als null). Netto-Gewinn und Umsatz sind in der Praxis
    // nie genau 0: 0,0 heisst fehlend, dann gibt es keine Veraenderung und keine Aussage ueber den Gewinn.
    fun jahreswert(v: Double?): Double? = v?.takeIf { it.isFinite() && it != 0.0 }

    // Beide Jahre im Verlust: ein Verlust, der kleiner oder groesser wurde. Die Prozentzahl bezieht sich auf den Betrag des
    // Vorjahres (von -4,75 auf -3,65 Mrd. sind +23 %), gelesen als Gewinnwachstum wuerde sie taeuschen.
    enum class VerlustLage { KEINE, KLEINER, GROESSER }

    fun verlustLage(jetzt: Double?, vorher: Double?): VerlustLage = when {
        jetzt == null || vorher == null || jetzt >= 0.0 || vorher >= 0.0 -> VerlustLage.KEINE
        jetzt > vorher -> VerlustLage.KLEINER
        jetzt < vorher -> VerlustLage.GROESSER
        else -> VerlustLage.KEINE
    }

    enum class Grund { UMSATZ_FAELLT, UMSATZ_FLACH, VERLUST, GEWINN_FAELLT, GEWINN_MINUS, AUSREISSER, VERLUST_BLEIBT }

    class Urteil(val ampel: Ampel?, val gruende: List<Grund>)

    // Umsatz und Gewinn in Prozent zum Vorjahr; gewinnLetzt und gewinnVorjahr in Betraegen (fuer Verlust). sonder: das
    // letzte Jahr ist eine Sondersituation (Sondersituation). Ist der Gewinn der einzige Grund fuer Rot und ein
    // Ausreisserjahr, steht Gelb mit dem Grund AUSREISSER statt dem roten Kreuz. Jede Ampel ausser Gruen nennt ihren Grund.
    fun urteil(umsatz: Double?, gewinn: Double?, gewinnLetzt: Double?, gewinnVorjahr: Double?, sonder: Boolean): Urteil? {
        val basis = Bewertungsblick.wachstum(umsatz, gewinn) ?: return null
        val verlust = gewinnLetzt != null && gewinnLetzt < 0 && gewinnVorjahr != null && gewinnVorjahr > 0
        val umsatzFaellt = umsatz != null && umsatz < -3.0
        val gewinnFaellt = (gewinn != null && gewinn < -15.0) || verlust
        val gruende = ArrayList<Grund>()
        when (basis) {
            Ampel.ROT -> {
                if (umsatzFaellt) gruende.add(Grund.UMSATZ_FAELLT)
                if (verlust) gruende.add(Grund.VERLUST) else if (gewinnFaellt) gruende.add(Grund.GEWINN_FAELLT)
            }
            Ampel.GELB -> {
                if (umsatz != null && umsatz <= 3.0) gruende.add(Grund.UMSATZ_FLACH)
                if (gewinn != null && gewinn < 0.0) gruende.add(Grund.GEWINN_MINUS)
            }
            Ampel.GRUEN -> {}
        }
        if (basis == Ampel.ROT && sonder && gewinnFaellt && !umsatzFaellt) return Urteil(Ampel.GELB, listOf(Grund.AUSREISSER))
        // [0.81] Weiter Verlust im Geschaeftsjahr: hoechstens Gelb, auch wenn der Verlust schrumpft und der Umsatz waechst
        if (basis == Ampel.GRUEN && gewinnLetzt != null && gewinnLetzt < 0) return Urteil(Ampel.GELB, listOf(Grund.VERLUST_BLEIBT))
        return Urteil(basis, gruende)
    }

    // ------------------------------------------------------------------ Bilanz-Zeile aus Piotroski, Altman, Schulden

    enum class Treiber(val gut: Boolean?) {
        PIOTROSKI_STARK(true), PIOTROSKI_MITTEL(null), PIOTROSKI_SCHWACH(false),
        ALTMAN_SICHER(true), ALTMAN_GRAU(null), ALTMAN_GEFAEHRDET(false), SCHULDEN_KRITISCH(false),
    }

    class BilanzLage(val ampel: Ampel, val treiber: List<Treiber>)

    // Dieselbe Logik wie Bewertungsblick.bilanz (Piotroski und Altman) und Stabilitaet.seitenAmpel (Schulden), dazu die
    // Messungen, die in der Zeile stehen. Eine rote Ampel hat mindestens einen schlechten Treiber, eine gruene keinen.
    fun bilanzLage(f: Qualitaet.Piotroski?, z: Qualitaet.Altman?, schuldenKritisch: Boolean): BilanzLage? {
        val b = Bewertungsblick.bilanz(f, z) ?: return null
        val ampel = if (b.ampel == Ampel.GRUEN && schuldenKritisch) Ampel.GELB else b.ampel
        val t = ArrayList<Treiber>()
        f?.let { Qualitaet.stufe(it) }?.let {
            t.add(when (it) { Qualitaet.Stufe.STARK -> Treiber.PIOTROSKI_STARK; Qualitaet.Stufe.MITTEL -> Treiber.PIOTROSKI_MITTEL; Qualitaet.Stufe.SCHWACH -> Treiber.PIOTROSKI_SCHWACH })
        }
        z?.let {
            t.add(when (it.zone) { Qualitaet.Zone.SICHER -> Treiber.ALTMAN_SICHER; Qualitaet.Zone.GRAU -> Treiber.ALTMAN_GRAU; Qualitaet.Zone.GEFAEHRDET -> Treiber.ALTMAN_GEFAEHRDET })
        }
        if (schuldenKritisch) t.add(Treiber.SCHULDEN_KRITISCH)
        return BilanzLage(ampel, t)
    }

    // ------------------------------------------------------------------ Altman je Branche

    // Ob fuer die Branche ein Altman-Z gerechnet wird, und welche Fassung: Hersteller (Industrie) mit der Fassung von
    // 1968, alle anderen mit Z'' (ohne Umsatz, Buchwert statt Boersenwert). Banken, Versicherer und Finanzwerte gar nicht,
    // Immobilien ebenfalls nicht.
    enum class AltmanGeltung { INDUSTRIE, NICHT_INDUSTRIE, NICHT_ANWENDBAR }

    fun altmanGeltung(sektor: String, branche: String): AltmanGeltung = when (Qualitaet.fassung(sektor, branche)) {
        Qualitaet.Fassung.HERSTELLER -> AltmanGeltung.INDUSTRIE
        Qualitaet.Fassung.ANDERE -> AltmanGeltung.NICHT_INDUSTRIE
        null -> AltmanGeltung.NICHT_ANWENDBAR
    }
}
