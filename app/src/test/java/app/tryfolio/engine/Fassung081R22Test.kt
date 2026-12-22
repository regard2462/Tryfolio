package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// round 22: balance sheet figures in millions instead of units (SAP 4050, 4051), Altman-Z block, Piotroski counter and verdict at price 32 % above the median (4054).
class Fassung081R22Test {

    // SAP-like: revenue, earnings, EBIT, working capital and retained earnings in units, total assets and liabilities in millions of euros
    private fun sapAnnualStatement(ende: String, ta: Double, tl: Double) = Qualitaet.Jahr(
        ende = ende, waehrung = "EUR", umsatz = 34.2e9, nettogewinn = 3.2e9, ebit = 8.1e9, bruttogewinn = 26e9,
        bilanzsumme = ta, verbindlichkeiten = tl, umlaufvermoegen = 20e9, kurzfristSchulden = 15e9, betriebskapital = 5e9,
        gewinnruecklagen = 18e9, langfristSchulden = 6.4e9, cashflow = 7.5e9,
    )

    @Test fun totalAssetsInMillionsAreScaledToUnits() {
        val roh = listOf(sapAnnualStatement("2023-12-31", 74_900.0, 32_100.0), sapAnnualStatement("2024-12-31", 81_300.0, 35_000.0))
        val neu = Qualitaet.unitCorrected(roh)
        assertEquals(81.3e9, neu.last().bilanzsumme!!, 1.0)
        assertEquals(35e9, neu.last().verbindlichkeiten!!, 1.0)
        // items in units stay as they are
        assertEquals(20e9, neu.last().umlaufvermoegen!!, 1.0)
        assertEquals(18e9, neu.last().gewinnruecklagen!!, 1.0)
        // cleaning twice changes nothing
        assertEquals(81.3e9, Qualitaet.unitCorrected(neu).last().bilanzsumme!!, 1.0)
    }

    @Test fun altmanOfMillionYearsIsSingleDigit() {
        val j = sapAnnualStatement("2024-12-31", 81_300.0, 35_000.0)
        val z = Qualitaet.altman(j, 250e9, Qualitaet.Fassung.HERSTELLER)
        assertNotNull(z)
        assertTrue(z!!.z in -20.0..50.0)
        val a = Qualitaet.altman(j, null, Qualitaet.Fassung.ANDERE)
        assertTrue(a!!.z in -20.0..50.0)
    }

    @Test fun rowIsDroppedWhenEveryFactorIsMissing() {
        // total assets 3 with revenue 34 billion: neither 1,000 nor 1,000,000 reconciles it
        assertNull(Runde20.balanceScaleFactor(3.0, 34.2e9, null))
        assertEquals(1_000_000.0, Runde20.balanceScaleFactor(81_300.0, 34.2e9, 250e9)!!, 0.0)
        assertEquals(1_000.0, Runde20.balanceScaleFactor(8_130_000.0, 34.2e9, null)!!, 0.0)
        assertEquals(1.0, Runde20.balanceScaleFactor(81.3e9, 34.2e9, 250e9)!!, 0.0)
        val j = Qualitaet.unitCorrected(listOf(sapAnnualStatement("2024-12-31", 3.0, 1.0))).single()
        assertNull(j.bilanzsumme)
        assertNull(j.verbindlichkeiten)
    }

    @Test fun altmanOutsideLimitsIsNotShown() {
        assertTrue(Runde20.isAltmanUsable(2.4))
        assertTrue(!Runde20.isAltmanUsable(918_486.47))
        assertTrue(!Runde20.isAltmanUsable(-20.5))
        assertTrue(!Runde20.isAltmanUsable(Double.NaN))
    }

    @Test fun profileBalanceSheetInMillions() {
        val p = MarketApi.Profile(
            financialCurrency = "EUR", revenue = 34.2e9, totalAssets = 81_300.0, totalLiabilities = 35_000.0, equity = 46_000.0,
            totalCash = 9_000.0,
        )
        val b = ProfilPlausibel.cleaned(p, handelsWaehrung = "EUR")
        assertEquals(81.3e9, b.totalAssets, 1.0)
        assertEquals(35e9, b.totalLiabilities, 1.0)
        assertEquals(46e9, b.equity, 1.0)
    }

    @Test fun piotroskiWithMissingPointCountsOnly8() {
        val j1 = sapAnnualStatement("2023-12-31", 74.9e9, 32.1e9).copy(aktien = null, aktienAusgegeben = null)
        val j2 = sapAnnualStatement("2024-12-31", 81.3e9, 35e9).copy(aktien = null, aktienAusgegeben = null)
        val p = Qualitaet.piotroski(listOf(j1, j2))!!
        assertEquals(9, p.pruefungen.size)
        assertEquals(8, p.geprueft)
        val de = app.tryfolio.i18n.Verstaendnis081Texte.text(true, "v.pio.fehlt", "8", "1")
        val en = app.tryfolio.i18n.Verstaendnis081Texte.text(false, "v.pio.fehlt", "8", "1")
        assertTrue(de.contains("8") && en.contains("8"))
    }

    // Median 268.70, price 483.66 (80 % above): even with the best scale overvalued and Sell. At 354.38 (32 % above) the price is at the usual distance: fair.
    @Test fun priceAboveMedianIsOvervaluedDespiteGoodBalance() {
        fun resultFor(m: Bewertungsmodelle.Modell, w: Double) = Bewertungsmodelle.Ergebnis(m, w, emptyList(), true, null)
        val l = listOf(
            resultFor(Bewertungsmodelle.Modell.DCF, 235.23), resultFor(Bewertungsmodelle.Modell.GRAHAM_ZAHL, 260.0),
            resultFor(Bewertungsmodelle.Modell.EPV, 277.4), resultFor(Bewertungsmodelle.Modell.GORDON, 300.0),
        )
        for (w in listOf<Int?>(null, -100, 0, 60, 100)) {
            val g = Bewertungsmodelle.overallOf(l, 483.66, w)!!
            assertEquals("waage $w", Bewertungsmodelle.Einordnung.UEBERBEWERTET, g.einordnung)
            assertEquals("waage $w", Bewertungsmodelle.Einstufung.VERKAUFEN, g.einstufung)
        }
        for (w in listOf<Int?>(null, -100, 100)) assertEquals("waage $w", Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.overallOf(l, 354.38, w)!!.einstufung)
    }
}
