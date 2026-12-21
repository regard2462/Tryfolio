package app.tryfolio.engine

import app.tryfolio.data.TaxState
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// Flat withholding tax: 25 % capital gains tax plus 5.5 % solidarity surcharge on it, together 26.375 %. Before that the
// loss pots and the tax allowance (Freistellungsauftrag) (1,000 EUR per year, jointly assessed married couples 2,000 EUR) are applied.
// Losses from stock sales only reduce stock gains, all other losses reduce all income
// including interest and dividends. A loss is first offset against the income of the current year,
// the tax already paid is refunded (§ 43a Abs. 3 EStG). Church tax is not modelled.
// For every other country of residence Steuerland calculates (steuerlaender.json); apply, forYear and yearOf choose by the user's country.
object Tax {

    // Values of the current year from the tax values (steuerwerte.json), for years without an entry those of the latest one before.
    val RATE: Double get() = Steuerwerte.nowValue().satz
    val MAX_ALLOWANCE: Double get() = Steuerwerte.nowValue().pauschbetrag
    val MAX_ALLOWANCE_JOINT: Double get() = Steuerwerte.nowValue().pauschbetragPaar

    // Decides the loss pot. ERTRAG is dividends and interest: in Germany like GENERAL, in other countries
    // with their own rate and allowance.
    enum class Kind { STOCK, GENERAL, ERTRAG }

    // tax is negative for a refund.
    data class Result(val state: TaxState, val tax: Double, val net: Double)

    // At the turn of the year allowance and totals are reset, the loss pots remain.
    fun forYear(state: TaxState, now: Long, regel: Steuerland.Regel = Steuerland.activeOnes()): TaxState {
        val year = Steuerland.yearOfMonthIndex(now, regel)
        if (year <= state.year) return state
        if (!regel.istDe) return Steuerland.rollTaxYear(state, year, regel)
        return TaxState(
            year = year,
            lossPotStocks = state.lossPotStocks,
            lossPotGeneral = state.lossPotGeneral,
        )
    }

    // Books a capital income (positive) or loss (negative) and returns the tax deduction.
    // allowance is the set-up tax allowance in EUR (0 = none). For countries other than Germany the
    // allowance of the country applies; anteil weights a gain by holding period (only there).
    fun apply(
        state: TaxState, amount: Double, kind: Kind, allowance: Double, now: Long,
        regel: Steuerland.Regel = Steuerland.activeOnes(), anteil: Double = 1.0,
    ): Result {
        if (!regel.istDe) return Steuerland.apply(state, amount, if (kind == Kind.ERTRAG) Steuerland.Art.ERTRAG else Steuerland.Art.KURS, now, regel, anteil)
        var s = forYear(state, now, regel)
        if (!amount.isFinite() || amount == 0.0) return Result(s, 0.0, amount)
        if (amount < 0) return bookLoss(s, -amount, kind)

        var taxable = amount
        // Stock gains may use both pots, other income only the general one.
        if (kind == Kind.STOCK && s.lossPotStocks > 0) {
            val use = min(s.lossPotStocks, taxable)
            s = s.copy(lossPotStocks = s.lossPotStocks - use)
            taxable -= use
        }
        if (taxable > 0 && s.lossPotGeneral > 0) {
            val use = min(s.lossPotGeneral, taxable)
            s = s.copy(lossPotGeneral = s.lossPotGeneral - use)
            taxable -= use
        }
        val werte = Steuerwerte.forItem(s.year)
        val allowanceLeft = max(0.0, min(allowance, werte.pauschbetragPaar) - s.allowanceUsed)
        if (taxable > 0 && allowanceLeft > 0) {
            val use = min(allowanceLeft, taxable)
            s = if (kind == Kind.STOCK) s.copy(allowanceUsed = s.allowanceUsed + use, allowanceStocks = s.allowanceStocks + use)
            else s.copy(allowanceUsed = s.allowanceUsed + use, allowanceGeneral = s.allowanceGeneral + use)
            taxable -= use
        }
        val tax = taxOf(taxable, werte)
        s = s.copy(
            taxPaid = s.taxPaid + tax,
            gainsStocks = if (kind == Kind.STOCK) s.gainsStocks + amount else s.gainsStocks,
            gainsGeneral = if (kind != Kind.STOCK) s.gainsGeneral + amount else s.gainsGeneral,
            taxedStocks = if (kind == Kind.STOCK) s.taxedStocks + taxable else s.taxedStocks,
            taxedGeneral = if (kind != Kind.STOCK) s.taxedGeneral + taxable else s.taxedGeneral,
        )
        return Result(s, tax, amount - tax)
    }

    // A loss first reduces the taxed income of the year (tax back), then the used
    // allowance, the rest goes into the pot. Stock losses only against stock gains, other losses first
    // against other income, then against stock gains.
    private fun bookLoss(start: TaxState, loss: Double, kind: Kind): Result {
        var s = start
        val werte = Steuerwerte.forItem(start.year)
        var rest = loss
        var verrechnet = 0.0
        if (kind != Kind.STOCK) {
            val u = min(rest, s.taxedGeneral)
            s = s.copy(taxedGeneral = s.taxedGeneral - u); rest -= u; verrechnet += u
        }
        run {
            val u = min(rest, s.taxedStocks)
            s = s.copy(taxedStocks = s.taxedStocks - u); rest -= u; verrechnet += u
        }
        if (kind != Kind.STOCK) {
            val u = min(rest, s.allowanceGeneral)
            s = s.copy(allowanceGeneral = s.allowanceGeneral - u, allowanceUsed = max(0.0, s.allowanceUsed - u)); rest -= u
        }
        run {
            val u = min(rest, s.allowanceStocks)
            s = s.copy(allowanceStocks = s.allowanceStocks - u, allowanceUsed = max(0.0, s.allowanceUsed - u)); rest -= u
        }
        val erstattung = min(max(0.0, s.taxPaid), taxOf(verrechnet, werte))
        s = s.copy(taxPaid = s.taxPaid - erstattung)
        if (rest > 0) {
            s = if (kind == Kind.STOCK) s.copy(lossPotStocks = s.lossPotStocks + rest)
            else s.copy(lossPotGeneral = s.lossPotGeneral + rest)
        }
        return Result(s, -erstattung, -loss + erstattung)
    }

    // Capital gains tax and solidarity surcharge each rounded down separately to full cents (§ 4 SolZG).
    fun taxOf(base: Double, werte: Steuerwerte.Jahr = Steuerwerte.nowValue()): Double {
        if (!base.isFinite() || base <= 0.0) return 0.0
        val kest = floorToCents(base * werte.abgeltung / 100.0)
        return kest + floorToCents(kest * werte.soli / 100.0)
    }

    // Tax year according to the user's country (usually the calendar year)
    fun yearOf(ts: Long): Int = Steuerland.yearOfMonthIndex(ts)

    private fun floorToCents(v: Double): Double = floor(v * 100.0 + 1e-7) / 100.0
}
