package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.sqrt

// Further balance sheet scores (0.90), pure calculation from the annual financial statements (Qualitaet.Jahr, oldest first, at most four
// years, because Yahoo does not deliver more). Missing inputs give no value, never a zero. Banks, insurers and
// other financial securities are excluded by the caller beforehand (Qualitaet.ausgenommen).
//
//  - Gross Profitability: gross profit per total assets (Novy-Marx, "The Other Side of Value: The Gross Profitability Premium",
//    Journal of Financial Economics 108 (2013), https://econpapers.repec.org/RePEc:eee:jfinec:v:108:y:2013:i:1:p:1-28).
//  - Altman EM score: Z'' plus constant 3.25 (Altman, Hartzell, Peck 1995; IMF WP 2019/093,
//    https://www.imf.org/-/media/files/publications/wp/2019/wpiea2019093.pdf.md).
//  - Montier C score (Montier 2008, "Cooking the books"; signals according to https://www.quant-investing.com/glossary/c-score-montier
//    and https://www.gmtresearch.com/montiers-c-score).
//  - Mohanram G score (Mohanram 2005, "Separating Winners from Losers among Lowbook-to-Market Stocks using Financial Statement
//    Analysis", Review of Accounting Studies 10; signals according to https://www.aaii.com/journal/article/20261-segmenting-growth-stocks-with-the-g-score).
//  - QMJ light: percentiles from profitability, growth, safety, payout (Asness, Frazzini, Pedersen, "Quality
//    Minus Junk", Review of Accounting Studies 24 (2019), https://papers.ssrn.com/abstract=2312432); simplified version.
object Scores090 {

    private fun partOf(a: Double?, b: Double?): Double? = if (a != null && b != null && b > 0.0 && a.isFinite() && b.isFinite()) a / b else null
    private fun positionOrValue(x: Double?): Double? = x?.takeIf { it.isFinite() && it > 0.0 }

    // ------------------------------------------------------------ Gross Profitability

    // Gross profit divided by total assets of the year as a ratio (0,2 = 20 %); null without gross profit (financials carry none)
    // or without positive total assets. Novy-Marx divides by the assets at year end.
    fun grossProfitability(j: Qualitaet.Jahr): Double? = partOf(j.bruttogewinn, j.bilanzsumme)

    // ------------------------------------------------------------ Altman EM score

    // Z'' plus 3.25: Altman's version for emerging markets (Altman, Hartzell, Peck 1995). The zones shift by the same
    // constant: Z'' safe above 2.6 and distressed below 1.1 gives here above 5.85 and below 4.35.
    const val EM_KONSTANTE = 3.25
    const val EM_SICHER = 2.6 + EM_KONSTANTE
    const val EM_GEFAEHRDET = 1.1 + EM_KONSTANTE

    data class AltmanEm(val z: Double, val zone: Qualitaet.Zone)

    fun emZone(z: Double): Qualitaet.Zone = when {
        z > EM_SICHER -> Qualitaet.Zone.SICHER
        z >= EM_GEFAEHRDET -> Qualitaet.Zone.GRAU
        else -> Qualitaet.Zone.GEFAEHRDET
    }

    // From the same year as Z'' (book value instead of market value, without revenue); the buyback rule applies as for Z''
    // (negative book equity from buybacks with a strong business is not a sign of crisis).
    fun altmanEm(jRoh: Qualitaet.Jahr): AltmanEm? {
        val a = Qualitaet.altman(jRoh, null, Qualitaet.Fassung.ANDERE) ?: return null
        val z = a.z + EM_KONSTANTE
        val zone = emZone(z)
        val j = Qualitaet.unitCorrected(listOf(jRoh)).first()
        return AltmanEm(z, if (zone == Qualitaet.Zone.GEFAEHRDET && Qualitaet.isBuybackBluechip(j)) Qualitaet.Zone.GRAU else zone)
    }

    // ------------------------------------------------------------ Montier C score

    object MontierC {
        // Quant Investing: values from 4 to 6 point to possible window dressing. Montier himself named in his study
        // values from 5 (snippet, GMT Research); the app takes the lower threshold of the source read.
        const val AUFFAELLIG_AB = 4

        // High growth of total assets: more than 10 % per year. Only GMT Research (read) names the number, not Montier's original.
        const val VERMOEGENSWACHSTUM_HOCH = 0.10

        // At least this many of the six signals must be checkable (companies without inventories have only five).
        const val MIN_GEPRUEFT = 5

        enum class Signal { ERTRAG_CASHFLOW, FORDERUNGSTAGE, VORRATSTAGE, SONSTIGES_UMLAUF, ABSCHREIBUNG, VERMOEGENSWACHSTUM }

        data class Ergebnis(val jahr: String, val vorjahr: String, val signale: Map<Signal, Boolean?>) {
            val punkte: Int get() = signale.values.count { it == true }
            val geprueft: Int get() = signale.values.count { it != null }
            val auffaellig: Boolean get() = punkte >= AUFFAELLIG_AB
        }

        private fun isMoreThan(a: Double?, b: Double?): Boolean? = if (a != null && b != null) a > b else null

        // Latest year against the previous year (oldest first); null with fewer than two years or fewer than MIN_GEPRUEFT signals.
        fun computeFrom(jahreRoh: List<Qualitaet.Jahr>): Ergebnis? {
            val jahre = Qualitaet.unitCorrected(jahreRoh)
            if (jahre.size < 2) return null
            val j = jahre[jahre.size - 1]
            val v = jahre[jahre.size - 2]
            // 1. Gap between earnings and operating cash flow, per total assets, grows
            fun gapIn(x: Qualitaet.Jahr): Double? = if (x.nettogewinn != null && x.cashflow != null) partOf(x.nettogewinn - x.cashflow, x.bilanzsumme) else null
            // 2. Days sales outstanding (receivables divided by revenue times 365)
            fun dso(x: Qualitaet.Jahr): Double? = partOf(x.forderungen, x.umsatz)?.times(365.0)
            // 3. Inventory days (inventories divided by cost of goods sold times 365; without gross profit revenue applies)
            fun dsi(x: Qualitaet.Jahr): Double? {
                val kosten = if (x.umsatz != null && x.bruttogewinn != null) x.umsatz - x.bruttogewinn else x.umsatz
                return partOf(x.vorraete, kosten)?.times(365.0)
            }
            // 4. Other current assets per revenue
            fun sonst(x: Qualitaet.Jahr): Double? = partOf(x.sonstigesUmlauf, x.umsatz)
            // 5. Depreciation per property, plant and equipment before depreciation: a decline is the signal
            fun depreciationRate(x: Qualitaet.Jahr): Double? = partOf(x.abschreibungen?.takeIf { it >= 0.0 }, x.sachanlagenBrutto)
            val wachstum = partOf(j.bilanzsumme, v.bilanzsumme)?.minus(1.0)
            val signale = linkedMapOf(
                Signal.ERTRAG_CASHFLOW to isMoreThan(gapIn(j), gapIn(v)),
                Signal.FORDERUNGSTAGE to isMoreThan(dso(j), dso(v)),
                Signal.VORRATSTAGE to isMoreThan(dsi(j), dsi(v)),
                Signal.SONSTIGES_UMLAUF to isMoreThan(sonst(j), sonst(v)),
                Signal.ABSCHREIBUNG to isMoreThan(depreciationRate(v), depreciationRate(j)),
                Signal.VERMOEGENSWACHSTUM to wachstum?.let { it > VERMOEGENSWACHSTUM_HOCH + 1e-9 },
            )
            val e = Ergebnis(j.ende, v.ende, signale)
            return e.takeIf { it.geprueft >= MIN_GEPRUEFT }
        }
    }

    // ------------------------------------------------------------ Raw values per stock (Mohanram G, QMJ light)

    // Ratios from the annual financial statements, all on total assets at year end (Mohanram takes the start of the year;
    // with Yahoo's four years too little would otherwise remain for the dispersion). Shares as a ratio (0,1 = 10 %).
    data class Roh(
        val roa: Double? = null,
        val cashflowRoa: Double? = null,
        val cashflowUeberGewinn: Boolean? = null,
        // Dispersion (standard deviation) of return on assets and revenue growth over the available years
        val roaStreuung: Double? = null,
        val umsatzStreuung: Double? = null,
        val forschung: Double? = null,
        val capex: Double? = null,
        val werbung: Double? = null,
        val grossProfit: Double? = null,
        // Change of gross profitability from the oldest to the latest year, in ratio points
        val grossProfitWandel: Double? = null,
        val schuldenQuote: Double? = null,
        val ausschuettung: Double? = null,
    )

    // Minimum number of years for the dispersion of return (Mohanram: five, Yahoo delivers four) and of growth (three changes).
    const val STREUUNG_MIN_JAHRE = 4

    private fun dispersionOf(w: List<Double>): Double? {
        if (w.size < 2) return null
        val m = w.average()
        return sqrt(w.sumOf { (it - m) * (it - m) } / (w.size - 1))
    }

    fun rawForm(jahreRoh: List<Qualitaet.Jahr>): Roh? {
        val jahre = Qualitaet.unitCorrected(jahreRoh)
        val j = jahre.lastOrNull() ?: return null
        val roaReihe = jahre.mapNotNull { partOf(it.nettogewinn, it.bilanzsumme) }
        val wachstum = jahre.zipWithNext().mapNotNull { (a, b) -> if (positionOrValue(a.umsatz) != null && positionOrValue(b.umsatz) != null) b.umsatz!! / a.umsatz!! - 1.0 else null }
        val gpReihe = jahre.mapNotNull { grossProfitability(it) }
        val ersterGp = jahre.firstOrNull()?.let { grossProfitability(it) }
        val letzterGp = grossProfitability(j)
        val ausschuettung = if (j.dividenden == null && j.rueckkauf == null) null else partOf((j.dividenden ?: 0.0) + (j.rueckkauf ?: 0.0), j.bilanzsumme)
        return Roh(
            roa = partOf(j.nettogewinn, j.bilanzsumme),
            cashflowRoa = partOf(j.cashflow, j.bilanzsumme),
            cashflowUeberGewinn = if (j.cashflow != null && j.nettogewinn != null) j.cashflow > j.nettogewinn else null,
            roaStreuung = if (jahre.size >= STREUUNG_MIN_JAHRE && roaReihe.size >= STREUUNG_MIN_JAHRE) dispersionOf(roaReihe) else null,
            umsatzStreuung = if (jahre.size >= STREUUNG_MIN_JAHRE && wachstum.size >= STREUUNG_MIN_JAHRE - 1) dispersionOf(wachstum) else null,
            forschung = partOf(j.forschung, j.bilanzsumme),
            capex = partOf(j.capex?.let { abs(it) }, j.bilanzsumme),
            werbung = partOf(j.werbung, j.bilanzsumme),
            grossProfit = letzterGp,
            grossProfitWandel = if (gpReihe.size >= 2 && ersterGp != null && letzterGp != null && jahre.size >= 2) letzterGp - ersterGp else null,
            schuldenQuote = partOf(j.verbindlichkeiten, j.bilanzsumme),
            ausschuettung = ausschuettung,
        )
    }

    // ------------------------------------------------------------ Fields for the finder templates

    // Only annual statements that are not older than FinderRaster.FRISCH_TAGE. mitFeldern: the fetch requested debt and
    // cash (as FinderRaster.balanceSheetValues). boersenwert in the reporting currency.
    //  - EV_EBITDA: enterprise value (market cap plus debt minus cash) divided by EBIT plus depreciation and amortization, only with positive EBITDA.
    //  - SHAREHOLDER_YIELD: dividends paid plus buybacks of the year in percent of market cap (O'Shaughnessy: dividend
    //    and buyback yield). If one of the two items is missing, it counts as zero; if both are missing, the value is missing.
    //  - BAZIN_RENDITE: average dividend paid of the available years (Bazin takes five, Yahoo delivers four; at least three)
    //    in percent of today's market cap (approximation of dividend per share divided by price).
    //  - UMSATZ_WACHSTUM: revenue growth per year over the span (past growth of the Lakonishok template).
    fun balanceSheetValues(jahreRoh: List<Qualitaet.Jahr>, boersenwert: Double?, mitFeldern: Boolean, jetzt: Long = System.currentTimeMillis()): Map<FinderVorlagen.Feld, Double> {
        val jahre = Qualitaet.unitCorrected(jahreRoh, boersenwert)
        val j = jahre.lastOrNull() ?: return emptyMap()
        val ende = Historie078.dateOf(j.ende) ?: return emptyMap()
        if (jetzt / 86_400_000L - ende > FinderRaster.FRISCH_TAGE) return emptyMap()
        val aus = HashMap<FinderVorlagen.Feld, Double>()
        fun setValueOf(f: FinderVorlagen.Feld, v: Double?) { if (v != null && v.isFinite()) aus[f] = v }
        val mv = positionOrValue(boersenwert)
        setValueOf(FinderVorlagen.Feld.GP_BILANZ, grossProfitability(j)?.times(100.0))
        if (mv != null && mitFeldern) {
            val kasse = j.kasse
            val ebit = j.ebit
            val abschr = j.abschreibungen
            if (kasse != null && ebit != null && abschr != null) {
                val ev = mv + (j.gesamtschulden ?: 0.0) - kasse
                val ebitda = ebit + abschr
                if (ev > 0.0 && ebitda > 0.0) setValueOf(FinderVorlagen.Feld.EV_EBITDA, ev / ebitda)
            }
        }
        if (mv != null && (j.dividenden != null || j.rueckkauf != null)) {
            setValueOf(FinderVorlagen.Feld.SHAREHOLDER_YIELD, ((j.dividenden ?: 0.0) + (j.rueckkauf ?: 0.0)) / mv * 100.0)
        }
        val div = jahre.mapNotNull { it.dividenden }
        if (mv != null && div.size >= BAZIN_MIN_JAHRE) setValueOf(FinderVorlagen.Feld.BAZIN_RENDITE, div.average() / mv * 100.0)
        val erster = jahre.first()
        val spanne = jahre.size - 1
        if (spanne >= 1 && positionOrValue(erster.umsatz) != null && positionOrValue(j.umsatz) != null) {
            setValueOf(FinderVorlagen.Feld.UMSATZ_WACHSTUM, (Math.pow(j.umsatz!! / erster.umsatz!!, 1.0 / spanne) - 1.0) * 100.0)
        }
        return aus
    }

    // Bazin calculates with the average of five years; Yahoo delivers four, at least three must report a dividend.
    const val BAZIN_MIN_JAHRE = 3

    // ------------------------------------------------------------ Mohanram G score

    object MohanramG {
        // Applicable only with a high price-to-book ratio (low book-to-market ratio, growth stocks): the top
        // quintile of the market (Mohanram 2005 studies the lowest B/M third to quintile; AAII takes the top 20 % by P/B).
        const val KBV_ANTEIL = 0.20

        // Without a comparison list (fewer than KBV_LISTE_MIN securities with P/B) this fixed lower limit applies as approximation.
        const val KBV_FEST = 4.0
        const val KBV_LISTE_MIN = 30

        // At least this many of the eight signals must be checkable (Yahoo often does not carry advertising and research).
        const val MIN_GEPRUEFT = 6

        // Comparison group: the industry if it has at least this many securities with the metric, otherwise the sector, otherwise the list.
        const val MIN_GRUPPE = 10

        data class Ergebnis(val punkte: Int, val geprueft: Int) {
            // Scaled up to eight signals so that securities with different numbers of checkable signals are comparable
            val hochgerechnet: Double get() = punkte * 8.0 / geprueft
        }

        // Lower limit of P/B for applicability in this list
        fun pbLimit(kbvListe: List<Double>): Double {
            val s = kbvListe.filter { it.isFinite() && it > 0.0 }.sorted()
            if (s.size < KBV_LISTE_MIN) return KBV_FEST
            val n = Math.ceil(s.size * KBV_ANTEIL - 1e-9).toInt().coerceIn(1, s.size)
            return s[s.size - n]
        }

        // Points of a stock against the medians of its group. median(feld) returns the median of the group or null.
        fun assess(r: Roh, median: (Feld) -> Double?): Ergebnis? {
            fun isAboveLimit(x: Double?, f: Feld): Boolean? { val m = median(f); return if (x != null && m != null) x > m else null }
            fun unter(x: Double?, f: Feld): Boolean? { val m = median(f); return if (x != null && m != null) x < m else null }
            val s = listOf(
                isAboveLimit(r.roa, Feld.ROA), isAboveLimit(r.cashflowRoa, Feld.CASHFLOW_ROA), r.cashflowUeberGewinn,
                unter(r.roaStreuung, Feld.ROA_STREUUNG), unter(r.umsatzStreuung, Feld.UMSATZ_STREUUNG),
                isAboveLimit(r.forschung, Feld.FORSCHUNG), isAboveLimit(r.capex, Feld.CAPEX), isAboveLimit(r.werbung, Feld.WERBUNG),
            )
            val geprueft = s.count { it != null }
            if (geprueft < MIN_GEPRUEFT) return null
            return Ergebnis(s.count { it == true }, geprueft)
        }

        enum class Feld { ROA, CASHFLOW_ROA, ROA_STREUUNG, UMSATZ_STREUUNG, FORSCHUNG, CAPEX, WERBUNG }

        fun valueFor(r: Roh, f: Feld): Double? = when (f) {
            Feld.ROA -> r.roa
            Feld.CASHFLOW_ROA -> r.cashflowRoa
            Feld.ROA_STREUUNG -> r.roaStreuung
            Feld.UMSATZ_STREUUNG -> r.umsatzStreuung
            Feld.FORSCHUNG -> r.forschung
            Feld.CAPEX -> r.capex
            Feld.WERBUNG -> r.werbung
        }
    }

    // ------------------------------------------------------------ QMJ light

    object Qmj {
        // Minimum number of the seven building blocks with a percentile
        const val MIN_BAUSTEINE = 4

        // Building blocks: higher is better, except debt ratio and dispersion of return
        enum class Baustein(val hoeherBesser: Boolean) {
            GROSS_PROFIT(true), ROA(true), CASHFLOW_ROA(true), WANDEL(true), SCHULDEN(false), STREUUNG(false), AUSSCHUETTUNG(true)
        }

        fun valueFor(r: Roh, b: Baustein): Double? = when (b) {
            Baustein.GROSS_PROFIT -> r.grossProfit
            Baustein.ROA -> r.roa
            Baustein.CASHFLOW_ROA -> r.cashflowRoa
            Baustein.WANDEL -> r.grossProfitWandel
            Baustein.SCHULDEN -> r.schuldenQuote
            Baustein.STREUUNG -> r.roaStreuung
            Baustein.AUSSCHUETTUNG -> r.ausschuettung
        }

        // Mean of the percentiles (0 to 100, higher is better); perzentil(baustein, wert) returns the percentile in the stock's group.
        fun meanOf(r: Roh, perzentil: (Baustein, Double) -> Double?): Double? {
            val ps = Baustein.entries.mapNotNull { b -> valueFor(r, b)?.let { perzentil(b, it) } }
            return if (ps.size >= MIN_BAUSTEINE) ps.average() else null
        }
    }

    // ------------------------------------------------------------ Lists: G score and QMJ light for a whole market

    private fun median(sortiert: DoubleArray): Double? = if (sortiert.isEmpty()) null
    else if (sortiert.size % 2 == 1) sortiert[sortiert.size / 2] else (sortiert[sortiert.size / 2 - 1] + sortiert[sortiert.size / 2]) / 2.0

    // Sets Mohanram G score and QMJ light in the scores of every stock of the list, measured against industry, sector and market of the list.
    // Stocks without raw values remain unchanged.
    fun scoreList(liste: List<Aktienfinder.Daten>): List<Aktienfinder.Daten> {
        if (liste.none { it.scores.roh090 != null }) return liste
        val mitRoh = liste.filter { it.scores.roh090 != null }
        fun moodGroupOf(d: Aktienfinder.Daten, ebene: Int): String = when (ebene) {
            0 -> d.branche
            1 -> Faktornoten.sectorFor(d.branche, d.sektor)
            else -> ""
        }
        // Sorted values per (metric, level, group)
        val cache = HashMap<Triple<String, Int, String>, DoubleArray>()
        fun sortiert(name: String, wert: (Roh) -> Double?, ebene: Int, gruppe: String): DoubleArray = cache.getOrPut(Triple(name, ebene, gruppe)) {
            mitRoh.filter { ebene == 2 || moodGroupOf(it, ebene) == gruppe }.mapNotNull { wert(it.scores.roh090!!)?.takeIf { v -> v.isFinite() } }.toDoubleArray().also { it.sort() }
        }
        // First level with enough values
        fun groupFor(d: Aktienfinder.Daten, name: String, wert: (Roh) -> Double?): DoubleArray {
            for (e in 0..1) {
                val g = moodGroupOf(d, e)
                if (g.isBlank()) continue
                val s = sortiert(name, wert, e, g)
                if (s.size >= MohanramG.MIN_GRUPPE) return s
            }
            return sortiert(name, wert, 2, "")
        }
        val kbvGrenze = MohanramG.pbLimit(liste.mapNotNull { it.kbv })
        return liste.map { d ->
            val r = d.scores.roh090 ?: return@map d
            val anwendbar = d.kbv != null && d.kbv > 0.0 && d.kbv >= kbvGrenze
            val g = if (!anwendbar) null else MohanramG.assess(r) { f -> median(groupFor(d, "g." + f.name) { x -> MohanramG.valueFor(x, f) }) }
            val q = Qmj.meanOf(r) { b, w ->
                val s = groupFor(d, "q." + b.name) { x -> Qmj.valueFor(x, b) }
                if (s.size < MohanramG.MIN_GRUPPE) null else Faktornoten.percentileOf(w, s, b.hoeherBesser)
            }
            d.copy(scores = d.scores.copy(gScore = g, gAnwendbar = anwendbar, qmj = q))
        }
    }
}
