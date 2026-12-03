package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.pow
import kotlin.math.sqrt

// Bewertung nach Modellen (0.81): was eine Aktie nach den gaengigen Modellen des Value Investing je Aktie wert ist, dazu
// eine Gesamteinordnung als Spanne. Alle Betraege stehen in der Berichtswaehrung der Abschluesse; der Kurs muss in
// derselben Waehrung uebergeben werden (null, wenn keine Umrechnung moeglich ist, dann gibt es keinen Abstand, aber die
// Werte). Das Ergebnis ist eine Rechnung auf Annahmen, keine Empfehlung. Reine Rechnung, die Texte stehen in
// i18n/BewertungsmodelleTexte.kt.
//
// Modelle (Quelle in der Erklaerung der Anzeige):
//  - DCF: freier Cashflow der Aktionaere, zwei Phasen (fuenf Jahre mit dem bisherigen Wachstum, fuenf Jahre abklingend zum
//    Dauerwachstum), Eigenkapitalkosten = risikoloser Zins plus Aufschlag mal Beta; [RM-1] dazu Kasse je Aktie
//    (Bilanzstand heute, fehlt er: der letzte Abschluss; bei REITs nur die Kasse).
//  - Graham-Zahl: Wurzel aus 22,5 mal Gewinn mal Buchwert je Aktie (Benjamin Graham 1949/1962).
//  - Graham-Formel: Gewinn mal (8,5 plus 2 mal Wachstum) mal 4,4 durch den Anleihezins (Graham 1962, revidiert 1974).
//  - Ertragswert ohne Wachstum (EPV, Bruce Greenwald 2001): Ertragswert.kt.
//  - Gordon-Modell (1959): Dividende naechstes Jahr durch Eigenkapitalkosten minus Wachstum, nur bei stabiler Dividende
//    und einer Ausschuettungsquote von mindestens 25 % (bei bekannter Quote).
//  - Residualeinkommen: Buchwert plus abklingende Ueberrendite ueber den Eigenkapitalkosten (Edwards/Bell/Ohlson).
//  - Lynch (1989): faires KGV gleich Gewinnwachstum plus Dividendenrendite (PEGY gleich 1), nur bei Wachstumstypen.
//  - Kennzahlen gegen die eigene Historie: Median von KGV, EV/EBIT und KUV zu den Bilanzstichtagen (drei bis zehn Jahre).
//  - KGV gegen den Branchenschnitt (Damodaran, US-Branchen).
//  - Net-Net (Graham): Umlaufvermoegen minus alle Schulden je Aktie. Eine Untergrenze, zaehlt nicht in die Spanne.
// Banken und Versicherer: nur Modelle, die auf Buchwert, Gewinn und Dividende beruhen. REITs: nur DCF, Gordon und
// Residualeinkommen (Gewinne und EBIT sind durch Abschreibungen verzerrt).
object Bewertungsmodelle {

    // ---------------------------------------------------------------- Annahmen der Rechnung

    // Aufschlag auf den risikolosen Zins je Beta-Punkt (Aktienrisikopraemie) und Grenzen der Eigenkapitalkosten in Prozent.
    const val AKTIENPRAEMIE = 5.0
    const val KOSTEN_MIN = 7.0
    const val KOSTEN_MAX = 14.0
    const val BETA_MIN = 0.6
    const val BETA_MAX = 1.6

    // Wachstum aus der Historie: Gewinn (sonst Umsatz) pro Jahr, begrenzt auf 0 bis 15 Prozent.
    const val WACHSTUM_MAX = 15.0
    const val WACHSTUM_MIN_JAHRE = 3
    const val WACHSTUM_JAHRE = 6

    // DCF: erste Phase fuenf, zweite Phase fuenf Jahre, danach Dauerwachstum in Prozent.
    const val DCF_PHASE = 5
    const val DCF_DAUERWACHSTUM = 2.5
    const val DCF_FCF_JAHRE = 3

    // Graham: Aufschlag des AAA-Unternehmensanleihe-Zinses auf die Rendite zehnjaehriger Staatsanleihen (Prozentpunkte),
    // Mindestzins der Formel und Faktoren.
    const val ANLEIHE_AUFSCHLAG = 1.0
    const val ANLEIHE_MIN = 1.0
    const val GRAHAM_ZAHL_FAKTOR = 22.5
    const val GRAHAM_BASIS_KGV = 8.5
    const val GRAHAM_WACHSTUM_FAKTOR = 2.0
    const val GRAHAM_BASIS_ZINS = 4.4

    // Gordon: Wachstum der Dividende hoechstens so hoch, Ausschuettungsquote hoechstens und mindestens so hoch (Prozent;
    // eine unbekannte Quote von 0 bremst nicht), Mindestabstand der Eigenkapitalkosten zum Wachstum.
    const val GORDON_WACHSTUM_MAX = 4.0
    const val GORDON_AUSSCHUETTUNG_MAX = 90.0
    const val GORDON_AUSSCHUETTUNG_MIN = 25.0
    const val GORDON_ABSTAND_MIN = 3.0
    const val GORDON_GEWINNJAHRE = 3

    // Residualeinkommen: Anteil der Ueberrendite, der von Jahr zu Jahr bleibt; Eigenkapitalrendite hoechstens so hoch.
    const val RESIDUAL_BLEIBT = 0.7
    const val RESIDUAL_ROE_MAX = 30.0
    const val RESIDUAL_JAHRE = 3

    // Lynch: Wachstum hoechstens so hoch angesetzt (Prozent).
    const val LYNCH_WACHSTUM_MAX = 25.0

    // Kennzahlen gegen die Historie: Jahre mindestens, hoechstens; plausible Obergrenzen der Kennzahlen.
    const val HISTORIE_MIN = 3
    const val HISTORIE_MAX = 10
    const val KGV_OBERGRENZE = 200.0
    const val EV_EBIT_OBERGRENZE = 100.0
    const val KUV_OBERGRENZE = 100.0

    // [0.81] Ein Modellwert, der mehr als diesen Faktor ueber oder unter dem Kurs liegt, ist kein Kursziel mehr, sondern ein Zeichen, dass das
    // Modell fuer den Wert nicht taugt. Er wird als nicht anwendbar gefuehrt und zaehlt weder in Median noch in Einstufung.
    const val PLAUSIBEL_FAKTOR = 5.0

    fun plausibel(wert: Double, kurs: Double?): Boolean =
        kurs == null || !(kurs > 0) || !kurs.isFinite() || (wert > 0 && wert <= kurs * PLAUSIBEL_FAKTOR && wert >= kurs / PLAUSIBEL_FAKTOR)

    // Net-Net: Kauf gilt bei zwei Dritteln des Netto-Umlaufvermoegens (Graham) als sichere Marge.
    const val NETNET_SCHWELLE = 2.0 / 3.0

    // Gesamtspanne: ab so vielen Modellen mit Wert gilt der Bereich zwischen oberem und unterem Viertel, darunter Minimum bis
    // Maximum. [Runde 20] Mindestens drei Modelle: darunter gibt es weder Spanne noch Urteil.
    const val SPANNE_MIN_MODELLE = 3
    const val VIERTEL_AB = 4

    // ---------------------------------------------------------------- Typen

    enum class Gattung { NORMAL, BANK, REIT }

    // gesamt: zaehlt der Wert in die Gesamtspanne. [RM-35] Die Graham-Formel steht als Nebenwert da (Graham riet 1974 selbst von ihr ab), wie Net-Net.
    enum class Modell(val gesamt: Boolean = true) {
        DCF, GRAHAM_ZAHL, GRAHAM_FORMEL(false), EPV, GORDON, RESIDUAL, LYNCH, KGV_HISTORIE, EV_EBIT_HISTORIE, KUV_HISTORIE, KGV_BRANCHE,
        NETNET(false),
    }

    // Warum ein Modell nicht gerechnet wird.
    enum class Grund {
        BANK, REIT, VERLUST, KEIN_CASHFLOW, KEIN_WACHSTUM, KEIN_ANLEIHEZINS, KEIN_BUCHWERT, KEINE_DIVIDENDE, DIVIDENDE_INSTABIL, AUSSCHUETTUNG_NIEDRIG,
        WERT_NEGATIV, LYNCH_ZYKLIKER, LYNCH_TURNAROUND, LYNCH_SUBSTANZ, KEINE_KURSHISTORIE, ZU_WENIG_JAHRE, SPLIT, KEINE_BRANCHE,
        NETTO_UMLAUF_NEGATIV, KEINE_DATEN,
        // [0.81] Wert mehr als PLAUSIBEL_FAKTOR mal ueber oder unter dem Kurs: Das Modell passt nicht zu diesem Wert (etwa Wachstumsaktie mit KGV 200)
        UNPLAUSIBEL,
        // Ertragswert nach Abzug der Schulden nicht positiv (mittlere Marge der Jahre zu niedrig oder Schulden zu hoch)
        EPV_NICHT_POSITIV,
    }

    enum class Einheit { PROZENT, GELD, FAKTOR, ZAHL }

    enum class Art(val einheit: Einheit) {
        WACHSTUM(Einheit.PROZENT), DAUERWACHSTUM(Einheit.PROZENT), DISKONTSATZ(Einheit.PROZENT), ANLEIHEZINS(Einheit.PROZENT),
        EK_RENDITE(Einheit.PROZENT), DIVIDENDENRENDITE(Einheit.PROZENT), MARGE(Einheit.PROZENT), KAPITALKOSTEN(Einheit.PROZENT),
        GEWINN_JE_AKTIE(Einheit.GELD), BUCHWERT_JE_AKTIE(Einheit.GELD), CASHFLOW_JE_AKTIE(Einheit.GELD),
        DIVIDENDE_JE_AKTIE(Einheit.GELD), NETTO_UMLAUF_JE_AKTIE(Einheit.GELD), NETTOKASSE_JE_AKTIE(Einheit.GELD), KASSE_JE_AKTIE(Einheit.GELD), DIVIDENDE_FORWARD(Einheit.GELD),
        KGV(Einheit.FAKTOR), EV_EBIT(Einheit.FAKTOR), KUV(Einheit.FAKTOR), FAIRES_KGV(Einheit.FAKTOR),
        JAHRE(Einheit.ZAHL), ABKLINGEN(Einheit.ZAHL), SCHWELLE(Einheit.ZAHL),
        // [RM-12] Hinweis ohne Zahl: Der heutige Wert stammt aus dem letzten Jahresabschluss, weil Werte der letzten zwoelf Monate fehlen
        ABSCHLUSS_STATT_TTM(Einheit.ZAHL),
    }

    // kurz: steht in der Zeile des Modells, alle stehen in der Erklaerung.
    data class Annahme(val art: Art, val wert: Double, val kurz: Boolean = false)

    // wertJeAktie null, wo das Modell nicht gerechnet wird (anwendbar false, dann steht der Grund da).
    data class Ergebnis(val modell: Modell, val wertJeAktie: Double?, val annahmen: List<Annahme>, val anwendbar: Boolean, val grund: Grund?)

    // Eingabe in der Berichtswaehrung der Abschluesse. Prozentwerte in Prozent (nicht als Anteil), 0 oder null heisst: keine
    // Angabe, ausser wo das Feld es anders sagt.
    class Eingabe(
        val gattung: Gattung,
        // Kurs in der Berichtswaehrung; null ohne Umrechnung
        val kurs: Double?,
        // Heutiges KGV (positiv) wie es die Seite zeigt; null ohne
        val kgv: Double?,
        // Verlust im laufenden Jahr (Gewinn je Aktie unter null)
        val verlust: Boolean,
        // Jahresabschluesse, aelteste zuerst
        val jahre: List<Qualitaet.Jahr>,
        // Aktien im Umlauf heute
        val aktien: Double?,
        // Kasse und Finanzschulden heute (Ertragswert); schulden null heisst keine
        val kasse: Double?,
        val schulden: Double?,
        // Eigenkapitalrendite der letzten zwoelf Monate in Prozent
        val ekRendite: Double?,
        // Buchwert je Aktie, wenn er sich nicht aus den Abschluessen ergibt
        val buchwertJeAktie: Double?,
        // Dividendenrendite in Prozent (0 = keine), Ausschuettungsquote in Prozent (0 = unbekannt), Rendite der letzten fuenf
        // Jahre im Schnitt (0 = unbekannt)
        val dividendenrendite: Double,
        val ausschuettung: Double,
        val dividendenrendite5J: Double,
        val beta: Double?,
        // Risikoloser Zins und Rendite zehnjaehriger Staatsanleihen in Prozent
        val risikofrei: Double,
        val anleihezins: Double?,
        val lynch: LynchTyp.Ergebnis?,
        // Tageskurse der letzten Jahre in der Berichtswaehrung (aelteste zuerst); leer ohne
        val kursHistorie: List<Candle> = emptyList(),
        val splits: List<Splits.Split> = emptyList(),
        // KGV der Branche, null ohne Zuordnung
        val brancheKgv: Double? = null,
        // Je-Aktie-Zahlen der Quelle unbrauchbar (ProfilPlausibel): kein Modell rechnet, damit auch kein Urteil
        val jeAktieGesperrt: Boolean = false,
        // [Gemini-Pruefung] Dividende je Aktie der letzten zwoelf Monate in der Berichtswaehrung (null ohne Angabe: dann Kurs mal Rendite)
        val dividendeJeAktie: Double? = null,
        // [0.85] Sektor, Branche und Damodaran-Laenderrisikopraemie (in %) fuer WACC, EVA, Rule of 40 und Ohlson O-Score
        val sektor: String = "",
        val branche: String = "",
        val laenderPraemie: Double = 0.0,
        // [RM-12] Umsatz und EBIT der letzten zwoelf Monate (Berichtswaehrung); null ohne Angabe, dann gilt der letzte Abschluss.
        // So rechnen EV/EBIT und KUV auf demselben Zeitraum wie das KGV (Kurs durch Gewinn der letzten zwoelf Monate).
        val umsatzTtm: Double? = null,
        val ebitTtm: Double? = null,
    )

    // ---------------------------------------------------------------- Gattung

    fun gattung(sektor: String, branche: String): Gattung {
        val s = sektor.lowercase()
        val b = branche.lowercase()
        return when {
            Bewertungsblick.bilanzgeschaeft(branche) -> Gattung.BANK
            s.contains("real estate") && b.contains("reit") -> Gattung.REIT
            else -> Gattung.NORMAL
        }
    }

    // Ohne KGV_BRANCHE (US-Branchendurchschnitt), GRAHAM_FORMEL (US-Anleihezins) und GRAHAM_ZAHL (Industrie-Richtwerte, ungeeignet fuer Banken)
    private val BANK_MODELLE = setOf(Modell.GORDON, Modell.RESIDUAL, Modell.LYNCH, Modell.KGV_HISTORIE)
    private val REIT_MODELLE = setOf(Modell.DCF, Modell.GORDON, Modell.RESIDUAL)

    fun passt(g: Gattung, m: Modell): Boolean = when (g) {
        Gattung.NORMAL -> true
        Gattung.BANK -> m in BANK_MODELLE
        Gattung.REIT -> m in REIT_MODELLE
    }

    // ---------------------------------------------------------------- Bausteine

    private fun ok(x: Double?): Double? = x?.takeIf { it.isFinite() }

    private fun nicht(m: Modell, g: Grund, a: List<Annahme> = emptyList()) = Ergebnis(m, null, a, false, g)

    private fun mit(m: Modell, wert: Double, a: List<Annahme>): Ergebnis =
        if (wert.isFinite() && wert > 0) Ergebnis(m, wert, a, true, null) else nicht(m, Grund.WERT_NEGATIV, a)

    private fun aktienZahl(e: Eingabe): Double? =
        e.aktien?.takeIf { it > 0 && it.isFinite() } ?: e.jahre.lastOrNull()?.aktien?.takeIf { it > 0 && it.isFinite() }

    // Gewinn je Aktie heute: Kurs durch KGV, sonst der Gewinn je Aktie des letzten Geschaeftsjahrs; null bei Verlust oder
    // ohne Angabe.
    fun gewinnJeAktie(e: Eingabe): Double? {
        if (e.verlust) return null
        val k = e.kurs
        val kgv = e.kgv
        if (k != null && k > 0 && kgv != null && kgv > 0) return (k / kgv).takeIf { it.isFinite() && it > 0 }
        val j = e.jahre.lastOrNull() ?: return null
        return GewinnSchnitt.gewinnJeAktie(j)?.takeIf { it > 0 }
    }

    // Eigenkapitalkosten in Prozent: risikoloser Zins plus Aktienpraemie mal Beta, begrenzt.
    fun eigenkapitalkosten(risikofrei: Double, beta: Double?): Double {
        val b = beta?.takeIf { it.isFinite() && it > 0 }?.coerceIn(BETA_MIN, BETA_MAX) ?: 1.0
        return (risikofrei + AKTIENPRAEMIE * b).coerceIn(KOSTEN_MIN, KOSTEN_MAX)
    }

    // Wachstum pro Jahr in Prozent aus der Historie, begrenzt auf 0 bis WACHSTUM_MAX: Jahresgewinne, ohne brauchbare Reihe
    // Umsaetze. null ohne mindestens drei Jahre mit positivem Anfang und Ende.
    fun wachstum(jahre: List<Qualitaet.Jahr>): Double? {
        val j = jahre.sortedBy { it.ende }.takeLast(WACHSTUM_JAHRE)
        // [RM-2] Der Abstand zwischen erstem und letztem Stichtag zaehlt, nicht die Zahl der Jahre mit Wert
        fun aus(werte: List<Pair<String, Double>>): Double? = if (werte.size < WACHSTUM_MIN_JAHRE) null else ReverseDcf.bisherMitStichtag(werte)
        val g = aus(j.mapNotNull { x -> ok(x.nettogewinn)?.let { x.ende to it } }) ?: aus(j.mapNotNull { x -> ok(x.umsatz)?.let { x.ende to it } }) ?: return null
        return g.coerceIn(0.0, WACHSTUM_MAX)
    }

    private fun median(l: List<Double>): Double? {
        if (l.isEmpty()) return null
        val s = l.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    private fun quantil(sortiert: List<Double>, p: Double): Double {
        val pos = (sortiert.size - 1) * p
        val u = pos.toInt()
        val o = minOf(u + 1, sortiert.size - 1)
        return sortiert[u] + (sortiert[o] - sortiert[u]) * (pos - u)
    }

    // Eigenkapital eines Abschlusses: Bilanzsumme minus Verbindlichkeiten; null ohne Angabe.
    private fun eigenkapital(j: Qualitaet.Jahr): Double? {
        val s = ok(j.bilanzsumme) ?: return null
        val v = ok(j.verbindlichkeiten) ?: return null
        return s - v
    }

    // Eigenkapitalrendite in Prozent: Mittel der letzten drei Abschluesse mit positivem Eigenkapital (mindestens zwei), sonst
    // die der letzten zwoelf Monate. Begrenzt auf RESIDUAL_ROE_MAX nach oben.
    fun ekRenditeMittel(jahre: List<Qualitaet.Jahr>, laufend: Double?): Double? {
        val r = jahre.sortedBy { it.ende }.takeLast(RESIDUAL_JAHRE).mapNotNull { j ->
            val ek = eigenkapital(j)?.takeIf { it > 0 } ?: return@mapNotNull null
            ok(j.nettogewinn)?.let { it / ek * 100.0 }
        }
        val roe = if (r.size >= 2) r.average() else ok(laufend)
        return roe?.coerceAtMost(RESIDUAL_ROE_MAX)
    }

    private fun buchwert(e: Eingabe): Double? =
        Ertragswert.buchwertJeAktie(e.jahre, aktienZahl(e))?.takeIf { it > 0 } ?: e.buchwertJeAktie?.takeIf { it > 0 && it.isFinite() }

    // ---------------------------------------------------------------- Modelle

    fun dcf(e: Eingabe): Ergebnis {
        val m = Modell.DCF
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val j = e.jahre.sortedBy { it.ende }.takeLast(DCF_FCF_JAHRE)
        val fcf = j.mapIndexedNotNull { i, x ->
            (if (i == j.lastIndex) x.freierCashflowLaufend ?: x.freierCashflow else x.freierCashflow)?.takeIf { it.isFinite() }
        }
        if (fcf.isEmpty()) return nicht(m, Grund.KEINE_DATEN)
        val basis = fcf.average() / a
        if (!(basis > 0)) return nicht(m, Grund.KEIN_CASHFLOW)
        val g = wachstum(e.jahre) ?: return nicht(m, Grund.KEIN_WACHSTUM)
        val r = eigenkapitalkosten(e.risikofrei, e.beta)
        val gt = DCF_DAUERWACHSTUM
        var cf = basis
        var summe = 0.0
        for (t in 1..2 * DCF_PHASE) {
            val wachs = if (t <= DCF_PHASE) g else g + (gt - g) * (t - DCF_PHASE) / DCF_PHASE
            cf *= 1.0 + wachs / 100.0
            summe += cf / (1.0 + r / 100.0).pow(t)
        }
        val ende = cf * (1.0 + gt / 100.0) / ((r - gt) / 100.0) / (1.0 + r / 100.0).pow(2 * DCF_PHASE)
        // [RM-1] Kasse je Aktie (Bilanz heute, sonst letzter Abschluss) kommt zum Barwert der Cashflows dazu.
        // Der Cashflow ist FCFE (nach Zinsen) und wird mit den Eigenkapitalkosten abgezinst: Die Schulden sind schon ueber die Zinsen im Cashflow, ein Abzug zaehlte sie doppelt.
        val letztes = e.jahre.maxByOrNull { it.ende }
        val netto = Bewertungsmodelle085.kasseAktuell(e, letztes) / a
        val nettoJeAktie = if (netto.isFinite()) netto else 0.0
        return mit(
            m, summe + ende + nettoJeAktie,
            listOf(
                Annahme(Art.WACHSTUM, g, true), Annahme(Art.DISKONTSATZ, r, true), Annahme(Art.DAUERWACHSTUM, gt),
                Annahme(Art.CASHFLOW_JE_AKTIE, basis), Annahme(Art.JAHRE, 2.0 * DCF_PHASE),
            ) + (if (nettoJeAktie != 0.0) listOf(Annahme(Art.KASSE_JE_AKTIE, nettoJeAktie)) else emptyList()),
        )
    }

    fun grahamZahl(e: Eingabe): Ergebnis {
        val m = Modell.GRAHAM_ZAHL
        if (e.verlust) return nicht(m, Grund.VERLUST)
        val eps = gewinnJeAktie(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val bw = buchwert(e) ?: return nicht(m, Grund.KEIN_BUCHWERT)
        return mit(m, sqrt(GRAHAM_ZAHL_FAKTOR * eps * bw), listOf(Annahme(Art.GEWINN_JE_AKTIE, eps, true), Annahme(Art.BUCHWERT_JE_AKTIE, bw, true)))
    }

    fun grahamFormel(e: Eingabe): Ergebnis {
        val m = Modell.GRAHAM_FORMEL
        if (e.verlust) return nicht(m, Grund.VERLUST)
        val eps = gewinnJeAktie(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val g = wachstum(e.jahre) ?: return nicht(m, Grund.KEIN_WACHSTUM)
        val z = ok(e.anleihezins) ?: return nicht(m, Grund.KEIN_ANLEIHEZINS)
        val y = (z + ANLEIHE_AUFSCHLAG).coerceAtLeast(ANLEIHE_MIN)
        val wert = eps * (GRAHAM_BASIS_KGV + GRAHAM_WACHSTUM_FAKTOR * g) * GRAHAM_BASIS_ZINS / y
        return mit(m, wert, listOf(Annahme(Art.GEWINN_JE_AKTIE, eps, true), Annahme(Art.WACHSTUM, g, true), Annahme(Art.ANLEIHEZINS, y, true)))
    }

    fun ertragswert(e: Eingabe): Ergebnis {
        val m = Modell.EPV
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        // [RM-4] Kapitalkosten aus dem WACC (Zins, Beta, Laenderpraemie, Kapitalstruktur), nicht starr 8 %
        val ew = Ertragswert.berechne(e.jahre, e.kasse, e.schulden, a, Bewertungsmodelle085.wacc(e).wacc) ?: return nicht(m, Grund.KEINE_DATEN)
        // Der Ertragswert nimmt die mittlere EBIT-Marge der letzten Jahre (ein Verlustjahr zieht sie nach unten) und zieht die Schulden ab:
        // bei hohen Schulden kann er trotz Gewinn im letzten Jahr nicht positiv sein. Das steht mit eigenem Grund da.
        if (!(ew.jeAktie > 0)) return nicht(m, Grund.EPV_NICHT_POSITIV)
        return mit(
            m, ew.jeAktie,
            listOf(
                Annahme(Art.KAPITALKOSTEN, ew.kapitalkosten, true), Annahme(Art.MARGE, ew.marge, true),
                Annahme(Art.GEWINN_JE_AKTIE, ew.gewinn / a), Annahme(Art.JAHRE, ew.jahre.toDouble()),
            ),
        )
    }

    fun gordon(e: Eingabe): Ergebnis {
        val m = Modell.GORDON
        val y = e.dividendenrendite
        if (!(y > 0) || !y.isFinite()) return nicht(m, Grund.KEINE_DIVIDENDE)
        val kurs = e.kurs?.takeIf { it > 0 }
        val dRate = e.dividendeJeAktie?.takeIf { it > 0 && it.isFinite() }
        if (kurs == null && dRate == null) return nicht(m, Grund.KEINE_DATEN)
        val letzte = e.jahre.sortedBy { it.ende }.takeLast(GORDON_GEWINNJAHRE).mapNotNull { ok(it.nettogewinn) }
        val ausschuettungOk = e.gattung == Gattung.REIT || e.ausschuettung <= 0 || e.ausschuettung <= GORDON_AUSSCHUETTUNG_MAX
        val gewinneOk = e.gattung == Gattung.REIT || (letzte.isNotEmpty() && letzte.all { it > 0 })
        if (!ausschuettungOk || !gewinneOk || !(e.dividendenrendite5J > 0)) return nicht(m, Grund.DIVIDENDE_INSTABIL)
        // Bei sehr kleiner Ausschuettung traegt die Dividende nur einen kleinen Teil des Werts; REITs haben keine Gewinnquote
        if (e.gattung != Gattung.REIT && e.ausschuettung > 0 && e.ausschuettung < GORDON_AUSSCHUETTUNG_MIN) return nicht(m, Grund.AUSSCHUETTUNG_NIEDRIG)
        // Die Dividende je Aktie hangt nicht am Kurs: sie ist der Wert der Quelle, nur ohne ihn gilt Kurs mal Rendite
        val d0 = dRate ?: (kurs!! * y / 100.0)
        val r = eigenkapitalkosten(e.risikofrei, e.beta)
        val roe = ekRenditeMittel(e.jahre, e.ekRendite)
        val nachhaltig = if (roe != null && roe > 0 && e.ausschuettung > 0) roe * (1.0 - e.ausschuettung.coerceAtMost(100.0) / 100.0) else null
        val g = listOfNotNull(nachhaltig, wachstum(e.jahre), GORDON_WACHSTUM_MAX).min().coerceIn(0.0, minOf(GORDON_WACHSTUM_MAX, r - GORDON_ABSTAND_MIN))
        val wert = d0 * (1.0 + g / 100.0) / ((r - g) / 100.0)
        // [RM-32] Gerechnet wird mit der Dividende des naechsten Jahres (Forward), die Zeile nennt sie mit
        return mit(m, wert, listOf(Annahme(Art.DIVIDENDE_JE_AKTIE, d0, true), Annahme(Art.WACHSTUM, g, true), Annahme(Art.DISKONTSATZ, r, true), Annahme(Art.DIVIDENDE_FORWARD, d0 * (1.0 + g / 100.0))))
    }

    // [0.85] Fuer Banken und Versicherer: 2-Phasen-Excess-Return mit Buchwert-Thesaurierung (Damodaran),
    // da profitable Finanzwerte einen Teil des Gewinns einbehalten und ihr Eigenkapital je Aktie dadurch waechst.
    const val RESIDUAL_BANK_JAHRE = 5
    const val RESIDUAL_BANK_AUSSCHUETTUNG_STANDARD = 0.50
    const val RESIDUAL_BANK_EINBEHALT_MAX = 0.85

    fun residualeinkommen(e: Eingabe): Ergebnis {
        val m = Modell.RESIDUAL
        val bw = buchwert(e) ?: return nicht(m, Grund.KEIN_BUCHWERT)
        val roe = ekRenditeMittel(e.jahre, e.ekRendite) ?: return nicht(m, Grund.KEINE_DATEN)
        val r = eigenkapitalkosten(e.risikofrei, e.beta)
        // [RM-3] Alle Gattungen rechnen fuenf Jahre mit Thesaurierung: der einbehaltene Gewinn erhoeht den Buchwert, danach klingt die
        // Ueberrendite ab. Eine negative Eigenkapitalrendite zaehlt hoechstens mit minus 50 %.
        val roeBegrenzt = roe.coerceAtLeast(-50.0)
        val letztes = e.jahre.maxByOrNull { it.ende }
        val ausschuettung = if (e.gattung == Gattung.BANK) {
            val quoteAusAbschluss = letztes?.let { j ->
                val d = ok(j.dividenden)?.takeIf { it >= 0.0 }
                val n = ok(j.nettogewinn)?.takeIf { it > 0.0 }
                if (d != null && n != null) (d / n).coerceIn(0.0, 1.0) else null
            }
            when {
                e.ausschuettung.isFinite() && e.ausschuettung in 1.0..100.0 -> e.ausschuettung / 100.0
                quoteAusAbschluss != null -> quoteAusAbschluss
                else -> RESIDUAL_BANK_AUSSCHUETTUNG_STANDARD
            }
        } else {
            // Dividenden und Rueckkaeufe zusammen am Gewinn des letzten Jahres; die Quote des Anbieters (nur Dividende) gilt, wenn sie hoeher ist
            val d = ok(letztes?.dividenden)?.takeIf { it >= 0.0 }
            val rk = ok(letztes?.rueckkauf)?.takeIf { it >= 0.0 }
            val n = ok(letztes?.nettogewinn)?.takeIf { it > 0.0 }
            val abschluss = if (n != null && (d != null || rk != null)) (((d ?: 0.0) + (rk ?: 0.0)) / n).coerceIn(0.0, 1.0) else null
            val anbieter = e.ausschuettung.takeIf { it.isFinite() && it in 1.0..100.0 }?.let { it / 100.0 }
            when {
                anbieter != null && abschluss != null -> maxOf(anbieter, abschluss)
                else -> anbieter ?: abschluss ?: RESIDUAL_BANK_AUSSCHUETTUNG_STANDARD
            }
        }
        val einbehalt = (1.0 - ausschuettung).coerceIn(0.0, RESIDUAL_BANK_EINBEHALT_MAX)
        var bv = bw
        var barwert = 0.0
        for (t in 1..RESIDUAL_BANK_JAHRE) {
            val excess = bv * (roeBegrenzt - r) / 100.0
            barwert += excess / (1.0 + r / 100.0).pow(t)
            bv = maxOf(0.0, bv + bv * (roeBegrenzt / 100.0) * einbehalt)
        }
        val endExcess = bv * (roeBegrenzt - r) / 100.0 * RESIDUAL_BLEIBT / (1.0 + r / 100.0 - RESIDUAL_BLEIBT)
        val wert = bw + barwert + endExcess / (1.0 + r / 100.0).pow(RESIDUAL_BANK_JAHRE)
        return mit(m, wert, listOf(Annahme(Art.BUCHWERT_JE_AKTIE, bw, true), Annahme(Art.EK_RENDITE, roe, true), Annahme(Art.DISKONTSATZ, r, true), Annahme(Art.ABKLINGEN, RESIDUAL_BLEIBT)))
    }

    fun lynch(e: Eingabe): Ergebnis {
        val m = Modell.LYNCH
        val l = e.lynch ?: return nicht(m, Grund.KEINE_DATEN)
        when (l.typ) {
            LynchTyp.Typ.ZYKLIKER -> return nicht(m, Grund.LYNCH_ZYKLIKER)
            LynchTyp.Typ.TURNAROUND -> return nicht(m, Grund.LYNCH_TURNAROUND)
            LynchTyp.Typ.SUBSTANZ -> return nicht(m, Grund.LYNCH_SUBSTANZ)
            else -> {}
        }
        if (e.verlust) return nicht(m, Grund.VERLUST)
        val eps = gewinnJeAktie(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val g = (l.wachstum ?: l.umsatzwachstum)?.takeIf { it.isFinite() }?.coerceIn(0.0, LYNCH_WACHSTUM_MAX) ?: return nicht(m, Grund.KEIN_WACHSTUM)
        val d = l.dividende.takeIf { it.isFinite() && it > 0 } ?: 0.0
        val fair = g + d
        return mit(m, eps * fair, listOf(Annahme(Art.FAIRES_KGV, fair, true), Annahme(Art.WACHSTUM, g), Annahme(Art.DIVIDENDENRENDITE, d), Annahme(Art.GEWINN_JE_AKTIE, eps)))
    }

    // Kurs am Bilanzstichtag aus den Tageskursen, null ohne Kurs in den letzten Tagen davor.
    private fun kursAm(e: Eingabe, ende: String): Double? {
        val tag = Historie078.datum(ende) ?: return null
        return FinderRueckblick.kursZum(e.kursHistorie, tag)
    }

    private fun letzteJahre(e: Eingabe): List<Qualitaet.Jahr> = e.jahre.sortedBy { it.ende }.takeLast(HISTORIE_MAX)

    fun kgvHistorie(e: Eingabe): Ergebnis {
        val m = Modell.KGV_HISTORIE
        if (e.verlust) return nicht(m, Grund.VERLUST)
        val eps = gewinnJeAktie(e) ?: return nicht(m, Grund.KEINE_DATEN)
        if (e.kursHistorie.isEmpty()) return nicht(m, Grund.KEINE_KURSHISTORIE)
        val reihe = GewinnSchnitt.reihe(letzteJahre(e), e.splits, e.aktien)
        val kgvs = reihe.mapNotNull { g ->
            if (g.wert <= 0) return@mapNotNull null
            val k = FinderRueckblick.kursZum(e.kursHistorie, g.tag) ?: return@mapNotNull null
            (k / g.wert).takeIf { it.isFinite() && it in 0.0..KGV_OBERGRENZE }
        }
        if (kgvs.size < HISTORIE_MIN) return nicht(m, Grund.ZU_WENIG_JAHRE)
        val med = median(kgvs) ?: return nicht(m, Grund.ZU_WENIG_JAHRE)
        return mit(m, med * eps, listOf(Annahme(Art.KGV, med, true), Annahme(Art.JAHRE, kgvs.size.toDouble(), true), Annahme(Art.GEWINN_JE_AKTIE, eps)))
    }

    // [RM-12] Schulden und Kasse von heute (Bilanz der Quelle); nur mit Kasse, damit eine fehlende Kasse nicht mit Schulden von heute
    // und Kasse von damals gemischt wird. Fehlen Schulden bei vorhandener Kasse, gelten sie als null.
    private fun nettoHeute(e: Eingabe): Pair<Double, Double>? {
        val kasse = ok(e.kasse)?.takeIf { it >= 0.0 } ?: return null
        val schuld = ok(e.schulden)?.takeIf { it >= 0.0 } ?: 0.0
        return schuld to kasse
    }

    fun evEbitHistorie(e: Eingabe): Ergebnis {
        val m = Modell.EV_EBIT_HISTORIE
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        if (e.kursHistorie.isEmpty()) return nicht(m, Grund.KEINE_KURSHISTORIE)
        if (GewinnSchnitt.splitUngeklaert(e.jahre, e.splits, a)) return nicht(m, Grund.SPLIT)
        val j = letzteJahre(e)
        val mult = j.mapNotNull { x ->
            val k = kursAm(e, x.ende) ?: return@mapNotNull null
            val st = GewinnSchnitt.aktienHeute(x, e.splits, a) ?: return@mapNotNull null
            val ebit = x.ebit?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            val schuld = ok(x.gesamtschulden) ?: return@mapNotNull null
            val kasse = ok(x.kasse) ?: return@mapNotNull null
            ((k * st + schuld - kasse) / ebit).takeIf { it.isFinite() && it in 0.0..EV_EBIT_OBERGRENZE }
        }
        if (mult.size < HISTORIE_MIN) return nicht(m, Grund.ZU_WENIG_JAHRE)
        val med = median(mult) ?: return nicht(m, Grund.ZU_WENIG_JAHRE)
        val l = j.lastOrNull() ?: return nicht(m, Grund.KEINE_DATEN)
        // [RM-12] EBIT der letzten zwoelf Monate, Schulden und Kasse von heute; fehlen sie, die Werte des letzten Abschlusses
        val ebit = ok(e.ebitTtm) ?: l.ebit?.takeIf { it.isFinite() } ?: return nicht(m, Grund.KEINE_DATEN)
        if (ebit <= 0) return nicht(m, Grund.VERLUST)
        val heute = nettoHeute(e)
        val schuld = heute?.first ?: ok(l.gesamtschulden) ?: return nicht(m, Grund.KEINE_DATEN)
        val kasse = heute?.second ?: ok(l.kasse) ?: return nicht(m, Grund.KEINE_DATEN)
        val wert = (med * ebit - schuld + kasse) / a
        val rueckfall = ok(e.ebitTtm) == null || heute == null
        return mit(m, wert, listOf(Annahme(Art.EV_EBIT, med, true), Annahme(Art.JAHRE, mult.size.toDouble(), true)) + (if (rueckfall) listOf(Annahme(Art.ABSCHLUSS_STATT_TTM, 1.0)) else emptyList()))
    }

    fun kuvHistorie(e: Eingabe): Ergebnis {
        val m = Modell.KUV_HISTORIE
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        if (e.kursHistorie.isEmpty()) return nicht(m, Grund.KEINE_KURSHISTORIE)
        if (GewinnSchnitt.splitUngeklaert(e.jahre, e.splits, a)) return nicht(m, Grund.SPLIT)
        val j = letzteJahre(e)
        val mult = j.mapNotNull { x ->
            val k = kursAm(e, x.ende) ?: return@mapNotNull null
            val st = GewinnSchnitt.aktienHeute(x, e.splits, a) ?: return@mapNotNull null
            val u = x.umsatz?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            (k * st / u).takeIf { it.isFinite() && it in 0.0..KUV_OBERGRENZE }
        }
        if (mult.size < HISTORIE_MIN) return nicht(m, Grund.ZU_WENIG_JAHRE)
        val med = median(mult) ?: return nicht(m, Grund.ZU_WENIG_JAHRE)
        // [RM-12] Umsatz der letzten zwoelf Monate, sonst der des letzten Abschlusses
        val umsatz = e.umsatzTtm?.takeIf { it > 0 && it.isFinite() } ?: j.lastOrNull()?.umsatz?.takeIf { it > 0 && it.isFinite() } ?: return nicht(m, Grund.KEINE_DATEN)
        val rueckfall = e.umsatzTtm?.takeIf { it > 0 && it.isFinite() } == null
        return mit(m, med * umsatz / a, listOf(Annahme(Art.KUV, med, true), Annahme(Art.JAHRE, mult.size.toDouble(), true)) + (if (rueckfall) listOf(Annahme(Art.ABSCHLUSS_STATT_TTM, 1.0)) else emptyList()))
    }

    fun kgvBranche(e: Eingabe): Ergebnis {
        val m = Modell.KGV_BRANCHE
        val b = e.brancheKgv?.takeIf { it > 0 && it.isFinite() } ?: return nicht(m, Grund.KEINE_BRANCHE)
        if (e.verlust) return nicht(m, Grund.VERLUST)
        val eps = gewinnJeAktie(e) ?: return nicht(m, Grund.KEINE_DATEN)
        return mit(m, b * eps, listOf(Annahme(Art.KGV, b, true), Annahme(Art.GEWINN_JE_AKTIE, eps)))
    }

    fun netNet(e: Eingabe): Ergebnis {
        val m = Modell.NETNET
        val a = aktienZahl(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val j = e.jahre.maxByOrNull { it.ende } ?: return nicht(m, Grund.KEINE_DATEN)
        val u = ok(j.umlaufvermoegen) ?: return nicht(m, Grund.KEINE_DATEN)
        val v = ok(j.verbindlichkeiten) ?: return nicht(m, Grund.KEINE_DATEN)
        val je = (u - v) / a
        if (!(je > 0)) return nicht(m, Grund.NETTO_UMLAUF_NEGATIV)
        return mit(m, je, listOf(Annahme(Art.NETTO_UMLAUF_JE_AKTIE, je, true), Annahme(Art.SCHWELLE, NETNET_SCHWELLE)))
    }

    // ---------------------------------------------------------------- Gesamtfunktion

    // Alle Modelle in der Reihenfolge von Modell: je Modell ein Ergebnis, bei unpassender Gattung (Bank, REIT) mit dem Grund
    // BANK bzw. REIT, sonst mit Wert oder Grund. Fuer den Bericht und die Wertpapierseite.
    fun alle(e: Eingabe): List<Ergebnis> = Modell.entries.map { m ->
        if (!passt(e.gattung, m)) return@map nicht(m, if (e.gattung == Gattung.BANK) Grund.BANK else Grund.REIT)
        if (e.jeAktieGesperrt) return@map nicht(m, Grund.KEINE_DATEN)
        val r = einzeln(m, e)
        val w = r.wertJeAktie
        // Net-Net nennt nur eine Untergrenze weit unter dem Kurs und zaehlt nicht mit
        if (m.gesamt && r.anwendbar && w != null && !plausibel(w, e.kurs)) nicht(m, Grund.UNPLAUSIBEL, r.annahmen) else r
    }

    private fun einzeln(m: Modell, e: Eingabe): Ergebnis =
        when (m) {
            Modell.DCF -> dcf(e)
            Modell.GRAHAM_ZAHL -> grahamZahl(e)
            Modell.GRAHAM_FORMEL -> grahamFormel(e)
            Modell.EPV -> ertragswert(e)
            Modell.GORDON -> gordon(e)
            Modell.RESIDUAL -> residualeinkommen(e)
            Modell.LYNCH -> lynch(e)
            Modell.KGV_HISTORIE -> kgvHistorie(e)
            Modell.EV_EBIT_HISTORIE -> evEbitHistorie(e)
            Modell.KUV_HISTORIE -> kuvHistorie(e)
            Modell.KGV_BRANCHE -> kgvBranche(e)
            Modell.NETNET -> netNet(e)
        }

    // Abstand des Modellwerts zum Kurs in Prozent, bezogen auf den Kurs (positiv: der Modellwert liegt ueber dem Kurs).
    fun abstand(wert: Double, kurs: Double?): Double? =
        if (kurs != null && kurs > 0 && wert.isFinite()) (wert / kurs - 1.0) * 100.0 else null

    // Sicherheitsmarge eines einzelnen Modells in Prozent des Modellwerts: wie weit der Kurs unter dem Wert liegt (positiv)
    // oder darueber (negativ). Null ohne Kurs. Ein Wert bis null gilt als Marge von -100 (Kurs weit darueber).
    fun margeJeModell(wert: Double, kurs: Double?): Double? = when {
        kurs == null || kurs <= 0 || !wert.isFinite() -> null
        wert <= 0 -> -100.0
        else -> (wert - kurs) / wert * 100.0
    }

    // Einordnung eines einzelnen Modells mit den Grundschwellen (ohne Waage); null ohne Kurs oder fuer Modelle, die nur eine
    // Untergrenze nennen (Net-Net zaehlt nicht in die Spanne und sagt nichts ueber "teuer").
    fun ordnungJeModell(modell: Modell, wert: Double, kurs: Double?): Einordnung? {
        if (!modell.gesamt) return null
        return margeJeModell(wert, kurs)?.let { ordnungFuer(stufeFuer(it)) }
    }

    enum class Lage { UNTER_SPANNE, IN_SPANNE, UEBER_SPANNE }

    // Urteil nach festen Regeln, gemessen an der Sicherheitsmarge (Abstand des Kurses unter dem Median der Modelle in Prozent
    // des Medians): ab KAUFEN_AB Prozent Kaufen (unterbewertet), von VERKAUFEN_UNTER Prozent bis darunter Halten (fair bewertet),
    // unter VERKAUFEN_UNTER Verkaufen (ueberbewertet). Rechnung auf Annahmen, keine Anlageberatung.
    // Die Schwellen sind symmetrisch: Kurs 25 % unter dem Modellwert ist unterbewertet, Kurs 25 % darueber ueberbewertet
    // (vorher -10 nach unten: ein Kurs 11 % ueber dem Wert hiess schon ueberbewertet, eine Marge von 24 % nur fair).
    const val KAUFEN_AB = 25.0
    const val VERKAUFEN_UNTER = -KAUFEN_AB

    // Liegt der Kurs ueber allen Modellwerten und mindestens so weit ueber dem Median, steht die Einstufung nicht auf Fair bewertet:
    // Alle Modelle sagen dasselbe, auch wenn die Marge unter der Grundschwelle bleibt.
    const val SPANNE_MARGE_MIN = 10.0

    // 1: kein Modellwert liegt ueber dem Kurs, -1: alle liegen darueber, sonst 0.
    fun seiteFuer(ueberKurs: Int?, anzahl: Int): Int = when {
        ueberKurs == null || anzahl <= 0 -> 0
        ueberKurs == 0 -> 1
        ueberKurs == anzahl -> -1
        else -> 0
    }

    enum class Einstufung { KAUFEN, HALTEN, VERKAUFEN }
    enum class Einordnung { UNTERBEWERTET, FAIR, UEBERBEWERTET }

    fun stufeFuer(sicherheitsmarge: Double): Einstufung = when {
        sicherheitsmarge >= KAUFEN_AB -> Einstufung.KAUFEN
        sicherheitsmarge >= VERKAUFEN_UNTER -> Einstufung.HALTEN
        else -> Einstufung.VERKAUFEN
    }

    fun ordnungFuer(e: Einstufung): Einordnung = when (e) {
        Einstufung.KAUFEN -> Einordnung.UNTERBEWERTET
        Einstufung.HALTEN -> Einordnung.FAIR
        Einstufung.VERKAUFEN -> Einordnung.UEBERBEWERTET
    }

    // [0.81] Waage (Fuer und Wider der Wertpapierseite, BullBear) im Urteil: Sie verschiebt beide Schwellen um bis zu
    // WAAGE_SCHIEBT Prozentpunkte (Waage +100 senkt die Kaufen-Schwelle, -100 hebt beide, die Verkaufen-Schwelle sinkt nie), linear dazwischen. Bei klar dagegen (Waage hoechstens
    // WAAGE_FALLE) gibt es kein Kaufen, hoechstens Halten: billig mit schweren Warnzeichen ist oft eine Wertfalle. Die
    // Einordnung (unter-, fair, ueberbewertet) der Gesamtspanne folgt der Einstufung; die Zeilen der einzelnen Modelle nutzen die Grundschwellen.
    const val WAAGE_SCHIEBT = 10.0
    const val WAAGE_FALLE = -50

    // [RM-29] Hat die Waage die Schwelle verschoben, die der Begruendungssatz der Einstufung nennt? Kaufen nennt die Kaufen-Schwelle,
    // Verkaufen die Verkaufen-Schwelle (sie sinkt nie, steigt nur bei negativer Waage), Halten beide.
    fun genannteSchwelleVerschoben(kaufenAb: Double, verkaufenUnter: Double, ergebnis: Einstufung): Boolean {
        val kaufen = kotlin.math.abs(kaufenAb - KAUFEN_AB) >= 0.05
        val verkaufen = kotlin.math.abs(verkaufenUnter - VERKAUFEN_UNTER) >= 0.05
        return when (ergebnis) {
            Einstufung.KAUFEN -> kaufen
            Einstufung.VERKAUFEN -> verkaufen
            else -> kaufen || verkaufen
        }
    }

    // Rechenweg der Einstufung: basis nach den Grundschwellen, kaufenAb und verkaufenUnter nach der Waage, schub in
    // Prozentpunkten (positiv: Schwellen gesenkt), falle: Kaufen wegen der Waage auf Halten gesetzt.
    class Herleitung(
        val marge: Double, val basis: Einstufung, val waage: Int?, val schub: Double,
        val kaufenAb: Double, val verkaufenUnter: Double, val falle: Boolean, val ergebnis: Einstufung,
        // [RM-11] Bank ohne bilanzbasiertes Modell (Residualeinkommen): Unterbewertet auf Fair bewertet gesetzt
        val bankFalle: Boolean = false,
        // 1: Kurs ueber allen Modellwerten, -1: unter allen, mit Marge ab SPANNE_MARGE_MIN statt Fair bewertet
        val spanne: Int = 0,
    )

    fun herleitung(sicherheitsmarge: Double, waage: Int?, bankOhneBilanz: Boolean = false, seite: Int = 0): Herleitung {
        val basis = stufeFuer(sicherheitsmarge)
        val w = waage?.coerceIn(-100, 100)
        val schub = (w ?: 0) / 100.0 * WAAGE_SCHIEBT
        val kaufenAb = KAUFEN_AB - schub
        // Eine gute Waage senkt nur die Kaufen-Schwelle. Die Verkaufen-Schwelle sinkt nie unter die Grundschwelle: ein Kurs
        // mehr als 25 % ueber dem Median bleibt ueberbewertet (vorher hob +100 die Grenze auf -35 und Apple stand bei -32 auf fair).
        val verkaufenUnter = VERKAUFEN_UNTER - minOf(schub, 0.0)
        val stufeRegel = when {
            sicherheitsmarge >= kaufenAb -> Einstufung.KAUFEN
            sicherheitsmarge >= verkaufenUnter -> Einstufung.HALTEN
            else -> Einstufung.VERKAUFEN
        }
        // Nur in Richtung Ueberbewertet: Ein Kaufurteil bleibt an Grundschwelle und Waage gebunden
        val spanne = if (stufeRegel == Einstufung.HALTEN && seite > 0 && sicherheitsmarge <= -SPANNE_MARGE_MIN) 1 else 0
        val stufe = if (spanne > 0) Einstufung.VERKAUFEN else stufeRegel
        val falle = stufe == Einstufung.KAUFEN && w != null && w <= WAAGE_FALLE
        // [RM-11] Eine Bank, deren Spanne nur aus Ertrags- und Dividendenmodellen besteht, kann als Value-Trap billig wirken
        // (schwache Erträge, aufgeblähte oder faule Kredite): ohne Modell auf Buchwert-Basis gibt es kein Unterbewertet
        val bankFalle = stufe == Einstufung.KAUFEN && bankOhneBilanz && !falle
        return Herleitung(
            sicherheitsmarge, basis, w, schub, kaufenAb, verkaufenUnter, falle, if (falle || bankFalle) Einstufung.HALTEN else stufe, bankFalle, spanne,
        )
    }

    // anzahl: Modelle mit Wert in der Spanne, ueberKurs: davon mit Wert ueber dem Kurs (null ohne Kurs). unten und oben:
    // Grenzen der Spanne. streuung: Breite der Spanne in Prozent des Medians. abstandMedian: Kurs gegen Median in Prozent
    // (negativ: Kurs unter dem Median). sicherheitsmarge: Median gegen Kurs in Prozent des Medians (Graham, positiv:
    // Kurs liegt unter dem Median). kursziel ist der Median; die Einstufung folgt aus Sicherheitsmarge und Waage
    // (herleitung), die Einordnung aus der Sicherheitsmarge allein (null ohne Kurs).
    class Gesamt(
        val anzahl: Int, val ueberKurs: Int?, val median: Double, val unten: Double, val oben: Double, val streuung: Double,
        val lage: Lage?, val abstandMedian: Double?, val sicherheitsmarge: Double?,
        val kursziel: Double = median,
        val waage: Int? = null,
        val bankOhneBilanz: Boolean = false,
        val herleitung: Herleitung? = sicherheitsmarge?.let { herleitung(it, waage, bankOhneBilanz, seiteFuer(ueberKurs, anzahl)) },
        val einstufung: Einstufung? = herleitung?.ergebnis,
        // Die Einordnung folgt der Einstufung (mit der Waage), damit „Fair bewertet“ und „Kaufen“ nie nebeneinander stehen
        val einordnung: Einordnung? = herleitung?.let { ordnungFuer(it.ergebnis) },
    )

    // Die Werte, die in die Spanne zaehlen (anwendbare Modelle ohne Net-Net), aufsteigend.
    fun werte(ergebnisse: List<Ergebnis>): List<Double> =
        ergebnisse.filter { it.modell.gesamt && it.anwendbar }.mapNotNull { it.wertJeAktie?.takeIf { v -> v > 0 && v.isFinite() } }.sorted()

    // Erweiterte Bewertungsmodelle (0.85: EV/FCF, Entity-FCF, EVA, REIT P/FFO & AFFO, Dividend H-Model, Rule of 40, Ohlson O-Score).
    fun erweitert(e: Eingabe): Bewertungsmodelle085.Stand = Bewertungsmodelle085.alle(e)

    // Gesamteinordnung aus den Modellen mit Wert, die in die Spanne zaehlen (nicht Net-Net); null mit weniger als drei.
    // waage: Wert der Waage (-100 bis +100), null ohne Waage (dann gelten die Grundschwellen).
    // kennzahlenFehlen: Gewinn je Aktie, Boersenwert oder KGV der Seite fehlen. Dann ist ein Median ueber dem 1,8-Fachen oder unter dem
    // 0,45-Fachen des Kurses ein Zeichen falscher Eingaben und fuehrt zu keinem Urteil.
    fun gesamt(
        ergebnisse: List<Ergebnis>,
        kurs: Double?,
        waage: Int? = null,
        kennzahlenFehlen: Boolean = false,
        zusatzWerte: List<Double> = emptyList(),
    ): Gesamt? {
        val w = (werte(ergebnisse) + zusatzWerte.filter { it > 0 && it.isFinite() }).sorted()
        if (w.size < SPANNE_MIN_MODELLE) return null
        val med = median(w) ?: return null
        if (Runde20.medianUnplausibel(med, kurs, kennzahlenFehlen)) return null
        val unten = if (w.size >= VIERTEL_AB) quantil(w, 0.25) else w.first()
        val oben = if (w.size >= VIERTEL_AB) quantil(w, 0.75) else w.last()
        val k = kurs?.takeIf { it > 0 && it.isFinite() }
        val lage = k?.let { if (it < unten) Lage.UNTER_SPANNE else if (it > oben) Lage.UEBER_SPANNE else Lage.IN_SPANNE }
        // [RM-11] Bank erkannt am Grund BANK der ausgeschlossenen Modelle (alle()); bilanzbasiert ist das Residualeinkommen
        // und gilt nur, wenn dieses Modell selbst ueber dem Kurs liegt (sonst widerspricht die Bilanz den Ertragsmodellen)
        val residual = ergebnisse.firstOrNull { it.modell == Modell.RESIDUAL && it.anwendbar }?.wertJeAktie
        val bilanzSagtGuenstig = residual != null && (k == null || residual > k)
        val bankOhneBilanz = ergebnisse.any { !it.anwendbar && it.grund == Grund.BANK } && !bilanzSagtGuenstig
        return Gesamt(
            w.size, k?.let { kk -> w.count { it > kk } }, med, unten, oben, (oben - unten) / med * 100.0,
            lage, k?.let { (it / med - 1.0) * 100.0 }, k?.let { (1.0 - it / med) * 100.0 }, waage = waage,
            bankOhneBilanz = bankOhneBilanz,
        )
    }

    // ---------------------------------------------------------------- Qualitaetspruefung

    // Piotroski, Altman, Beneish und Ohlson O-Score neben den Werten; Banken, Versicherer und Finanzwerte sind wie dort ausgenommen
    // (alle null), Immobilien ohne Altman. boersenwert in der Berichtswaehrung, nur fuer Altman der Hersteller.
    class Pruefung(
        val piotroski: Qualitaet.Piotroski?,
        val altman: Qualitaet.Altman?,
        val beneish: Beneish.Ergebnis?,
        val ohlson: Bewertungsmodelle085.OhlsonErgebnis? = null,
    )

    fun pruefung(jahre: List<Qualitaet.Jahr>, boersenwert: Double?, sektor: String, branche: String): Pruefung {
        if (Qualitaet.ausgenommen(sektor, branche)) return Pruefung(null, null, null, null)
        val j = jahre.sortedBy { it.ende }
        val letztes = j.lastOrNull()
        val z = letztes?.let { l -> Qualitaet.fassung(sektor, branche)?.let { Qualitaet.altman(l, boersenwert, it) } }
        return Pruefung(Qualitaet.piotroski(j), z, Beneish.berechne(j), Bewertungsmodelle085.ohlsonOScore(j))
    }
}
