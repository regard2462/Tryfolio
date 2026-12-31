package app.tryfolio.engine

import kotlin.math.abs

// Round 18: plausibility of the source's metrics against the financial statements shown next to them (3712). A figure that clearly
// contradicts the calculation from the displayed amounts is left out instead of standing next to them. Pure calculation.
object Runde18 {
    // Permitted deviation of a margin from the one computed from revenue and amount, in percentage points
    const val MARGE_TOLERANZ = 4.0

    // Share count of the source against market cap divided by price: at most this factor apart
    const val AKTIEN_FAKTOR = 1.25

    // angegeben in percent; betrag and umsatz from the same period. Without revenue or amount the margin counts as usable.
    fun isMarginPlausible(angegeben: Double, betrag: Double?, umsatz: Double?): Boolean {
        if (betrag == null || umsatz == null || !(umsatz > 0.0) || !betrag.isFinite()) return true
        return abs(angegeben - betrag / umsatz * 100.0) <= MARGE_TOLERANZ
    }

    // EBITDA is never above gross profit (operating profit plus depreciation and amortization, operating costs are larger than the latter)
    // and never above revenue. Without revenue it counts as usable.
    fun isEbitdaPlausible(ebitda: Double, umsatz: Double?, bruttogewinn: Double?): Boolean {
        if (!ebitda.isFinite()) return false
        if (umsatz != null && umsatz > 0.0 && ebitda > umsatz) return false
        if (bruttogewinn != null && bruttogewinn > 0.0 && ebitda > bruttogewinn * 1.02) return false
        return true
    }

    // boersenwert and kurs in the same currency; if one item is missing, the share count counts as usable
    fun isShareCountPlausible(aktien: Double, boersenwert: Double?, kurs: Double?): Boolean {
        if (boersenwert == null || kurs == null || !(boersenwert > 0.0) || !(kurs > 0.0) || !(aktien > 0.0)) return true
        val q = aktien / (boersenwert / kurs)
        return q in (1.0 / AKTIEN_FAKTOR)..AKTIEN_FAKTOR
    }

    // Free cash flow of a year: the source's value, otherwise operating cash flow minus capital expenditure. One calculation for block and annual table (3702).
    fun unleveredCashFlow(freier: Double?, operativ: Double?, investitionen: Double?): Double? =
        freier?.takeIf { it.isFinite() } ?: operativ?.let { c -> investitionen?.let { k -> c - abs(k) } }?.takeIf { it.isFinite() }
}
