package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.MarketApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.pow
import kotlin.math.sin

// Look back at the valuation models: only what was known on the day may count. Expected numbers are calculated by hand in the comments.
class ValuationBacktestTest {

    private fun day(s: String) = LocalDate.parse(s).toEpochDay()
    private fun candle(d: Long, c: Double) = Candle(d * FinderRueckblick.TAG_MS, c, c, c, c)

    private fun fact(start: String?, end: String, value: Double, filed: String, form: String = "10-K") =
        "{" + (start?.let { "\"start\":\"$it\"," } ?: "") + "\"end\":\"$end\",\"val\":$value,\"accn\":\"a\",\"fy\":1,\"fp\":\"FY\",\"form\":\"$form\",\"filed\":\"$filed\"}"

    private fun facts(dei: Map<String, List<String>> = emptyMap(), gaap: Map<String, List<String>>, unit: (String) -> String = ::unitOf): String {
        fun space(m: Map<String, List<String>>) = m.entries.joinToString(",") { (k, l) -> "\"$k\":{\"units\":{\"${unit(k)}\":[${l.joinToString(",")}]}}" }
        return "{\"cik\":1,\"entityName\":\"Example\",\"facts\":{\"dei\":{${space(dei)}},\"us-gaap\":{${space(gaap)}}}}"
    }

    private fun unitOf(concept: String) = if ("PerShare" in concept) "USD/shares" else if ("Shares" in concept && "Payments" !in concept) "shares" else "USD"

    @Test fun laterCorrectionIsNotKnownBefore() {
        val r = ValuationBacktest.parseReports(
            facts(gaap = mapOf("NetIncomeLoss" to listOf(
                fact("2015-01-01", "2015-12-31", 100.0, "2016-02-20"), fact("2015-01-01", "2015-12-31", 80.0, "2017-02-20"),
            ))),
        )!!
        assertTrue(r.knownOn("NetIncomeLoss", day("2016-02-19")).isEmpty())
        assertEquals(100.0, r.knownOn("NetIncomeLoss", day("2016-12-31")).single().wert, 0.0)
        val corrected = r.knownOn("NetIncomeLoss", day("2017-02-20")).single()
        assertEquals(80.0, corrected.wert, 0.0)
        // known since the first filing, so the history bands do not lose the year in between
        assertEquals(day("2016-02-20"), corrected.erst)
        assertEquals(listOf(day("2016-02-20"), day("2017-02-20")), r.filingDays.toList())
    }

    @Test fun annualFigures() {
        val y = "2015-01-01" to "2015-12-31"
        fun flow(v: Double) = listOf(fact(y.first, y.second, v, "2016-02-20"))
        fun balance(v: Double) = listOf(fact(null, y.second, v, "2016-02-20"))
        val r = ValuationBacktest.parseReports(
            facts(gaap = mapOf(
                "NetIncomeLoss" to flow(100.0) + fact("2015-04-01", "2016-03-31", 111.0, "2016-05-01", "10-Q"), "Revenues" to flow(1000.0),
                "IncomeLossFromContinuingOperationsBeforeIncomeTaxesExtraordinaryItemsNoncontrollingInterest" to flow(125.0), "InterestExpense" to flow(15.0),
                "IncomeTaxExpenseBenefit" to flow(25.0), "NetCashProvidedByUsedInOperatingActivities" to flow(150.0), "PaymentsToAcquirePropertyPlantAndEquipment" to flow(40.0),
                "WeightedAverageNumberOfDilutedSharesOutstanding" to flow(50.0), "EarningsPerShareDiluted" to flow(2.0),
                "PaymentsForRepurchaseOfCommonStock" to flow(30.0), "ProceedsFromIssuanceOfCommonStock" to flow(5.0),
                "Assets" to balance(900.0), "StockholdersEquity" to balance(400.0), "LongTermDebtNoncurrent" to balance(200.0), "LongTermDebtCurrent" to balance(20.0),
                "CommercialPaper" to balance(10.0), "CashAndCashEquivalentsAtCarryingValue" to balance(60.0), "ShortTermInvestments" to balance(40.0), "Goodwill" to balance(70.0),
            )),
        )!!
        // split two for one after the report: twice the shares, half the earnings per share
        val split = listOf(Splits.Split(day("2018-06-01") * FinderRueckblick.TAG_MS, 2.0, 1.0))
        // the rolling twelve months from the quarterly report are no fiscal year
        val j = ValuationBacktest.yearsOn(r, day("2016-12-31"), split).single()
        assertEquals("2015-12-31", j.ende)
        assertEquals(100.0, j.nettogewinn!!, 0.0)
        assertEquals(100.0, j.aktien!!, 0.0)
        assertEquals(1.0, j.gewinnJeAktie!!, 0.0)
        // no operating result: 125 before tax plus 15 interest
        assertEquals(140.0, j.ebit!!, 0.0)
        assertEquals(0.2, j.steuersatz!!, 1e-12)
        assertEquals(110.0, j.freierCashflow!!, 0.0)
        // no liabilities stated: 900 minus 400
        assertEquals(500.0, j.verbindlichkeiten!!, 0.0)
        assertEquals(230.0, j.gesamtschulden!!, 0.0)
        assertEquals(100.0, j.kasse!!, 0.0)
        assertEquals(330.0, j.sachBuchwert!!, 0.0)
        assertEquals(25.0, j.nettoRueckkauf!!, 0.0)
    }

    @Test fun totalReturnAddsTheDividend() {
        val d = day("2020-01-01")
        val r = ValuationBacktest.totalReturn(
            listOf(candle(d, 100.0), candle(d + 1, 99.0), candle(d + 2, 108.9)),
            // the first one lies before the series and does not count
            listOf(MarketApi.DividendEvent((d - 5) * FinderRueckblick.TAG_MS, 7.0), MarketApi.DividendEvent((d + 1) * FinderRueckblick.TAG_MS, 1.0)),
        )
        assertEquals(100.0, r[1].close, 1e-9)
        assertEquals(110.0, r[2].close, 1e-9)
    }

    @Test fun betaOfAStockThatMovesTwiceAsMuch() {
        val end = LocalDate.parse("2020-12-31")
        var i = 100.0
        var s = 100.0
        val index = ArrayList<Candle>()
        val stock = ArrayList<Candle>()
        for (m in 60 downTo 0) {
            val d = end.minusMonths(m.toLong()).toEpochDay()
            index += candle(d, i); stock += candle(d, s)
            val r = 0.03 * sin(m * 1.7)
            i *= 1 + r; s *= 1 + 2 * r
        }
        assertEquals(2.0, ValuationBacktest.betaOn(stock, index, end.toEpochDay())!!, 1e-9)
        assertNull(ValuationBacktest.betaOn(stock.takeLast(20), index, end.toEpochDay()))
    }

    // ------------------------------------------------------------ Whole way

    // A company with quarterly reports from 2009 to the given year; growth 8 % a year. Figures filed after the day "changed" are multiplied by the factor.
    private fun reports(until: Int, changed: Long = Long.MAX_VALUE, factor: Double = 1.0): ValuationBacktest.Reports {
        val flow = linkedMapOf(
            "Revenues" to 1000.0, "NetIncomeLoss" to 100.0, "OperatingIncomeLoss" to 140.0, "NetCashProvidedByUsedInOperatingActivities" to 150.0,
            "PaymentsToAcquirePropertyPlantAndEquipment" to 40.0, "DepreciationDepletionAndAmortization" to 35.0, "InterestExpense" to 8.0,
            "IncomeLossFromContinuingOperationsBeforeIncomeTaxesExtraordinaryItemsNoncontrollingInterest" to 132.0, "IncomeTaxExpenseBenefit" to 32.0,
            "PaymentsOfDividends" to 40.0, "EarningsPerShareDiluted" to 2.0, "ShareBasedCompensation" to 5.0,
        )
        val balance = mapOf(
            "Assets" to 1500.0, "Liabilities" to 800.0, "StockholdersEquity" to 700.0, "LongTermDebt" to 200.0, "CashAndCashEquivalentsAtCarryingValue" to 120.0,
            "AssetsCurrent" to 500.0, "LiabilitiesCurrent" to 300.0,
        )
        val out = LinkedHashMap<String, MutableList<String>>()
        for (y in 2009..until) {
            val g = 1.08.pow(y - 2009)
            fun f(filed: String) = g * if (day(filed) > changed) factor else 1.0
            for ((k, v) in flow) for (q in 1..4) {
                val end = listOf("03-31", "06-30", "09-30", "12-31")[q - 1]
                val filed = if (q == 4) "${y + 1}-02-15" else "$y-${listOf("05", "08", "11")[q - 1]}-05"
                out.getOrPut(k) { ArrayList() } += fact("$y-01-01", "$y-$end", v * f(filed) * q / 4.0, filed, if (q == 4) "10-K" else "10-Q")
            }
            for ((k, v) in balance) out.getOrPut(k) { ArrayList() } += fact(null, "$y-12-31", v * f("${y + 1}-02-15"), "${y + 1}-02-15")
            out.getOrPut("WeightedAverageNumberOfDilutedSharesOutstanding") { ArrayList() } += fact("$y-01-01", "$y-12-31", 50.0, "${y + 1}-02-15")
        }
        val cover = (2009..until).map { fact(null, "${it + 1}-01-31", 50.0, "${it + 1}-02-15") }
        return ValuationBacktest.parseReports(facts(mapOf("EntityCommonStockSharesOutstanding" to cover), out))!!
    }

    private fun series(from: String, to: String, start: Double, perYear: Double, changed: Long = Long.MAX_VALUE): List<Candle> =
        (day(from)..day(to)).filter { LocalDate.ofEpochDay(it).dayOfWeek.value <= 5 }
            .map { d -> candle(d, start * (1 + perYear).pow((d - day(from)) / 365.25) * (1 + 0.05 * sin(d / 40.0)) * if (d > changed) 3.0 else 1.0) }

    private val target = day("2018-06-29")

    private fun company(changedFuture: Boolean): ValuationBacktest.Company = ValuationBacktest.Company(
        "X", "Consumer Defensive", "Packaged Foods", series("2008-01-01", "2021-12-31", 28.0, 0.08, if (changedFuture) target else Long.MAX_VALUE),
        (2009..2021).flatMap { y ->
            listOf("03-10", "06-10", "09-10", "12-10").map { d ->
                val x = day("$y-$d")
                MarketApi.DividendEvent(x * FinderRueckblick.TAG_MS, 0.2 * 1.08.pow(y - 2009) * if (changedFuture && x > target) 5.0 else 1.0)
            }
        },
        emptyList(), if (changedFuture) reports(2020, target, 0.2) else reports(2020),
    )

    private val market = ValuationBacktest.Market(series("2008-01-01", "2021-12-31", 1000.0, 0.06), series("2008-01-01", "2021-12-31", 2.5, 0.0))

    @Test fun theModelsCalculateForAPastDay() {
        val o = ValuationBacktest.observe(company(false), market, target, day("2021-12-31"), listOf(12, 36, 60))!!
        assertNotNull(o.fair)
        assertNotNull(o.plainMedian)
        assertTrue(o.models.keys.toString(), o.models.keys.containsAll(listOf("DCF", "KGV_HISTORIE", "EV_EBIT_HISTORIE", "KUV_HISTORIE", "GORDON")))
        // price and earnings grow alike: the own history gives about today's price
        assertEquals(1.0, o.models.getValue("KGV_HISTORIE") / o.price, 0.15)
        // no estimates of analysts for the past
        assertFalse("FORWARD_KGV" in o.models)
        // 60 months after June 2018 the series is over
        assertNotNull(o.returns[36])
        assertNull(o.returns[60])
        // the first quarter of 2018 (filed in May) is in: earnings of twelve months = 2017 minus a quarter of 2017 plus a quarter of 2018
        val eps = 2.0 * 1.08.pow(8)
        assertEquals(o.price / (eps * 0.75 + eps * 1.08 * 0.25), 1.0 / o.earningsYield!!, 1e-6)
    }

    @Test fun nothingFromTheFutureCounts() {
        val a = ValuationBacktest.observe(company(false), market, target, day("2021-12-31"), listOf(12))!!
        val b = ValuationBacktest.observe(company(true), market, target, day("2021-12-31"), listOf(12))!!
        assertEquals(a.price, b.price, 0.0)
        assertEquals(a.models, b.models)
        assertEquals(a.fair!!, b.fair!!, 0.0)
        assertEquals(a.uncertainty, b.uncertainty)
        // the later return does differ: the comparison is not empty
        assertTrue(b.returns.getValue(12)!! > a.returns.getValue(12)!! + 1.0)
        // Counter-check: in the year after, the changed reports do count
        val later = day("2019-06-28")
        val c = ValuationBacktest.observe(company(false), market, later, day("2021-12-31"), listOf(12))!!
        val d = ValuationBacktest.observe(company(true), market, later, day("2021-12-31"), listOf(12))!!
        assertTrue(c.models != d.models)
    }

    @Test fun keptReportsGiveTheSameResult() {
        val c = company(false)
        val memo = ValuationBacktest.Memo()
        for (d in listOf("2016-03-31", "2016-04-29", "2016-05-31", "2017-02-28")) {
            val kept = ValuationBacktest.observe(c, market, day(d), day("2021-12-31"), listOf(12), memo)
            assertEquals(ValuationBacktest.observe(c, market, day(d), day("2021-12-31"), listOf(12))!!.models, kept!!.models)
        }
    }

    @Test fun oldReportsGiveNoValue() {
        val c = company(false)
        val old = ValuationBacktest.Company(c.symbol, c.sector, c.industry, c.prices, c.dividends, c.splits, reports(2014))
        // last year end 2014-12-31, 550 days later it is mid 2016
        assertNotNull(ValuationBacktest.observe(old, market, day("2016-01-29"), day("2021-12-31"), listOf(12)))
        assertNull(ValuationBacktest.observe(old, market, day("2016-08-31"), day("2021-12-31"), listOf(12)))
    }

    // ------------------------------------------------------------ Statistics

    private fun stock(i: Int, fair: Double, plain: Double, yield: Double, r: Double, rating: Bewertungsmodelle.Einstufung? = Bewertungsmodelle.Einstufung.HALTEN) =
        ValuationBacktest.Observation("S$i", 100.0, fair, plain, yield, mapOf("DCF" to fair), rating, ValuationFamilies.Uncertainty.NORMAL, mapOf(12 to r))

    // 40 stocks a day, the higher the number the better the return; the plain median has the order reversed
    private fun days(n: Int, start: Int = 2016) = (0 until n).map { m ->
        ValuationBacktestStats.Day(
            LocalDate.of(start, 1, 28).plusMonths(m.toLong()).toEpochDay(), 50,
            (1..40).map { i ->
                stock(i, 100.0 + i, 200.0 - i, 0.05, i / 100.0 + m / 1000.0, if (i > 30) Bewertungsmodelle.Einstufung.KAUFEN else Bewertungsmodelle.Einstufung.HALTEN)
            },
        )
    }

    @Test fun perfectAndReversedOrder() {
        val r = ValuationBacktestStats.report(days(72), "2026-01-01")
        assertEquals(1.0, r.signal(ValuationBacktestStats.FAIR, 12)!!.correlation, 1e-9)
        assertEquals(-1.0, r.signal(ValuationBacktestStats.PLAIN, 12)!!.correlation, 1e-9)
        assertEquals(2.0, r.signal(ValuationBacktestStats.FAIR_VS_PLAIN, 12)!!.correlation, 1e-9)
        // earnings yield without any spread gives no order
        assertNull(r.signal(ValuationBacktestStats.EARNINGS_YIELD, 12))
        // best fifth: stocks 33 to 40 (36.5 %), worst: 1 to 8 (4.5 %)
        assertEquals(0.32, r.signal(ValuationBacktestStats.FAIR, 12)!!.spread!!, 1e-9)
        assertEquals(50, r.members)
        assertEquals(40, r.valued)
        // median of 1.01 to 1.40
        assertEquals(1.205, r.level!!, 1e-9)
        assertTrue(r.signals.none { it.months == 36 })
    }

    @Test fun ratingsAgainstAllStocksOfTheDay() {
        val r = ValuationBacktestStats.report(days(72), "2026-01-01")
        // buy: 31 to 40, mean 35.5 against 20.5 of all
        val buy = r.rating("KAUFEN", 12)!!
        assertEquals(0.15, buy.excess, 1e-9)
        assertEquals(1.0, buy.ahead, 0.0)
        assertEquals(10, buy.stocks)
        // hold: 1 to 30, mean 15.5; better than the middle (20.5) are 21 to 30
        assertEquals(-0.05, r.rating("HALTEN", 12)!!.excess, 1e-9)
        assertEquals(1.0 / 3.0, r.rating("HALTEN", 12)!!.ahead, 1e-9)
        assertNull(r.rating("VERKAUFEN", 12))
        assertEquals(mapOf("KAUFEN" to 0.25, "HALTEN" to 0.75, "VERKAUFEN" to 0.0), r.shares)
    }

    @Test fun evidenceNeedsBothParts() {
        fun e(v: Double, s: Double, b: Double?, a: Double?, days: Int = 240) = ValuationBacktestStats.evidenceOf(v, s, b, a, days, 12)
        assertEquals(ValuationBacktestStats.Evidence.PROVEN, e(0.05, 0.02, 0.05, 0.03))
        assertEquals(ValuationBacktestStats.Evidence.PROVEN, e(-0.05, 0.02, -0.05, -0.03))
        assertEquals(ValuationBacktestStats.Evidence.UNPROVEN, e(0.04, 0.03, 0.05, 0.03))
        assertEquals(ValuationBacktestStats.Evidence.UNPROVEN, e(0.04, 0.01, 0.09, -0.01))
        assertEquals(ValuationBacktestStats.Evidence.UNPROVEN, e(0.04, 0.01, 0.04, null))
        assertEquals(ValuationBacktestStats.Evidence.UNPROVEN, e(0.0, 0.0, 0.0, 0.0))
        // the same distance of 2.5 errors with 36 days (three periods, limit 4.30) is not enough
        assertEquals(ValuationBacktestStats.Evidence.UNPROVEN, e(0.05, 0.02, 0.05, 0.03, 36))
    }

    @Test fun fewIndependentPeriodsNeedMoreDistance() {
        // 119 days with five years each: one full period, hardly two
        assertEquals(Double.POSITIVE_INFINITY, ValuationBacktestStats.provenFrom(119, 60), 0.0)
        assertEquals(12.71, ValuationBacktestStats.provenFrom(120, 60), 0.0)
        assertEquals(4.30, ValuationBacktestStats.provenFrom(143, 36), 0.0)
        assertEquals(2.18, ValuationBacktestStats.provenFrom(167, 12), 0.0)
        assertEquals(2.13, ValuationBacktestStats.provenFrom(1000, 12), 0.0)
    }

    @Test fun fileAndReturnPerYear() {
        val r = ValuationBacktestStats.report(days(72), "2026-01-01")
        assertEquals(r, ValuationBacktestStats.read(ValuationBacktestStats.write(r)))
        assertNull(ValuationBacktestStats.read("{}"))
        assertNull(ValuationBacktestStats.read("x"))
        // 33.1 % in three years are 10 % a year
        assertEquals(0.1, ValuationBacktestStats.perYear(0.331, 36), 1e-9)
        assertEquals(-1.0, ValuationBacktestStats.perYear(-1.0, 36), 0.0)
        assertEquals(0, ValuationBacktestStats.report(emptyList(), "2026-01-01").days)
        // too few days give no result
        assertTrue(ValuationBacktestStats.report(days(20), "2026-01-01").signals.isEmpty())
    }

    @Test fun sectorsFromSicChooseTheRightModels() {
        fun category(sic: String) = SicSector.entryFor(sic)!!.let { Bewertungsmodelle.stockCategory(it.sector, it.industry) }
        assertEquals(Bewertungsmodelle.Gattung.BANK, category("6021"))
        assertEquals(Bewertungsmodelle.Gattung.BANK, category("6311"))
        assertEquals(Bewertungsmodelle.Gattung.REIT, category("6798"))
        // health plans are filed under insurance but no balance sheet business at Yahoo
        assertEquals(Bewertungsmodelle.Gattung.NORMAL, category("6324"))
        assertTrue(SicSector.entryFor("7372")!!.let { Bewertungsmodelle085.isSaas(it.sector, it.industry) })
        assertFalse(SicSector.entryFor("7370")!!.let { Bewertungsmodelle085.isSaas(it.sector, it.industry) })
        assertTrue(SicSector.entryFor("3674")!!.let { BullBear.isCyclical(it.sector, it.industry) })
        assertFalse(SicSector.entryFor("2834")!!.let { BullBear.isCyclical(it.sector, it.industry) })
        assertNull(SicSector.entryFor(""))
        assertNull(SicSector.entryFor("9999"))
    }
}
