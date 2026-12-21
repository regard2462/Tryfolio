package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Quarterly figures per segment and operating metrics from the XBRL instance of a 10-Q (market/QuartalsXbrl.kt), with a
// shortened instance modelled on a department store group (numbers in millions, summed by hand: 51434 + 9410 + 9683 = 70527).
class QuartalsXbrlTest {

    private fun kontext(id: String, von: String, bis: String, achsen: String = "") =
        "<context id=\"$id\"><entity><identifier scheme=\"x\">1</identifier>" +
            (if (achsen.isEmpty()) "" else "<segment>$achsen</segment>") + "</entity><period><startDate>$von</startDate><endDate>$bis</endDate></period></context>\n"

    private fun stichtag(id: String, tag: String, achsen: String = "") =
        "<context id=\"$id\"><entity><identifier scheme=\"x\">1</identifier>" +
            (if (achsen.isEmpty()) "" else "<segment>$achsen</segment>") + "</entity><period><instant>$tag</instant></period></context>\n"

    private fun glied(achse: String, g: String) = "<xbrldi:explicitMember dimension=\"$achse\">$g</xbrldi:explicitMember>"

    private val seg = "us-gaap:StatementBusinessSegmentsAxis"
    private val kons = glied("srt:ConsolidationItemsAxis", "us-gaap:OperatingSegmentsMember")

    private fun umsatz(ctx: String, w: Long) =
        "<us-gaap:RevenueFromContractWithCustomerExcludingAssessedTax contextRef=\"$ctx\" unitRef=\"usd\" decimals=\"-6\">$w</us-gaap:RevenueFromContractWithCustomerExcludingAssessedTax>\n"

    private fun bericht(segmente: List<Triple<String, Long, Long>>, gesamt: Long = 70_527L, mitLaeden: Boolean = true): String = buildString {
        append("<xbrl xmlns=\"http://www.xbrl.org/2003/instance\">\n")
        append("<dei:DocumentType contextRef=\"j\">10-Q</dei:DocumentType>\n<dei:DocumentPeriodEndDate contextRef=\"j\">2026-05-10</dei:DocumentPeriodEndDate>\n")
        append("<dei:DocumentFiscalPeriodFocus contextRef=\"j\">Q3</dei:DocumentFiscalPeriodFocus>\n<dei:DocumentFiscalYearFocus contextRef=\"j\">2026</dei:DocumentFiscalYearFocus>\n")
        append("<unit id=\"usd\"><measure>iso4217:USD</measure></unit>\n<unit id=\"warehouse\"><measure>cost:warehouse</measure></unit>\n<unit id=\"shares\"><measure>shares</measure></unit>\n")
        append(kontext("j", "2026-02-16", "2026-05-10"))
        append(kontext("v", "2025-02-17", "2025-05-11"))
        append(kontext("ytd", "2025-09-01", "2026-05-10"))
        append(stichtag("st", "2026-05-10"))
        append(umsatz("j", gesamt)); append(umsatz("v", 63_205L)); append(umsatz("ytd", 207_431L))
        segmente.forEachIndexed { i, (n, jetzt, vor) ->
            val a = glied(seg, "cost:${n}Member") + kons
            append(kontext("sj$i", "2026-02-16", "2026-05-10", a)); append(kontext("sv$i", "2025-02-17", "2025-05-11", a))
            append(umsatz("sj$i", jetzt)); append(umsatz("sv$i", vor))
        }
        if (mitLaeden) {
            append(stichtag("ladengeo", "2026-05-10", glied("srt:StatementGeographicalAxis", "country:US")))
            append("<us-gaap:NumberOfStores contextRef=\"st\" unitRef=\"warehouse\">928</us-gaap:NumberOfStores>\n")
            append("<us-gaap:NumberOfStores contextRef=\"ladengeo\" unitRef=\"warehouse\">637</us-gaap:NumberOfStores>\n")
            append("<us-gaap:NumberOfReportableSegments contextRef=\"st\" unitRef=\"warehouse\">3</us-gaap:NumberOfReportableSegments>\n")
            append("<us-gaap:CommonStockSharesOutstanding contextRef=\"st\" unitRef=\"shares\">443</us-gaap:CommonStockSharesOutstanding>\n")
        }
        append("</xbrl>")
    }

    private val drei = listOf(Triple("UnitedStates", 51_434L, 46_318L), Triple("Canada", 9_410L, 8_321L), Triple("OtherInternational", 9_683L, 8_566L))

    @Test
    fun segmenteMitVorjahrUndSumme() {
        val a = QuartalsXbrl.auswerten(bericht(drei))!!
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
    fun zaehlgroessenOhneAchseMitEigenerEinheit() {
        val a = QuartalsXbrl.auswerten(bericht(drei))!!
        // Only the number without axis (928), not that of the country (637); segment count and shares do not count
        assertEquals(1, a.kennzahlen.size)
        assertEquals("Warehouses", a.kennzahlen[0].n)
        assertEquals(928.0, a.kennzahlen[0].w, 0.0)
        assertNull(a.kennzahlen[0].v)
    }

    @Test
    fun summeAusserhalbDerGrenzeLaesstSegmenteWeg() {
        // Group revenue 100000: the sum 70527 is only 70.5 %
        val a = QuartalsXbrl.auswerten(bericht(drei, gesamt = 100_000L))!!
        assertTrue(a.segmente.isEmpty())
        // A single segment is not enough
        assertTrue(QuartalsXbrl.auswerten(bericht(listOf(Triple("UnitedStates", 70_527L, 63_205L))))!!.segmente.isEmpty())
    }

    @Test
    fun keinZehnQOderKeinStichtagGibtNull() {
        assertNull(QuartalsXbrl.auswerten(bericht(drei).replace("10-Q", "10-K")))
        assertNull(QuartalsXbrl.auswerten(bericht(drei).replace("2026-05-10</dei:DocumentPeriodEndDate>", "</dei:DocumentPeriodEndDate>")))
    }

    @Test
    fun bezeichnungenAusGliedUndEinheit() {
        assertEquals("North America", QuartalsXbrl.name("NorthAmericaSegmentMember"))
        assertEquals("US Market", QuartalsXbrl.name("USMarketMember"))
        assertEquals("Warehouses", QuartalsXbrl.bezeichnung("NumberOfStores", "cost:warehouse"))
        assertEquals("Restaurants", QuartalsXbrl.bezeichnung("NumberOfRestaurants", "mcd:Restaurant"))
        assertEquals("Subscribers", QuartalsXbrl.bezeichnung("NumberOfSubscribers", "xbrli:pure"))
    }

    @Test
    fun juengsterQuartalsberichtAusDerListe() {
        val j = """{"filings":{"recent":{"form":["10-K","10-Q","10-Q","8-K"],"accessionNumber":["a1","a2","a3","a4"],
            "filingDate":["2026-10-07","2026-06-03","2026-03-11","2026-06-04"],"reportDate":["2026-08-30","2026-05-10","2026-02-15",""],"isXBRL":[1,1,1,0]}}}"""
        val b = QuartalsXbrl.juengsterBericht(j)
        assertNotNull(b)
        assertEquals("a2", b!!.acc)
        assertEquals("2026-05-10", b.stichtag)
    }
}
