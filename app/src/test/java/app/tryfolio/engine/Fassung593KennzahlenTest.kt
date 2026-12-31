package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Version 5.93: new metrics from the annual statements (price/cash flow, interest coverage, ROIC, Owner Earnings) and
// the corresponding rows of the metric comparison.
class Fassung593KennzahlenTest {

    // Response in the structure of ws/fundamentals-timeseries; values directly as raw
    private fun entryFor(typ: String, werte: List<Pair<String, Double?>>): String =
        "{\"meta\":{\"symbol\":[\"TEST\"],\"type\":[\"$typ\"]},\"timestamp\":[1],\"$typ\":[" +
            werte.joinToString(",") { (d, v) ->
                if (v == null) "null" else "{\"asOfDate\":\"$d\",\"periodType\":\"12M\",\"currencyCode\":\"USD\",\"reportedValue\":{\"raw\":$v,\"fmt\":\"x\"}}"
            } + "]}"

    @Test fun parsingDoesNotTakeTrailingAsYear() {
        val antwort = "{\"timeseries\":{\"result\":[" + listOf(
            entryFor("annualEBIT", listOf("2025-09-30" to 133050e6)),
            entryFor("annualInterestExpense", listOf("2023-09-30" to 3933e6)),
            entryFor("trailingOperatingCashFlow", listOf("2026-06-30" to 146724e6)),
            entryFor("annualTaxRateForCalcs", listOf("2025-09-30" to 0.156)),
            entryFor("annualInvestedCapital", listOf("2025-09-30" to 172390e6)),
            entryFor("annualOperatingCashFlow", listOf("2025-09-30" to 111482e6)),
            entryFor("annualCapitalExpenditure", listOf("2025-09-30" to -12715e6)),
        ).joinToString(",") + "],\"error\":null}}"
        val jahre = Qualitaet.readFrom(antwort)
        // The reference date of the trailing value must not create an additional year
        assertEquals(listOf("2023-09-30", "2025-09-30"), jahre.map { it.ende })
        val letzte = jahre.last()
        assertEquals(146724e6, letzte.cashflowLaufend!!, 1.0)
        assertNull(letzte.zinsaufwand)
        assertEquals(0.156, letzte.steuersatz!!, 1e-9)
        assertNull(jahre.first().cashflowLaufend)
    }

    @Test fun priceToCashflow() {
        assertEquals(20.45, Kapitalkennzahlen.priceToCashflow(3e12, 146.724e9)!!, 0.01)
        assertNull(Kapitalkennzahlen.priceToCashflow(3e12, 0.0))
        assertNull(Kapitalkennzahlen.priceToCashflow(3e12, -1.0))
        assertNull(Kapitalkennzahlen.priceToCashflow(null, 146.724e9))
        assertNull(Kapitalkennzahlen.priceToCashflow(3e12, null))
    }

    @Test fun interestCoverage() {
        assertEquals(25.0, Kapitalkennzahlen.interestCoverage(Qualitaet.Jahr("2025", ebit = 100.0, zinsaufwand = 4.0))!!, 1e-9)
        // Without interest data in the last year (Apple) and at interest 0 the metric stays empty
        assertNull(Kapitalkennzahlen.interestCoverage(Qualitaet.Jahr("2025", ebit = 100.0)))
        assertNull(Kapitalkennzahlen.interestCoverage(Qualitaet.Jahr("2025", ebit = 100.0, zinsaufwand = 0.0)))
    }

    @Test fun roic() {
        val j = Qualitaet.Jahr("2025", ebit = 133050e6, steuersatz = 0.156, investiertesKapital = 172390e6)
        assertEquals(65.1, Kapitalkennzahlen.roic(j)!!, 0.1)
        assertNull(Kapitalkennzahlen.roic(j.copy(steuersatz = 1.2)))
        assertNull(Kapitalkennzahlen.roic(j.copy(investiertesKapital = 0.0)))
    }

    @Test fun ownerEarnings() {
        // CapEx is reported negative, the sign must not matter
        assertEquals(98767e6, Kapitalkennzahlen.unleveredCashFlow(Qualitaet.Jahr("2025", cashflow = 111482e6, capex = -12715e6))!!, 1.0)
        assertEquals(98767e6, Kapitalkennzahlen.unleveredCashFlow(Qualitaet.Jahr("2025", cashflow = 111482e6, capex = 12715e6))!!, 1.0)
        // Without capex: free cash flow
        assertEquals(90e9, Kapitalkennzahlen.unleveredCashFlow(Qualitaet.Jahr("2025", cashflow = 111482e6, freierCashflow = 90e9))!!, 1.0)
        assertEquals(3.29, Kapitalkennzahlen.ownerYield(98767e6, 3e12)!!, 0.01)
        assertNull(Kapitalkennzahlen.ownerYield(null, 3e12))
        assertNull(Kapitalkennzahlen.ownerYield(98767e6, null))
        assertNull(Kapitalkennzahlen.unleveredCashFlow(Qualitaet.Jahr("2025")))
    }

    @Test fun computeUsesCurrentCashFlow() {
        val jahre = listOf(Qualitaet.Jahr("2024", cashflow = 100e9), Qualitaet.Jahr("2025", cashflow = 100e9, cashflowLaufend = 150e9))
        assertEquals(20.0, Kapitalkennzahlen.computeFrom(jahre, 3e12)!!.kursCashflow!!, 1e-9)
        // Without trailing value the annual value applies
        assertEquals(30.0, Kapitalkennzahlen.computeFrom(listOf(Qualitaet.Jahr("2025", cashflow = 100e9)), 3e12)!!.kursCashflow!!, 1e-9)
        assertNull(Kapitalkennzahlen.computeFrom(emptyList(), 3e12))
    }

    @Test fun comparisonRows() {
        assertEquals(12.0, Kennzahlvergleich.Werte(roic = 12.0).valueFor(Kennzahlvergleich.Zeile.ROIC)!!, 1e-9)
        assertEquals(Kennzahlvergleich.Richtung.NIEDRIG, Kennzahlvergleich.Zeile.KURS_CASHFLOW.richtung)
        assertEquals(Kennzahlvergleich.Richtung.HOCH, Kennzahlvergleich.Zeile.ZINSDECKUNG.richtung)
        assertEquals(1, Kennzahlvergleich.bestOf(listOf(10.0, 25.0, 5.0), Kennzahlvergleich.Zeile.ZINSDECKUNG.richtung)!!)
    }
}
