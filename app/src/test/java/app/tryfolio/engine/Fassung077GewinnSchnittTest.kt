package app.tryfolio.engine

import app.tryfolio.engine.GewinnSchnitt.Lage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.77] P/E on average earnings. Annual values from fetches of the Yahoo time series (annualDilutedEPS,
// annualOrdinarySharesNumber) with prices and P/E from the same day, shortened.
class Fassung077GewinnSchnittTest {

    private fun yearFor(ende: String, eps: Double?, aktien: Double?, netto: Double? = null) =
        Qualitaet.Jahr(ende = ende, waehrung = "USD", nettogewinn = netto, aktien = aktien, gewinnJeAktie = eps)

    // SMCI: earnings peak in the last year, P/E 6.5 at price 30.95
    private val smci = listOf(
        yearFor("2023-06-30", 1.143, 529_013_580.0), yearFor("2024-06-30", 2.009, 588_087_410.0),
        yearFor("2025-06-30", 1.68, 594_136_852.0), yearFor("2026-06-30", 3.26, 656_882_499.0),
    )

    // KO: stable business, P/E 28.6 at price 96.79
    private val ko = listOf(
        yearFor("2022-12-31", 2.19, 4_328_000_000.0), yearFor("2023-12-31", 2.47, 4_308_000_000.0),
        yearFor("2024-12-31", 2.46, 4_302_000_000.0), yearFor("2025-12-31", 3.04, 4_301_608_845.0),
    )

    // UBER: loss year 2022, P/E 41.5 at price 70.61
    private val uber = listOf(
        yearFor("2022-12-31", -4.65, 2_005_486_000.0), yearFor("2023-12-31", 0.87, 2_071_144_000.0),
        yearFor("2024-12-31", 4.56, 2_107_953_000.0), yearFor("2025-12-31", 4.73, 2_067_905_000.0),
    )

    @Test fun cyclicalWithPeakEarnings() {
        val e = GewinnSchnitt.computeFrom(smci, emptyList(), 659_227_367.0, 30.9539)!!
        assertEquals(4, e.jahre)
        assertEquals(2.0229, e.schnitt, 1e-4)
        assertEquals(15.30, e.kgv, 0.01)
        assertEquals(2026, e.letztesJahr)
        assertEquals(61.2, e.abweichung, 0.1)
        assertEquals(Lage.UEBER, e.lage)
    }

    @Test fun stableStockWithoutNote() {
        val e = GewinnSchnitt.computeFrom(ko, emptyList(), 4_301_902_335.0, 96.785)!!
        assertEquals(2.54, e.schnitt, 1e-9)
        assertEquals(38.1, e.kgv, 0.05)
        assertEquals(19.7, e.abweichung, 0.1)
        assertEquals(Lage.GLEICH, e.lage)
    }

    @Test fun lossYearEntersAverage() {
        val e = GewinnSchnitt.computeFrom(uber, emptyList(), 2_041_898_070.0, 70.61)!!
        assertEquals(1.3775, e.schnitt, 1e-9)
        assertEquals(51.26, e.kgv, 0.01)
        assertEquals(Lage.UEBER, e.lage)
    }

    @Test fun peLooksHighWhenLastYearFarBelowAverage() {
        val j = listOf(yearFor("2022-12-31", 5.0, 1e9), yearFor("2023-12-31", 6.0, 1e9), yearFor("2024-12-31", 5.5, 1e9), yearFor("2025-12-31", 1.5, 1e9))
        val e = GewinnSchnitt.computeFrom(j, emptyList(), 1e9, 30.0)!!
        assertEquals(Lage.UNTER, e.lage)
        assertEquals(-66.7, e.abweichung, 0.1)
    }

    @Test fun noNoteWhenLastYearIsLoss() {
        val j = listOf(yearFor("2022-12-31", 5.0, 1e9), yearFor("2023-12-31", 6.0, 1e9), yearFor("2024-12-31", 5.5, 1e9), yearFor("2025-12-31", -2.0, 1e9))
        val e = GewinnSchnitt.computeFrom(j, emptyList(), 1e9, 30.0)!!
        assertEquals(Lage.GLEICH, e.lage)
    }

    @Test fun thresholdIsAt50Percent() {
        fun situationOf(letzter: Double) = GewinnSchnitt.computeFrom(
            listOf(yearFor("2022-12-31", 2.0, 1e9), yearFor("2023-12-31", 2.0, 1e9), yearFor("2024-12-31", 2.0, 1e9), yearFor("2025-12-31", letzter, 1e9)),
            emptyList(), 1e9, 20.0,
        )!!.lage
        // With a last year of 3.0 the average is 2.25 (33 % above), with 5.0 it is 2.75 (82 % above)
        assertEquals(Lage.GLEICH, situationOf(3.0))
        assertEquals(Lage.UEBER, situationOf(5.0))
        // With 1.0 the average is 1.75 (43 % below), with 0.2 it is 1.55 (87 % below)
        assertEquals(Lage.GLEICH, situationOf(1.0))
        assertEquals(Lage.UNTER, situationOf(0.2))
    }

    @Test fun lessThanThreeYearsOrNegativeAverageGivesNothing() {
        assertNull(GewinnSchnitt.computeFrom(smci.takeLast(2), emptyList(), 6.5e8, 30.0))
        val verluste = listOf(yearFor("2023-12-31", -1.0, 1e9), yearFor("2024-12-31", -2.0, 1e9), yearFor("2025-12-31", 0.5, 1e9))
        assertNull(GewinnSchnitt.computeFrom(verluste, emptyList(), 1e9, 30.0))
        assertNull(GewinnSchnitt.computeFrom(smci, emptyList(), 6.5e8, 0.0))
    }

    @Test fun atMostFiveYearsAndGapEndsSeries() {
        val sieben = (0..6).map { yearFor("${2019 + it}-12-31", (it + 1).toDouble(), 1e9) }
        val e = GewinnSchnitt.computeFrom(sieben, emptyList(), 1e9, 10.0)!!
        assertEquals(5, e.jahre)
        assertEquals(5.0, e.schnitt, 1e-9)
        // If 2022 is missing, only 2023 to 2025 count (three years)
        val luecke = listOf(
            yearFor("2020-12-31", 9.0, 1e9), yearFor("2021-12-31", 9.0, 1e9), yearFor("2023-12-31", 1.0, 1e9),
            yearFor("2024-12-31", 2.0, 1e9), yearFor("2025-12-31", 3.0, 1e9),
        )
        val l = GewinnSchnitt.computeFrom(luecke, emptyList(), 1e9, 10.0)!!
        assertEquals(3, l.jahre)
        assertEquals(2.0, l.schnitt, 1e-9)
    }

    @Test fun withoutEpsUsesNetIncomeDividedByShares() {
        val j = listOf(
            yearFor("2023-12-31", null, 1e9, netto = 1e9), yearFor("2024-12-31", null, 1e9, netto = 2e9), yearFor("2025-12-31", null, 2e9, netto = 3e9),
        )
        val e = GewinnSchnitt.computeFrom(j, emptyList(), 2e9, 15.0)!!
        assertEquals((1.0 + 2.0 + 1.5) / 3, e.schnitt, 1e-9)
    }

    // SMCI split ten for one on 01.10.2024. If the source still reports the years before in old shares (earnings 11.43 with 52.9 million
    // shares instead of 1.143 with 529 million), the split factor converts them.
    @Test fun splitIsAdjustedForOldCounting() {
        val alt = listOf(
            yearFor("2023-06-30", 11.43, 52_901_358.0), yearFor("2024-06-30", 20.09, 58_808_741.0),
            yearFor("2025-06-30", 1.68, 594_136_852.0), yearFor("2026-06-30", 3.26, 656_882_499.0),
        )
        val split = Splits.Split(1_727_740_800_000L, 10.0, 1.0)
        assertTrue(GewinnSchnitt.isSplitSuspected(alt, 659_227_367.0))
        val r = GewinnSchnitt.seriesOf(alt, listOf(split), 659_227_367.0)
        listOf(1.143, 2.009, 1.68, 3.26).forEachIndexed { i, w -> assertEquals(w, r[i].wert, 1e-9) }
        assertEquals(2.0229, GewinnSchnitt.computeFrom(alt, listOf(split), 659_227_367.0, 30.9539)!!.schnitt, 1e-4)
    }

    @Test fun alreadyConvertedNumbersStayWithSplitList() {
        val split = Splits.Split(1_727_740_800_000L, 10.0, 1.0)
        assertEquals(listOf(1.143, 2.009, 1.68, 3.26), GewinnSchnitt.seriesOf(smci, listOf(split), 659_227_367.0).map { it.wert })
        assertFalse(GewinnSchnitt.isSplitSuspected(smci, 659_227_367.0))
    }

    @Test fun splitAfterLastReportIsDetectedByCurrentShareCount() {
        // Last report still in old shares, split two for one afterwards: twice as many shares today
        val j = listOf(yearFor("2023-12-31", 4.0, 5e8), yearFor("2024-12-31", 5.0, 5e8), yearFor("2025-12-31", 6.0, 5e8))
        val split = Splits.Split(1_770_000_000_000L, 2.0, 1.0)
        assertTrue(GewinnSchnitt.isSplitSuspected(j, 1e9))
        assertEquals(listOf(2.0, 2.5, 3.0), GewinnSchnitt.seriesOf(j, listOf(split), 1e9).map { it.wert })
    }

    @Test fun annualSeriesFromFetchedTextIsParsed() {
        val text = """{"timeseries":{"result":[{"meta":{"symbol":["SMCI"],"type":["annualDilutedEPS"]},"timestamp":[1688083200,1719705600],"annualDilutedEPS":[{"dataId":29009,"asOfDate":"2023-06-30","periodType":"12M","currencyCode":"USD","reportedValue":{"raw":1.143,"fmt":"1.14"}},{"dataId":29009,"asOfDate":"2024-06-30","periodType":"12M","currencyCode":"USD","reportedValue":{"raw":2.009,"fmt":"2.01"}}]},{"meta":{"symbol":["SMCI"],"type":["annualOrdinarySharesNumber"]},"timestamp":[1688083200,1719705600],"annualOrdinarySharesNumber":[{"dataId":23393,"asOfDate":"2023-06-30","periodType":"12M","currencyCode":"USD","reportedValue":{"raw":5.2901358E8,"fmt":"529.01M"}},{"dataId":23393,"asOfDate":"2024-06-30","periodType":"12M","currencyCode":"USD","reportedValue":{"raw":5.8808741E8,"fmt":"588.09M"}}]}]}}"""
        val j = Qualitaet.readFrom(text)
        assertEquals(2, j.size)
        assertEquals(1.143, j[0].gewinnJeAktie!!, 1e-9)
        assertEquals(2.009, j[1].gewinnJeAktie!!, 1e-9)
        assertTrue("annualDilutedEPS" in Qualitaet.FELDER)
        assertNotNull(GewinnSchnitt.earningsPerShare(j[1]))
    }

    // Steady means: every year above the previous one. SMCI fell back in 2025, a rising series counts as steady.
    @Test fun steadyGrowthIsNoPeak() {
        assertFalse(GewinnSchnitt.computeFrom(smci, emptyList(), 659_227_367.0, 30.9539)!!.stetig)
        val steigend = listOf(
            yearFor("2022-12-31", 1.0, 1_000_000.0), yearFor("2023-12-31", 1.6, 1_000_000.0),
            yearFor("2024-12-31", 2.6, 1_000_000.0), yearFor("2025-12-31", 4.4, 1_000_000.0),
        )
        val e = GewinnSchnitt.computeFrom(steigend, emptyList(), 1_000_000.0, 100.0)!!
        assertTrue(e.stetig)
        assertEquals(Lage.UEBER, e.lage)
    }
}
