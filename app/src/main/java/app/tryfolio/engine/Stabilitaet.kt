package app.tryfolio.engine

import app.tryfolio.engine.Bewertungsblick.Ampel

// Balance sheet stability from debt, cash, equity, free cash flow and EBITDA: net debt to equity,
// years to repay from free cash flow and net debt to EBITDA, each with a traffic light. Pure calculation, all
// amounts in the same currency.
object Stabilitaet {

    // Net debt to equity in percent: up to GUT very good, above KRITISCH critical.
    const val GEARING_GUT = 20.0
    const val GEARING_KRITISCH = 100.0

    // Net debt divided by free cash flow in years: under GUT very good, from KRITISCH critical.
    const val TILGUNG_GUT = 2.0
    const val TILGUNG_KRITISCH = 5.0

    // Net debt to EBITDA: critical from this multiple.
    const val EBITDA_KRITISCH = 3.0

    enum class Kennzahl { GEARING, TILGUNG, EBITDA }

    // WERT: the metric is in wert. KEINE_NETTOSCHULDEN: cash covers the debt. NENNER_NEGATIV: equity,
    // free cash flow or EBITDA are not positive, the debt cannot be measured against them.
    enum class Lage { WERT, KEINE_NETTOSCHULDEN, NENNER_NEGATIV }

    data class Zeile(val kennzahl: Kennzahl, val lage: Lage, val wert: Double, val ampel: Ampel)

    fun gearingLight(prozent: Double): Ampel = when {
        prozent <= GEARING_GUT -> Ampel.GRUEN
        prozent <= GEARING_KRITISCH -> Ampel.GELB
        else -> Ampel.ROT
    }

    fun repaymentLight(jahre: Double): Ampel = when {
        jahre < TILGUNG_GUT -> Ampel.GRUEN
        jahre < TILGUNG_KRITISCH -> Ampel.GELB
        else -> Ampel.ROT
    }

    fun ebitdaLight(vielfaches: Double): Ampel = if (vielfaches >= EBITDA_KRITISCH) Ampel.ROT else Ampel.GRUEN

    private fun numberFrom(v: Double?): Double? = v?.takeIf { it.isFinite() }

    // Debt minus cash; null without debt (missing item). Missing cash counts as zero.
    fun netDebt(schulden: Double?, kasse: Double?): Double? {
        val s = numberFrom(schulden)?.takeIf { it > 0 } ?: return null
        return s - (numberFrom(kasse)?.takeIf { it > 0 } ?: 0.0)
    }

    private fun zeile(k: Kennzahl, netto: Double, nenner: Double?, faktor: Double, ampel: (Double) -> Ampel): Zeile? {
        if (netto <= 0) return Zeile(k, Lage.KEINE_NETTOSCHULDEN, 0.0, Ampel.GRUEN)
        // 0 in the source data means: not available
        val n = numberFrom(nenner)?.takeIf { it != 0.0 } ?: return null
        if (n < 0) return Zeile(k, Lage.NENNER_NEGATIV, 0.0, Ampel.ROT)
        val w = netto / n * faktor
        return Zeile(k, Lage.WERT, w, ampel(w))
    }

    // The first critical row; null if none is red.
    fun criticalRow(zeilen: List<Zeile>): Zeile? = zeilen.firstOrNull { it.ampel == Ampel.ROT }

    // Traffic light „Bilanz“ (balance sheet) of the security page: if there is a critical row in the sheet behind it, the page shows at most
    // yellow. The calculation from Piotroski and Altman (Bewertungsblick.bilanz) stays as it is.
    fun sectionLight(bilanz: Ampel, zeilen: List<Zeile>): Ampel =
        if (bilanz == Ampel.GRUEN && criticalRow(zeilen) != null) Ampel.GELB else bilanz

    // The three rows, as far as the data reaches. Empty without debt.
    fun computeFrom(schulden: Double?, kasse: Double?, eigenkapital: Double?, freierCashflow: Double?, ebitda: Double?): List<Zeile> {
        val netto = netDebt(schulden, kasse) ?: return emptyList()
        return listOfNotNull(
            zeile(Kennzahl.GEARING, netto, eigenkapital, 100.0, ::gearingLight),
            zeile(Kennzahl.TILGUNG, netto, freierCashflow, 1.0, ::repaymentLight),
            zeile(Kennzahl.EBITDA, netto, ebitda, 1.0, ::ebitdaLight),
        )
    }
}
