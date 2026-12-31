package app.tryfolio.engine

import app.tryfolio.i18n.FairValueTexts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Combination of the models by families, votes at the edge, uncertainty and the own growth model; the expected numbers are calculated by hand in the comments
class ValuationFamiliesTest {

    @Test fun equalWeightsGiveTheUsualQuantiles() {
        val v = listOf(10.0, 20.0, 30.0, 40.0).map { it to 1.0 }
        // position (4 - 1) * p: 0.75, 1.5, 2.25
        assertEquals(17.5, ValuationFamilies.weightedQuantile(v, 0.25)!!, 1e-9)
        assertEquals(25.0, ValuationFamilies.weightedQuantile(v, 0.5)!!, 1e-9)
        assertEquals(32.5, ValuationFamilies.weightedQuantile(v, 0.75)!!, 1e-9)
        assertNull(ValuationFamilies.weightedQuantile(emptyList(), 0.5))
        assertEquals(7.0, ValuationFamilies.weightedQuantile(listOf(7.0 to 2.0), 0.25)!!, 1e-9)
    }

    @Test fun weightsMoveTheMedian() {
        // middles of the weights 0.5, 1.5, 3.0; half of the sum is 2.0: 20 + 10 * 0.5 / 1.5
        assertEquals(23.3333, ValuationFamilies.weightedQuantile(listOf(10.0 to 1.0, 20.0 to 1.0, 30.0 to 2.0), 0.5)!!, 1e-3)
    }

    @Test fun fiveEarningsModelsDoNotOutvoteTheOthers() {
        val earnings = listOf("KGV_HISTORIE", "KGV_BRANCHE", "LYNCH", "FORWARD_KGV", "NORMALISIERTER_GEWINN").map { it to 200.0 }
        val others = listOf("DCF" to 100.0, "KUV_HISTORIE" to 100.0, "GORDON" to 100.0)
        val c = ValuationFamilies.combine(ValuationFamilies.votes(earnings + others, emptyList(), 100.0), 100.0)!!
        // five of eight values are 200, a plain median says 200. Weights: 5 / 3 against 3: the median is 100
        assertEquals(100.0, c.median, 1e-9)
        assertEquals(4, c.families.size)
        assertEquals(5.0 / 3.0, c.families.first { it.family == ValuationFamilies.Family.EARNINGS }.weight, 1e-9)
    }

    @Test fun droppedModelsVoteAtTheEdge() {
        val sure = listOf("DCF" to 90.0, "KUV_HISTORIE" to 100.0, "GORDON" to 110.0, "KGV_HISTORIE" to 120.0)
        val without = ValuationFamilies.combine(ValuationFamilies.votes(sure, emptyList(), 100.0), 100.0)!!
        val votes = ValuationFamilies.votes(sure, listOf("EPV" to -50.0, "EV_EBIT_HISTORIE" to 900.0, "GRAHAM_ZAHL" to 3.0), 100.0)
        // the negative value votes at 100 / 5, the high one at 100 * 5, the Graham number not at all
        assertEquals(listOf(20.0, 500.0), votes.filter { it.capped }.map { it.value })
        val with = ValuationFamilies.combine(votes, 100.0)!!
        assertEquals(1, with.cappedLow)
        assertEquals(1, with.cappedHigh)
        assertEquals(without.median, with.median, 1e-9)
        assertTrue(with.spread > without.spread)
        assertEquals(3, with.abovePrice)
    }

    @Test fun edgeVotesNeedFourPlausibleModels() {
        val sure = listOf("DCF" to 90.0, "KUV_HISTORIE" to 100.0, "GORDON" to 110.0)
        val votes = ValuationFamilies.votes(sure, listOf("EPV" to 1.0, "KGV_HISTORIE" to 2.0), 100.0)
        assertEquals(3, votes.size)
        assertNull(ValuationFamilies.combine(votes, 100.0))
        assertTrue(ValuationFamilies.votes(sure + ("LYNCH" to 100.0), listOf("EPV" to 1.0), null).none { it.capped })
    }

    @Test fun everyCountingModelHasAFamily() {
        Bewertungsmodelle.Modell.entries.filter { it.gesamt }.forEach { assertNotNull(it.name, ValuationFamilies.familyOf(it.name)) }
        Bewertungsmodelle085.Modell.entries.filter { it.gesamt }.forEach { assertNotNull(it.name, ValuationFamilies.familyOf(it.name)) }
        (Bewertungsmodelle.Modell.entries.filter { !it.gesamt }.map { it.name } + Bewertungsmodelle085.Modell.entries.filter { !it.gesamt }.map { it.name })
            .forEach { assertNull(it, ValuationFamilies.familyOf(it)) }
    }

    @Test fun uncertaintyLooksAtFamiliesAndSpread() {
        assertNull(ValuationFamilies.uncertainty(3, 3, 1.1))
        assertEquals(ValuationFamilies.Uncertainty.NORMAL, ValuationFamilies.uncertainty(8, 5, 1.6))
        assertEquals(ValuationFamilies.Uncertainty.ELEVATED, ValuationFamilies.uncertainty(5, 5, 1.6))
        assertEquals(ValuationFamilies.Uncertainty.ELEVATED, ValuationFamilies.uncertainty(9, 5, 2.5))
        assertEquals(ValuationFamilies.Uncertainty.HIGH, ValuationFamilies.uncertainty(9, 2, 1.2))
        assertEquals(ValuationFamilies.Uncertainty.HIGH, ValuationFamilies.uncertainty(9, 5, 3.1))
    }

    @Test fun growthWithoutExcessReturnIsWorthNothing() {
        // return equals cost (10 %): earnings divided by cost, 10 / 0.10, whatever the growth
        assertEquals(100.0, GrowthFade.value(10.0, 2.5, 10.0, 10.0), 1e-9)
        assertEquals(100.0, GrowthFade.value(10.0, 9.0, 10.0, 10.0), 1e-9)
        // with excess return growth is worth something, and more growth more
        val slow = GrowthFade.value(10.0, 5.0, 30.0, 10.0)
        val fast = GrowthFade.value(10.0, 20.0, 30.0, 10.0)
        assertTrue(slow > 100.0 && fast > slow)
    }

    @Test fun shrinkingEarningsAreWorthLess() {
        // -10 % fades towards 2.5 %, but the first years shrink
        assertTrue(GrowthFade.value(10.0, -10.0, 20.0, 10.0) < 100.0)
    }

    private fun year(end: String, revenue: Double, net: Double) = Qualitaet.Jahr(ende = end, umsatz = revenue, nettogewinn = net)

    private fun input(years: List<Qualitaet.Jahr>, sector: String = "Healthcare", industry: String = "Drug Manufacturers", price: Double? = 100.0, forward: Double? = 20.0) =
        Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = price, kgv = 25.0, verlust = false, jahre = years, aktien = 100.0, kasse = null, schulden = null,
            ekRendite = 25.0, buchwertJeAktie = 20.0, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 4.0,
            anleihezins = 4.0, lynch = null, sektor = sector, branche = industry, kgvErwartet = forward,
        )

    @Test fun shrinkRateNeedsFallingEarningsAndRevenue() {
        val both = listOf(year("2021-12-31", 1000.0, 100.0), year("2022-12-31", 980.0, 95.0), year("2023-12-31", 960.4, 90.0))
        // revenue 1000 to 960.4 in two years: -2 % a year
        assertEquals(-2.0, Bewertungsmodelle.shrinkRate(input(both))!!, 0.05)
        assertNull(Bewertungsmodelle.shrinkRate(input(both.dropLast(1) + year("2023-12-31", 1100.0, 90.0))))
        assertNull(Bewertungsmodelle.shrinkRate(input(both, "Basic Materials", "Steel")))
        val crash = listOf(year("2021-12-31", 1000.0, 100.0), year("2022-12-31", 800.0, 60.0), year("2023-12-31", 600.0, 20.0))
        assertEquals(-5.0, Bewertungsmodelle.shrinkRate(input(crash))!!, 1e-9)
    }

    @Test fun impliedGrowthReproducesThePrice() {
        val years = listOf(year("2021-12-31", 1000.0, 100.0), year("2022-12-31", 1100.0, 110.0), year("2023-12-31", 1210.0, 121.0))
        val e = input(years)
        val i = GrowthFade.implied(e)!!
        val n = GrowthFade.inputs(e).first!!
        assertEquals(0, i.bound)
        assertEquals(100.0, GrowthFade.value(n.start, i.growth, n.returnNow, n.rate.eigenkapital), 1e-6)
        // price 100, P/E 25 today and 20 expected: earnings 4 and 5, expected growth 25 %; usual 10 %; start of the model is the mean
        assertEquals(25.0, n.expectedGrowth!!, 1e-9)
        assertEquals(10.0, n.usualGrowth!!, 1e-9)
        assertEquals(17.5, n.growth, 1e-9)
        assertNull(GrowthFade.implied(input(years, price = null)))
    }

    @Test fun textsInBothLanguages() {
        assertEquals(FairValueTexts.keys(true), FairValueTexts.keys(false))
        ValuationFamilies.Family.entries.forEach { assertTrue(FairValueTexts.text(true, "f." + it.name).isNotBlank()) }
        ValuationFamilies.Uncertainty.entries.forEach { assertTrue(FairValueTexts.text(false, "u." + it.name).isNotBlank()) }
    }
}
