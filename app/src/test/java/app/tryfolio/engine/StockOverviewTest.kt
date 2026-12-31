package app.tryfolio.engine

import app.tryfolio.engine.MarketEnvironment.Company
import app.tryfolio.engine.MarketEnvironment.Demand
import app.tryfolio.i18n.OverviewTexts
import app.tryfolio.market.UmsatzAnteil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StockOverviewTest {

    // Revenue v grows by g a year over four years, fiscal years end in month m of 2021 to 2025
    private fun company(s: String, first: Double, g: Double, month: String = "12", years: IntRange = 2021..2025) =
        Company(s, s, years.map { "$it-$month-28" to first * Math.pow(1.0 + g, (it - 2021).toDouble()) })

    @Test fun marketSizeGrowthAndShare() {
        // 100 growing at 10 %, 200 and 300 without growth: 600 before, 646.41 now
        val m = MarketEnvironment.market(company("A", 100.0, 0.1), listOf(company("B", 200.0, 0.0), company("C", 300.0, 0.0)))!!
        assertEquals(3, m.companies)
        assertEquals(646.41, m.size, 0.01)
        assertEquals(146.41 / 646.41, m.share, 1e-9)
        assertEquals(4, m.years)
        assertEquals((Math.pow(646.41 / 600.0, 0.25) - 1.0) * 100.0, m.growth!!, 1e-6)
        assertEquals(100.0 / 600.0, m.shareBefore!!, 1e-9)
    }

    @Test fun aNewCompanyDoesNotCountAsGrowth() {
        // D has only its latest year: it belongs to the size, but the growth comes from the others
        val d = Company("D", "D", listOf("2025-12-28" to 60.0))
        val m = MarketEnvironment.market(company("A", 100.0, 0.0), listOf(company("B", 200.0, 0.0), company("C", 300.0, 0.0), d))!!
        assertEquals(660.0, m.size, 1e-9)
        assertEquals(0.0, m.growth!!, 1e-9)
        assertEquals(m.share, m.shareBefore!!, 1e-9)
    }

    @Test fun tooLittleToMeasure() {
        val a = company("A", 100.0, 0.1)
        assertNull(MarketEnvironment.market(a, listOf(company("B", 200.0, 0.0))))
        // the same company twice (two share classes)
        assertNull(MarketEnvironment.market(a, listOf(company("B", 200.0, 0.0), company("B2", 200.0, 0.0))))
        // figures from years ago
        assertNull(MarketEnvironment.market(a, listOf(company("B", 200.0, 0.0), company("C", 300.0, 0.0, years = 2019..2022))))
        // the company is nearly the whole group
        assertNull(MarketEnvironment.market(company("A", 9000.0, 0.0), listOf(company("B", 200.0, 0.0), company("C", 300.0, 0.0))))
        assertNull(MarketEnvironment.market(Company("A", "A", emptyList()), listOf(company("B", 200.0, 0.0), company("C", 300.0, 0.0))))
        // only the latest year: size and share, no growth
        val one = listOf("A", "B", "C").map { Company(it, it, listOf("2025-12-31" to 100.0 + it[0].code)) }
        val m = MarketEnvironment.market(one[0], one.drop(1))!!
        assertNull(m.growth)
    }

    @Test fun expectationNeedsHalfOfTheRevenue() {
        assertEquals(20.0 to 3, MarketEnvironment.expected(listOf(100.0 to 10.0, 100.0 to 20.0, 100.0 to 30.0, 200.0 to null)))
        assertNull(MarketEnvironment.expected(listOf(100.0 to 10.0, 100.0 to 20.0, 100.0 to 30.0, 400.0 to null)))
        assertNull(MarketEnvironment.expected(listOf(100.0 to 10.0, 100.0 to 20.0)))
    }

    @Test fun marketFactorFadesToTheLongRunRate() {
        assertEquals(Math.pow(1.025, 10.0), MarketEnvironment.marketFactor(2.5), 1e-9)
        // 12.5 %: the lead of 10 points fades to 8, 6.4, ...
        var f = 1.0
        for (t in 1..10) f *= 1.0 + (2.5 + 10.0 * Math.pow(0.8, t.toDouble())) / 100.0
        assertEquals(f, MarketEnvironment.marketFactor(12.5), 1e-9)
    }

    @Test fun requiredShare() {
        val market = MarketEnvironment.marketFactor(5.0)
        val r = MarketEnvironment.required(0.12, 5.0, market * 1.5)!!
        assertEquals(0.18, r.share, 1e-9)
        assertEquals(Demand.MORE, r.demand)
        assertEquals(Demand.SAME, MarketEnvironment.required(0.12, 5.0, market)!!.demand)
        assertEquals(Demand.LESS, MarketEnvironment.required(0.12, 5.0, market * 0.7)!!.demand)
        assertEquals(Demand.MUCH_MORE, MarketEnvironment.required(0.12, 5.0, market * 2.0)!!.demand)
        // 60 % of the group times 1.7: more than the whole group
        assertEquals(Demand.MUCH_MORE, MarketEnvironment.required(0.6, 5.0, market * 1.7)!!.demand)
        assertNull(MarketEnvironment.required(0.0, 5.0, 2.0))
    }

    // A company growing like the market keeps its share: both sides use the same fading
    @Test fun companyAndMarketFadeAlike() {
        assertEquals(MarketEnvironment.marketFactor(12.0), GrowthFade.earningsFactor(12.0, 40.0, 9.0, 0.9, 10), 1e-9)
        // growth above the return on new capital cannot be paid from earnings
        assertTrue(GrowthFade.earningsFactor(40.0, 12.0, 9.0, 0.9, 10) < MarketEnvironment.marketFactor(40.0))
    }

    private fun point(k: BullBear.Kennzahl, factor: Double = 1.0) = BullBear.Punkt(k.seite, kennzahl = k, faktor = factor)

    @Test fun strongestPointsAndRisk() {
        val points = listOf(
            point(BullBear.Kennzahl.NETTOKASSE), point(BullBear.Kennzahl.WACHSTUM), point(BullBear.Kennzahl.NAHE_HOCH), point(BullBear.Kennzahl.INSIDER_KAUFEN),
            point(BullBear.Kennzahl.BEWERTUNG_HOCH), point(BullBear.Kennzahl.SCHWANKUNG), point(BullBear.Kennzahl.SCHULDEN, 0.5),
        )
        val all = StockOverview.Basis.entries.toSet()
        val o = StockOverview.of(points, Demand.MUCH_MORE, all)
        assertEquals(3, o.pro.size)
        assertEquals(setOf(BullBear.Kennzahl.WACHSTUM, BullBear.Kennzahl.INSIDER_KAUFEN), o.pro.take(2).map { it.kennzahl }.toSet())
        // debts come before the price and do not appear twice
        assertEquals(BullBear.Kennzahl.SCHULDEN, o.risk!!.point!!.kennzahl)
        assertTrue(o.contra.none { it.kennzahl == BullBear.Kennzahl.SCHULDEN })
        assertEquals(StockOverview.DataLevel.GOOD, o.level)
        val calm = points.filter { it.kennzahl != BullBear.Kennzahl.SCHULDEN }
        assertTrue(StockOverview.of(calm, Demand.MUCH_MORE, all).risk!!.price)
        assertEquals(BullBear.Kennzahl.BEWERTUNG_HOCH, StockOverview.of(calm, Demand.MORE, all).risk!!.point!!.kennzahl)
        assertNull(StockOverview.of(emptyList(), null, emptySet()).risk)
        assertEquals(StockOverview.DataLevel.THIN, StockOverview.of(emptyList(), null, emptySet()).level)
        assertEquals(StockOverview.DataLevel.MEDIUM, StockOverview.of(points, null, all - StockOverview.Basis.MARKET).level)
    }

    // The levels may not claim more than the own look back shows: neither valuation nor analysts had a proven advantage
    @Test fun evidenceDoesNotContradictTheLookBack() {
        val r = ValuationBacktestStats.read(java.io.File("src/main/assets/" + ValuationBacktestStats.FILE).takeIf { it.exists() }?.readText() ?: java.io.File("../app/src/main/assets/" + ValuationBacktestStats.FILE).readText())!!
        if (ValuationBacktestStats.verdict(r) != ValuationBacktestStats.Verdict.USEFUL) assertEquals(SignalEvidence.Level.NONE, SignalEvidence.of(BullBear.Kennzahl.BEWERTUNG_NIEDRIG))
        assertEquals(SignalEvidence.Level.UNTESTED, SignalEvidence.of(BullBear.Punkt(BullBear.Seite.BEAR, thema = BullBear.Thema.KLAGE)))
    }

    @Test fun revenueSeries() {
        fun row(end: String, v: Long, c: String = "USD") = """{"asOfDate":"$end","currencyCode":"$c","reportedValue":{"raw":$v}}"""
        fun body(rows: String) = """{"timeseries":{"result":[{"annualTotalRevenue":[$rows]}]}}"""
        val s = UmsatzAnteil.seriesOf(body(row("2025-12-31", 20) + ",null," + row("2024-12-31", 10)))
        assertEquals("USD" to listOf("2024-12-31" to 10.0, "2025-12-31" to 20.0), s)
        assertNull(UmsatzAnteil.seriesOf(body(row("2025-12-31", 20) + "," + row("2024-12-31", 10, "EUR"))))
        assertNull(UmsatzAnteil.seriesOf("nothing"))
    }

    @Test fun textsInBothLanguages() {
        assertEquals(OverviewTexts.keys(true), OverviewTexts.keys(false))
        for (de in listOf(true, false)) {
            val keys = SignalEvidence.Level.entries.map { "e." + it.name } + Demand.entries.map { "p." + it.name } +
                StockOverview.DataLevel.entries.map { "d." + it.name } + StockOverview.Basis.entries.map { "b." + it.name }
            keys.forEach { assertFalse(it, OverviewTexts.text(de, it).isBlank()) }
            // the same placeholders
            OverviewTexts.keys(true).forEach { k -> assertEquals(k, Regex("\\{\\d}").findAll(OverviewTexts.text(true, k)).map { it.value }.toSortedSet(), Regex("\\{\\d}").findAll(OverviewTexts.text(false, k)).map { it.value }.toSortedSet()) }
        }
        assertNotNull(OverviewTexts.t("title"))
    }
}
