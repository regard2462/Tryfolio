package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.ln

// Stock finder (5.92): ranks stocks of the catalog by everything the app knows about them. Eight areas with
// visible weights, per area a score from 0 to 100 (50 = unremarkable), from these the total score, the
// classification cheap, fair or expensive and the three metrics that move the result the most.
// Builds on the portfolio finder (same universe, the result can be replicated as a portfolio); pure calculation.
object Aktienfinder {

    // Default weights in percent; the UI allows shifting them. Since the backtest (FinderRueckblick)
    // analysts count 10 instead of 15: their upgrades and downgrades did not recognizably rank the later return from 2012 to 2025.
    // The 5 points went to the price trend, the area with the longest measurement series and positive rank correlation.
    // [0.73] The area country is calculated and shown, but only counts if someone gives it weight (default 0);
    // without it the measured weights remain, the sum of the others is 100. Its backtest is missing.
    // [0.77] Market power counts 15; for this, valuation gives up 5, quality 5 and price trend 5. It is only approximated from
    // metrics and overlaps with quality, therefore no more. Its backtest is missing: the
    // annual financial statements of the earlier reference dates are not available.
    enum class Bereich(val gewicht: Int) { BEWERTUNG(25), QUALITAET(15), MARKTMACHT(15), LAND(0), WELT(0), ANALYSTEN(10), TREND(15), INSIDER(10), LEERVERKAUF(5), STIMMUNG(5) }

    // Metrics with their area and their weight within it. The order is that of the explanation. In quality
    // the F-score counts double (nine checks), the Altman zone single; together the balance sheet is 3 of 7 parts.
    // BILANZ is the traffic light alone, only if F-score and zone are missing.
    enum class Kennzahl(val bereich: Bereich, val gewicht: Double = 1.0) {
        KGV(Bereich.BEWERTUNG), KGV_ERWARTET(Bereich.BEWERTUNG), KBV(Bereich.BEWERTUNG), PEG(Bereich.BEWERTUNG),
        IM_KURS(Bereich.BEWERTUNG), KUV(Bereich.BEWERTUNG), EV_EBITDA(Bereich.BEWERTUNG), FCF_RENDITE(Bereich.BEWERTUNG),
        RENDITE(Bereich.QUALITAET), WACHSTUM(Bereich.QUALITAET), MARGE(Bereich.QUALITAET), SCHULDEN(Bereich.QUALITAET), BILANZ(Bereich.QUALITAET, 3.0),
        PIOTROSKI(Bereich.QUALITAET, 2.0), ALTMAN(Bereich.QUALITAET, 1.0),
        // [0.77] Market power (Marktmacht.kt): revenue share of the industry, gross margin or operating margin against the industry,
        // lowest return on capital with a calm margin. Per security only one of the two pricing power metrics is present.
        STELLUNG(Bereich.MARKTMACHT), PREIS_BRUTTO(Bereich.MARKTMACHT), PREIS_BETRIEB(Bereich.MARKTMACHT), BESTAENDIG(Bereich.MARKTMACHT),
        // [0.73] Political and structural risk of the home country (LandRisiko), 0 to 100
        LAND(Bereich.LAND),
        // [0.73] Commodity dependence of the industry (derived from USGS production shares), 0 to 100; calculated and shown, weight 0
        ROHSTOFFE(Bereich.WELT),
        NOTE(Bereich.ANALYSTEN), KURSZIEL(Bereich.ANALYSTEN), BEREINIGT(Bereich.ANALYSTEN),
        JAHR(Bereich.TREND), LINIE200(Bereich.TREND),
        // [0.73] RSI (trend strength: high value is good) and distance to the 50-day line: calculated and shown, weight 0. The
        // backtest (2012 to 2025, S&P 500) measures both without a robust relationship (IC at twelve months below two
        // standard errors), therefore they do not enter the price trend score.
        RSI(Bereich.TREND, 0.0), LINIE50(Bereich.TREND, 0.0),
        INSIDER(Bereich.INSIDER),
        LEER(Bereich.LEERVERKAUF),
        ERWAEHNUNGEN(Bereich.STIMMUNG),
    }

    enum class Einordnung { GUENSTIG, FAIR, TEUER, UNKLAR }

    // Everything known about a stock; null where a piece of information is missing. Percent values in percent (12.5 = 12.5 %).
    data class Daten(
        val symbol: String,
        val name: String,
        val land: String = "",
        val branche: String = "",
        // Batch fetch for all securities
        val kgv: Double? = null,
        val kgvErwartet: Double? = null,
        val kbv: Double? = null,
        val gewinn: Double? = null,
        val gewinnErwartet: Double? = null,
        val buchwert: Double? = null,
        val dividende: Double? = null,
        val boersenwert: Double? = null,
        // Average analyst rating, 1 (strong buy) to 5 (strong sell)
        val note: Double? = null,
        val jahr: Double? = null,
        val linie200: Double? = null,
        // Individual fetches for the best candidates
        val kuv: Double? = null,
        val evEbitda: Double? = null,
        val peg: Double? = null,
        val marge: Double? = null,
        val eigenkapitalRendite: Double? = null,
        // Debt to equity as a ratio (1.0 = equal amounts)
        val verschuldung: Double? = null,
        val kursziel: Double? = null,
        val bilanz: Bewertungsblick.Ampel? = null,
        // Balance sheet quality from the annual financial statements (FinderBilanz): F-score 0 to 9, Altman zone, reasons of the traffic light
        val fScore: Double? = null,
        val zone: Qualitaet.Zone? = null,
        val bilanzGruende: List<Bewertungsblick.Grund> = emptyList(),
        // Adjusted analyst stance from the track record, -2 to +2
        val bereinigt: Double? = null,
        // [0.73] Country risk score of the country of activity (otherwise of the headquarters), 0 to 100 (LandRisiko.punkte)
        val landPunkte: Double? = null,
        // [0.73] Commodity dependence of the industry, 0 to 100 (Einflussverzeichnis.sectorCommodityLink)
        val rohstoffPunkte: Double? = null,
        // Country of activity (alpha-2), where the company description names one; null: the headquarters applies
        val taetig: String? = null,
        // [0.73] From the profile for the scale as on the security page: cash, debt and free cash flow in euros,
        // sector and industry from Yahoo (for „zyklisch“), number of analysts and earnings per share of the last quarters
        val kasse: Double? = null,
        val schulden: Double? = null,
        val freierCashflow: Double? = null,
        val sektor: String = "",
        val industrie: String = "",
        val analysten: Int = 0,
        val ergebnisse: List<Pair<Double, Double>> = emptyList(),
        // Further sources of the app
        val insider: Int? = null,
        val insiderCluster: Boolean = false,
        val leer: Double? = null,
        val leerUs: Boolean = false,
        val erwaehnungen: Int? = null,
        val erwaehnungenVorher: Int? = null,
        val mitDetails: Boolean = false,
        // Fields for templates and hard limits (FinderVorlagen, 5.94): batch fetch, individual fetch and daily prices
        val werte: Map<FinderVorlagen.Feld, Double> = emptyMap(),
        val zahlenTermin: Long? = null,
        val mitKerzen: Boolean = false,
        // [0.75] The batch fetch brought a response for this security. Without it (no connection), missing
        // fields count as open, not as not met (FinderVorlagen.geladen).
        val mitSammel: Boolean = true,
        // [0.78] The annual financial statements are available with all fields of the selection grids (FinderVorlagen.Stufe.BILANZ)
        val mitAbschluss: Boolean = false,
        // [0.77] Market power from the annual financial statements and the catalog; null without a basis
        val marktmacht: Marktmacht.Ergebnis? = null,
        // Share in percent if the base set is the holdings of an ETF (FinderEtf); otherwise null
        val etfAnteil: Double? = null,
        // Further scores (FinderScores): Altman value, Beneish, Levermann and model median
        val scores: FinderScores.Scores = FinderScores.Scores(),
        // Values for the factor grades that are calculated from financial statements and earnings estimates (Faktornoten.ausJahren, revisionen)
        val faktorWerte: Map<Faktornoten.Kz, Double> = emptyMap(),
    )

    // A reason: metric, whether it speaks for the stock, its value, the comparison value (industry) and its share in the
    // deviation of the total score from 50.
    data class Grund(val kennzahl: Kennzahl, val gut: Boolean, val wert: Double, val vergleich: Double?, val beitrag: Double)

    data class Ergebnis(
        val daten: Daten,
        val gesamt: Double,
        // Score per area, null without information (then counts as neutral with 50)
        val bereiche: Map<Bereich, Double?>,
        val einordnung: Einordnung,
        val gruende: List<Grund>,
        // Share of the weights with data, 0 to 1
        val abdeckung: Double,
        // All metrics with score, for the detailed explanation
        val kennzahlen: Map<Kennzahl, Double>,
        // Score before the deduction for warning signs, the deduction itself and the warning signs (FinderScores); gesamt is after the deduction
        val roh: Double = gesamt,
        val abzug: Double = 0.0,
        val warnungen: List<FinderScores.Warnung> = emptyList(),
    ) {
        val symbol: String get() = daten.symbol
    }

    // Assumptions for „Was im Kurs steckt“ as on the security page (Bewertungsblick).
    private const val RENDITE = Bewertungsblick.RENDITE
    private const val JAHRE = Bewertungsblick.JAHRE

    // Limits of the classification by the valuation score.
    const val GUENSTIG_AB = 62.0
    const val TEUER_BIS = 38.0

    // Highest expected growth per year for „Was im Kurs steckt“.
    const val IM_KURS_HOECHSTENS = 25.0

    // Metrics that deviate this little from 50 are not named in the list of reasons.
    private const val GRUND_MINDEST = 12.0

    fun clampValue(v: Double): Double = v.coerceIn(0.0, 100.0)

    // Valuation relative to the industry average: exactly average 50, half as expensive 100, twice as expensive 0.
    fun relativeToMean(wert: Double?, mittel: Double?): Double? {
        if (wert == null || mittel == null || !(wert > 0) || !(mittel > 0) || !wert.isFinite()) return null
        return clampValue(50.0 + 50.0 * ln(mittel / wert) / ln(2.0))
    }

    // Median from at least min values; only positive, finite values up to grenze.
    fun median(werte: List<Double>, min: Int = 5, grenze: Double = 200.0): Double? {
        val s = werte.filter { it > 0 && it.isFinite() && it <= grenze }.sorted()
        if (s.size < min) return null
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    // [RM-23] Median from at least min values, losses included (the margin of an industry with loss-making companies is lower than that of the
    // winners alone); finite values from -grenze to grenze.
    fun medianWithLosses(werte: List<Double>, min: Int = 5, grenze: Double = 100.0): Double? {
        val s = werte.filter { it.isFinite() && it in -grenze..grenze }.sorted()
        if (s.size < min) return null
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    // Expected earnings growth in percent from the earnings per share of the last twelve months and the expected one.
    // Only for positive earnings, limited to -50 to +100 %.
    fun growthOf(gewinn: Double?, erwartet: Double?): Double? {
        if (gewinn == null || erwartet == null || !(gewinn > 0) || !erwartet.isFinite()) return null
        return ((erwartet / gewinn - 1.0) * 100.0).coerceIn(-50.0, 100.0)
    }

    // Score per metric. The thresholds are stated in the explanation of the UI.
    // PEG 1 counts as fair (50 points), 0.5 gives 70, 2 gives 10.
    fun pegPoints(peg: Double): Double = clampValue(50.0 - (peg - 1.0) * 40.0)
    fun pricedInPoints(noetig: Double, erwartet: Double): Double = clampValue(50.0 - (noetig - erwartet) * 5.0)

    // [RM-20] Expected growth for „Was im Kurs steckt“: the jump in earnings per share to the next year (at most
    // IM_KURS_HOECHSTENS) is heavily distorted after a dip year, but the price model calculates ten years. If the expected
    // growth per year over five years is available (GEWINN_FUENF), the average of both counts, without a jump only this one; otherwise the capped jump.
    fun pricedInExpectation(sprung: Double?, fuenfJahre: Double?): Double? {
        val s = sprung?.takeIf { it.isFinite() }?.coerceAtMost(IM_KURS_HOECHSTENS)
        val f = fuenfJahre?.takeIf { it.isFinite() }?.coerceIn(-50.0, IM_KURS_HOECHSTENS)
        return when {
            s != null && f != null -> (s + f) / 2.0
            else -> s ?: f
        }
    }
    // Free cash flow yield in percent: 4 % counts as fair (50 points), 8 % gives 80, 0 % gives 20.
    fun fcfYieldPoints(rendite: Double): Double = clampValue(20.0 + rendite * 7.5)
    fun yieldPoints(rendite: Double): Double = clampValue(30.0 + rendite * 3.5)
    fun growthPoints(w: Double): Double = clampValue(50.0 + w * 10.0 / 3.0)
    fun marginPoints(m: Double): Double = clampValue(30.0 + m * 2.8)
    // [RM-23] Margin also against the industry median: half the absolute scale, half the distance to the industry median (2.5 points per
    // percentage point, equal to the median 50). Without an industry median the absolute scale applies alone.
    fun relativeMarginPoints(m: Double, branchenMedian: Double?): Double {
        val abs = marginPoints(m)
        if (branchenMedian == null || !branchenMedian.isFinite()) return abs
        return (abs + clampValue(50.0 + (m - branchenMedian) * 2.5)) / 2.0
    }
    // [RM-22] REITs finance with debt (debt to equity 1 to 3 is common there): flatter scale, zero only at 5 instead of 2.5
    fun debtPoints(v: Double, reit: Boolean = false): Double = clampValue(100.0 - v * if (reit) 20.0 else 40.0)
    fun balanceSheetPoints(a: Bewertungsblick.Ampel): Double = when (a) { Bewertungsblick.Ampel.GRUEN -> 90.0; Bewertungsblick.Ampel.GELB -> 55.0; Bewertungsblick.Ampel.ROT -> 15.0 }
    // F-score 0 to 9 evenly onto 0 to 100 (4.5 is the middle); Altman safe 85, grey zone 50, at risk 10.
    fun fScorePoints(f: Double): Double = clampValue(f / 9.0 * 100.0)
    fun zonePoints(z: Qualitaet.Zone): Double = when (z) { Qualitaet.Zone.SICHER -> 85.0; Qualitaet.Zone.GRAU -> 50.0; Qualitaet.Zone.GEFAEHRDET -> 10.0 }
    fun gradePoints(note: Double): Double = clampValue(50.0 + (2.5 - note) * 50.0)
    fun priceTargetPoints(potenzial: Double): Double = clampValue(40.0 + potenzial * 2.4)
    fun adjustedPoints(b: Double): Double = clampValue(50.0 + b * 35.0)
    fun trendLinePoints(abstand: Double): Double = clampValue(50.0 + abstand * 2.5)
    // RSI as trend strength: the value itself from 0 to 100 (50 = unremarkable)
    fun rsiPoints(rsi: Double): Double = clampValue(rsi)
    fun insiderPoints(wert: Int, cluster: Boolean): Double = clampValue(50.0 + wert / 2.0 + if (cluster) 10.0 else 0.0)
    fun shortInterestPoints(anteil: Double, us: Boolean): Double = clampValue(100.0 - anteil * if (us) 8.0 else 15.0)

    // Rising mentions lift the sentiment, falling ones lower it; below five mentions no information.
    fun mentionPoints(jetzt: Int, vorher: Int?): Double? {
        if (jetzt < 5) return null
        val v = vorher ?: return 55.0
        return clampValue(50.0 + ln((jetzt + 5.0) / (v + 5.0)) / ln(2.0) * 25.0)
    }

    // Rank from 0 to 100 within the list (equal values equal rank).
    fun percentileRanks(werte: Map<String, Double>): Map<String, Double> {
        if (werte.size < 2) return werte.mapValues { 50.0 }
        val sortiert = werte.values.sorted()
        val n = sortiert.size
        return werte.mapValues { (_, v) ->
            val unter = sortiert.count { it < v }
            val gleich = sortiert.count { it == v }
            (unter + (gleich - 1) / 2.0) / (n - 1) * 100.0
        }
    }

    // Banks and insurers work with other people's money; debt and balance sheet traffic light say little there.
    private val OHNE_SCHULDEN = setOf("BANKEN", "VERSICHERUNG")

    // Whether balance sheet quality counts for an industry (not for banks and insurers).
    fun withFinancials(branche: String): Boolean = branche !in OHNE_SCHULDEN

    // Whether EV/EBITDA and P/S count: not for banks and insurers, recognized by the industry of the catalog or by the
    // category from sector and industry of the source.
    fun usesRevenueMultiples(d: Daten): Boolean =
        withFinancials(d.branche) && Bewertungsmodelle.stockCategory(d.sektor, d.industrie) != Bewertungsmodelle.Gattung.BANK

    // Partial metrics of the balance sheet. If they are missing for a company outside the financial sector, they count as
    // neutral with 50 in quality, so that securities with and without a loaded balance sheet stay comparable.
    val BILANZTEIL = listOf(Kennzahl.PIOTROSKI, Kennzahl.ALTMAN)
    private val BILANZ_GEWICHT = BILANZTEIL.sumOf { it.gewicht }
    private val QUALITAET_SONST = Kennzahl.entries.filter { it.bereich == Bereich.QUALITAET && it !in BILANZTEIL && it != Kennzahl.BILANZ }

    // Total score from the points per area: average by the weights, an area without data counts as 50.
    // Also for the backtest with other weights (FinderRueckblickMessung).
    // [RM-24] An area without data no longer counts as 50: its weight is dropped from the sum, the score is the average of the
    // areas with data. The coverage (share of the weights with data) pulls the deviation from 50 only moderately towards the middle: factor from
    // ABDECKUNG_MIN at zero to one at full coverage. Before, the filler value 50 pulled the deviation in proportion to the coverage
    // towards the middle, so that securities with many sources (US securities with insider and short sale data) spread further up and down.
    const val ABDECKUNG_MIN = 0.5

    fun overallOf(bereiche: Map<Bereich, Double?>, gewichte: Map<Bereich, Double>): Double {
        val summe = Bereich.entries.sumOf { (gewichte[it] ?: 0.0).coerceAtLeast(0.0) }
        if (!(summe > 0)) return 50.0
        val da = Bereich.entries.filter { (gewichte[it] ?: 0.0) > 0.0 && bereiche[it] != null }
        val summeDa = da.sumOf { (gewichte[it] ?: 0.0) }
        if (!(summeDa > 0)) return 50.0
        val mittel = da.sumOf { (gewichte[it] ?: 0.0) * (bereiche[it] ?: 50.0) } / summeDa
        val faktor = ABDECKUNG_MIN + (1.0 - ABDECKUNG_MIN) * (summeDa / summe)
        return 50.0 + (mittel - 50.0) * faktor
    }

    // Metrics that only the individual fetch provides (it runs first for the best securities). They only count in the area
    // if they are available for at least half of the comparison group: otherwise the securities with an individual fetch would be measured
    // against the medians of the other winners, and reloading alone would shift their points and thus the ranking.
    // Until then they appear in the expanded row without moving the score.
    val NUR_EINZELABRUF = setOf(Kennzahl.KUV, Kennzahl.EV_EBITDA, Kennzahl.MARGE, Kennzahl.SCHULDEN, Kennzahl.KURSZIEL)
    const val EINZELABRUF_ABDECKUNG = 0.5

    // Which of the NUR_EINZELABRUF metrics count for this list.
    fun countedMetrics(liste: List<Daten>): Set<Kennzahl> {
        if (liste.isEmpty()) return emptySet()
        fun shareOf(kz: Kennzahl): Double {
            val grundmenge = if (kz == Kennzahl.SCHULDEN || kz == Kennzahl.KUV || kz == Kennzahl.EV_EBITDA) liste.filter { if (kz == Kennzahl.SCHULDEN) withFinancials(it.branche) else usesRevenueMultiples(it) } else liste
            if (grundmenge.isEmpty()) return 0.0
            val da = grundmenge.count { d ->
                when (kz) {
                    Kennzahl.KUV -> d.kuv?.let { it > 0 } == true
                    Kennzahl.EV_EBITDA -> d.evEbitda?.let { it > 0 } == true
                    Kennzahl.MARGE -> d.marge != null
                    Kennzahl.SCHULDEN -> d.verschuldung?.let { it >= 0 } == true
                    else -> d.kursziel != null
                }
            }
            return da.toDouble() / grundmenge.size
        }
        return NUR_EINZELABRUF.filterTo(HashSet()) { shareOf(it) >= EINZELABRUF_ABDECKUNG }
    }

    // Rates all securities of the list. The industry averages and the ranks of the price trend apply within the list,
    // therefore always pass the whole loaded universe and filter only afterwards.
    fun assess(listeOhneListenScores: List<Daten>, gewichte: Map<Bereich, Double> = Bereich.entries.associateWith { it.gewicht.toDouble() }): List<Ergebnis> {
        // [0.90] G-score and QMJ-light need the whole market (medians and percentiles per industry)
        val liste = Scores090.scoreList(listeOhneListenScores)
        val g = Bereich.entries.associateWith { (gewichte[it] ?: 0.0).coerceAtLeast(0.0) }
        val summe = g.values.sum().takeIf { it > 0 } ?: return emptyList()
        // Average per industry, otherwise of the whole universe
        fun meanOf(f: (Daten) -> Double?, grenze: Double): Map<String, Double?> {
            val alle = median(liste.mapNotNull(f), grenze = grenze)
            return liste.groupBy { it.branche }.mapValues { (_, l) -> median(l.mapNotNull(f), grenze = grenze) ?: alle }
        }
        val mKgv = meanOf({ it.kgv }, 150.0)
        val mKgvE = meanOf({ it.kgvErwartet }, 150.0)
        val mKbv = meanOf({ it.kbv }, 50.0)
        val mKuv = meanOf({ it.kuv }, 60.0)
        val mEv = meanOf({ it.evEbitda }, 100.0)
        // [RM-23] Industry median of the margin with losses, otherwise that of the whole universe
        val mMarge: Map<String, Double?> = run {
            val alle = medianWithLosses(liste.mapNotNull { it.marge })
            liste.groupBy { it.branche }.mapValues { (_, l) -> medianWithLosses(l.mapNotNull { it.marge }) ?: alle }
        }
        // [RM-20] The growth over five years (individual fetch) only counts once it is available for half of the list: otherwise
        // reloading the individual fetches would shift the points of IM_KURS and thus the ranking
        val fuenfZaehlt = liste.isNotEmpty() &&
            liste.count { it.werte[FinderVorlagen.Feld.GEWINN_FUENF]?.isFinite() == true }.toDouble() / liste.size >= EINZELABRUF_ABDECKUNG
        val zaehlend = countedMetrics(liste)
        fun countsMetric(kz: Kennzahl) = kz !in NUR_EINZELABRUF || kz in zaehlend
        val jahrRang = percentileRanks(liste.mapNotNull { d -> d.jahr?.takeIf { it.isFinite() }?.let { d.symbol to it } }.toMap())

        return liste.map { d ->
            val k = LinkedHashMap<Kennzahl, Double>()
            val werte = HashMap<Kennzahl, Pair<Double, Double?>>()
            fun setValueOf(kz: Kennzahl, punkte: Double?, wert: Double?, vergleich: Double? = null) {
                if (punkte == null || wert == null || !punkte.isFinite()) return
                k[kz] = punkte
                werte[kz] = wert to vergleich
            }
            val b = d.branche
            setValueOf(Kennzahl.KGV, relativeToMean(d.kgv, mKgv[b]), d.kgv, mKgv[b])
            setValueOf(Kennzahl.KGV_ERWARTET, relativeToMean(d.kgvErwartet, mKgvE[b]), d.kgvErwartet, mKgvE[b])
            setValueOf(Kennzahl.KBV, relativeToMean(d.kbv, mKbv[b]), d.kbv, mKbv[b])
            val w = growthOf(d.gewinn, d.gewinnErwartet)
            // Substitute with the P/E of the last twelve months: the expected P/E already contains the growth (Damodaran)
            val peg = d.peg?.takeIf { it > 0 && it < 20 } ?: if (w != null && w > 1.0 && d.kgv != null && d.kgv > 0) d.kgv / w else null
            setValueOf(Kennzahl.PEG, peg?.let { pegPoints(it) }, peg)
            // What is priced in: necessary growth for today's P/E against the expected one, the latter for ten years
            // at most 25 % per year (a single year of recovery is not a permanent state)
            val noetig = d.kgv?.let { ReverseDcf.growthOf(it, RENDITE, Bewertungsblick.targetPe(mKgv[b]), JAHRE, d.dividende ?: 0.0) }?.takeIf { !it.ausserhalb }?.wachstum
            // [RM-20] What is expected is an average of the jump to the next year and the growth per year over five years (where available)
            val erwartet = pricedInExpectation(w, if (fuenfZaehlt) d.werte[FinderVorlagen.Feld.GEWINN_FUENF]?.takeIf { it.isFinite() } else null)
            if (noetig != null && erwartet != null) setValueOf(Kennzahl.IM_KURS, pricedInPoints(noetig, erwartet), noetig, erwartet)
            val bilanzZaehlt = withFinancials(b)
            if (usesRevenueMultiples(d)) {
                setValueOf(Kennzahl.KUV, relativeToMean(d.kuv, mKuv[b]), d.kuv, mKuv[b])
                setValueOf(Kennzahl.EV_EBITDA, relativeToMean(d.evEbitda, mEv[b]), d.evEbitda, mEv[b])
            }
            if (bilanzZaehlt) {
                val fcfRendite = d.werte[FinderVorlagen.Feld.FCF_RENDITE]?.takeIf { it.isFinite() }
                    ?: if (d.freierCashflow != null && d.boersenwert != null && d.freierCashflow.isFinite() && d.boersenwert > 0.0) {
                        (d.freierCashflow / d.boersenwert * 100.0).takeIf { it.isFinite() }
                    } else null
                setValueOf(Kennzahl.FCF_RENDITE, fcfRendite?.let { fcfYieldPoints(it) }, fcfRendite)
            }

            // Without a profile from earnings and book value; for depositary receipts this is unusable (HDFC Bank 61.7 % against 11.0 %)
            val rendite = d.eigenkapitalRendite ?: Runde8cLogik.roeFromMetrics(d.gewinn, d.buchwert, d.land)
            setValueOf(Kennzahl.RENDITE, rendite?.let { yieldPoints(it) }, rendite)
            setValueOf(Kennzahl.WACHSTUM, w?.let { growthPoints(it) }, w)
            setValueOf(Kennzahl.MARGE, d.marge?.let { relativeMarginPoints(it, mMarge[b]) }, d.marge, mMarge[b])
            if (bilanzZaehlt) {
                setValueOf(Kennzahl.SCHULDEN, d.verschuldung?.takeIf { it >= 0 }?.let { debtPoints(it, Bewertungsmodelle.stockCategory(d.sektor, d.industrie) == Bewertungsmodelle.Gattung.REIT) }, d.verschuldung)
                setValueOf(Kennzahl.PIOTROSKI, d.fScore?.takeIf { it in 0.0..9.0 }?.let { fScorePoints(it) }, d.fScore)
                setValueOf(Kennzahl.ALTMAN, d.zone?.let { zonePoints(it) }, d.zone?.ordinal?.toDouble())
                if (d.fScore == null && d.zone == null) d.bilanz?.let { setValueOf(Kennzahl.BILANZ, balanceSheetPoints(it), it.ordinal.toDouble()) }
            }

            d.marktmacht?.let { bg ->
                val a = bg.angaben
                bg.teile.forEach { (teil, p) ->
                    when (teil) {
                        Marktmacht.Teil.STELLUNG -> setValueOf(Kennzahl.STELLUNG, p, a.stellung?.anteil, a.stellung?.rang?.toDouble())
                        Marktmacht.Teil.PREISMACHT -> setValueOf(if (a.brutto) Kennzahl.PREIS_BRUTTO else Kennzahl.PREIS_BETRIEB, p, a.marge, a.branchenMarge)
                        Marktmacht.Teil.BESTAENDIGKEIT -> setValueOf(Kennzahl.BESTAENDIG, p, a.renditeMin, a.renditeJahre.toDouble())
                    }
                }
            }
            setValueOf(Kennzahl.LAND, d.landPunkte, d.landPunkte)
            setValueOf(Kennzahl.ROHSTOFFE, d.rohstoffPunkte, d.rohstoffPunkte)
            setValueOf(Kennzahl.NOTE, d.note?.takeIf { it in 1.0..5.0 }?.let { gradePoints(it) }, d.note)
            setValueOf(Kennzahl.KURSZIEL, d.kursziel?.let { priceTargetPoints(it) }, d.kursziel)
            setValueOf(Kennzahl.BEREINIGT, d.bereinigt?.let { adjustedPoints(it) }, d.bereinigt)

            setValueOf(Kennzahl.JAHR, jahrRang[d.symbol], d.jahr)
            setValueOf(Kennzahl.LINIE200, d.linie200?.let { trendLinePoints(it) }, d.linie200)
            // Without weight: only calculated, for display and backtest
            d.werte[FinderVorlagen.Feld.RSI]?.takeIf { it.isFinite() }?.let { setValueOf(Kennzahl.RSI, rsiPoints(it), it) }
            d.werte[FinderVorlagen.Feld.LINIE50]?.takeIf { it.isFinite() }?.let { setValueOf(Kennzahl.LINIE50, trendLinePoints(it), it) }
            setValueOf(Kennzahl.INSIDER, d.insider?.let { insiderPoints(it, d.insiderCluster) }, d.insider?.toDouble())
            setValueOf(Kennzahl.LEER, d.leer?.takeIf { it >= 0 }?.let { shortInterestPoints(it, d.leerUs) }, d.leer)
            setValueOf(Kennzahl.ERWAEHNUNGEN, d.erwaehnungen?.let { mentionPoints(it, d.erwaehnungenVorher) }, d.erwaehnungen?.toDouble(), d.erwaehnungenVorher?.toDouble())

            // Mitigate double counting between QUALITAET (MARGE, RENDITE) and MARKTMACHT (PREIS_*, BESTAENDIG):
            // if the overlapping market power building blocks are available, MARGE and RENDITE count in QUALITAET with half weight.
            val hatPreisMacht = Kennzahl.PREIS_BRUTTO in k || Kennzahl.PREIS_BETRIEB in k
            val hatBestaendig = Kennzahl.BESTAENDIG in k
            fun weightOf(kz: Kennzahl): Double = when {
                kz == Kennzahl.MARGE && hatPreisMacht -> kz.gewicht * 0.5
                kz == Kennzahl.RENDITE && hatBestaendig -> kz.gewicht * 0.5
                else -> kz.gewicht
            }
            // Missing balance sheet parts in quality neutral, provided the area has any data at all
            val neutral = if (bilanzZaehlt && Kennzahl.BILANZ !in k && k.keys.any { it.bereich == Bereich.QUALITAET && countsMetric(it) }) BILANZTEIL.filter { it !in k } else emptyList()
            // Metrics without weight do not count towards the area
            val teile = Bereich.entries.associateWith { br -> k.keys.filter { it.bereich == br && it.gewicht > 0 && countsMetric(it) } + neutral.filter { it.bereich == br } }
            val bereiche = Bereich.entries.associateWith { br ->
                val l = teile.getValue(br)
                if (l.isEmpty()) null else l.sumOf { weightOf(it) * (k[it] ?: 50.0) } / l.sumOf { weightOf(it) }
            }
            val gesamt = overallOf(bereiche, g)
            // Data situation: an area with data counts fully; in quality the balance sheet counts with its share (3 of 7)
            fun shareOf(br: Bereich): Double = when {
                bereiche[br] == null -> 0.0
                br != Bereich.QUALITAET || !bilanzZaehlt -> 1.0
                else -> {
                    val sonst = QUALITAET_SONST.sumOf { it.gewicht }
                    val bilanz = if (Kennzahl.BILANZ in k) BILANZ_GEWICHT else BILANZTEIL.filter { it in k }.sumOf { it.gewicht }
                    ((if (QUALITAET_SONST.any { it in k && countsMetric(it) }) sonst else 0.0) + bilanz) / (sonst + BILANZ_GEWICHT)
                }
            }
            val abdeckung = Bereich.entries.sumOf { g.getValue(it) * shareOf(it) } / summe
            // [RM-24] The contributions add up to the deviation of the total score from 50: weights only of the areas with data, times coverage factor
            val summeDa = Bereich.entries.filter { g.getValue(it) > 0.0 && bereiche[it] != null }.sumOf { g.getValue(it) }
            val skala = if (summeDa > 0.0) summe / summeDa * (ABDECKUNG_MIN + (1.0 - ABDECKUNG_MIN) * summeDa / summe) else 1.0
            // Share of each metric in the deviation from 50: weight of the area times share of the metric within it
            fun reasonFor(kz: Kennzahl, p: Double): Grund {
                val beitrag = (p - 50.0) * g.getValue(kz.bereich) / summe * weightOf(kz) / teile.getValue(kz.bereich).sumOf { weightOf(it) } * skala
                val (wert, vergleich) = werte.getValue(kz)
                return Grund(kz, p > 50.0, wert, vergleich, beitrag)
            }
            val gruende = k.mapNotNull { (kz, p) ->
                if (kz.gewicht <= 0.0 || !countsMetric(kz) || abs(p - 50.0) < GRUND_MINDEST) return@mapNotNull null
                reasonFor(kz, p).takeIf { it.beitrag != 0.0 }
            }.sortedByDescending { abs(it.beitrag) }.take(3).let { drei ->
                // Banks and insurers are valued by the price-to-book ratio: it is shown in the row, with
                // the same value as on the security page, even if other reasons have more weight
                val kbvP = k[Kennzahl.KBV]
                if (kbvP == null || !Runde14z.shouldAlwaysShowPb(b, drei.any { it.kennzahl == Kennzahl.KBV }) || Kennzahl.KBV.gewicht <= 0.0 || !countsMetric(Kennzahl.KBV)) drei
                else (drei.take(2) + reasonFor(Kennzahl.KBV, kbvP)).sortedByDescending { abs(it.beitrag) }
            }
            val bew = k.keys.count { it.bereich == Bereich.BEWERTUNG && countsMetric(it) }
            val einordnung = when {
                bew < 2 -> Einordnung.UNKLAR
                bereiche[Bereich.BEWERTUNG]!! >= GUENSTIG_AB -> Einordnung.GUENSTIG
                bereiche[Bereich.BEWERTUNG]!! <= TEUER_BIS -> Einordnung.TEUER
                else -> Einordnung.FAIR
            }
            // Warning signs of the balance sheet deduct points, so that warned securities are not at the top (FinderScores.nachAbzug)
            val warnungen = FinderScores.contagionWarnings(d)
            val nach = FinderScores.scoreAfterDeduction(gesamt, warnungen)
            Ergebnis(d, nach, bereiche, einordnung, gruende, abdeckung, k, roh = gesamt, abzug = gesamt - nach, warnungen = warnungen)
        }
    }

    // Size classes by market capitalization in euros: small below 2 bn, mid up to 10 bn, large above.
    enum class Groesse { KLEIN, MITTEL, GROSS }

    fun sizeFor(boersenwert: Double?): Groesse? = when {
        boersenwert == null || !(boersenwert > 0) -> null
        boersenwert < 2e9 -> Groesse.KLEIN
        boersenwert < 10e9 -> Groesse.MITTEL
        else -> Groesse.GROSS
    }

    // What the list is sorted by: total score, an area, dividend or market capitalization (each descending).
    sealed interface Sortierung {
        data object Gesamt : Sortierung
        data class Teil(val bereich: Bereich) : Sortierung
        data object Dividende : Sortierung
        data object Boersenwert : Sortierung
        // By a field of the templates (5.94); securities without a value go to the end
        data class NachFeld(val feld: FinderVorlagen.Feld, val aufsteigend: Boolean = false) : Sortierung
        // [0.78] By the sum of ranks over several fields, smallest sum first; securities without all fields go to the end
        data class Rang(val felder: List<FinderRaster.Rangfeld>) : Sortierung
        // Share of the security in the selected ETF (only for the base set holdings of an ETF)
        data object EtfAnteil : Sortierung
        // By one of the further scores (FinderScores); securities without the score go to the end
        data class Score(val art: FinderScores.Art) : Sortierung
    }

    data class Filter(
        val branche: String? = null,
        val land: String? = null,
        val region: String? = null,
        val groesse: Groesse? = null,
        // Minimum dividend in percent
        val dividende: Double? = null,
        val einordnung: Einordnung? = null,
        // Minimum score in the area that is sorted by (otherwise total)
        val mindest: Double = 0.0,
        // Only securities with a green balance sheet traffic light
        val solideBilanz: Boolean = false,
        // Hide securities with a warning sign (Altman, Beneish, Piotroski)
        val ohneWarnung: Boolean = false,
        // Hard limits and the template they come from (5.94)
        val grenzen: List<FinderVorlagen.Grenze> = emptyList(),
        val vorlage: String? = null,
    )

    // Filter and sort; region maps the country via regionVon to a region key.
    // With limits, securities verified as matching come before those still waiting for the individual fetch or the daily prices.
    fun selectionOf(
        liste: List<Ergebnis>, f: Filter, s: Sortierung, jetzt: Long = System.currentTimeMillis(), regionVon: (String) -> String = { it },
    ): List<Ergebnis> = filterAndSortChecked(liste, f, s, jetzt, regionVon).liste

    // The selection with the check result per security (empty without limits and template).
    // treffer contains only securities checked for certain (without OFFEN); offen the securities still waiting for reloading.
    class Auswahl(val liste: List<Ergebnis>, val pruefung: Map<String, FinderVorlagen.Pruefung>) {
        val treffer: List<Ergebnis> get() = if (pruefung.isEmpty()) liste else liste.filter { pruefung[it.symbol] == FinderVorlagen.Pruefung.JA }
        val offen: List<Ergebnis> get() = if (pruefung.isEmpty()) emptyList() else liste.filter { pruefung[it.symbol] == FinderVorlagen.Pruefung.OFFEN }
    }

    // [0.78] First the simple filters, then the limits and rules of the template among the remaining securities: share limits,
    // top and sum of ranks thus refer to the filtered market (FinderRaster).
    fun filterAndSortChecked(
        liste: List<Ergebnis>, f: Filter, s: Sortierung, jetzt: Long = System.currentTimeMillis(), regionVon: (String) -> String = { it },
    ): Auswahl {
        val vorlage = FinderVorlagen.templateOf(f.vorlage)
        val einfach = liste.filter { e ->
            val d = e.daten
            (f.branche == null || d.branche == f.branche) &&
                (f.land == null || d.land == f.land) &&
                (f.region == null || regionVon(d.land) == f.region) &&
                (f.groesse == null || sizeFor(d.boersenwert) == f.groesse) &&
                (f.dividende == null || Math.round((d.dividende ?: 0.0) * 10.0) / 10.0 >= f.dividende) && // [3011] rounded as displayed (one decimal place)
                (f.einordnung == null || e.einordnung == f.einordnung) &&
                (!f.solideBilanz || d.bilanz == Bewertungsblick.Ampel.GRUEN) &&
                (!f.ohneWarnung || e.warnungen.isEmpty()) &&
                (f.mindest <= 0.0 || ((when (s) { is Sortierung.Teil -> e.bereiche[s.bereich]; else -> e.gesamt })?.let { Runde8cLogik.displayedPoints(it) } ?: -1.0) >= f.mindest)
        }
        val pruefung = if (f.grenzen.isEmpty() && vorlage?.ohneBranchen.isNullOrEmpty()) emptyMap()
        else FinderRaster.verify(einfach.map { it.daten }, f.grenzen, vorlage, jetzt)
        val passend = einfach.filter { pruefung[it.symbol] != FinderVorlagen.Pruefung.NEIN }
        val rang = (s as? Sortierung.Rang)?.let { r ->
            FinderRaster.rankSum(r.felder.map { rf -> passend.mapNotNull { e -> FinderVorlagen.valueFor(e.daten, rf.feld, jetzt)?.let { e.symbol to it } }.toMap() to rf.oben })
        }
        fun valueFor(e: Ergebnis): Double? = when (s) {
            Sortierung.Gesamt -> e.gesamt
            is Sortierung.Teil -> e.bereiche[s.bereich]
            Sortierung.Dividende -> e.daten.dividende ?: 0.0
            Sortierung.Boersenwert -> e.daten.boersenwert ?: 0.0
            Sortierung.EtfAnteil -> e.daten.etfAnteil ?: 0.0
            is Sortierung.Score -> FinderScores.sortValue(e.daten, s.art, jetzt)
            is Sortierung.NachFeld -> FinderVorlagen.valueFor(e.daten, s.feld, jetzt)?.let { if (s.aufsteigend) -it else it }
            is Sortierung.Rang -> rang?.get(e.symbol)?.let { -it }
        }
        return Auswahl(
            passend.sortedWith(
                compareBy<Ergebnis> { pruefung[it.symbol] == FinderVorlagen.Pruefung.OFFEN }
                    .thenByDescending { valueFor(it) ?: Double.NEGATIVE_INFINITY }.thenByDescending { it.gesamt }.thenBy { it.symbol },
            ),
            pruefung,
        )
    }

    // Keep the order while data arrives: known securities at their old place, newly matching ones appended at the back.
    // Securities that no longer match drop out.
    fun keepOrder(neu: List<Ergebnis>, alt: List<String>): List<Ergebnis> {
        val nach = neu.associateBy { it.symbol }
        val vorne = alt.mapNotNull { nach[it] }
        val dabei = vorne.mapTo(HashSet()) { it.symbol }
        return vorne + neu.filter { it.symbol !in dabei }
    }

    // Securities whose balance sheet is still missing, the best first; banks and insurers do not need one.
    fun needingFinancials(liste: List<Ergebnis>, vorhanden: (String) -> Boolean): List<String> =
        liste.filter { withFinancials(it.daten.branche) && !vorhanden(it.symbol) }.sortedByDescending { it.gesamt }.map { it.symbol }

    // Candidates for the individual fetches: the best n by total score that do not have details yet.
    fun needingDetails(liste: List<Ergebnis>, n: Int): List<String> =
        liste.filter { !it.daten.mitDetails }.sortedByDescending { it.gesamt }.take(n).map { it.symbol }

    // Insider trend for the finder: pulled towards the middle with fewer than three persons (one person counts a third).
    fun insiderScoreValue(e: InsiderTrend.Ergebnis): Int = Math.round(e.wert * minOf(1.0, (e.kaeufer + e.verkaeufer) / 3.0)).toInt()

    // Yahoo gives the analyst rating as text like „2.3 - Buy“; the number before it, otherwise null.
    fun gradeFromText(text: String): Double? = text.trim().substringBefore(' ').replace(',', '.').toDoubleOrNull()?.takeIf { it in 1.0..5.0 }
}
