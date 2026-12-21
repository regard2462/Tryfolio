package app.tryfolio.market

import app.tryfolio.market.SecBericht.Posten
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream
import java.time.LocalDate

// Revenue by segment, region and major customer from the XBRL instance of an annual report. The files under
// src/test/resources/sec are excerpts of real reports (only contexts and facts on revenue and concentration).
class Fassung074SecBerichtTest {
    private fun text(name: String): String = javaClass.classLoader!!.getResourceAsStream("sec/$name.xml")!!.readBytes().decodeToString()

    private fun evaluate(xml: String): SecBericht.Auswertung {
        val roh = Xbrl.readFrom(xml.byteInputStream(), SecBericht.MAX_BYTES)
        return Xbrl.evaluate(roh)!!
    }

    private fun readFrom(name: String) = evaluate(text(name))

    private fun namesOf(l: List<Posten>) = l.map { it.n }

    @Test(timeout = 20_000)
    fun nvidiaSegmentsAndRegions() {
        val b = readFrom("nvidia")
        assertEquals("10-K", b.form)
        assertEquals("2026-01-25", b.stichtag)
        assertEquals(2026, b.jahr)
        assertEquals(215_938_000_000.0, b.gesamt, 1.0)
        assertEquals(0, b.segmenteStatus)
        assertEquals(listOf("Compute And Networking", "Graphics"), namesOf(b.segmente))
        assertEquals(193_479.0 / 215_938.0, b.segmente[0].w, 1e-6)
        assertEquals(1.0, b.segmente.sumOf { it.w }, 1e-9)
        assertEquals(0, b.regionenStatus)
        assertEquals(listOf("US", "TW", "China Including Hong Kong", "Other Countries"), namesOf(b.regionen))
        // Countries carry their code, collective members their name
        assertEquals(3, b.regionen[0].k)
        assertEquals("US", b.regionen[0].l)
        assertEquals(0, b.regionen[2].k)
        assertEquals(149_617.0 / 215_938.0, b.regionen[0].w, 1e-6)
        // Customers with a share of receivables or only of one segment do not count
        assertTrue(b.kunden.isEmpty())
    }

    @Test(timeout = 20_000)
    fun appleSegmentsWithoutReconciliation() {
        val b = readFrom("apple")
        assertEquals(listOf("Americas", "Europe", "Greater China", "Rest Of Asia Pacific", "Japan"), namesOf(b.segmente))
        assertEquals(1.0, b.segmente.sumOf { it.w }, 1e-9)
        assertEquals(listOf("Other Countries", "US", "CN"), namesOf(b.regionen))
        assertEquals("CN", b.regionen[2].l)
        // Products (other axis) and the contribution of headquarters without revenue do not appear
        assertTrue(b.segmente.none { it.n.contains("Corporate") || it.n.contains("Product") })
    }

    @Test(timeout = 20_000)
    fun microsoftRegionWithNonUs() {
        val b = readFrom("microsoft")
        assertEquals(listOf("Productivity And Business Processes", "Intelligent Cloud", "More Personal Computing"), namesOf(b.segmente))
        assertEquals(listOf(3, 5), b.regionen.map { it.k })
        assertEquals(170_794.0 / (170_794.0 + 161_045.0), b.regionen[0].w, 1e-6)
    }

    @Test(timeout = 20_000)
    fun exxonSumsSegmentAndRegionAcrossCrossItems() {
        val b = readFrom("exxon")
        // Segments are only per region; the sum runs over the regions, eliminations per segment are deducted
        assertEquals(listOf("Energy Products", "Upstream", "Chemical Products", "Specialty Products"), namesOf(b.segmente))
        val seg = 245_750.0 + 44_745.0 + 22_881.0 + 17_828.0
        assertEquals(245_750.0 / seg, b.segmente[0].w, 1e-6)
        assertEquals(listOf(5, 3), b.regionen.map { it.k })
        assertEquals(192_773.0 / (192_773.0 + 138_431.0), b.regionen[0].w, 1e-6)
        assertEquals(0, b.segmenteStatus)
        assertEquals(0, b.regionenStatus)
    }

    @Test(timeout = 20_000)
    fun sapIfrsWithoutDoubleCountingParentTerms() {
        val b = readFrom("sap")
        assertEquals("20-F", b.form)
        assertEquals(36_800_000_000.0, b.gesamt, 1.0)
        // Europe/Middle East/Africa, Americas and Asia/Pacific are sums of their parts and are missing
        assertEquals(6, b.regionen.size)
        assertEquals(1.0, b.regionen.sumOf { it.w }, 1e-9)
        assertTrue(b.regionen.any { it.k == 4 })
        assertTrue(b.regionen.none { it.n == "Europe Middle East And Africa" || it.n == "Americas" || it.n == "Asia Pacific" })
        assertEquals("US", b.regionen[0].l)
        // Segments carry a further axis there and are not unambiguously readable: the group is missing
        assertEquals(2, b.segmenteStatus)
        assertTrue(b.segmente.isEmpty())
    }

    @Test(timeout = 20_000)
    fun asmlCustomerGroupAndSmallRegions() {
        val b = readFrom("asml")
        assertEquals(9, b.regionen.size)
        assertEquals("CN", b.regionen[0].l)
        assertEquals(1, b.kunden.size)
        val k = b.kunden[0]
        assertEquals(2, k.k)
        assertEquals("4", k.nr)
        assertEquals(0.612, k.w, 1e-9)
    }

    @Test(timeout = 20_000)
    fun supermicroCustomerFromRevenueShare() {
        val b = readFrom("supermicro")
        assertEquals(listOf("US", "Asia", "Europe", "Other Countries"), namesOf(b.regionen))
        assertEquals(1, b.kunden.size)
        assertEquals(1, b.kunden[0].k)
        assertEquals("1", b.kunden[0].nr)
        assertEquals(0.281, b.kunden[0].w, 1e-9)
        assertEquals(2, b.segmenteStatus)
    }

    @Test(timeout = 20_000)
    fun majorCustomersOnlyRevenueBasedInLatestYear() {
        val b = readFrom("grosskunden")
        // A (revenue), B (contract revenue); C refers to receivables, D only to one segment, E to the previous year
        assertEquals(2, b.kunden.size)
        assertEquals(listOf(1, 1), b.kunden.map { it.k })
        assertEquals(listOf("A", "B"), b.kunden.map { it.nr })
        assertEquals(0.22, b.kunden[0].w, 1e-9)
        assertEquals(0.14, b.kunden[1].w, 1e-9)
        assertEquals(2, b.segmenteStatus)
        assertEquals(2, b.regionenStatus)
    }

    @Test(timeout = 20_000)
    fun onlyLatestFullYearPeriodCounts() {
        val vorjahr = """
            <context id="c-alt"><entity><identifier scheme="http://www.sec.gov/CIK">0001045810</identifier><segment><xbrldi:explicitMember dimension="srt:StatementGeographicalAxis">country:US</xbrldi:explicitMember></segment></entity><period><startDate>2024-01-29</startDate><endDate>2025-01-26</endDate></period></context>
            <context id="c-quartal"><entity><identifier scheme="http://www.sec.gov/CIK">0001045810</identifier><segment><xbrldi:explicitMember dimension="srt:StatementGeographicalAxis">country:TW</xbrldi:explicitMember></segment></entity><period><startDate>2025-10-27</startDate><endDate>2026-01-25</endDate></period></context>
            <us-gaap:Revenues contextRef="c-alt" unitRef="usd" decimals="-6">1</us-gaap:Revenues>
            <us-gaap:Revenues contextRef="c-quartal" unitRef="usd" decimals="-6">99000000000</us-gaap:Revenues>
        </xbrl>
        """.trimIndent()
        val xml = text("nvidia").replace("</xbrl>", vorjahr)
        val b = evaluate(xml)
        assertEquals(listOf("US", "TW", "China Including Hong Kong", "Other Countries"), namesOf(b.regionen))
        assertEquals(149_617.0 / 215_938.0, b.regionen[0].w, 1e-6)
    }

    private fun headerOf(dei: String = "2025-12-31") = """
        <xbrli:xbrl xmlns:xbrli="http://www.xbrl.org/2003/instance" xmlns:us-gaap="http://fasb.org/us-gaap/2025" xmlns:dei="http://xbrl.sec.gov/dei/2025" xmlns:xbrldi="http://xbrl.org/2006/xbrldi" xmlns:x="http://example.com/x">
        <dei:DocumentPeriodEndDate>$dei</dei:DocumentPeriodEndDate>
        <xbrli:context id="g"><xbrli:entity><xbrli:identifier scheme="s">1</xbrli:identifier></xbrli:entity><xbrli:period><xbrli:startDate>2025-01-01</xbrli:startDate><xbrli:endDate>2025-12-31</xbrli:endDate></xbrli:period></xbrli:context>
        <us-gaap:Revenues contextRef="g" unitRef="usd">1000</us-gaap:Revenues>
    """.trimIndent()

    private fun segmentInsight(id: String, glied: String, wert: String, achse: String = "us-gaap:StatementBusinessSegmentsAxis") =
        """<xbrli:context id="$id"><xbrli:entity><xbrli:identifier scheme="s">1</xbrli:identifier><xbrli:segment><xbrldi:explicitMember dimension="$achse">$glied</xbrldi:explicitMember></xbrli:segment></xbrli:entity><xbrli:period><xbrli:startDate>2025-01-01</xbrli:startDate><xbrli:endDate>2025-12-31</xbrli:endDate></xbrli:period></xbrli:context>
        <us-gaap:Revenues contextRef="$id" unitRef="usd">$wert</us-gaap:Revenues>"""

    @Test(timeout = 20_000)
    fun eliminationsAndCorporateWithoutRevenueDropped() {
        val xml = headerOf() + segmentInsight("a", "x:AlphaSegmentMember", "600") + segmentInsight("b", "x:BetaMember", "400") +
            segmentInsight("e", "x:IntersegmentEliminationsMember", "-150") + segmentInsight("z", "x:CorporateAndOtherMember", "0") +
            segmentInsight("r", "x:ReconcilingItemsMember", "20") + segmentInsight("s", "x:AllOtherMember", "50") + "</xbrli:xbrl>"
        val b = evaluate(xml)
        assertEquals(listOf("Alpha", "Beta", "All Other"), namesOf(b.segmente))
        assertEquals(600.0 / 1050.0, b.segmente[0].w, 1e-9)
        assertEquals(0, b.segmenteStatus)
    }

    @Test(timeout = 20_000)
    fun sumOutside90To110PercentIsAmbiguous() {
        val zuWenig = headerOf() + segmentInsight("a", "x:AlphaMember", "300") + segmentInsight("b", "x:BetaMember", "200") + "</xbrli:xbrl>"
        assertEquals(1, evaluate(zuWenig).segmenteStatus)
        assertTrue(evaluate(zuWenig).segmente.isEmpty())
        val knapp = headerOf() + segmentInsight("a", "x:AlphaMember", "500") + segmentInsight("b", "x:BetaMember", "420") + "</xbrli:xbrl>"
        assertEquals(0, evaluate(knapp).segmenteStatus)
        val doppelt = headerOf() + segmentInsight("a", "x:AlphaMember", "900") + segmentInsight("b", "x:BetaMember", "900") + "</xbrli:xbrl>"
        assertEquals(1, evaluate(doppelt).segmenteStatus)
    }

    @Test(timeout = 20_000)
    fun missingAxesReportNotReportedAndNoCustomers() {
        val b = evaluate(headerOf() + "</xbrli:xbrl>")
        assertEquals(2, b.segmenteStatus)
        assertEquals(2, b.regionenStatus)
        assertTrue(b.kunden.isEmpty())
        assertEquals(1000.0, b.gesamt, 1e-9)
        assertEquals(2025, b.jahr)
    }

    @Test(timeout = 20_000)
    fun noEvaluationWithoutTotalRevenueOrDate() {
        val ohneUmsatz = """<xbrl><dei:DocumentPeriodEndDate>2025-12-31</dei:DocumentPeriodEndDate></xbrl>"""
        assertNull(Xbrl.evaluate(Xbrl.readFrom(ohneUmsatz.byteInputStream(), 1_000_000)))
    }

    @Test(timeout = 20_000)
    fun sizeLimitStopsReading() {
        val endlos = object : InputStream() {
            override fun read(): Int = 'a'.code
            override fun read(b: ByteArray, off: Int, len: Int): Int { java.util.Arrays.fill(b, off, off + len, 'a'.code.toByte()); return len }
        }
        var ausnahme = false
        try { Xbrl.readFrom(endlos, 100_000) } catch (_: Xbrl.ZuGross) { ausnahme = true }
        assertTrue(ausnahme)
        assertTrue(Xbrl.readWithLimit(endlos, 100_000) is Xbrl.Gelesen.Gross)
        assertTrue(Xbrl.readWithLimit(text("nvidia").byteInputStream(), SecBericht.MAX_BYTES) is Xbrl.Gelesen.Ok)
    }

    @Test(timeout = 20_000)
    fun labelsFromMemberNames() {
        assertEquals("Productivity And Business Processes", Xbrl.wordList("ProductivityAndBusinessProcesses"))
        assertEquals("US Sales", Xbrl.wordList("USSales"))
        assertEquals("Segment2", Xbrl.wordList("Segment2"))
    }

    @Test(timeout = 20_000)
    fun daysSince1970() {
        assertEquals(0L, Xbrl.daysOf("1970-01-01"))
        assertEquals(LocalDate.of(2026, 11, 10).toEpochDay(), Xbrl.daysOf("2026-11-10"))
        assertEquals(LocalDate.of(2024, 2, 29).toEpochDay(), Xbrl.daysOf("2024-02-29"))
        assertEquals(-1L, Xbrl.daysOf("kein Datum"))
    }

    // ------------------------------------------------------------ Ticker, submissions, index

    private val kuerzelListe = """{"0":{"cik_str":1045810,"ticker":"NVDA","title":"NVIDIA CORP"},"1":{"cik_str":1000184,"ticker":"SAP","title":"SAP SE"},
        "2":{"cik_str":937966,"ticker":"ASML","title":"ASML HOLDING NV"},"3":{"cik_str":1067983,"ticker":"BRK-B","title":"BERKSHIRE HATHAWAY INC"},
        "4":{"cik_str":10,"ticker":"ALV","title":"AUTOLIV INC"},"5":{"cik_str":77,"ticker":"TM","title":"TOYOTA MOTOR CORP/ADR"}}"""

    @Test(timeout = 20_000)
    fun tickerToCik() {
        assertEquals("1045810", SecBericht.cikFromList(kuerzelListe, "NVDA"))
        assertEquals("1067983", SecBericht.cikFromList(kuerzelListe, "BRK.B"))
        // Exchange suffix: base ticker only with matching name
        assertEquals("1000184", SecBericht.cikFromList(kuerzelListe, "SAP.DE", "SAP"))
        assertEquals("937966", SecBericht.cikFromList(kuerzelListe, "ASML.AS", "ASML"))
        assertNull(SecBericht.cikFromList(kuerzelListe, "ALV.DE", "Allianz"))
        assertNull(SecBericht.cikFromList(kuerzelListe, "ALV.DE"))
        // Without ticker the full name decides
        assertEquals("77", SecBericht.cikFromList(kuerzelListe, "7203.T", "Toyota Motor"))
        assertNull(SecBericht.cikFromList("kein json", "NVDA"))
    }

    private val einreichungen = """{"filings":{"recent":{
        "form":["8-K","10-K/A","10-K","10-Q","10-K"],
        "accessionNumber":["0001-26-000005","0001-26-000004","0001-26-000003","0001-26-000002","0001-25-000001"],
        "filingDate":["2026-08-01","2026-04-01","2026-02-25","2025-11-01","2025-02-26"],
        "reportDate":["","2025-12-31","2025-12-31","2025-09-30","2024-12-31"],
        "isXBRL":[0,1,1,1,1]}}}"""

    @Test(timeout = 20_000)
    fun latestAnnualReportWithoutAmendments() {
        val j = SecBericht.latestAnnualReport(einreichungen)!!
        assertEquals("0001-26-000003", j.acc)
        assertEquals("10-K", j.form)
        assertEquals("2026-02-25", j.eingang)
        assertNull(SecBericht.latestAnnualReport("""{"filings":{"recent":{"form":["8-K"],"accessionNumber":["x"],"filingDate":["2026-01-01"]}}}"""))
        assertNull(SecBericht.latestAnnualReport("kein json"))
        val zwanzigF = """{"filings":{"recent":{"form":["20-F"],"accessionNumber":["0002-26-000001"],"filingDate":["2026-02-26"],"reportDate":["2025-12-31"],"isXBRL":[1]}}}"""
        assertEquals("20-F", SecBericht.latestAnnualReport(zwanzigF)!!.form)
    }

    @Test(timeout = 20_000)
    fun instanceFileInFilingFolder() {
        val inline = """{"directory":{"item":[{"name":"FilingSummary.xml","size":"52270"},{"name":"nvda-20260125_cal.xml","size":"139207"},
            {"name":"nvda-20260125_htm.xml","size":"1685733"},{"name":"nvda-20260125_lab.xml","size":"903401"}]}}"""
        val i = SecBericht.instanceFile(inline)!!
        assertEquals("nvda-20260125_htm.xml", i.datei)
        assertEquals(1_685_733L, i.groesse)
        val alt = """{"directory":{"item":[{"name":"FilingSummary.xml","size":"1"},{"name":"abc-20190928_pre.xml","size":"900"},{"name":"abc-20190928.xml","size":"500"},{"name":"R1.xml","size":"2000"}]}}"""
        assertEquals("abc-20190928.xml", SecBericht.instanceFile(alt)!!.datei)
        assertNull(SecBericht.instanceFile("""{"directory":{"item":[{"name":"FilingSummary.xml","size":"1"}]}}"""))
        assertNotNull(SecBericht.filingArchiveUrl("1045810", "0001045810-26-000021", "x.xml"))
    }

    @Test(timeout = 20_000)
    fun storageFormatRoundTrip() {
        val b = readFrom("asml")
        val e = SecBericht.Eintrag(1L, "937966", "0000937966-26-000001", SecBericht.Status.OK.ordinal, b, "2026-02-25")
        val text = SecBericht.writeOut(SecBericht.Datei(mapOf("ASML" to e)))
        val zurueck = SecBericht.readFrom(text)!!.werte.getValue("ASML")
        assertEquals(b.regionen.size, zurueck.bericht!!.regionen.size)
        assertEquals(0.612, zurueck.bericht!!.kunden[0].w, 1e-9)
        assertEquals("4", zurueck.bericht!!.kunden[0].nr)
        assertNull(SecBericht.readFrom("kein json"))
    }
}
