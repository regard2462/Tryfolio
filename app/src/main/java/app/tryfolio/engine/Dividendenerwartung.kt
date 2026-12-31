package app.tryfolio.engine

import app.tryfolio.data.TaxState
import kotlin.math.min

// Expected dividends with payment day and amount after tax (0.78), the same for dividend calendar and trading calendar:
// the payments are in the order of their payment days; each first uses up the loss pot for other income,
// then the remaining tax allowance (Freistellungsauftrag) of the current year, the rest is charged the flat withholding tax rate.
// ETF income counts after partial exemption. The total tax is the same as calculated on the annual sum.
object Dividendenerwartung {

    data class Zahlung(val key: String, val name: String, val exTag: Long, val zahltag: Long, val brutto: Double, val netto: Double)

    // freibetragRest null: without German tax (someone else's portfolio), net equals gross.
    fun expectedPayments(
        erwartet: List<PortfolioTools.ExpectedDividend>,
        freibetragRest: Double?,
        verlusttopf: Double = 0.0,
        teilfrei: (PortfolioTools.ExpectedDividend) -> Double = { Trading.partialExemption(it.key, it.name) },
    ): List<Zahlung> {
        var frei = (freibetragRest ?: 0.0).coerceAtLeast(0.0)
        var topf = verlusttopf.coerceAtLeast(0.0)
        return erwartet.sortedBy { it.zahltag }.map { e ->
            if (freibetragRest == null) return@map Zahlung(e.key, e.name, e.date, e.zahltag, e.amount, e.amount)
            var pflichtig = e.amount * (1.0 - teilfrei(e))
            val ausTopf = min(topf, pflichtig)
            topf -= ausTopf
            pflichtig -= ausTopf
            val ausFrei = min(frei, pflichtig)
            frei -= ausFrei
            pflichtig -= ausFrei
            Zahlung(e.key, e.name, e.date, e.zahltag, e.amount, e.amount - pflichtig * Tax.RATE)
        }
    }

    // With the tax state of the account: tax allowance (Freistellungsauftrag, at most the one for couples) minus what was used
    // in the current year, loss pot for other income.
    // Countries other than Germany: each payment in turn uses up the loss pot and allowance of the country (Steuerland).
    fun forAccount(
        erwartet: List<PortfolioTools.ExpectedDividend>, steuer: TaxState, freibetrag: Double, now: Long,
        regel: Steuerland.Regel = Steuerland.activeOnes(),
    ): List<Zahlung> {
        if (!regel.istDe) {
            var st = Tax.forYear(steuer, now, regel)
            return erwartet.sortedBy { it.zahltag }.map { e ->
                val r = Steuerland.apply(st, e.amount, Steuerland.Art.ERTRAG, now, regel)
                st = r.state
                Zahlung(e.key, e.name, e.date, e.zahltag, e.amount, e.amount - r.tax)
            }
        }
        val jahr = Tax.forYear(steuer, now, regel)
        val rest = (min(freibetrag, Tax.MAX_ALLOWANCE_JOINT) - jahr.allowanceUsed).coerceAtLeast(0.0)
        return expectedPayments(erwartet, rest, jahr.lossPotGeneral)
    }
}
