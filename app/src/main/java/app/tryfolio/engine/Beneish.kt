package app.tryfolio.engine

// Beneish M-score (0.78): eight metrics from two annual financial statements that together estimate whether the picture of the numbers resembles that of
// companies that had embellished their earnings (Messod D. Beneish, „The Detection of Earnings Manipulation“,
// Financial Analysts Journal 55 (5), 1999). Weights of the unweighted probit estimate, threshold -1.78 (there for
// error costs of 20:1 to 30:1). A value above the threshold is a statistical indication, not a finding.
// Calculated only if all data of both years is present. Deviations from the study due to the data situation:
// depreciation includes that on intangible assets; if short-term financial debt or tax liabilities are missing in the
// balance sheet, they count as zero. Banks, insurers and financial securities are excluded as in the study
// (Qualitaet.ausgenommen, checked by the caller).
object Beneish {

    const val KONSTANTE = -4.840
    const val SCHWELLE = -1.78

    // [RM-9] Smallest share of assets other than current assets and property, plant and equipment in the denominator of AQI (5 % of total assets)
    const val AQI_REST_MIN = 0.05

    // DSRI: receivables per revenue. GMI: gross margin of the previous year divided by that of the year. AQI: share of assets other than
    // current assets and property, plant and equipment. SGI: revenue. DEPI: depreciation rate of the previous year divided by that of the year.
    // SGAI: selling and administrative expenses per revenue. TATA: accruals per total assets (not an index).
    // LVGI: long-term debt plus current liabilities per total assets. All indices: year divided by previous year.
    enum class Kennzahl(val gewicht: Double) {
        DSRI(0.920), GMI(0.528), AQI(0.404), SGI(0.892), DEPI(0.115), SGAI(-0.172), TATA(4.679), LVGI(-0.327)
    }

    // wert: the metric, beitrag: weight times value
    data class Teil(val kennzahl: Kennzahl, val wert: Double, val beitrag: Double)

    data class Ergebnis(val jahr: String, val vorjahr: String, val m: Double, val teile: List<Teil>) {
        val auffaellig: Boolean get() = m > SCHWELLE
    }

    private fun partOf(a: Double?, b: Double?): Double? = if (a != null && b != null && b != 0.0) a / b else null

    private fun positionOrValue(x: Double?): Double? = x?.takeIf { it.isFinite() && it > 0 }

    // Accruals as in the study: change in current assets without cash, minus change in current
    // liabilities without short-term financial debt and tax liabilities, minus depreciation.
    fun accrualRatio(j: Qualitaet.Jahr, v: Qualitaet.Jahr): Double? {
        val ua = j.umlaufvermoegen ?: return null
        val uv = v.umlaufvermoegen ?: return null
        val ka = j.kasse ?: return null
        val kv = v.kasse ?: return null
        val va = j.kurzfristSchulden ?: return null
        val vv = v.kurzfristSchulden ?: return null
        val ab = j.abschreibungen ?: return null
        val finanz = (j.kurzfristFinanzschulden ?: 0.0) - (v.kurzfristFinanzschulden ?: 0.0)
        val steuer = (j.steuerschuld ?: 0.0) - (v.steuerschuld ?: 0.0)
        return ((ua - uv) - (ka - kv)) - ((va - vv) - finanz - steuer) - ab
    }

    // Share of assets other than current assets and property, plant and equipment in total assets s
    private fun rest(x: Qualitaet.Jahr, s: Double): Double? {
        val u = x.umlaufvermoegen ?: return null
        val sach = x.sachanlagen ?: return null
        return 1 - (u + sach) / s
    }

    // Depreciation divided by depreciation plus property, plant and equipment
    private fun quote(x: Qualitaet.Jahr): Double? {
        val ab = positionOrValue(x.abschreibungen) ?: return null
        val sach = x.sachanlagen?.takeIf { it >= 0 } ?: return null
        return ab / (ab + sach)
    }

    private fun leverageOf(x: Qualitaet.Jahr, s: Double): Double? = x.kurzfristSchulden?.let { ((x.langfristSchulden ?: 0.0) + it) / s }

    // The eight metrics of year j against previous year v; null as soon as one is missing or a denominator is not positive.
    fun metricsFor(j: Qualitaet.Jahr, v: Qualitaet.Jahr): Map<Kennzahl, Double>? {
        val umsatz = positionOrValue(j.umsatz) ?: return null
        val umsatzV = positionOrValue(v.umsatz) ?: return null
        val summe = positionOrValue(j.bilanzsumme) ?: return null
        val summeV = positionOrValue(v.bilanzsumme) ?: return null
        val dsri = partOf(partOf(j.forderungen, umsatz), positionOrValue(partOf(v.forderungen, umsatzV))) ?: return null
        val gmi = partOf(partOf(v.bruttogewinn, umsatzV), positionOrValue(partOf(j.bruttogewinn, umsatz))) ?: return null
        // [RM-9] If the remainder in the previous year is almost zero, every small change makes the index explode: the denominator counts at least AQI_REST_MIN
        val aqi = partOf(rest(j, summe), positionOrValue(rest(v, summeV))?.coerceAtLeast(AQI_REST_MIN)) ?: return null
        val sgi = umsatz / umsatzV
        val depi = partOf(quote(v), quote(j)) ?: return null
        val sgai = partOf(partOf(j.vertriebVerwaltung, umsatz), positionOrValue(partOf(v.vertriebVerwaltung, umsatzV))) ?: return null
        val lvgi = partOf(leverageOf(j, summe), positionOrValue(leverageOf(v, summeV))) ?: return null
        val tata = (accrualRatio(j, v) ?: return null) / summe
        val alle = mapOf(
            Kennzahl.DSRI to dsri, Kennzahl.GMI to gmi, Kennzahl.AQI to aqi, Kennzahl.SGI to sgi, Kennzahl.DEPI to depi,
            Kennzahl.SGAI to sgai, Kennzahl.TATA to tata, Kennzahl.LVGI to lvgi,
        )
        return alle.takeIf { m -> m.values.all { it.isFinite() } }
    }

    fun score(k: Map<Kennzahl, Double>): Double = KONSTANTE + Kennzahl.entries.sumOf { it.gewicht * k.getValue(it) }

    // Latest year against the previous year (jahre: oldest first); null with fewer than two years or missing data.
    fun computeFrom(jahreRoh: List<Qualitaet.Jahr>): Ergebnis? {
        // Balance sheet items in the unit of revenue (DSRI and AQI mix both), also for stored years
        val jahre = Qualitaet.unitCorrected(jahreRoh)
        if (jahre.size < 2) return null
        val j = jahre[jahre.size - 1]
        val v = jahre[jahre.size - 2]
        val k = metricsFor(j, v) ?: return null
        return Ergebnis(j.ende, v.ende, score(k), Kennzahl.entries.map { Teil(it, k.getValue(it), it.gewicht * k.getValue(it)) })
    }

    // Position of the value on the display scale from SKALA_VON to SKALA_BIS, 0 to 1
    const val SKALA_VON = -4.0
    const val SKALA_BIS = 0.0

    fun situationOf(m: Double): Double = ((m - SKALA_VON) / (SKALA_BIS - SKALA_VON)).coerceIn(0.0, 1.0)
}
