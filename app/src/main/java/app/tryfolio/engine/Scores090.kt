package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.sqrt

// Weitere Bilanz-Scores (0.90), reine Rechnung aus den Jahresabschluessen (Qualitaet.Jahr, aelteste zuerst, hoechstens vier
// Jahre, weil Yahoo nicht mehr liefert). Fehlende Eingaben ergeben keinen Wert, nie eine Null. Banken, Versicherer und
// andere Finanzwerte prueft der Aufrufer vorher aus (Qualitaet.ausgenommen).
//
//  - Gross Profitability: Bruttogewinn je Bilanzsumme (Novy-Marx, "The Other Side of Value: The Gross Profitability Premium",
//    Journal of Financial Economics 108 (2013), https://econpapers.repec.org/RePEc:eee:jfinec:v:108:y:2013:i:1:p:1-28).
//  - Altman EM-Score: Z'' plus Konstante 3,25 (Altman, Hartzell, Peck 1995; IMF WP 2019/093,
//    https://www.imf.org/-/media/files/publications/wp/2019/wpiea2019093.pdf.md).
//  - Montier C-Score (Montier 2008, "Cooking the books"; Signale nach https://www.quant-investing.com/glossary/c-score-montier
//    und https://www.gmtresearch.com/montiers-c-score).
//  - Mohanram G-Score (Mohanram 2005, "Separating Winners from Losers among Lowbook-to-Market Stocks using Financial Statement
//    Analysis", Review of Accounting Studies 10; Signale nach https://www.aaii.com/journal/article/20261-segmenting-growth-stocks-with-the-g-score).
//  - QMJ-light: Perzentile aus Profitabilitaet, Wachstum, Sicherheit, Ausschuettung (Asness, Frazzini, Pedersen, "Quality
//    Minus Junk", Review of Accounting Studies 24 (2019), https://papers.ssrn.com/abstract=2312432); vereinfachte Fassung.
object Scores090 {

    private fun teil(a: Double?, b: Double?): Double? = if (a != null && b != null && b > 0.0 && a.isFinite() && b.isFinite()) a / b else null
    private fun pos(x: Double?): Double? = x?.takeIf { it.isFinite() && it > 0.0 }

    // ------------------------------------------------------------ Gross Profitability

    // Bruttogewinn durch Bilanzsumme des Jahres als Verhaeltnis (0,2 = 20 %); null ohne Bruttogewinn (Finanzwerte fuehren keinen)
    // oder ohne positive Bilanzsumme. Novy-Marx teilt durch die Aktiva zum Jahresende.
    fun grossProfitability(j: Qualitaet.Jahr): Double? = teil(j.bruttogewinn, j.bilanzsumme)

    // ------------------------------------------------------------ Altman EM-Score

    // Z'' plus 3,25: Altmans Fassung fuer Schwellenlaender (Altman, Hartzell, Peck 1995). Die Zonen verschieben sich um dieselbe
    // Konstante: Z'' sicher ueber 2,6 und gefaehrdet unter 1,1 ergibt hier ueber 5,85 und unter 4,35.
    const val EM_KONSTANTE = 3.25
    const val EM_SICHER = 2.6 + EM_KONSTANTE
    const val EM_GEFAEHRDET = 1.1 + EM_KONSTANTE

    data class AltmanEm(val z: Double, val zone: Qualitaet.Zone)

    fun zoneEm(z: Double): Qualitaet.Zone = when {
        z > EM_SICHER -> Qualitaet.Zone.SICHER
        z >= EM_GEFAEHRDET -> Qualitaet.Zone.GRAU
        else -> Qualitaet.Zone.GEFAEHRDET
    }

    // Aus demselben Jahr wie Z'' (Buchwert statt Boersenwert, ohne Umsatz); die Buyback-Regel gilt wie bei Z''
    // (negatives Buch-Eigenkapital durch Rueckkaeufe bei starkem Geschaeft ist kein Krisenzeichen).
    fun altmanEm(jRoh: Qualitaet.Jahr): AltmanEm? {
        val a = Qualitaet.altman(jRoh, null, Qualitaet.Fassung.ANDERE) ?: return null
        val z = a.z + EM_KONSTANTE
        val zone = zoneEm(z)
        val j = Qualitaet.einheitBereinigt(listOf(jRoh)).first()
        return AltmanEm(z, if (zone == Qualitaet.Zone.GEFAEHRDET && Qualitaet.istBuybackBluechip(j)) Qualitaet.Zone.GRAU else zone)
    }

    // ------------------------------------------------------------ Montier C-Score

    object MontierC {
        // Quant Investing: Werte von 4 bis 6 weisen auf moegliche Bilanzkosmetik hin. Montier selbst nannte in seiner Studie
        // Werte ab 5 (Snippet, GMT Research); die App nimmt die niedrigere Schwelle der gelesenen Quelle.
        const val AUFFAELLIG_AB = 4

        // Hohes Wachstum der Bilanzsumme: mehr als 10 % im Jahr. Die Zahl nennt nur GMT Research (gelesen), nicht Montiers Original.
        const val VERMOEGENSWACHSTUM_HOCH = 0.10

        // Mindestens so viele der sechs Signale muessen pruefbar sein (Firmen ohne Vorraete haben nur fuenf).
        const val MIN_GEPRUEFT = 5

        enum class Signal { ERTRAG_CASHFLOW, FORDERUNGSTAGE, VORRATSTAGE, SONSTIGES_UMLAUF, ABSCHREIBUNG, VERMOEGENSWACHSTUM }

        data class Ergebnis(val jahr: String, val vorjahr: String, val signale: Map<Signal, Boolean?>) {
            val punkte: Int get() = signale.values.count { it == true }
            val geprueft: Int get() = signale.values.count { it != null }
            val auffaellig: Boolean get() = punkte >= AUFFAELLIG_AB
        }

        private fun mehr(a: Double?, b: Double?): Boolean? = if (a != null && b != null) a > b else null

        // Juengstes Jahr gegen das Vorjahr (aelteste zuerst); null mit weniger als zwei Jahren oder weniger als MIN_GEPRUEFT Signalen.
        fun berechne(jahreRoh: List<Qualitaet.Jahr>): Ergebnis? {
            val jahre = Qualitaet.einheitBereinigt(jahreRoh)
            if (jahre.size < 2) return null
            val j = jahre[jahre.size - 1]
            val v = jahre[jahre.size - 2]
            // 1. Luecke zwischen Gewinn und operativem Cashflow, je Bilanzsumme, waechst
            fun luecke(x: Qualitaet.Jahr): Double? = if (x.nettogewinn != null && x.cashflow != null) teil(x.nettogewinn - x.cashflow, x.bilanzsumme) else null
            // 2. Forderungstage (Forderungen durch Umsatz mal 365)
            fun dso(x: Qualitaet.Jahr): Double? = teil(x.forderungen, x.umsatz)?.times(365.0)
            // 3. Vorratstage (Vorraete durch Umsatzkosten mal 365; ohne Bruttogewinn gilt der Umsatz)
            fun dsi(x: Qualitaet.Jahr): Double? {
                val kosten = if (x.umsatz != null && x.bruttogewinn != null) x.umsatz - x.bruttogewinn else x.umsatz
                return teil(x.vorraete, kosten)?.times(365.0)
            }
            // 4. Sonstiges Umlaufvermoegen je Umsatz
            fun sonst(x: Qualitaet.Jahr): Double? = teil(x.sonstigesUmlauf, x.umsatz)
            // 5. Abschreibungen je Sachanlagen vor Abschreibung: Rueckgang ist das Signal
            fun abschr(x: Qualitaet.Jahr): Double? = teil(x.abschreibungen?.takeIf { it >= 0.0 }, x.sachanlagenBrutto)
            val wachstum = teil(j.bilanzsumme, v.bilanzsumme)?.minus(1.0)
            val signale = linkedMapOf(
                Signal.ERTRAG_CASHFLOW to mehr(luecke(j), luecke(v)),
                Signal.FORDERUNGSTAGE to mehr(dso(j), dso(v)),
                Signal.VORRATSTAGE to mehr(dsi(j), dsi(v)),
                Signal.SONSTIGES_UMLAUF to mehr(sonst(j), sonst(v)),
                Signal.ABSCHREIBUNG to mehr(abschr(v), abschr(j)),
                Signal.VERMOEGENSWACHSTUM to wachstum?.let { it > VERMOEGENSWACHSTUM_HOCH + 1e-9 },
            )
            val e = Ergebnis(j.ende, v.ende, signale)
            return e.takeIf { it.geprueft >= MIN_GEPRUEFT }
        }
    }

    // ------------------------------------------------------------ Rohwerte je Aktie (Mohanram G, QMJ-light)

    // Verhaeltnisse aus den Jahresabschluessen, alle auf die Bilanzsumme des Jahresendes (Mohanram nimmt den Jahresanfang;
    // mit den vier Jahren von Yahoo bliebe sonst zu wenig fuer die Streuung). Anteile als Verhaeltnis (0,1 = 10 %).
    data class Roh(
        val roa: Double? = null,
        val cashflowRoa: Double? = null,
        val cashflowUeberGewinn: Boolean? = null,
        // Streuung (Standardabweichung) der Gesamtkapitalrendite und des Umsatzwachstums ueber die vorhandenen Jahre
        val roaStreuung: Double? = null,
        val umsatzStreuung: Double? = null,
        val forschung: Double? = null,
        val capex: Double? = null,
        val werbung: Double? = null,
        val grossProfit: Double? = null,
        // Aenderung der Gross Profitability vom aeltesten zum juengsten Jahr, in Verhaeltnispunkten
        val grossProfitWandel: Double? = null,
        val schuldenQuote: Double? = null,
        val ausschuettung: Double? = null,
    )

    // Mindestzahl der Jahre fuer die Streuung der Rendite (Mohanram: fuenf, Yahoo liefert vier) und des Wachstums (drei Aenderungen).
    const val STREUUNG_MIN_JAHRE = 4

    private fun streuung(w: List<Double>): Double? {
        if (w.size < 2) return null
        val m = w.average()
        return sqrt(w.sumOf { (it - m) * (it - m) } / (w.size - 1))
    }

    fun roh(jahreRoh: List<Qualitaet.Jahr>): Roh? {
        val jahre = Qualitaet.einheitBereinigt(jahreRoh)
        val j = jahre.lastOrNull() ?: return null
        val roaReihe = jahre.mapNotNull { teil(it.nettogewinn, it.bilanzsumme) }
        val wachstum = jahre.zipWithNext().mapNotNull { (a, b) -> if (pos(a.umsatz) != null && pos(b.umsatz) != null) b.umsatz!! / a.umsatz!! - 1.0 else null }
        val gpReihe = jahre.mapNotNull { grossProfitability(it) }
        val ersterGp = jahre.firstOrNull()?.let { grossProfitability(it) }
        val letzterGp = grossProfitability(j)
        val ausschuettung = if (j.dividenden == null && j.rueckkauf == null) null else teil((j.dividenden ?: 0.0) + (j.rueckkauf ?: 0.0), j.bilanzsumme)
        return Roh(
            roa = teil(j.nettogewinn, j.bilanzsumme),
            cashflowRoa = teil(j.cashflow, j.bilanzsumme),
            cashflowUeberGewinn = if (j.cashflow != null && j.nettogewinn != null) j.cashflow > j.nettogewinn else null,
            roaStreuung = if (jahre.size >= STREUUNG_MIN_JAHRE && roaReihe.size >= STREUUNG_MIN_JAHRE) streuung(roaReihe) else null,
            umsatzStreuung = if (jahre.size >= STREUUNG_MIN_JAHRE && wachstum.size >= STREUUNG_MIN_JAHRE - 1) streuung(wachstum) else null,
            forschung = teil(j.forschung, j.bilanzsumme),
            capex = teil(j.capex?.let { abs(it) }, j.bilanzsumme),
            werbung = teil(j.werbung, j.bilanzsumme),
            grossProfit = letzterGp,
            grossProfitWandel = if (gpReihe.size >= 2 && ersterGp != null && letzterGp != null && jahre.size >= 2) letzterGp - ersterGp else null,
            schuldenQuote = teil(j.verbindlichkeiten, j.bilanzsumme),
            ausschuettung = ausschuettung,
        )
    }

    // ------------------------------------------------------------ Felder fuer die Finder-Vorlagen

    // Nur Jahresabschluesse, die nicht aelter sind als FinderRaster.FRISCH_TAGE. mitFeldern: der Abruf hat Schulden und Kasse
    // angefragt (wie FinderRaster.bilanzWerte). boersenwert in der Berichtswaehrung.
    //  - EV_EBITDA: Unternehmenswert (Boersenwert plus Schulden minus Kasse) durch EBIT plus Abschreibungen, nur bei positivem EBITDA.
    //  - SHAREHOLDER_YIELD: gezahlte Dividenden plus Rueckkaeufe des Jahres in Prozent des Boersenwerts (O'Shaughnessy: Dividenden-
    //    und Rueckkaufrendite). Fehlt eine der beiden Angaben, zaehlt sie null, fehlen beide, fehlt der Wert.
    //  - BAZIN_RENDITE: mittlere gezahlte Dividende der vorhandenen Jahre (Bazin nimmt fuenf, Yahoo liefert vier; mindestens drei)
    //    in Prozent des heutigen Boersenwerts (Naeherung fuer die Dividende je Aktie durch den Kurs).
    //  - UMSATZ_WACHSTUM: Umsatzwachstum je Jahr ueber die Spanne (Vergangenheitswachstum der Lakonishok-Vorlage).
    fun bilanzWerte(jahreRoh: List<Qualitaet.Jahr>, boersenwert: Double?, mitFeldern: Boolean, jetzt: Long = System.currentTimeMillis()): Map<FinderVorlagen.Feld, Double> {
        val jahre = Qualitaet.einheitBereinigt(jahreRoh, boersenwert)
        val j = jahre.lastOrNull() ?: return emptyMap()
        val ende = Historie078.datum(j.ende) ?: return emptyMap()
        if (jetzt / 86_400_000L - ende > FinderRaster.FRISCH_TAGE) return emptyMap()
        val aus = HashMap<FinderVorlagen.Feld, Double>()
        fun setze(f: FinderVorlagen.Feld, v: Double?) { if (v != null && v.isFinite()) aus[f] = v }
        val mv = pos(boersenwert)
        setze(FinderVorlagen.Feld.GP_BILANZ, grossProfitability(j)?.times(100.0))
        if (mv != null && mitFeldern) {
            val kasse = j.kasse
            val ebit = j.ebit
            val abschr = j.abschreibungen
            if (kasse != null && ebit != null && abschr != null) {
                val ev = mv + (j.gesamtschulden ?: 0.0) - kasse
                val ebitda = ebit + abschr
                if (ev > 0.0 && ebitda > 0.0) setze(FinderVorlagen.Feld.EV_EBITDA, ev / ebitda)
            }
        }
        if (mv != null && (j.dividenden != null || j.rueckkauf != null)) {
            setze(FinderVorlagen.Feld.SHAREHOLDER_YIELD, ((j.dividenden ?: 0.0) + (j.rueckkauf ?: 0.0)) / mv * 100.0)
        }
        val div = jahre.mapNotNull { it.dividenden }
        if (mv != null && div.size >= BAZIN_MIN_JAHRE) setze(FinderVorlagen.Feld.BAZIN_RENDITE, div.average() / mv * 100.0)
        val erster = jahre.first()
        val spanne = jahre.size - 1
        if (spanne >= 1 && pos(erster.umsatz) != null && pos(j.umsatz) != null) {
            setze(FinderVorlagen.Feld.UMSATZ_WACHSTUM, (Math.pow(j.umsatz!! / erster.umsatz!!, 1.0 / spanne) - 1.0) * 100.0)
        }
        return aus
    }

    // Bazin rechnet mit dem Schnitt von fuenf Jahren; Yahoo liefert vier, mindestens drei muessen eine Dividende nennen.
    const val BAZIN_MIN_JAHRE = 3

    // ------------------------------------------------------------ Mohanram G-Score

    object MohanramG {
        // Anwendbar nur bei hohem Kurs-Buchwert-Verhaeltnis (niedriges Buch-/Marktwert-Verhaeltnis, Wachstumswerte): das oberste
        // Quintil des Markts (Mohanram 2005 untersucht das unterste B/M-Drittel bis -Quintil; AAII nimmt die obersten 20 % nach KBV).
        const val KBV_ANTEIL = 0.20

        // Ohne Vergleichsliste (weniger als KBV_LISTE_MIN Werte mit KBV) gilt diese feste Untergrenze als Naeherung.
        const val KBV_FEST = 4.0
        const val KBV_LISTE_MIN = 30

        // Mindestens so viele der acht Signale muessen pruefbar sein (Werbung und Forschung fuehrt Yahoo oft nicht).
        const val MIN_GEPRUEFT = 6

        // Vergleichsgruppe: die Branche, wenn sie mindestens so viele Werte mit der Kennzahl hat, sonst der Sektor, sonst die Liste.
        const val MIN_GRUPPE = 10

        data class Ergebnis(val punkte: Int, val geprueft: Int) {
            // Auf acht Signale hochgerechnet, damit Werte mit unterschiedlich vielen pruefbaren Signalen vergleichbar sind
            val hochgerechnet: Double get() = punkte * 8.0 / geprueft
        }

        // Untergrenze des KBV fuer die Anwendbarkeit in dieser Liste
        fun kbvGrenze(kbvListe: List<Double>): Double {
            val s = kbvListe.filter { it.isFinite() && it > 0.0 }.sorted()
            if (s.size < KBV_LISTE_MIN) return KBV_FEST
            val n = Math.ceil(s.size * KBV_ANTEIL - 1e-9).toInt().coerceIn(1, s.size)
            return s[s.size - n]
        }

        // Punkte einer Aktie gegen die Mediane ihrer Gruppe. median(feld) liefert den Median der Gruppe oder null.
        fun bewerten(r: Roh, median: (Feld) -> Double?): Ergebnis? {
            fun ueber(x: Double?, f: Feld): Boolean? { val m = median(f); return if (x != null && m != null) x > m else null }
            fun unter(x: Double?, f: Feld): Boolean? { val m = median(f); return if (x != null && m != null) x < m else null }
            val s = listOf(
                ueber(r.roa, Feld.ROA), ueber(r.cashflowRoa, Feld.CASHFLOW_ROA), r.cashflowUeberGewinn,
                unter(r.roaStreuung, Feld.ROA_STREUUNG), unter(r.umsatzStreuung, Feld.UMSATZ_STREUUNG),
                ueber(r.forschung, Feld.FORSCHUNG), ueber(r.capex, Feld.CAPEX), ueber(r.werbung, Feld.WERBUNG),
            )
            val geprueft = s.count { it != null }
            if (geprueft < MIN_GEPRUEFT) return null
            return Ergebnis(s.count { it == true }, geprueft)
        }

        enum class Feld { ROA, CASHFLOW_ROA, ROA_STREUUNG, UMSATZ_STREUUNG, FORSCHUNG, CAPEX, WERBUNG }

        fun wert(r: Roh, f: Feld): Double? = when (f) {
            Feld.ROA -> r.roa
            Feld.CASHFLOW_ROA -> r.cashflowRoa
            Feld.ROA_STREUUNG -> r.roaStreuung
            Feld.UMSATZ_STREUUNG -> r.umsatzStreuung
            Feld.FORSCHUNG -> r.forschung
            Feld.CAPEX -> r.capex
            Feld.WERBUNG -> r.werbung
        }
    }

    // ------------------------------------------------------------ QMJ-light

    object Qmj {
        // Mindestzahl der sieben Bausteine mit Perzentil
        const val MIN_BAUSTEINE = 4

        // Bausteine: hoeher besser, ausser Schuldenquote und Streuung der Rendite
        enum class Baustein(val hoeherBesser: Boolean) {
            GROSS_PROFIT(true), ROA(true), CASHFLOW_ROA(true), WANDEL(true), SCHULDEN(false), STREUUNG(false), AUSSCHUETTUNG(true)
        }

        fun wert(r: Roh, b: Baustein): Double? = when (b) {
            Baustein.GROSS_PROFIT -> r.grossProfit
            Baustein.ROA -> r.roa
            Baustein.CASHFLOW_ROA -> r.cashflowRoa
            Baustein.WANDEL -> r.grossProfitWandel
            Baustein.SCHULDEN -> r.schuldenQuote
            Baustein.STREUUNG -> r.roaStreuung
            Baustein.AUSSCHUETTUNG -> r.ausschuettung
        }

        // Mittel der Perzentile (0 bis 100, hoeher ist besser); perzentil(baustein, wert) liefert das Perzentil in der Gruppe der Aktie.
        fun mittel(r: Roh, perzentil: (Baustein, Double) -> Double?): Double? {
            val ps = Baustein.entries.mapNotNull { b -> wert(r, b)?.let { perzentil(b, it) } }
            return if (ps.size >= MIN_BAUSTEINE) ps.average() else null
        }
    }

    // ------------------------------------------------------------ Listen: G-Score und QMJ-light fuer einen ganzen Markt

    private fun median(sortiert: DoubleArray): Double? = if (sortiert.isEmpty()) null
    else if (sortiert.size % 2 == 1) sortiert[sortiert.size / 2] else (sortiert[sortiert.size / 2 - 1] + sortiert[sortiert.size / 2]) / 2.0

    // Setzt Mohanram G-Score und QMJ-light in den Scores jeder Aktie der Liste, gemessen an Branche, Sektor und Markt der Liste.
    // Aktien ohne Rohwerte bleiben unveraendert.
    fun listenScores(liste: List<Aktienfinder.Daten>): List<Aktienfinder.Daten> {
        if (liste.none { it.scores.roh090 != null }) return liste
        val mitRoh = liste.filter { it.scores.roh090 != null }
        fun gruppeVon(d: Aktienfinder.Daten, ebene: Int): String = when (ebene) {
            0 -> d.branche
            1 -> Faktornoten.sektorVon(d.branche, d.sektor)
            else -> ""
        }
        // Sortierte Werte je (Kennzahl, Ebene, Gruppe)
        val cache = HashMap<Triple<String, Int, String>, DoubleArray>()
        fun sortiert(name: String, wert: (Roh) -> Double?, ebene: Int, gruppe: String): DoubleArray = cache.getOrPut(Triple(name, ebene, gruppe)) {
            mitRoh.filter { ebene == 2 || gruppeVon(it, ebene) == gruppe }.mapNotNull { wert(it.scores.roh090!!)?.takeIf { v -> v.isFinite() } }.toDoubleArray().also { it.sort() }
        }
        // Erste Ebene mit genug Werten
        fun gruppe(d: Aktienfinder.Daten, name: String, wert: (Roh) -> Double?): DoubleArray {
            for (e in 0..1) {
                val g = gruppeVon(d, e)
                if (g.isBlank()) continue
                val s = sortiert(name, wert, e, g)
                if (s.size >= MohanramG.MIN_GRUPPE) return s
            }
            return sortiert(name, wert, 2, "")
        }
        val kbvGrenze = MohanramG.kbvGrenze(liste.mapNotNull { it.kbv })
        return liste.map { d ->
            val r = d.scores.roh090 ?: return@map d
            val anwendbar = d.kbv != null && d.kbv > 0.0 && d.kbv >= kbvGrenze
            val g = if (!anwendbar) null else MohanramG.bewerten(r) { f -> median(gruppe(d, "g." + f.name) { x -> MohanramG.wert(x, f) }) }
            val q = Qmj.mittel(r) { b, w ->
                val s = gruppe(d, "q." + b.name) { x -> Qmj.wert(x, b) }
                if (s.size < MohanramG.MIN_GRUPPE) null else Faktornoten.perzentil(w, s, b.hoeherBesser)
            }
            d.copy(scores = d.scores.copy(gScore = g, gAnwendbar = anwendbar, qmj = q))
        }
    }
}
