package app.tryfolio.engine

import app.tryfolio.engine.Qualitaet.Punkt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.91: Piotroski F-score and Altman Z-score from annual statements.
class Fassung591QualitaetTest {

    // Response in the structure of ws/fundamentals-timeseries with two years (values in billions)
    private fun entryFor(typ: String, werte: List<Pair<String, Double?>>): String =
        "{\"meta\":{\"symbol\":[\"TEST\"],\"type\":[\"$typ\"]},\"timestamp\":[1,2],\"$typ\":[" +
            werte.joinToString(",") { (d, v) ->
                if (v == null) "null" else "{\"asOfDate\":\"$d\",\"periodType\":\"12M\",\"currencyCode\":\"USD\",\"reportedValue\":{\"raw\":${v * 1e9},\"fmt\":\"x\"}}"
            } + "]}"

    private val antwort = "{\"timeseries\":{\"result\":[" + listOf(
        entryFor("annualNetIncome", listOf("2024-12-31" to 8.0, "2025-12-31" to 10.0)),
        entryFor("annualTotalAssets", listOf("2024-12-31" to 100.0, "2025-12-31" to 104.0)),
        entryFor("annualOperatingCashFlow", listOf("2024-12-31" to 9.0, "2025-12-31" to 14.0)),
        entryFor("annualLongTermDebt", listOf("2024-12-31" to 30.0, "2025-12-31" to 26.0)),
        entryFor("annualCurrentAssets", listOf("2024-12-31" to 40.0, "2025-12-31" to 45.0)),
        entryFor("annualCurrentLiabilities", listOf("2024-12-31" to 30.0, "2025-12-31" to 30.0)),
        entryFor("annualOrdinarySharesNumber", listOf("2024-12-31" to 1.0, "2025-12-31" to 0.98)),
        entryFor("annualGrossProfit", listOf("2024-12-31" to 40.0, "2025-12-31" to 45.0)),
        entryFor("annualTotalRevenue", listOf("2024-12-31" to 100.0, "2025-12-31" to 110.0)),
        entryFor("annualRetainedEarnings", listOf("2024-12-31" to 20.0, "2025-12-31" to 25.0)),
        entryFor("annualEBIT", listOf("2024-12-31" to 12.0, "2025-12-31" to 15.0)),
        entryFor("annualTotalLiabilitiesNetMinorityInterest", listOf("2024-12-31" to 60.0, "2025-12-31" to 58.0)),
        // A missing entry (null) must not disturb
        entryFor("annualWorkingCapital", listOf("2024-12-31" to null, "2025-12-31" to 15.0)),
    ).joinToString(",") + "],\"error\":null}}"

    @Test fun parsingAndPiotroski() {
        val jahre = Qualitaet.readFrom(antwort)
        assertEquals(listOf("2024-12-31", "2025-12-31"), jahre.map { it.ende })
        assertEquals("USD", jahre.last().waehrung)
        assertEquals(10e9, jahre.last().nettogewinn!!, 1.0)
        assertNull(jahre.first().betriebskapital)
        val p = Qualitaet.piotroski(jahre)!!
        assertEquals(9, p.geprueft)
        // All nine fulfilled: earnings, cash flow, return rising (10/100 vs. 8/100), cash flow above earnings,
        // less debt, more liquidity, fewer shares, higher margin, higher turnover (110/100 vs. 100/100)
        assertEquals(9, p.score)
        assertEquals(Qualitaet.Stufe.STARK, Qualitaet.levelOf(p))
        assertEquals(0.10, p.pruefungen.first { it.punkt == Punkt.RENDITE }.jetzt!!, 1e-12)
    }

    @Test fun weakStocksAndMissingFields() {
        val v = Qualitaet.Jahr("2024", nettogewinn = 5.0, bilanzsumme = 100.0, cashflow = 6.0, langfristSchulden = 10.0, umlaufvermoegen = 50.0,
            kurzfristSchulden = 25.0, aktien = 100.0, bruttogewinn = 40.0, umsatz = 100.0)
        val j = Qualitaet.Jahr("2025", nettogewinn = -2.0, bilanzsumme = 100.0, cashflow = -3.0, langfristSchulden = 20.0, umlaufvermoegen = 40.0,
            kurzfristSchulden = 40.0, aktien = 110.0, bruttogewinn = 30.0, umsatz = 90.0)
        val p = Qualitaet.piotroski(listOf(v, j))!!
        assertEquals(0, p.score)
        assertEquals(Qualitaet.Stufe.SCHWACH, Qualitaet.levelOf(p))
        // Cash flow (-1) is above the loss (-2): this point would be fulfilled, all others not
        val mitCf = Qualitaet.piotroski(listOf(v, j.copy(cashflow = -1.0)))!!
        assertEquals(0, mitCf.pruefungen.count { it.erfuellt == true && it.punkt != Punkt.CASHFLOW_UEBER_GEWINN })
        // Missing fields: not testable instead of wrong
        val luecken = Qualitaet.piotroski(listOf(v.copy(aktien = null, bruttogewinn = null), j.copy(langfristSchulden = null)))!!
        assertNull(luecken.pruefungen.first { it.punkt == Punkt.KEINE_NEUEN_AKTIEN }.erfuellt)
        assertNull(luecken.pruefungen.first { it.punkt == Punkt.MARGE_STEIGT }.erfuellt)
        // [RM-7] A year without data on long-term debt also makes the debt point untestable: six instead of seven
        assertEquals(6, luecken.geprueft)
        // Too little testable for a classification
        assertNull(Qualitaet.levelOf(Qualitaet.Piotroski("a", "b", luecken.pruefungen.take(5))))
        // Without debt in both years the point counts as fulfilled; without any data as not testable
        val ohne = Qualitaet.piotroski(listOf(v.copy(langfristSchulden = 0.0), j.copy(langfristSchulden = 0.0)))!!
        assertTrue(ohne.pruefungen.first { it.punkt == Punkt.SCHULDEN_SINKEN }.erfuellt!!)
        val keine = Qualitaet.piotroski(listOf(v.copy(langfristSchulden = null), j.copy(langfristSchulden = null)))!!
        assertNull(keine.pruefungen.first { it.punkt == Punkt.SCHULDEN_SINKEN }.erfuellt)
        // One year is not enough
        assertNull(Qualitaet.piotroski(listOf(j)))
    }

    @Test fun altmanZoneLimits() {
        val j = Qualitaet.readFrom(antwort).last()
        val a = Qualitaet.altman(j, 150e9)!!
        // 1,2·15/104 + 1,4·25/104 + 3,3·15/104 + 0,6·150/58 + 1,0·110/104
        val erwartet = 1.2 * 15 / 104 + 1.4 * 25 / 104 + 3.3 * 15 / 104 + 0.6 * 150 / 58 + 110.0 / 104
        assertEquals(erwartet, a.z, 1e-9)
        assertEquals(Qualitaet.Zone.SICHER, a.zone)
        assertEquals(Qualitaet.Zone.SICHER, Qualitaet.zone(3.0))
        assertEquals(Qualitaet.Zone.GRAU, Qualitaet.zone(2.99))
        assertEquals(Qualitaet.Zone.GRAU, Qualitaet.zone(1.81))
        assertEquals(Qualitaet.Zone.GEFAEHRDET, Qualitaet.zone(1.8))
        // Without working capital: current assets minus current liabilities
        val ohneWc = Qualitaet.altman(j.copy(betriebskapital = null), 150e9)!!
        assertEquals(a.z, ohneWc.z, 1e-9)
        // Missing retained earnings or market value: no result
        assertNull(Qualitaet.altman(j.copy(gewinnruecklagen = null), 150e9))
        assertNull(Qualitaet.altman(j, 0.0))
        assertNotNull(Qualitaet.altman(j, 1.0))
    }

    @Test fun financialsExcluded() {
        assertTrue(Qualitaet.isExcludedByTemplate("Financial Services", "Banks - Diversified"))
        assertTrue(Qualitaet.isExcludedByTemplate("", "Insurance - Life"))
        assertFalse(Qualitaet.isExcludedByTemplate("Technology", "Consumer Electronics"))
        assertTrue(Qualitaet.readFrom("kein json").isEmpty())
    }
}
