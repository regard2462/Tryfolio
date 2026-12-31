package app.tryfolio.engine

import kotlin.math.abs

// Capital metrics from the last fiscal year: price to operating cash flow, interest coverage, ROIC, owner earnings
// (Buffett, maintenance capex after Greenwald) and FCF yield. Pure calculations without fetch, amounts in the reporting currency, percentages as percent
// (5.0 = 5 %).
object Kapitalkennzahlen {

    data class Ergebnis(val kursCashflow: Double?, val zinsdeckung: Double?, val roic: Double?, val ownerRendite: Double?, val fcfRendite: Double? = null)

    // Market cap divided by operating cash flow; only with both finite, positive values
    fun priceToCashflow(boersenwert: Double?, cashflow: Double?): Double? {
        if (boersenwert == null || cashflow == null || !boersenwert.isFinite() || !cashflow.isFinite()) return null
        if (!(boersenwert > 0) || !(cashflow > 0)) return null
        return boersenwert / cashflow
    }

    // Earnings before interest and taxes divided by the interest expense of the same year; null without interest data (Apple, for example,
    // has not reported interest expense since 2024)
    fun interestCoverage(j: Qualitaet.Jahr): Double? {
        val zins = j.zinsaufwand ?: return null
        val ebit = j.ebit ?: return null
        if (!(zins > 0)) return null
        return ebit / zins
    }

    // [Gemini review] The source states interest expense explicitly as zero and the earnings before interest are positive: no interest to cover.
    // If the value is missing entirely (null), that says nothing.
    fun isInterestFree(j: Qualitaet.Jahr): Boolean = j.zinsaufwand == 0.0 && (j.ebit ?: 0.0) > 0.0

    // [0.90] Invested capital: the figure of the source; if it is only the equity (Nestle: CHF 32.81 bn with 57.85 bn of debt, ROIC 28.9 % instead of 11 %),
    // equity plus net financial debt (debt minus cash, not below zero) applies. Equity is that of the common shareholders, otherwise total assets minus liabilities.
    fun investedCapital(j: Qualitaet.Jahr): Double? {
        val quelle = j.investiertesKapital?.takeIf { it.isFinite() && it > 0.0 }
        val ek = j.eigenkapitalStamm?.takeIf { it.isFinite() && it > 0.0 }
            ?: run { val b = j.bilanzsumme; val v = j.verbindlichkeiten; if (b != null && v != null && b > v) b - v else null }
        val schulden = j.gesamtschulden?.takeIf { it.isFinite() && it > 0.0 }
        if (quelle != null && ek != null && schulden != null && schulden > 0.05 * ek && abs(quelle / ek - 1.0) <= 0.05) {
            val netto = (schulden - (j.kasse?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0)).coerceAtLeast(0.0)
            return ek + netto
        }
        return quelle
    }

    // Earnings before interest after taxes divided by invested capital, in percent
    fun roic(j: Qualitaet.Jahr): Double? {
        val ebit = j.ebit ?: return null
        val satz = j.steuersatz ?: return null
        val kapital = investedCapital(j) ?: return null
        if (satz < 0.0 || satz > 1.0) return null
        if (!(kapital > 0)) return null
        return ebit * (1.0 - satz) / kapital * 100.0
    }

    // Free cash flow: operating cash flow minus capital expenditure (capex is reported negative, the sign does not matter); without capex
    // the free cash flow of the source. [0.90] Previously this quantity was called "Owner Earnings", but it is the FCF.
    fun unleveredCashFlow(j: Qualitaet.Jahr): Double? {
        val cf = j.cashflow
        val capex = j.capex
        if (cf != null && capex != null) return cf - abs(capex)
        return j.freierCashflow
    }

    // [0.90] Owner earnings after Buffett, with maintenance capex after Greenwald et al., Value Investing (2001), chapter on earnings power value (EPV):
    //   growth capex = (PP&E / revenue, mean of the years) × revenue increase of the year
    //   maintenance capex = capex − growth capex, limited to 0 to capex
    //   owner earnings = net income + depreciation − maintenance capex
    // This is an approximation: Buffett (1986) additionally names changes in working capital. Without PP&E, revenue (two years),
    // capex, depreciation or earnings there is no value. The last year of the list is the calculated one.
    fun ownerEarnings(jahre: List<Qualitaet.Jahr>): Double? {
        val j = jahre.sortedBy { it.ende }
        val l = j.lastOrNull() ?: return null
        val vor = j.getOrNull(j.size - 2) ?: return null
        val umsatz = l.umsatz?.takeIf { it > 0 && it.isFinite() } ?: return null
        val umsatzVor = vor.umsatz?.takeIf { it > 0 && it.isFinite() } ?: return null
        val gewinn = l.nettogewinn?.takeIf { it.isFinite() } ?: return null
        val da = l.abschreibungen?.takeIf { it.isFinite() }?.let { abs(it) } ?: return null
        val capex = l.capex?.takeIf { it.isFinite() }?.let { abs(it) } ?: return null
        val anteile = j.mapNotNull { x ->
            val sa = x.sachanlagen?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            val u = x.umsatz?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            sa / u
        }
        if (l.sachanlagen == null || anteile.isEmpty()) return null
        val wachstumsCapex = anteile.average() * (umsatz - umsatzVor)
        val erhaltung = (capex - wachstumsCapex).coerceIn(0.0, capex)
        return gewinn + da - erhaltung
    }

    // Owner earnings (or free cash flow) divided by market cap, in percent
    fun ownerYield(oe: Double?, boersenwert: Double?): Double? {
        if (oe == null || boersenwert == null || !boersenwert.isFinite() || !(boersenwert > 0)) return null
        return oe / boersenwert * 100.0
    }

    // All four metrics for the last year; null without a year. The cash flow of the last twelve months takes precedence over the
    // annual value.
    // [0.90] sbcModus: the same setting as in the models (Aktienverguetung.AUTO, IMMER, NIE): the free cash flow of the yield deducts share-based compensation
    fun computeFrom(jahre: List<Qualitaet.Jahr>, boersenwert: Double?, sbcModus: Int = Aktienverguetung.AUTO): Ergebnis? {
        val j = jahre.lastOrNull() ?: return null
        val kc = priceToCashflow(boersenwert, j.cashflowLaufend ?: j.cashflow)
        val oe = ownerEarnings(jahre)
        val sbc = Aktienverguetung.sbcDeduction(j, Aktienverguetung.shouldDeductSbc(jahre, sbcModus))
        return Ergebnis(kc, interestCoverage(j), roic(j), ownerYield(oe, boersenwert), ownerYield(unleveredCashFlow(j)?.let { it - sbc }, boersenwert))
    }
}
