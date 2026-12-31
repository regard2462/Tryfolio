package app.tryfolio.engine

// [0.90] Stock-based compensation (SBC) in free cash flow. The cash flow statement adds SBC back as a non-cash expense, but shareholders
// bear it through dilution or through buybacks that offset it. A valuation that capitalizes free cash flow without a deduction overestimates
// companies with high SBC. Mohanram, White and Zhao (Review of Accounting Studies 25(3), 2020): those who ignore SBC value too high, analysts with an SBC markup
// are unbiased (https://ideas.repec.org/a/spr/reaccs/v25y2020i3d10.1007_s11142-020-09541-0.html). The study names no order of magnitude, the app
// names none.
//
// Switch in the settings: automatic (default), always, never. Automatic deducts SBC if in the last year it is above SCHWELLE percent of
// operating cash flow; without SBC information from the source (Yahoo does not carry it for all) there is no deduction.
// Worked example: cash flow 1000, SBC 80 equals 8 percent (above 5): automatic on, free cash flow 700 becomes 620. With SBC 30 (3 percent) it stays 700.
object Aktienverguetung {
    const val AUTO = 0
    const val IMMER = 1
    const val NIE = 2

    // From this share of operating cash flow (percent) the automatic mode deducts SBC (app's choice, requirement of the task)
    const val SCHWELLE = 5.0

    private fun ok(x: Double?): Double? = x?.takeIf { it.isFinite() }

    // SBC by operating cash flow in percent; null without both values or if cash flow is not positive
    fun cashflowShare(j: Qualitaet.Jahr): Double? {
        val s = ok(j.aktienVerguetung)?.takeIf { it >= 0.0 } ?: return null
        val cf = ok(j.cashflow)?.takeIf { it > 0.0 } ?: return null
        return s / cf * 100.0
    }

    // Should SBC be deducted? Decided by the last year with SBC information
    fun shouldDeductSbc(jahre: List<Qualitaet.Jahr>, modus: Int): Boolean {
        if (modus == NIE) return false
        val l = Qualitaet.unitCorrected(jahre).sortedBy { it.ende }.lastOrNull { ok(it.aktienVerguetung)?.let { s -> s > 0.0 } == true } ?: return false
        if (modus == IMMER) return true
        return (cashflowShare(l) ?: return false) > SCHWELLE
    }

    // Deduction of this year (positive), 0 without deduction
    fun sbcDeduction(j: Qualitaet.Jahr, abziehen: Boolean): Double =
        if (abziehen) ok(j.aktienVerguetung)?.takeIf { it > 0.0 } ?: 0.0 else 0.0
}
