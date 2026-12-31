package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Quarterly figures per segment and operating metrics from the XBRL instance of a 10-Q (market/QuartalsXbrl.kt), with a
// shortened instance modelled on a department store group (numbers in millions, summed by hand: 51434 + 9410 + 9683 = 70527).
class QuartalsXbrlTest {

    private fun isInContext(id: String, von: String, bis: String, achsen: String = "") =
        "<context id=\"$id\"><entity><identifier scheme=\"x\">1</identifier>" +
            (if (achsen.isEmpty()) "" else "<segment>$achsen</segment>") + "</entity><period><startDate>$von</startDate><endDate>$bis</endDate></period></context>\n"

    private fun referenceDay(id: String, tag: String, achsen: String = "") =
        "<context id=\"$id\"><entity><identifier scheme=\"x\">1</identifier>" +
            (if (achsen.isEmpty()) "" else "<segment>$achsen</segment>") + "</entity><period><instant>$tag</instant></period></context>\n"

    private fun memberName(achse: String, g: String) = "<xbrldi:explicitMember dimension=\"$achse\">$g</xbrldi:explicitMember>"

    private val seg = "us-gaap:StatementBusinessSegmentsAxis"
    private val kons = memberName("srt:ConsolidationItemsAxis", "us-gaap:OperatingSegmentsMember")

    private fun revenueOf(ctx: String, w: Long) =
        "<us-gaap:RevenueFromContractWithCustomerExcludingAssessedTax contextRef=\"$ctx\" unitRef=\"usd\" decimals=\"-6\">$w</us-gaap:RevenueFromContractWithCustomerExcludingAssessedTax>\n"

    private fun reportOf(segmente: List<Triple<String, Long, Long>>, gesamt: Long = 70_527L, mitLaeden: Boolean = true): String = buildString {
        append("<xbrl xmlns=\"http://www.xbrl.org/2003/instance\">\n")
        append("<dei:DocumentType contextRef=\"j\">10-Q</dei:DocumentType>\n<dei:DocumentPeriodEndDate contextRef=\"j\">2026-05-10</dei:DocumentPeriodEndDate>\n")
        append("<dei:DocumentFiscalPeriodFocus contextRef=\"j\">Q3</dei:DocumentFiscalPeriodFocus>\n<dei:DocumentFiscalYearFocus contextRef=\"j\">2026</dei:DocumentFiscalYearFocus>\n")
        append("<unit id=\"usd\"><measure>iso4217:USD</measure></unit>\n<unit id=\"warehouse\"><measure>cost:warehouse</measure></unit>\n<unit id=\"shares\"><measure>shares</measure></unit>\n")
        append(isInContext("j", "2026-02-16", "2026-05-10"))
        append(isInContext("v", "2025-02-17", "2025-05-11"))
        append(isInContext("ytd", "2025-09-01", "2026-05-10"))
        append(referenceDay("st", "2026-05-10"))
        append(revenueOf("j", gesamt)); append(revenueOf("v", 63_205L)); append(revenueOf("ytd", 207_431L))
        segmente.forEachIndexed { i, (n, jetzt, vor) ->
            val a = memberName(seg, "cost:${n}Member") + kons
            append(isInContext("sj$i", "2026-02-16", "2026-05-10", a)); append(isInContext("sv$i", "2025-02-17", "2025-05-11", a))
            append(revenueOf("sj$i", jetzt)); append(revenueOf("sv$i", vor))
        }
        if (mitLaeden) {
            append(referenceDay("ladengeo", "2026-05-10", memberName("srt:StatementGeographicalAxis", "country:US")))
            append("<us-gaap:NumberOfStores contextRef=\"st\" unitRef=\"warehouse\">928</us-gaap:NumberOfStores>\n")
            append("<us-gaap:NumberOfStores contextRef=\"ladengeo\" unitRef=\"warehouse\">637</us-gaap:NumberOfStores>\n")
            append("<us-gaap:NumberOfReportableSegments contextRef=\"st\" unitRef=\"warehouse\">3</us-gaap:NumberOfReportableSegments>\n")
            append("<us-gaap:CommonStockSharesOutstanding contextRef=\"st\" unitRef=\"shares\">443</us-gaap:CommonStockSharesOutstanding>\n")
        }
        append("</xbrl>")
    }

    private val drei = listOf(Triple("UnitedStates", 51_434L, 46_318L), Triple("Canada", 9_410L, 8_321L), Triple("OtherInternational", 9_683L, 8_566L))

    @Test
    fun segmentsWithPreviousYearAndSum() {
        val a = QuartalsXbrl.evaluate(reportOf(drei))!!
        assertEquals("Q3", a.periode)
        assertEquals(2026, a.jahr)
        assertEquals("2026-05-10", a.stichtag)
        assertEquals("USD", a.waehrung)
        assertEquals(70_527.0, a.umsatz!!, 0.0)
        assertEquals(63_205.0, a.umsatzVorjahr!!, 0.0)
        assertEquals(0, a.art)
        // by revenue descending, names from the member
        assertEquals(listOf("United States", "Other International", "Canada"), a.segmente.map { it.n })
        assertEquals(51_434.0, a.segmente[0].w, 0.0)
        assertEquals(46_318.0, a.segmente[0].v!!, 0.0)
        // Change of row 1: 51434 / 46318 - 1 = 11.05 %
        assertEquals(0.1105, a.segmente[0].w / a.segmente[0].v!! - 1.0, 0.0001)
    }

    @Test
    fun countMetricsWithoutAxisWithOwnUnit() {
        val a = QuartalsXbrl.evaluate(reportOf(drei))!!
        // Only the number without axis (928), not that of the country (637); segment count and shares do not count
        assertEquals(1, a.kennzahlen.size)
        assertEquals("Warehouses", a.kennzahlen[0].n)
        assertEquals(928.0, a.kennzahlen[0].w, 0.0)
        assertNull(a.kennzahlen[0].v)
    }

    @Test
    fun segmentsDroppedWhenSumOutsideLimit() {
        // Group revenue 100000: the sum 70527 is only 70.5 %
        val a = QuartalsXbrl.evaluate(reportOf(drei, gesamt = 100_000L))!!
        assertTrue(a.segmente.isEmpty())
        // A single segment is not enough
        assertTrue(QuartalsXbrl.evaluate(reportOf(listOf(Triple("UnitedStates", 70_527L, 63_205L))))!!.segmente.isEmpty())
    }

    @Test
    fun noTenQOrNoDateGivesNull() {
        assertNull(QuartalsXbrl.evaluate(reportOf(drei).replace("10-Q", "10-K")))
        assertNull(QuartalsXbrl.evaluate(reportOf(drei).replace("2026-05-10</dei:DocumentPeriodEndDate>", "</dei:DocumentPeriodEndDate>")))
    }

    @Test
    fun labelsFromMemberAndUnit() {
        assertEquals("North America", QuartalsXbrl.name("NorthAmericaSegmentMember"))
        assertEquals("US Market", QuartalsXbrl.name("USMarketMember"))
        assertEquals("Warehouses", QuartalsXbrl.displayLabel("NumberOfStores", "cost:warehouse"))
        assertEquals("Restaurants", QuartalsXbrl.displayLabel("NumberOfRestaurants", "mcd:Restaurant"))
        assertEquals("Subscribers", QuartalsXbrl.displayLabel("NumberOfSubscribers", "xbrli:pure"))
    }

    @Test
    fun latestQuarterlyReportFromList() {
        val j = """{"filings":{"recent":{"form":["10-K","10-Q","10-Q","8-K"],"accessionNumber":["a1","a2","a3","a4"],
            "filingDate":["2026-10-07","2026-06-03","2026-03-11","2026-06-04"],"reportDate":["2026-08-30","2026-05-10","2026-02-15",""],"isXBRL":[1,1,1,0]}}}"""
        val b = QuartalsXbrl.latestPeriodicReport(j)
        assertNotNull(b)
        assertEquals("a2", b!!.acc)
        assertEquals("2026-05-10", b.stichtag)
    }
}
