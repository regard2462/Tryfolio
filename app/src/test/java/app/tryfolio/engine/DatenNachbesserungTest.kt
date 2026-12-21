package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.MarketApi
import app.tryfolio.market.QuartalsXbrl
import app.tryfolio.market.TagesreihenDatei
import java.io.File
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Rework of 08.12.2026 in the area of data and calculators: reaction day after figures, sector week, revenue against the same quarter of the previous year,
// German segment names, time limits and file of the calculator series, revenue from Yahoo time series. The numbers are real closing prices.
class DatenNachbesserungTest {

    private val NY: ZoneId = ZoneId.of("America/New_York")

    // Day since 1970 and 14:30 UTC (opening in New York)
    private fun k(tag: Long, open: Double, close: Double, volumen: Double) = Candle(tag * 86_400_000L + 52_200_000L, open, maxOf(open, close), minOf(open, close), close, volumen)

    // Apple, 29.10. to 5.11.2026 (day 20755 is 29.10.): Nasdaq reports 2.11., Apple reports after market close.
    private fun apple(): List<Candle> {
        val a = 20755L
        val vorher = (1..30).map { k(a - 31 + it, 340.0, 340.0, 40_000_000.0) }
        return vorher + listOf(
            k(a, 348.0, 348.91, 42_582_100.0),          // 29.10.
            k(a + 1, 346.72, 344.63, 67_841_600.0),     // 30.10.
            k(a + 4, 342.67, 338.32, 64_757_700.0),     // 2.11. event
            k(a + 5, 325.58, 331.90, 63_160_000.0),     // 3.11. reaction: gap down
            k(a + 6, 341.57, 349.51, 89_637_700.0),     // 4.11.
        )
    }

    @Test
    fun reactionAfterCloseEvenWithSimilarVolume() {
        // Volume on 3.11. only 2.5 % below 2.11., but the opening gap on 3.11. (−3.8 %) is far larger than the one on 2.11. (−0.6 %)
        val r = Zahlenreaktion.marketReaction(apple(), 20755L + 4, NY)!!
        assertEquals(20755L + 5, r.tag)
        assertEquals((331.90 / 338.32 - 1.0) * 100.0, r.schritt, 1e-9)
    }

    @Test
    fun clearlyHigherVolumeStillDecidesAlone() {
        val a = 20_000L
        val reihe = listOf(k(a - 1, 100.0, 100.0, 1_000.0), k(a, 100.0, 101.0, 1_000.0), k(a + 1, 101.0, 110.0, 3_000.0), k(a + 2, 110.0, 111.0, 1_000.0))
        assertEquals(a + 1, Zahlenreaktion.marketReaction(reihe, a, NY)!!.tag)
        val davor = listOf(k(a - 1, 100.0, 100.0, 1_000.0), k(a, 105.0, 110.0, 3_000.0), k(a + 1, 110.0, 111.0, 1_000.0), k(a + 2, 111.0, 112.0, 1_000.0))
        assertEquals(a, Zahlenreaktion.marketReaction(davor, a, NY)!!.tag)
    }

    @Test
    fun followUpAfterCloseHasOwnValues() {
        // Reaction day 3.11.: base close 2.11. (338.32). 7 days: 10.11. (348.51 in the real series) does not exist here, so only the gap
        val f = KursNachZahlen.sequenceOf(apple(), 20755L + 5, 20755L + 6, NY)!!
        assertEquals((325.58 / 338.32 - 1.0) * 100.0, f.luecke!!, 1e-9)
    }

    private fun periodLabel(label: String, ende: Long, umsatz: Double) = MarketApi.FinPeriod(label, ende, umsatz, 0.0)

    @Test
    fun priorYearRevenueFromSecReport() {
        // Yahoo quarters carry only the label by the calendar quarter of their end, no date (Apple, quarter to 27.06.2026 = „2Q2026“)
        val yahoo = listOf(periodLabel("3Q2025", 0, 102.0e9), periodLabel("4Q2025", 0, 143.7e9), periodLabel("1Q2026", 0, 111.2e9), periodLabel("2Q2026", 0, 109.4e9))
        val sec = QuartalsXbrl.Auswertung(form = "10-Q", stichtag = "2026-06-27", periode = "Q3", jahr = 2026, waehrung = "USD", umsatz = 109.4e9, umsatzVorjahr = 94.0e9)
        assertEquals((109.4 / 94.0 - 1.0) * 100.0, UmsatzVorjahr.percentOf(yahoo, sec)!!, 1e-9)
        // A report of another quarter does not apply
        val anderes = QuartalsXbrl.Auswertung(form = "10-Q", stichtag = "2026-03-28", umsatz = 111.2e9, umsatzVorjahr = 95.0e9)
        assertNull(UmsatzVorjahr.percentOf(yahoo, anderes))
        // Same quarter but different revenue (old state in the cache): no figure
        val alt = QuartalsXbrl.Auswertung(form = "10-Q", stichtag = "2026-06-27", umsatz = 90.0e9, umsatzVorjahr = 80.0e9)
        assertNull(UmsatzVorjahr.percentOf(yahoo, alt))
        assertNull(UmsatzVorjahr.percentOf(yahoo, null))
        // With date: quarter end and reporting date close together
        val tag = 86_400_000L
        val juni = java.time.LocalDate.of(2026, 6, 27).toEpochDay() * tag
        val mitDatum = listOf(periodLabel("2025-12-27", juni - 182 * tag, 143.0e9), periodLabel("2026-03-28", juni - 91 * tag, 111.0e9), periodLabel("2026-06-27", juni, 109.4e9))
        assertEquals((109.4 / 94.0 - 1.0) * 100.0, UmsatzVorjahr.percentOf(mitDatum, sec)!!, 1e-9)
    }

    @Test
    fun priorYearRevenueFromYahooTakesPriority() {
        val tag = 86_400_000L
        val ende = java.time.LocalDate.of(2026, 6, 30).toEpochDay() * tag
        val q = listOf(periodLabel("2Q2025", 0, 100.0), periodLabel("3Q2025", 0, 110.0), periodLabel("4Q2025", 0, 120.0), periodLabel("1Q2026", 0, 130.0), periodLabel("2Q2026", ende, 150.0))
        assertEquals(50.0, UmsatzVorjahr.percentOf(q, null)!!, 1e-9)
    }

    @Test
    fun segmentNamesInGerman() {
        assertEquals("USA", QuartalsNamen.segmentInsight("United States", true))
        assertEquals("Übriges Ausland", QuartalsNamen.segmentInsight("Other International", true))
        assertEquals("Kanada", QuartalsNamen.segmentInsight("Canada", true))
        assertEquals("Japan", QuartalsNamen.segmentInsight("Japan", true))
        assertEquals("China", QuartalsNamen.segmentInsight("CN", true))
        assertEquals("Deutschland", QuartalsNamen.segmentInsight("DE", true))
        assertEquals("USA", QuartalsNamen.segmentInsight("US", true))
        assertEquals("Dienstleistungen", QuartalsNamen.segmentInsight("Services", true))
        assertEquals("Greater China", QuartalsNamen.segmentInsight("Greater China", true))
        assertEquals("United States", QuartalsNamen.segmentInsight("United States", false))
    }

    @Test
    fun timeLimits() {
        val h = 3_600_000L
        assertTrue(Zeitgrenzen.freshOne(0L, 6 * h, 5 * h))
        assertFalse(Zeitgrenzen.freshOne(0L, 6 * h, 7 * h))
        assertFalse(Zeitgrenzen.freshOne(10 * h, 6 * h, 5 * h))
        // expired: only when stale data is allowed, and not older than 30 days
        assertFalse(Zeitgrenzen.appliesTo(0L, 6 * h, 7 * h, false))
        assertTrue(Zeitgrenzen.appliesTo(0L, 6 * h, 7 * h, true))
        assertFalse(Zeitgrenzen.appliesTo(0L, 6 * h, 31 * 24 * h, true))
    }

    @Test
    fun seriesFileKeepsAsOf() {
        val ordner = File(System.getProperty("java.io.tmpdir"), "tf-reihen-" + System.nanoTime())
        try {
            val d = TagesreihenDatei(ordner)
            assertNull(d.readFrom("AAPL|GESAMT"))
            val kerzen = (0 until 50).map { Candle(it * 86_400_000L, 1.0 + it, 2.0 + it, 0.5 + it, 1.5 + it, 10.0 * it) }
            d.writeOut("AAPL|GESAMT", 1234L, kerzen)
            val s = d.readFrom("AAPL|GESAMT")!!
            assertEquals(1234L, s.abgerufen)
            assertEquals(kerzen, s.kerzen)
            // another key of the same file or without an entry returns nothing
            assertNull(d.readFrom("MSFT|GESAMT"))
            // series that are too short are not stored
            d.writeOut("X|GESAMT", 1L, kerzen.take(1))
            assertNull(d.readFrom("X|GESAMT"))
        } finally { ordner.deleteRecursively() }
    }

    @Test
    fun revenueFromOperatingRevenueWhenTotalIsMissing() {
        // Yahoo leaves annualTotalRevenue empty for Apple and Nvidia, annualOperatingRevenue filled
        fun seriesOf(typ: String, a: Double, b: Double) =
            """{"meta":{"type":["$typ"]},"$typ":[{"asOfDate":"2025-09-30","reportedValue":{"raw":$a}},{"asOfDate":"2026-09-30","reportedValue":{"raw":$b}}]}"""
        val text = """{"timeseries":{"result":[""" + listOf(
            """{"meta":{"type":["annualTotalRevenue"]}}""", seriesOf("annualOperatingRevenue", 416161e6, 478834e6),
            seriesOf("annualOperatingIncome", 133050e6, 158063e6), seriesOf("annualEBIT", 133050e6, 160000e6),
        ).joinToString(",") + """]}}"""
        val jahre = Qualitaet.readFrom(text)
        assertEquals(2, jahre.size)
        assertEquals(478834e6, jahre.last().umsatz!!, 1.0)
        assertEquals(158063e6, jahre.last().betriebsergebnis!!, 1.0)
        assertNotNull(jahre.first().ebit)
    }

    @Test
    fun vanguardVolumeAppliesToWholeFund() {
        assertTrue(EtfProdukte.isWholeFundVolume("Vanguard"))
        assertFalse(EtfProdukte.isWholeFundVolume("iShares"))
        val p = EtfProdukte.Produkt("VOO", "Vanguard S&P 500 ETF", "Vanguard", 100.0)
        val pr = EtfProdukte.Profil("Vanguard", "Large Blend", "Exchange Traded Fund", 0.03, 1.4e12, "USD", 1.2)
        assertTrue(EtfProdukte.withProfile(p, pr).volumenGanz)
        assertFalse(EtfProdukte.withProfile(p.copy(anbieter = "iShares"), pr.copy(familie = "iShares")).volumenGanz)
    }

    private fun filingContext(id: String, von: String, bis: String) =
        "<context id=\"$id\"><entity><identifier scheme=\"x\">1</identifier></entity><period><startDate>$von</startDate><endDate>$bis</endDate></period></context>\n"

    private fun revenueFact(ctx: String, w: Long) =
        "<us-gaap:RevenueFromContractWithCustomerExcludingAssessedTax contextRef=\"$ctx\" unitRef=\"usd\">$w</us-gaap:RevenueFromContractWithCustomerExcludingAssessedTax>\n"

    @Test
    fun yearToDateRevenueFromThirdQuarter() {
        val xml = "<xbrl>\n<dei:DocumentType contextRef=\"j\">10-Q</dei:DocumentType>\n<dei:DocumentPeriodEndDate contextRef=\"j\">2026-06-27</dei:DocumentPeriodEndDate>\n" +
            "<dei:DocumentFiscalPeriodFocus contextRef=\"j\">Q3</dei:DocumentFiscalPeriodFocus>\n<dei:DocumentFiscalYearFocus contextRef=\"j\">2026</dei:DocumentFiscalYearFocus>\n" +
            "<unit id=\"usd\"><measure>iso4217:USD</measure></unit>\n" +
            filingContext("j", "2026-03-29", "2026-06-27") + filingContext("v", "2025-03-30", "2025-06-28") + filingContext("y", "2025-09-28", "2026-06-27") + filingContext("yv", "2024-09-29", "2025-06-28") +
            revenueFact("j", 94_000L) + revenueFact("v", 85_000L) + revenueFact("y", 380_000L) + revenueFact("yv", 325_000L) + "</xbrl>"
        val a = QuartalsXbrl.evaluate(xml)!!
        assertEquals(94_000.0, a.umsatz!!, 0.0)
        assertEquals(85_000.0, a.umsatzVorjahr!!, 0.0)
        assertEquals(380_000.0, a.umsatzYtd!!, 0.0)
        assertEquals(325_000.0, a.umsatzYtdVorjahr!!, 0.0)
    }

    @Test
    fun fourthQuarterFromAnnualMinusNineMonths() {
        // Real Yahoo labels: 4Q2025 to 3Q2026, years as „2025“ and „2026“. Year 2026: 478,000, nine months 380,000, so Q4 = 98,000.
        // Year 2025: 416,000, nine months 325,000, so Q4 = 91,000.
        val jahre = listOf(periodLabel("2025", 0, 416_000.0), periodLabel("2026", 0, 478_000.0))
        val quartale = listOf(periodLabel("4Q2025", 0, 140_000.0), periodLabel("1Q2026", 0, 110_000.0), periodLabel("2Q2026", 0, 94_000.0), periodLabel("3Q2026", 0, 98_100.0))
        val sec = QuartalsXbrl.Auswertung(form = "10-Q", stichtag = "2026-06-27", periode = "Q3", jahr = 2026, umsatz = 94_000.0, umsatzVorjahr = 85_000.0, umsatzYtd = 380_000.0, umsatzYtdVorjahr = 325_000.0)
        assertEquals((98_000.0 / 91_000.0 - 1.0) * 100.0, UmsatzVorjahr.percentOf(quartale, sec, jahre)!!, 1e-9)
        // A quarter of the list deviates more than 3 % from the calculation: no figure
        val falsch = quartale.dropLast(1) + periodLabel("3Q2026", 0, 120_000.0)
        assertNull(UmsatzVorjahr.percentOf(falsch, sec, jahre))
        // The last quarter of the list is not the one following the report: no figure
        val zuFrueh = listOf(periodLabel("1Q2026", 0, 110_000.0), periodLabel("2Q2026", 0, 94_000.0), periodLabel("4Q2026", 0, 98_100.0))
        assertNull(UmsatzVorjahr.percentOf(zuFrueh, sec, jahre))
        // without annual revenues no figure
        assertNull(UmsatzVorjahr.percentOf(quartale, sec, emptyList()))
        assertEquals("3Q2026", UmsatzVorjahr.calendarQuarter(java.time.LocalDate.of(2026, 9, 26).toEpochDay()))
        assertEquals("2Q2026", UmsatzVorjahr.calendarQuarter(java.time.LocalDate.of(2026, 5, 10).toEpochDay()))
    }
}
