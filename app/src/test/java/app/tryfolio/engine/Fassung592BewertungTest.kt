package app.tryfolio.engine

import app.tryfolio.engine.Bewertungsblick.Ampel
import app.tryfolio.engine.Bewertungsblick.Grund
import app.tryfolio.engine.Qualitaet.Punkt
import app.tryfolio.engine.Qualitaet.Pruefung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.92: traffic lights for valuation, balance sheet and growth, direction of short sales, figures against expectation.
class Fassung592BewertungTest {

    @Test fun valuationLight() {
        assertEquals(Ampel.GRUEN, Bewertungsblick.valuationOf(12.0, 15.0, null).ampel)
        assertEquals(Ampel.GELB, Bewertungsblick.valuationOf(12.0, 9.0, null).ampel)
        assertEquals(Ampel.ROT, Bewertungsblick.valuationOf(12.0, 2.0, 20.0).ampel)
        // Without previous growth the expected one counts
        val e = Bewertungsblick.valuationOf(12.0, null, 13.0)
        assertEquals(Ampel.GRUEN, e.ampel)
        assertEquals(13.0, e.vergleich!!, 1e-9)
        // Without comparison only the required growth
        assertEquals(Ampel.GRUEN, Bewertungsblick.valuationOf(2.0, null, null).ampel)
        assertEquals(Ampel.GELB, Bewertungsblick.valuationOf(8.0, null, null).ampel)
        assertEquals(Ampel.ROT, Bewertungsblick.valuationOf(15.0, null, null).ampel)
    }

    @Test fun fairValueMatchesPricedInGrowth() {
        val kgv = 30.0
        val noetig = ReverseDcf.growthOf(kgv, Bewertungsblick.RENDITE, Bewertungsblick.ZIEL_KGV, Bewertungsblick.JAHRE)!!.wachstum
        // At the priced-in growth the fair value is the price
        assertEquals(150.0, Bewertungsblick.fairPrice(150.0, kgv, noetig)!!, 1e-6)
        assertTrue(Bewertungsblick.fairPrice(150.0, kgv, noetig + 5)!! > 150.0)
        assertTrue(Bewertungsblick.fairPrice(150.0, kgv, noetig - 5)!! < 150.0)
        // Equals the fair value of the tools with the same assumptions
        val f = Analysis.fairValue(eps = 5.0, price = 150.0, growth = 9.0, years = 10, exitPe = 15.0, required = 8.0)!!
        assertEquals(f.fair, Bewertungsblick.fairPrice(150.0, kgv, 9.0)!!, 1e-6)
        assertNull(Bewertungsblick.fairPrice(150.0, -3.0, 9.0))
        // Assumption capped
        assertEquals(25.0, Bewertungsblick.growthAssumption(60.0)!!, 1e-9)
        assertEquals(0.0, Bewertungsblick.growthAssumption(-8.0)!!, 1e-9)
        assertNull(Bewertungsblick.growthAssumption(null))
    }

    private fun piotroski(vararg erfuellt: Pair<Punkt, Boolean?>): Qualitaet.Piotroski {
        val gesetzt = erfuellt.toMap()
        return Qualitaet.Piotroski("2025-12-31", "2024-12-31", Punkt.entries.map { Pruefung(it, gesetzt[it] ?: true) })
    }

    private fun altman(zone: Qualitaet.Zone) = Qualitaet.Altman(
        when (zone) { Qualitaet.Zone.SICHER -> 4.0; Qualitaet.Zone.GRAU -> 2.5; Qualitaet.Zone.GEFAEHRDET -> 1.0 }, zone, 0.0, 0.0, 0.0, 0.0, 0.0,
    )

    @Test fun balanceSheetLight() {
        // Nine of nine, safe zone: green, good reasons first, at most three
        val stark = Bewertungsblick.balanceOf(piotroski(), altman(Qualitaet.Zone.SICHER))!!
        assertEquals(Ampel.GRUEN, stark.ampel)
        assertEquals(listOf(Grund.PROFITABEL, Grund.SCHULDEN_SINKEN, Grund.GEWINNE_STEIGEN), stark.gruende)
        // Weak (three of nine): red, bad reasons first
        val schwach = Bewertungsblick.balanceOf(
            piotroski(Punkt.RENDITE to false, Punkt.CASHFLOW to false, Punkt.RENDITE_STEIGT to false, Punkt.SCHULDEN_SINKEN to false,
                Punkt.LIQUIDITAET_STEIGT to false, Punkt.KEINE_NEUEN_AKTIEN to false),
            null,
        )!!
        assertEquals(Ampel.ROT, schwach.ampel)
        assertEquals(listOf(Grund.VERLUST, Grund.SCHULDEN_STEIGEN, Grund.GEWINNE_SINKEN), schwach.gruende)
        // Distress zone makes red, even with a good F-score
        val gefaehrdet = Bewertungsblick.balanceOf(piotroski(), altman(Qualitaet.Zone.GEFAEHRDET))!!
        assertEquals(Ampel.ROT, gefaehrdet.ampel)
        assertEquals(Grund.PLEITE_RISIKO, gefaehrdet.gruende.first())
        // Medium: yellow, one good point, then the bad ones
        val mittel = Bewertungsblick.balanceOf(
            piotroski(Punkt.SCHULDEN_SINKEN to false, Punkt.RENDITE_STEIGT to false, Punkt.LIQUIDITAET_STEIGT to false, Punkt.MARGE_STEIGT to false),
            altman(Qualitaet.Zone.GRAU),
        )!!
        assertEquals(Ampel.GELB, mittel.ampel)
        assertEquals(listOf(Grund.PROFITABEL, Grund.SCHULDEN_STEIGEN, Grund.GEWINNE_SINKEN), mittel.gruende)
        // Only Altman
        assertEquals(Ampel.GRUEN, Bewertungsblick.balanceOf(null, altman(Qualitaet.Zone.SICHER))!!.ampel)
        assertEquals(Ampel.GELB, Bewertungsblick.balanceOf(null, altman(Qualitaet.Zone.GRAU))!!.ampel)
        assertNull(Bewertungsblick.balanceOf(null, null))
    }

    @Test fun growthLight() {
        assertEquals(Ampel.GRUEN, Bewertungsblick.growthOf(10.0, 5.0))
        assertEquals(Ampel.GRUEN, Bewertungsblick.growthOf(10.0, null))
        assertEquals(Ampel.GELB, Bewertungsblick.growthOf(2.0, 1.0))
        assertEquals(Ampel.GELB, Bewertungsblick.growthOf(10.0, -5.0))
        assertEquals(Ampel.ROT, Bewertungsblick.growthOf(-5.0, 3.0))
        assertEquals(Ampel.ROT, Bewertungsblick.growthOf(10.0, -20.0))
        assertNull(Bewertungsblick.growthOf(null, null))
        assertEquals(10.0, Bewertungsblick.changeBetween(110.0, 100.0)!!, 1e-9)
        assertNull(Bewertungsblick.changeBetween(110.0, 0.0))
        assertNull(Bewertungsblick.changeBetween(null, 100.0))
    }

    @Test fun shortSellingTrend() {
        assertEquals(Bewertungsblick.Trend.STEIGEND, Bewertungsblick.shortInterestTrend(131_591_865.0, 120_000_000.0))
        assertEquals(Bewertungsblick.Trend.FALLEND, Bewertungsblick.shortInterestTrend(0.9, 1.2))
        assertEquals(Bewertungsblick.Trend.GLEICH, Bewertungsblick.shortInterestTrend(1.02, 1.0))
        assertNull(Bewertungsblick.shortInterestTrend(1.0, null))
        assertNull(Bewertungsblick.shortInterestTrend(1.0, 0.0))
    }

    @Test fun resultsAgainstExpectation() {
        val besser = Bewertungsblick.surpriseOf(1.85, 1.77)!!
        assertEquals(Ampel.GRUEN, besser.ampel)
        assertEquals((1.85 - 1.77) / 1.77 * 100, besser.abweichung, 1e-9)
        assertEquals(Ampel.GELB, Bewertungsblick.surpriseOf(1.0, 1.01)!!.ampel)
        val schlechter = Bewertungsblick.surpriseOf(0.9, 1.0)!!
        assertEquals(Ampel.ROT, schlechter.ampel)
        assertEquals(-10.0, schlechter.abweichung, 1e-9)
        // Loss expected, smaller loss occurred: better
        val verlust = Bewertungsblick.surpriseOf(-0.4, -0.5)!!
        assertEquals(Ampel.GRUEN, verlust.ampel)
        assertEquals(20.0, verlust.abweichung, 1e-9)
        assertNull(Bewertungsblick.surpriseOf(1.0, 0.0))
    }
}
