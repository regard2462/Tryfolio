package app.tryfolio.engine

// Further scores in the stock finder: warning signs with a deduction from the score and sort values of the individual scores.
// All calculations already exist in the app (quality, Beneish, Levermann, valuation models); here only their results
// per stock are collected, assessed and made comparable for sorting. Pure calculation.
object FinderScores {

    // warning signs with a deduction in points from the total score (0 to 100). A zone, value or score that
    // the securities page already lists as a warning: Altman at risk, Beneish above the threshold (Beneish.SCHWELLE),
    // Piotroski up to BullBear.PIOTROSKI_SCHWACH_BIS out of nine points.
    enum class Warnung(val abzug: Double) { ALTMAN(15.0), BENEISH(15.0), PIOTROSKI(10.0) }

    // all warning signs together deduct no more than this many points.
    const val ABZUG_MAX = 30.0

    // [0.90] C_SCORE (Montier, lower is better), G_SCORE (Mohanram, growth stocks only), QMJ (percentile), GROSS_PROFIT (gross profit per total assets)
    enum class Art { PIOTROSKI, ALTMAN, BENEISH, LEVERMANN, MODELLE, WAAGE, C_SCORE, G_SCORE, QMJ, GROSS_PROFIT }

    // Levermann points and distance of the valuation models' median from the price (margin of safety in percent of the median,
    // positive: price below the median), computed with the same functions as the security page. null without value.
    // [0.90] simplified: the median comes from the annual financial statements because the history bands (as on the page) were not in memory
    data class Bewertung(val levermann: Int?, val levermannBewertet: Int, val levermannMoeglich: Int, val marge: Double?, val modelle: Int, val vereinfacht: Boolean = false)

    // altmanZ: value of the Altman calculation (manufacturers or Z''), beneish: M-score of the last year against the previous one.
    // [0.90] cScore, gScore, qmj, altmanEm and roh090 come from Scores090 (gScore and qmj only with the whole list, Scores090.scoreList).
    data class Scores(
        val altmanZ: Double? = null, val beneish: Double? = null, val bewertung: Bewertung? = null,
        val cScore: Scores090.MontierC.Ergebnis? = null, val gScore: Scores090.MohanramG.Ergebnis? = null, val gAnwendbar: Boolean = false,
        val qmj: Double? = null, val altmanEm: Scores090.AltmanEm? = null, val roh090: Scores090.Roh? = null,
    )

    // warning signs count only if the company's category is known and balance sheet metrics apply to it: without industry and
    // sector a bank would be computed with the manufacturers' version, financials are excluded from Altman and Beneish.
    fun canWarn(d: Aktienfinder.Daten): Boolean =
        Aktienfinder.withFinancials(d.branche) && (d.branche.isNotBlank() || d.sektor.isNotBlank()) && !Qualitaet.isExcludedByTemplate(d.sektor, d.industrie)

    fun contagionWarnings(d: Aktienfinder.Daten): List<Warnung> {
        if (!canWarn(d)) return emptyList()
        return buildList {
            if (d.zone == Qualitaet.Zone.GEFAEHRDET) add(Warnung.ALTMAN)
            if (d.scores.beneish?.let { it.isFinite() && it > Beneish.SCHWELLE } == true) add(Warnung.BENEISH)
            if (d.fScore?.takeIf { it in 0.0..9.0 }?.let { Math.round(it).toInt() <= BullBear.PIOTROSKI_SCHWACH_BIS } == true) add(Warnung.PIOTROSKI)
        }
    }

    fun sbcDeduction(w: List<Warnung>): Double = w.sumOf { it.abzug }.coerceAtMost(ABZUG_MAX)

    // score after the deduction, never below zero.
    fun scoreAfterDeduction(roh: Double, w: List<Warnung>): Double = (roh - sbcDeduction(w)).coerceAtLeast(0.0)

    private fun zoneRank(z: Qualitaet.Zone): Int = when (z) { Qualitaet.Zone.SICHER -> 2; Qualitaet.Zone.GRAU -> 1; Qualitaet.Zone.GEFAEHRDET -> 0 }

    // sort value, higher is better; null: missing, the row goes to the end. Altman first by zone, then by value: the two
    // versions (manufacturers, Z'') have different scales, and for buyback blue chips the zone deviates from the value.
    fun sortValue(d: Aktienfinder.Daten, art: Art, jetzt: Long = System.currentTimeMillis()): Double? = when (art) {
        Art.PIOTROSKI -> d.fScore?.takeIf { it in 0.0..9.0 }
        Art.ALTMAN -> {
            val z = d.zone
            val w = d.scores.altmanZ?.takeIf { it.isFinite() }
            if (z == null || w == null || !canWarnOrEmpty(d)) null else zoneRank(z) * 1000.0 + w.coerceIn(-100.0, 100.0)
        }
        Art.BENEISH -> d.scores.beneish?.takeIf { it.isFinite() && canWarn(d) }?.let { -it }
        Art.LEVERMANN -> d.scores.bewertung?.levermann?.toDouble()
        Art.MODELLE -> d.scores.bewertung?.marge?.takeIf { it.isFinite() }
        // scale from the finder data (BullBear.scaleFromFinderData, without headlines, Congress, ratings changes, 8-K and FDA); null without profile
        Art.WAAGE -> BullBear.scaleFromFinderData(d, jetzt)?.wert?.toDouble()
        // fewer points are better: negative so that the highest number comes first; extrapolated to six signals
        Art.C_SCORE -> d.scores.cScore?.takeIf { canWarn(d) }?.let { -(it.punkte * 6.0 / it.geprueft) }
        Art.G_SCORE -> d.scores.gScore?.takeIf { d.scores.gAnwendbar && canWarn(d) }?.hochgerechnet
        Art.QMJ -> d.scores.qmj?.takeIf { canWarn(d) }
        Art.GROSS_PROFIT -> d.werte[FinderVorlagen.Feld.GP_BILANZ]?.takeIf { it.isFinite() && canWarn(d) }
    }

    // without a known category (ETF titles outside the catalog before the individual fetch) only the value applies, no warning sign.
    private fun canWarnOrEmpty(d: Aktienfinder.Daten): Boolean = Aktienfinder.withFinancials(d.branche) && !Qualitaet.isExcludedByTemplate(d.sektor, d.industrie)

    // which stage sorting needs: Levermann and models need the valuation fetch, the others the statements.
    fun needsValuation(art: Art): Boolean = art == Art.LEVERMANN || art == Art.MODELLE

    // Result of a searched stock, measured against the list of the chosen market: industry averages and ranks apply within the list, therefore
    // the stock is put into the list. If it is already in it, the loaded data replace its entry; with identical data the
    // result is that of the list.
    fun singleOf(
        liste: List<Aktienfinder.Daten>, einzel: Aktienfinder.Daten,
        gewichte: Map<Aktienfinder.Bereich, Double> = Aktienfinder.Bereich.entries.associateWith { it.gewicht.toDouble() },
    ): Aktienfinder.Ergebnis? {
        val dabei = liste.any { it.symbol == einzel.symbol }
        val gemischt = if (dabei) liste.map { if (it.symbol == einzel.symbol) einzel else it } else liste + einzel
        return Aktienfinder.assess(gemischt, gewichte).firstOrNull { it.symbol == einzel.symbol }
    }

    // combine Levermann and model median from the finished results of the page.
    fun valuationOf(lev: Levermann.Ergebnis?, gesamt: Bewertungsmodelle.Gesamt?, vereinfacht: Boolean = false): Bewertung? {
        if (lev == null && gesamt == null) return null
        return Bewertung(
            levermann = lev?.takeIf { it.bewertet > 0 }?.punkte,
            levermannBewertet = lev?.bewertet ?: 0,
            levermannMoeglich = lev?.moeglich ?: 0,
            marge = gesamt?.sicherheitsmarge,
            modelle = gesamt?.anzahl ?: 0,
            vereinfacht = vereinfacht && gesamt != null,
        )
    }
}
