package app.tryfolio.engine

import kotlin.math.roundToInt
import kotlin.math.sqrt

// Depot-Profil (0.80): sechs Achsen mit je sechs Pruefungen, gewichtet nach Depotanteil. Jede Pruefung beruht auf einer
// Rechnung, die die App schon hat (Quelle je Pruefung am Eintrag der Aufzaehlung). Reine Rechnung ohne Abruf; Laden und
// Anzeige stehen in ui/DepotProfilLader.kt und ui/DepotProfilKarte.kt.
//
// Eine Pruefung eines Werts ist erfuellt, nicht erfuellt oder nicht geprueft (fehlt in der Abbildung). Fehlende Angaben
// zaehlen nie als nicht erfuellt: Krypto hat keine Kennzahlen, Banken keinen Altman. Im Depot ist eine Pruefung erfuellt, wenn
// mindestens die Haelfte des geprueften Depotanteils sie erfuellt, und nur geprueft, wenn mindestens ein Viertel des Depots
// eine Angabe hat. Die Streuung ist eine Eigenschaft des ganzen Depots und kommt aus dem Depot-Check.
object DepotProfil {

    enum class Achse { BEWERTUNG, WACHSTUM, ENTWICKLUNG, GESUNDHEIT, EINKOMMEN, STREUUNG }

    // Die 36 Pruefungen, sechs je Achse in der Reihenfolge der Anzeige.
    enum class Pruefung(val achse: Achse) {
        // Bewertung (Levermann, FairesKgv, Bewertungsblick und ReverseDcf, Aktienfinder, Kapitalkennzahlen)
        KGV(Achse.BEWERTUNG), FAIRES_KGV(Achse.BEWERTUNG), EINGEPREIST(Achse.BEWERTUNG), PEG(Achse.BEWERTUNG),
        OWNER_RENDITE(Achse.BEWERTUNG), KURSZIEL(Achse.BEWERTUNG),
        // Wachstum (Bewertungsblick.wachstum, Levermann, ReverseDcf.bisher)
        UMSATZ(Achse.WACHSTUM), GEWINN(Achse.WACHSTUM), GEWINN_ERWARTET(Achse.WACHSTUM), UMSATZ_ERWARTET(Achse.WACHSTUM),
        REVISION(Achse.WACHSTUM), GEWINN_JAHRE(Achse.WACHSTUM),
        // Bisherige Entwicklung (Aktienkennzahlen und das Ergebnis der Position)
        RENDITE_1J(Achse.ENTWICKLUNG), RENDITE_5J(Achse.ENTWICKLUNG), RENDITE_10J(Achse.ENTWICKLUNG), RUECKGANG(Achse.ENTWICKLUNG),
        UNTER_HOCH(Achse.ENTWICKLUNG), ERGEBNIS_KAUF(Achse.ENTWICKLUNG),
        // Finanzielle Gesundheit (Qualitaet, Bewertungsblick.bankBilanz, Kapitalkennzahlen, Levermann)
        BILANZ(Achse.GESUNDHEIT), ALTMAN(Achse.GESUNDHEIT), ZINSDECKUNG(Achse.GESUNDHEIT), ROIC(Achse.GESUNDHEIT),
        EK_QUOTE(Achse.GESUNDHEIT), CASHFLOW(Achse.GESUNDHEIT),
        // Einkommen (DividendenUeberblick und das Profil der Aktie)
        ZAHLT(Achse.EINKOMMEN), DIV_RENDITE(Achse.EINKOMMEN), AUSSCHUETTUNG(Achse.EINKOMMEN), ERHOEHT(Achse.EINKOMMEN),
        WACHSTUM5(Achse.EINKOMMEN), NICHT_GEKUERZT(Achse.EINKOMMEN),
        // Streuung (DepotCheck, DepotStreuung)
        GROESSTE(Achse.STREUUNG), ANZAHL(Achse.STREUUNG), BRANCHE(Achse.STREUUNG), LAENDER(Achse.STREUUNG),
        WAEHRUNG(Achse.STREUUNG), RISIKOANTEIL(Achse.STREUUNG),
    }

    const val PRUEFUNGEN_JE_ACHSE = 6

    // Im Depot: ab diesem geprueften Anteil des Depots zaehlt eine Pruefung, und diesen Anteil davon muss sie erfuellen.
    const val MIN_GEPRUEFT = 0.25
    const val MEHRHEIT = 0.5

    // Schwellen, die die App schon an anderer Stelle nutzt, stehen dort (Levermann, Bewertungsblick, DepotCheck). Hier nur
    // die Grenzen, die es noch nicht gab.
    const val OWNER_RENDITE_MIN = 5.0         // Prozent des Boersenwerts
    const val UMSATZ_MIN = 3.0                // Prozent, wie Bewertungsblick.wachstum
    const val ZINSDECKUNG_MIN = 5.0
    const val DIVIDENDE_MIN = 2.0             // Prozent Dividendenrendite
    const val AUSSCHUETTUNG_MAX = 70.0        // Prozent des Gewinns
    const val ERHOEHT_JAHRE = 3
    const val RUECKGANG_MAX = 0.5             // Anteil, wie die tiefen Verluste im Depot-Check (50 Prozent)
    const val UNTER_HOCH_MAX_TAGE = 3 * 365L
    const val PEG_FAIR_PUNKTE = 50.0          // Aktienfinder.pegPunkte: PEG 1 ergibt 50 Punkte
    const val EFFEKTIV_LAENDER_MIN = 2.0      // wie DepotStreuung.konzentration: darunter hoch konzentriert

    // Angaben einer Position fuer die Einzelpruefungen; null heisst nicht bekannt. Prozentwerte als Prozent (5,0 = 5 %),
    // die Renditen der Kurse als Anteil (0,08 = 8 %), wie Aktienkennzahlen sie liefert.
    data class Eingabe(
        val bank: Boolean = false,
        // Bewertung
        val kgv: Double? = null, val fairAbstand: Double? = null, val eingepreist: Bewertungsblick.Ampel? = null,
        val peg: Double? = null, val ownerRendite: Double? = null, val kurszielPotenzial: Double? = null,
        // Wachstum
        val umsatzWachstum: Double? = null, val gewinnWachstum: Double? = null, val gewinnErwartet: Double? = null,
        val umsatzErwartet: Double? = null, val revision: Double? = null, val gewinnJeJahr: Double? = null,
        // Entwicklung
        val rendite1: Double? = null, val rendite5: Double? = null, val rendite10: Double? = null,
        val maxRueckgang: Double? = null, val unterHochTage: Long? = null, val ergebnisSeitKauf: Double? = null,
        // Gesundheit
        val piotroski: Qualitaet.Stufe? = null, val bankBilanz: Bewertungsblick.Ampel? = null, val altman: Qualitaet.Zone? = null,
        val zinsdeckung: Double? = null, val roic: Double? = null, val ekQuote: Double? = null, val ownerEarnings: Double? = null,
        // Einkommen: zahlt null = unbekannt; wer nichts zahlt, erfuellt die Dividendenpruefungen nicht
        val zahlt: Boolean? = null, val dividendeRendite: Double? = null, val ausschuettung: Double? = null,
        val jahreErhoeht: Int? = null, val wachstum5: Double? = null, val nichtGekuerzt: Boolean? = null,
    )

    // Einzelpruefungen einer Position ohne die Streuung. Was fehlt, steht nicht in der Abbildung.
    fun pruefungen(e: Eingabe): Map<Pruefung, Boolean> {
        val m = LinkedHashMap<Pruefung, Boolean>()
        fun s(p: Pruefung, v: Boolean?) { if (v != null) m[p] = v }

        // Bewertung
        s(Pruefung.KGV, Levermann.kgvPunkte(e.kgv)?.let { it >= 0 })
        s(Pruefung.FAIRES_KGV, FairesKgv.ampel(e.fairAbstand)?.let { it == Bewertungsblick.Ampel.GRUEN })
        s(Pruefung.EINGEPREIST, e.eingepreist?.let { it == Bewertungsblick.Ampel.GRUEN })
        s(Pruefung.PEG, e.peg?.takeIf { it > 0 && it.isFinite() }?.let { Aktienfinder.pegPunkte(it) >= PEG_FAIR_PUNKTE })
        s(Pruefung.OWNER_RENDITE, e.ownerRendite?.takeIf { it.isFinite() }?.let { it >= OWNER_RENDITE_MIN })
        s(Pruefung.KURSZIEL, e.kurszielPotenzial?.takeIf { it.isFinite() }?.let { it > 0.0 })

        // Wachstum
        s(Pruefung.UMSATZ, e.umsatzWachstum?.takeIf { it.isFinite() }?.let { it > UMSATZ_MIN })
        s(Pruefung.GEWINN, e.gewinnWachstum?.takeIf { it.isFinite() }?.let { it > 0.0 })
        s(Pruefung.GEWINN_ERWARTET, e.gewinnErwartet?.takeIf { it.isFinite() }?.let { it > Levermann.SCHWELLE })
        s(Pruefung.UMSATZ_ERWARTET, e.umsatzErwartet?.takeIf { it.isFinite() }?.let { it > UMSATZ_MIN })
        s(Pruefung.REVISION, e.revision?.takeIf { it.isFinite() }?.let { it >= -Levermann.SCHWELLE })
        s(Pruefung.GEWINN_JAHRE, e.gewinnJeJahr?.takeIf { it.isFinite() }?.let { it >= Levermann.SCHWELLE })

        // Bisherige Entwicklung
        s(Pruefung.RENDITE_1J, e.rendite1?.takeIf { it.isFinite() }?.let { it > 0.0 })
        s(Pruefung.RENDITE_5J, e.rendite5?.takeIf { it.isFinite() }?.let { it >= Bewertungsblick.RENDITE / 100.0 })
        s(Pruefung.RENDITE_10J, e.rendite10?.takeIf { it.isFinite() }?.let { it >= Bewertungsblick.RENDITE / 100.0 })
        s(Pruefung.RUECKGANG, e.maxRueckgang?.takeIf { it.isFinite() }?.let { it > -RUECKGANG_MAX })
        s(Pruefung.UNTER_HOCH, e.unterHochTage?.let { it <= UNTER_HOCH_MAX_TAGE })
        s(Pruefung.ERGEBNIS_KAUF, e.ergebnisSeitKauf?.takeIf { it.isFinite() }?.let { it > 0.0 })

        // Finanzielle Gesundheit
        s(Pruefung.BILANZ, if (e.bank) e.bankBilanz?.let { it == Bewertungsblick.Ampel.GRUEN } else e.piotroski?.let { it == Qualitaet.Stufe.STARK })
        s(Pruefung.ALTMAN, e.altman?.let { it == Qualitaet.Zone.SICHER })
        s(Pruefung.ZINSDECKUNG, e.zinsdeckung?.takeIf { it.isFinite() }?.let { it >= ZINSDECKUNG_MIN })
        s(Pruefung.ROIC, e.roic?.takeIf { it.isFinite() }?.let { it >= Bewertungsblick.RENDITE })
        s(Pruefung.EK_QUOTE, e.ekQuote?.takeIf { it.isFinite() }?.let { it > if (e.bank) Levermann.EK_QUOTE_FINANZ_GUT else Levermann.EK_QUOTE_GUT })
        s(Pruefung.CASHFLOW, e.ownerEarnings?.takeIf { it.isFinite() }?.let { it > 0.0 })

        // Einkommen
        s(Pruefung.ZAHLT, e.zahlt)
        if (e.zahlt == false) {
            // Wer nichts zahlt, hat weder Rendite noch Erhoehungen; Quote und Kuerzung lassen sich nicht pruefen
            m[Pruefung.DIV_RENDITE] = false
            m[Pruefung.ERHOEHT] = false
            m[Pruefung.WACHSTUM5] = false
        } else {
            s(Pruefung.DIV_RENDITE, e.dividendeRendite?.takeIf { it.isFinite() }?.let { it >= DIVIDENDE_MIN })
            s(Pruefung.ERHOEHT, e.jahreErhoeht?.let { it >= ERHOEHT_JAHRE })
            s(Pruefung.WACHSTUM5, e.wachstum5?.takeIf { it.isFinite() }?.let { it > 0.0 })
            s(Pruefung.AUSSCHUETTUNG, e.ausschuettung?.takeIf { it.isFinite() && it > 0 }?.let { it <= AUSSCHUETTUNG_MAX })
            s(Pruefung.NICHT_GEKUERZT, e.nichtGekuerzt)
        }
        return m
    }

    // ---------------------------------------------------------------------------------------------- Streuung des Depots

    // Ergebnis einer Pruefung fuer das ganze Depot. erfuellt: Anteil des Depots, der die Grenze einhaelt (0 bis 1). wert,
    // wert2 und name nennen die gemessene Groesse fuer die Anzeige.
    class Depotweit(
        val bestanden: Boolean, val erfuellt: Double, val wert: Double? = null, val wert2: Double? = null,
        val name: String = "", val schwach: List<Schwach> = emptyList(),
    )

    // Die sechs Pruefungen der Streuung aus den Befunden des Depot-Checks (DepotCheck.pruefen) und der effektiven
    // Laenderzahl (DepotStreuung.bilanz, null ohne Laenderdaten). Breit streuende ETFs gelten als gestreut.
    fun streuung(werte: List<DepotCheck.Wert>, befunde: List<DepotCheck.Befund>, effektiveLaender: Double?): Map<Pruefung, Depotweit> {
        val depot = werte.filter { it.wert > 0 && it.wert.isFinite() }
        val summe = depot.sumOf { it.wert }
        if (summe <= 0) return emptyMap()
        val aus = LinkedHashMap<Pruefung, Depotweit>()
        fun befund(r: DepotCheck.Regel) = befunde.firstOrNull { it.regel == r }
        fun schwach(l: List<DepotCheck.Wert>) = l.sortedByDescending { it.wert }.map { Schwach(it.name, it.symbol, it.wert / summe) }

        // Groesste Einzelposition: gut bis 10 Prozent (Stufe GUT oder HINWEIS)
        val gross = depot.filter { it.art != DepotCheck.Art.ETF && it.wert / summe > DepotCheck.POSITION_DEUTLICH }
        val g = befund(DepotCheck.Regel.GROESSTE)
        aus[Pruefung.GROESSTE] = Depotweit(
            bestanden = g == null || g.stufe == DepotCheck.Stufe.GUT || g.stufe == DepotCheck.Stufe.HINWEIS,
            erfuellt = (1.0 - gross.sumOf { it.wert } / summe).coerceIn(0.0, 1.0),
            wert = g?.anteil, name = g?.name.orEmpty(), schwach = schwach(gross),
        )

        // Zahl der Einzelaktien oder mindestens die Haelfte in ETFs
        befund(DepotCheck.Regel.ANZAHL)?.let { b ->
            val ok = b.stufe == DepotCheck.Stufe.GUT
            aus[Pruefung.ANZAHL] = Depotweit(ok, if (ok) 1.0 else 0.0, b.anzahl.toDouble(), b.anteil)
        }

        // Groesste Branche unter den Aktien, gemessen am ganzen Depot
        befund(DepotCheck.Regel.BRANCHE)?.let { b ->
            val ok = b.stufe == DepotCheck.Stufe.GUT
            val in_ = depot.filter { it.art == DepotCheck.Art.AKTIE && it.branche == b.name }
            aus[Pruefung.BRANCHE] = Depotweit(ok, if (ok) 1.0 else 0.0, b.anteil, name = b.name, schwach = if (ok) emptyList() else schwach(in_))
        }

        // Laender: effektive Laenderzahl
        effektiveLaender?.takeIf { it.isFinite() && it > 0 }?.let { eff ->
            val ok = eff >= EFFEKTIV_LAENDER_MIN
            aus[Pruefung.LAENDER] = Depotweit(ok, if (ok) 1.0 else 0.0, eff)
        }

        // Waehrung
        befund(DepotCheck.Regel.WAEHRUNG)?.let { b ->
            val ok = b.stufe == DepotCheck.Stufe.GUT
            aus[Pruefung.WAEHRUNG] = Depotweit(ok, if (ok) 1.0 else 0.0, b.anteil)
        }

        // Hebelprodukte und Krypto je hoechstens 10 Prozent
        val hebel = befund(DepotCheck.Regel.HEBEL)
        val krypto = befund(DepotCheck.Regel.KRYPTO)
        val ok = (hebel?.stufe ?: DepotCheck.Stufe.GUT) == DepotCheck.Stufe.GUT && (krypto?.stufe ?: DepotCheck.Stufe.GUT) == DepotCheck.Stufe.GUT
        val anteil = (hebel?.anteil ?: 0.0) + (krypto?.anteil ?: 0.0)
        aus[Pruefung.RISIKOANTEIL] = Depotweit(
            ok, (1.0 - anteil).coerceIn(0.0, 1.0), anteil,
            schwach = if (ok) emptyList() else schwach(depot.filter { it.art == DepotCheck.Art.DERIVAT || it.art == DepotCheck.Art.KRYPTO }),
        )
        return aus
    }

    // ---------------------------------------------------------------------------------------------- Auswertung im Depot

    // Eine Position mit ihrem Anteil am Depot (die Anteile aller Positionen ergeben zusammen 1; Positionen ohne Kennzahlen
    // stehen mit leerer Abbildung dabei, damit der geprueft-Anteil stimmt).
    class Posten(val key: String, val name: String, val symbol: String, val gewicht: Double, val ergebnis: Map<Pruefung, Boolean>)

    class Schwach(val name: String, val symbol: String, val gewicht: Double)

    // bestanden null: nicht geprueft. erfuellt und geprueft: Anteile am ganzen Depot (0 bis 1).
    class PruefErgebnis(
        val pruefung: Pruefung, val bestanden: Boolean?, val erfuellt: Double, val geprueft: Double,
        val schwach: List<Schwach>, val depot: Depotweit? = null,
    ) {
        // Anteil des geprueften Depots, der die Pruefung erfuellt; null ohne Pruefung
        val quote: Double? get() = if (geprueft > 0) (erfuellt / geprueft).coerceIn(0.0, 1.0) else null
    }

    class AchsenErgebnis(val achse: Achse, val pruefungen: List<PruefErgebnis>) {
        val punkte: Int get() = pruefungen.count { it.bestanden == true }
        val geprueftZahl: Int get() = pruefungen.count { it.bestanden != null }

        // Mittlerer geprueft-Anteil der sechs Pruefungen
        val anteilGeprueft: Double get() = if (pruefungen.isEmpty()) 0.0 else pruefungen.sumOf { it.geprueft } / pruefungen.size

        // Anteil des geprueften Depots, der die Pruefungen der Achse erfuellt; null ohne geprueftes Depot
        val anteilErfuellt: Double? get() {
            val g = pruefungen.sumOf { it.geprueft }
            return if (g > 0) (pruefungen.sumOf { it.erfuellt } / g).coerceIn(0.0, 1.0) else null
        }

        // Radius im Netz (0 bis 6): erfuellte Pruefungen auf sechs hochgerechnet, nicht gepruefte zaehlen nicht mit
        val netz: Double get() = if (geprueftZahl == 0) 0.0 else punkte * PRUEFUNGEN_JE_ACHSE.toDouble() / geprueftZahl
    }

    class Profil(val achsen: List<AchsenErgebnis>) {
        val punkte: Int get() = achsen.sumOf { it.punkte }
        val geprueftZahl: Int get() = achsen.sumOf { it.geprueftZahl }
        val moeglich: Int get() = achsen.sumOf { it.pruefungen.size }
        fun achse(a: Achse): AchsenErgebnis = achsen.first { it.achse == a }
    }

    // Wertet alle Pruefungen aus. depotweit: Ergebnisse, die das ganze Depot betreffen (streuung). Fehlt eine Pruefung dort
    // und bei allen Positionen, ist sie nicht geprueft.
    fun auswerten(posten: List<Posten>, depotweit: Map<Pruefung, Depotweit> = emptyMap()): Profil {
        val gesamt = posten.sumOf { it.gewicht.coerceAtLeast(0.0) }
        val achsen = Achse.entries.map { a ->
            AchsenErgebnis(a, Pruefung.entries.filter { it.achse == a }.map { p -> eine(p, posten, gesamt, depotweit[p]) })
        }
        return Profil(achsen)
    }

    private fun eine(p: Pruefung, posten: List<Posten>, gesamt: Double, dw: Depotweit?): PruefErgebnis {
        if (dw != null) return PruefErgebnis(p, dw.bestanden, dw.erfuellt, 1.0, dw.schwach, dw)
        if (p.achse == Achse.STREUUNG || gesamt <= 0) return PruefErgebnis(p, null, 0.0, 0.0, emptyList())
        val gepr = posten.filter { it.ergebnis.containsKey(p) && it.gewicht > 0 }
        val g = gepr.sumOf { it.gewicht } / gesamt
        val erf = gepr.filter { it.ergebnis[p] == true }.sumOf { it.gewicht } / gesamt
        val bestanden = if (g < MIN_GEPRUEFT) null else erf / g >= MEHRHEIT
        val schwach = gepr.filter { it.ergebnis[p] == false }.sortedByDescending { it.gewicht }.map { Schwach(it.name, it.symbol, it.gewicht / gesamt) }
        return PruefErgebnis(p, bestanden, erf, g, schwach)
    }

    // ---------------------------------------------------------------------------------------------- Kernaussage

    // Staerken (ab zwei Dritteln der gepruften Punkte) und Schwaechen (bis ein Drittel), jeweils nach Abstand geordnet.
    // Achsen mit weniger als drei gepruften Punkten bleiben aussen vor.
    const val KERN_MIN_GEPRUEFT = 3

    class Kern(val stark: List<Achse>, val schwach: List<Achse>)

    fun kern(p: Profil, maxStark: Int = 2, maxSchwach: Int = 2): Kern {
        val achsen = p.achsen.filter { it.geprueftZahl >= KERN_MIN_GEPRUEFT }
        fun anteil(a: AchsenErgebnis) = a.punkte.toDouble() / a.geprueftZahl
        val stark = achsen.filter { anteil(it) >= 2.0 / 3.0 - 1e-9 }.sortedByDescending { anteil(it) }.take(maxStark).map { it.achse }
        val schwach = achsen.filter { anteil(it) <= 1.0 / 3.0 + 1e-9 }.sortedBy { anteil(it) }.take(maxSchwach).map { it.achse }
        return Kern(stark, schwach)
    }

    // ---------------------------------------------------------------------------------------------- Kachel Streuung

    enum class StreuStufe { BREIT, AUSGEWOGEN, KONZENTRIERT, SEHR_KONZENTRIERT }

    // Grenzen der Punktzahl wie die Farben der Streuungszahl nach Herfindahl (AnteilsFarben.herfindahl): HHI unter 1.500
    // gruen, bis 2.500 neutral, darueber konzentriert. Punktzahl = 100 mal (1 minus HHI als Anteil).
    const val STREU_BREIT = 85
    const val STREU_AUSGEWOGEN = 75
    const val STREU_SEHR = 50

    // Punktzahl 0 bis 100: 100 mal (1 minus Summe der quadrierten Anteile der Einzelpositionen). Breit streuende ETFs zaehlen
    // nicht als Klumpen (wie im Depot-Check), Hebelprodukte und Krypto schon. auffaellig: Einzelpositionen ueber der
    // Schwelle der deutlichen Gewichtung des Depot-Checks (10 Prozent).
    class StreuKachel(val punkte: Int, val stufe: StreuStufe, val auffaellig: Int)

    fun streuStufe(punkte: Int): StreuStufe = when {
        punkte >= STREU_BREIT -> StreuStufe.BREIT
        punkte >= STREU_AUSGEWOGEN -> StreuStufe.AUSGEWOGEN
        punkte >= STREU_SEHR -> StreuStufe.KONZENTRIERT
        else -> StreuStufe.SEHR_KONZENTRIERT
    }

    fun streuKachel(werte: List<DepotCheck.Wert>): StreuKachel? {
        val depot = werte.filter { it.wert > 0 && it.wert.isFinite() }
        val summe = depot.sumOf { it.wert }
        if (summe <= 0) return null
        val einzeln = depot.filter { it.art != DepotCheck.Art.ETF }
        val hhi = einzeln.sumOf { (it.wert / summe) * (it.wert / summe) }
        val punkte = ((1.0 - hhi) * 100.0).roundToInt().coerceIn(0, 100)
        val auffaellig = einzeln.count {
            val s = DepotCheck.positionStufe(it.wert / summe)
            s == DepotCheck.Stufe.ACHTUNG || s == DepotCheck.Stufe.KRITISCH
        }
        return StreuKachel(punkte, streuStufe(punkte), auffaellig)
    }

    // ---------------------------------------------------------------------------------------------- Kachel Risiko

    enum class RisikoStufe { NIEDRIG, MITTEL, HOCH, SEHR_HOCH }

    // Schwankung pro Jahr in Prozent: unter 10 niedrig, bis 20 mittel (Weltaktienmarkt), bis 30 hoch, darueber sehr hoch.
    const val SCHWANKUNG_NIEDRIG = 10.0
    const val SCHWANKUNG_MITTEL = 20.0
    const val SCHWANKUNG_HOCH = 30.0

    fun risikoStufe(prozent: Double): RisikoStufe = when {
        prozent < SCHWANKUNG_NIEDRIG -> RisikoStufe.NIEDRIG
        prozent < SCHWANKUNG_MITTEL -> RisikoStufe.MITTEL
        prozent < SCHWANKUNG_HOCH -> RisikoStufe.HOCH
        else -> RisikoStufe.SEHR_HOCH
    }

    // schwankung: Standardabweichung der Tagesrenditen aufs Jahr in Prozent. abstandHoch: heutiger Wert gegen den
    // Hoechststand in Prozent (0 oder negativ).
    class RisikoKachel(val schwankung: Double, val stufe: RisikoStufe, val abstandHoch: Double)

    // jahr: einflussbereinigte Depotkurve der letzten zwoelf Monate (Zeitpunkt, Wert), gesamt: die ganze Kurve fuer den
    // Hoechststand. null bei zu kurzer Reihe (Risiko.kennzahlen verlangt gut einen Monat Tagesdaten).
    fun risikoKachel(jahr: List<Pair<Long, Double>>, gesamt: List<Pair<Long, Double>> = jahr): RisikoKachel? {
        val k = Risiko.kennzahlen(jahr) ?: return null
        val r = Risiko.tagesrenditen(jahr)
        if (r.size < 20) return null
        val m = r.average()
        val sd = sqrt(r.sumOf { (it - m) * (it - m) } / (r.size - 1))
        val schwankung = sd * sqrt(k.proJahr) * 100.0
        if (!schwankung.isFinite()) return null
        val abstand = RisikoDiagramme.unterwasser(gesamt).lastOrNull()?.second ?: 0.0
        return RisikoKachel(schwankung, risikoStufe(schwankung), minOf(0.0, abstand))
    }

    // ---------------------------------------------------------------------------------------------- Kachel Dividenden

    // Ein Stueck des Rings: Position und erwartete Dividende der naechsten zwoelf Monate (brutto, Euro). key leer: Andere.
    class DivSegment(val key: String, val name: String, val betrag: Double)

    // aenderung: erwartete Summe gegen die erhaltene der letzten zwoelf Monate in Prozent; null ohne Vergleich.
    class DivKachel(val naechste: Double, val letzte: Double?, val aenderung: Double?, val segmente: List<DivSegment>)

    fun divKachel(erwartet: List<PortfolioTools.ExpectedDividend>, erhalten: Double?, maxSegmente: Int = 6): DivKachel? {
        val summe = erwartet.sumOf { it.amount }
        if (!(summe >= 0.01) || !summe.isFinite()) return null
        val je = erwartet.groupBy { it.key }.map { (k, l) -> DivSegment(k, l.first().name, l.sumOf { it.amount }) }.sortedByDescending { it.betrag }
        val segmente = if (je.size > maxSegmente) je.take(maxSegmente - 1) + DivSegment("", "", je.drop(maxSegmente - 1).sumOf { it.betrag }) else je
        val letzte = erhalten?.takeIf { it > 0.005 && it.isFinite() }
        return DivKachel(summe, letzte, letzte?.let { (summe / it - 1.0) * 100.0 }, segmente)
    }
}
