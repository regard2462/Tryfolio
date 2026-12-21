package app.tryfolio.market

import app.tryfolio.engine.Runde14z
import app.tryfolio.engine.Runde16
import app.tryfolio.engine.Runde20

// Plausibility rule of the per-share figures (earnings of the last twelve months more than 2.4 times above the estimate
// and P/E under 5, see Runde13b) for every profile, including one remembered from earlier: it did not yet know the check at fetch time,
// or the estimate only came with the quote. Security page, valuation, Waage and metrics read the same cleaned profile,
// so implausible figures yield neither a P/E nor a fair value nor a verdict.
// Second rule without estimates (Runde16): EPS times share count against net profit, book value per share
// times share count against equity. P/E and P/B are then computed from the totals or stay empty.
object ProfilPlausibel {

    // [0.90] The last four quarters, only if each has earnings: the source reports a quarter with earnings 0 when it is missing (BASF Q3
    // 2026), it is not earnings of zero. Then the annual value applies instead of a sum that is too small.
    fun lastFourQuarters(p: MarketApi.Profile): List<MarketApi.FinPeriod>? =
        p.quarterly.takeLast(4).takeIf { q -> q.size == 4 && q.all { it.earnings != 0.0 && it.earnings.isFinite() } }

    // Net profit of the last twelve months: sum of the last four quarters (all with earnings), otherwise the last fiscal year
    fun trailingNetIncome(p: MarketApi.Profile): Double {
        val q = lastFourQuarters(p)
        return if (q != null) q.sumOf { it.earnings } else p.netIncome
    }

    // erwartetKurs: expected EPS from the quote fetch (epsForward), 0 or null without
    // kurs, boersenwert, handelsWaehrung: from the quote fetch; without trading currency the second rule is skipped
    fun cleaned(
        p: MarketApi.Profile, erwartetKurs: Double? = null,
        kurs: Double? = null, boersenwert: Double? = null, handelsWaehrung: String? = null, aktie: Boolean = false,
        kgvKurs: Double? = null,
    ): MarketApi.Profile = adjustEbitda(
        reconcileProfile(adjustPerShareFigures(alignBalanceSheetUnit(totalShareCount(p, kurs, boersenwert, handelsWaehrung), boersenwert, handelsWaehrung), erwartetKurs, kurs, boersenwert, handelsWaehrung, aktie), kurs, boersenwert, handelsWaehrung, kgvKurs),
    )

    // If the revenue series shows a jump of more than 2.2 times from one year to the next, the source has probably
    // mixed consolidated and single-entity statements (Toyota: 37, 18, 18, 51 trillion yen instead of 37, 45, 48, 51).
    fun hasRevenueJump(p: MarketApi.Profile): Boolean =
        p.yearly.map { it.revenue }.filter { it > 0.0 }.zipWithNext().any { (a, b) -> b / a > 2.2 || a / b > 2.2 }

    // Revenue and net profit per fiscal year from the annual statements (ws/fundamentals-timeseries). The revenue replaces the value of the
    // source's chart from a deviation of one fifth (the chart sometimes mixes consolidated and single-entity statements). The
    // net profit is taken from the annual statement from a deviation of one percent, so that page and report state the same number and the same
    // growth. A profit missing in the chart is filled in from the statement.
    fun reconcileFiscalYears(p0: MarketApi.Profile, jahre: List<app.tryfolio.engine.Qualitaet.Jahr>?): MarketApi.Profile {
        val p = fillProfileGaps(p0, jahre)
        if (jahre.isNullOrEmpty() || p.yearly.isEmpty()) return p
        var geaendert = false
        val neu = p.yearly.map { y ->
            val j = jahre.firstOrNull { it.ende.take(4) == y.label.take(4) && (it.waehrung.isBlank() || p.financialCurrency.isBlank() || it.waehrung == p.financialCurrency) }
            var r = y
            val u = j?.umsatz?.takeIf { it > 0.0 }
            if (u != null && y.revenue > 0.0 && (u / y.revenue !in 0.8..1.25)) { r = r.copy(revenue = u) }
            val n = j?.nettogewinn?.takeIf { it.isFinite() && it != 0.0 }
            if (n != null && (y.earnings == 0.0 || kotlin.math.abs(n - y.earnings) > kotlin.math.abs(n) * 0.01)) { r = r.copy(earnings = n) }
            if (r !== y) geaendert = true
            r
        }
        return if (geaendert) p.copy(yearly = neu) else p
    }

    // [0.90] If the source carries revenue or EBITDA of the last twelve months empty (Yahoo on 15.12.2026), revenue and EBIT plus depreciation and
    // amortization of the last statement apply (only in the same currency). Without both figures it stays empty, never zero as a value.
    internal fun fillProfileGaps(p: MarketApi.Profile, jahre: List<app.tryfolio.engine.Qualitaet.Jahr>?): MarketApi.Profile {
        val l = jahre?.maxByOrNull { it.ende } ?: return p
        if (p.financialCurrency.isNotBlank() && l.waehrung.isNotBlank() && p.financialCurrency != l.waehrung) return p
        var r = p
        if (!(r.revenue > 0.0)) l.umsatz?.takeIf { it.isFinite() && it > 0.0 }?.let { r = r.copy(revenue = it) }
        if (r.ebitda == 0.0) {
            val e = l.ebit?.takeIf { it.isFinite() }
            val d = l.abschreibungen?.takeIf { it.isFinite() }?.let { kotlin.math.abs(it) }
            if (e != null && d != null && e + d > 0.0) r = r.copy(ebitda = e + d)
        }
        return r
    }

    // Companies with several share classes (A and B shares): if the source counts only one, market cap divided by price is taken as the total count.
    // Also applies to a profile remembered from earlier. Without a reliable total count the number stays and the profile notes that it counts only one class.
    private fun totalShareCount(p: MarketApi.Profile, kurs: Double?, boersenwert: Double?, handelsWaehrung: String?): MarketApi.Profile {
        val s = p.mehr.aktien
        // A note detected at fetch time stays: there two ways to the total count were available that contradicted each other
        if (!(s > 0.0) || p.mehr.aktienNurGattung) return p
        val k = kurs?.takeIf { it > 0.0 }?.let { Runde16.priceInMajorCurrency(it, handelsWaehrung) }
        val schein = app.tryfolio.engine.Aktienzahl.isDepositaryReceipt(p.longName + " " + p.shortName, p.country, handelsWaehrung)
        val z = app.tryfolio.engine.Aktienzahl.chooseValue(s, null, boersenwert?.takeIf { it > 0.0 }, k, schein)
        if (z.aktien == s) return p
        return p.copy(mehr = p.mehr.copy(aktien = z.aktien))
    }

    // Total assets and items of the profile in millions or thousands instead of units: brought to the unit of the revenue as in
    // Qualitaet.unitCorrected, otherwise (no factor fits) without total assets, liabilities and equity. The market cap counts only
    // if trading and reporting currency are the same.
    private fun alignBalanceSheetUnit(p: MarketApi.Profile, boersenwert: Double?, handelsWaehrung: String?): MarketApi.Profile {
        if (!(p.totalAssets > 0.0)) return p
        val umsatz = p.revenue.takeIf { it > 0.0 } ?: p.yearly.lastOrNull()?.revenue?.takeIf { it > 0.0 }
        val gleich = handelsWaehrung != null && (p.financialCurrency.isBlank() || Runde16.majorCurrency(p.financialCurrency) == Runde16.majorCurrency(handelsWaehrung))
        val mv = if (gleich) boersenwert?.takeIf { it > 0.0 } ?: p.marketCap.takeIf { it > 0.0 } else null
        val f = Runde20.balanceScaleFactor(p.totalAssets, umsatz, mv) ?: return p.copy(totalAssets = 0.0, totalLiabilities = 0.0, equity = 0.0)
        if (f == 1.0) return p
        val grenze = p.totalAssets * 1.5
        fun g(x: Double): Double = if (kotlin.math.abs(x) <= grenze) x * f else x
        return p.copy(
            totalAssets = p.totalAssets * f, totalLiabilities = g(p.totalLiabilities), equity = g(p.equity),
            totalCash = g(p.totalCash), totalDebt = g(p.totalDebt),
        )
    }

    // Totals take precedence: P/E, EPS and net margin that contradict the amounts next to them (Runde20.abgleich)
    // are computed from market cap, net profit, share count and revenue. Models, verdict and display read the same cleaned profile.
    private fun reconcileProfile(p: MarketApi.Profile, kurs: Double?, boersenwert: Double?, handelsWaehrung: String?, kgvKurs: Double?): MarketApi.Profile {
        val q = lastFourQuarters(p) ?: emptyList()
        val vier = q.size == 4
        val j = p.yearly.lastOrNull()
        val netto = if (vier) q.sumOf { it.earnings } else j?.earnings?.takeIf { it != 0.0 } ?: p.netIncome.takeIf { it != 0.0 }
        val umsatz = if (vier) q.sumOf { it.revenue } else j?.revenue?.takeIf { it > 0.0 } ?: p.revenue.takeIf { it > 0.0 }
        val gleich = handelsWaehrung != null && (p.financialCurrency.isBlank() || Runde16.majorCurrency(p.financialCurrency) == Runde16.majorCurrency(handelsWaehrung))
        val a = Runde20.matchUp(
            kgvGeliefert = p.trailingPe.takeIf { it > 0.0 } ?: kgvKurs?.takeIf { it > 0.0 },
            boersenwert = if (p.jeAktieGesperrt) null else boersenwert?.takeIf { it > 0.0 },
            kurs = kurs?.takeIf { it > 0.0 }?.let { Runde16.priceInMajorCurrency(it, handelsWaehrung) },
            aktienQuelle = p.mehr.aktien.takeIf { it > 0.0 },
            netto = netto, umsatz = umsatz, margeGeliefert = p.profitMargin, waehrungGleich = gleich,
        )
        if (a.kgv == null && a.marge == null) return p
        var r = p
        if (a.kgv != null) r = r.copy(
            trailingPe = a.kgv, eps = a.eps ?: p.eps, kgvAbgeglichen = true,
            mehr = p.mehr.copy(aktien = a.aktien ?: p.mehr.aktien, peg = 0.0),
        )
        if (a.marge != null) r = r.copy(profitMargin = a.marge)
        return r
    }

    // An EBITDA above gross profit (from the statement, otherwise revenue times gross margin) is dropped together with the EBITDA margin; security page,
    // financial sheet, stability and metrics read the same cleaned profile
    private fun adjustEbitda(p: MarketApi.Profile): MarketApi.Profile {
        val umsatz = p.revenue.takeIf { it > 0.0 } ?: p.yearly.lastOrNull()?.revenue
        val brutto = p.yearly.lastOrNull()?.grossProfit
        val betragMarge = if (p.mehr.ebitdaMarge != 0.0 && umsatz != null && umsatz > 0.0) umsatz * p.mehr.ebitdaMarge / 100.0 else 0.0
        val ebitdaWeg = Runde20.isEbitdaWrong(p.ebitda, umsatz, p.grossMargin, brutto)
        val margeWeg = betragMarge != 0.0 && Runde20.isEbitdaWrong(betragMarge, umsatz, p.grossMargin, brutto)
        if (!ebitdaWeg && !margeWeg) return p
        return p.copy(
            ebitda = if (ebitdaWeg) 0.0 else p.ebitda,
            mehr = if (margeWeg) p.mehr.copy(ebitdaMarge = 0.0) else p.mehr,
        )
    }

    private fun adjustPerShareFigures(
        p: MarketApi.Profile, erwartetKurs: Double?, kurs: Double?, boersenwert: Double?, handelsWaehrung: String?, aktie: Boolean,
    ): MarketApi.Profile {
        val erwartet = Runde14z.expectedEps(
            p.epsErwartet, p.mehr.gewinnErwartet, erwartetKurs,
            kurs = p.currentPrice, kgvErwartet = p.forwardPe,
        )
        val alt = Runde14z.isEarningsUnusable(p.eps, erwartet, p.trailingPe)
        val gleich = handelsWaehrung != null && (p.financialCurrency.isBlank() || Runde16.majorCurrency(p.financialCurrency) == Runde16.majorCurrency(handelsWaehrung))
        val k = Runde16.priceInMajorCurrency(kurs?.takeIf { it > 0.0 } ?: p.currentPrice, handelsWaehrung)
        val neu = Runde16.verify(
            eps = p.eps, buchwert = p.mehr.buchwertJeAktie, kurs = k,
            boersenwert = boersenwert?.takeIf { it > 0.0 } ?: p.marketCap, aktien = p.mehr.aktien,
            nettogewinn = trailingNetIncome(p), eigenkapital = p.equity, waehrungGleich = gleich,
            kgvRechnen = boersenwert != null && boersenwert > 0.0,
        )
        // If EPS is missing (the source or the first check at fetch time emptied it), the page also shows
        // no P/E, no model with EPS and no verdict. A P/E from the quote fetch then does not count either: blocked,
        // it counts as empty (kgvSperre in AppState). The check applies on every display, including for a profile remembered from earlier.
        if (!alt && !neu.unbrauchbar) {
            return if (Runde20.isEpsMissing(p.eps, aktie) && !p.jeAktieGesperrt) {
                p.copy(trailingPe = 0.0, mehr = p.mehr.copy(peg = 0.0), jeAktieGesperrt = true)
            } else p
        }
        val rate = p.dividendRate
        val dividendeWeg = (alt && erwartet != null && rate > erwartet) ||
            (neu.unbrauchbar && rate > 0.0 && !Runde16.isPayoutPlausible(rate, neu.aktien, trailingNetIncome(p)))
        return p.copy(
            eps = 0.0, trailingPe = neu.kgv ?: 0.0, priceToBook = neu.kbv ?: 0.0,
            dividendYield = if (dividendeWeg) 0.0 else p.dividendYield,
            dividendRate = if (dividendeWeg) 0.0 else p.dividendRate,
            epsErwartet = erwartet ?: p.epsErwartet,
            mehr = p.mehr.copy(buchwertJeAktie = 0.0, peg = 0.0),
            jeAktieGesperrt = true,
        )
    }
}
