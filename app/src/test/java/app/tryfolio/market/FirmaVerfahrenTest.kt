package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Matching via the company name and reading the SEC lists and ECHO responses (self-worded excerpts).
class FirmaVerfahrenTest {

    @Test fun partyMatchesOnlyWithUniqueName() {
        assertTrue(Verfahren.fitsTo("Goldman Sachs Group, Inc.", "Goldman Sachs & Co. LLC"))
        assertTrue(Verfahren.fitsTo("Goldman Sachs Group, Inc.", "Goldman Sachs Asset Management, L.P."))
        assertTrue(Verfahren.fitsTo("Visa Inc.", "Visa Inc."))
        assertTrue(Verfahren.fitsTo("Visa Inc.", "Visa USA Inc."))
        assertFalse(Verfahren.fitsTo("Visa Inc.", "Visalia Dairy LLC"))
        assertFalse(Verfahren.fitsTo("Visa Inc.", "Visa Consulting Partners Mexico"))
        assertFalse(Verfahren.fitsTo("Apple Inc.", "Apple Valley Foods"))
        assertFalse(Verfahren.fitsTo("Target Corporation", "Target Corporation"))
        assertFalse(Verfahren.fitsTo("Goldman Sachs Group, Inc.", "Sachs Goldman Trading"))
    }

    @Test fun facilityInEnvironmentalRegistry() {
        assertTrue(Verfahren.facilityMatches("Exxon Mobil Corp", "EXXONMOBIL BAYTOWN REFINERY"))
        assertTrue(Verfahren.facilityMatches("Exxon Mobil Corp", "EXXON MOBIL PORT ALLEN LUBRICANTS PLANT"))
        assertFalse(Verfahren.facilityMatches("Exxon Mobil Corp", "7-ELEVEN 34648"))
        assertFalse(Verfahren.facilityMatches("Exxon Mobil Corp", "EXXONMOBILITY SERVICES"))
        assertFalse(Verfahren.facilityMatches("Apple Inc.", "APPLE STORE"))
        assertFalse(Verfahren.facilityMatches("Target Corp", "TARGET STORE T-0123"))
    }

    private val html = """
        <table><thead><tr><th>Date</th><th>Respondents</th></tr></thead><tbody>
        <tr><td headers="a" class="x"><time datetime="2024-09-25T19:43:26Z" class="datetime">Sept. 25, 2024</time></td><td headers="b"><div class='release-view__respondents'><a href='https://www.sec.gov/files/litigation/admin/2024/34-1.pdf'>The Goldman Sachs Group, Inc.</a></div><div>Release No. 34-1</div></td></tr>
        <tr><td><time datetime="2012-01-10T10:00:00Z" class="datetime">Jan. 10, 2012</time></td><td><div class='release-view__respondents'><a href='/enforcement-litigation/litigation-releases/lr-1'>Goldman Sachs &amp; Co. LLC and Beispiel Person</a></div></td></tr>
        <tr><td><time datetime="2023-05-01T10:00:00Z" class="datetime">May 1, 2023</time></td><td><div class='release-view__respondents'><a href='/enforcement-litigation/litigation-releases/lr-2'>Fabrice Beispiel and Goldman Sachs</a></div></td></tr>
        <tr><td><time datetime="2023-06-01T10:00:00Z" class="datetime">June 1, 2023</time></td><td><div class='release-view__respondents'><a href='/enforcement-litigation/litigation-releases/lr-3'>Sachs Dairy</a></div></td></tr>
        </tbody></table>"""

    @Test fun secProceedingsList() {
        val z = Verfahren.parseSecRows(html)
        assertEquals(4, z.size)
        assertEquals("https://www.sec.gov/enforcement-litigation/litigation-releases/lr-1", z[1].adresse)
        assertEquals("Goldman Sachs & Co. LLC and Beispiel Person", z[1].name)
        val e = Verfahren.secEntries(Verfahren.Art.SEC_VERFAHREN, "Goldman Sachs Group, Inc.", z, 2016)
        // The filing of 2012 lies before the cut-off year, "Sachs Dairy" does not belong to the company
        assertEquals(listOf(2024, 2023), e.map { it.jahr })
        assertEquals("SEC", e[0].stelle)
        assertEquals("https://www.sec.gov/files/litigation/admin/2024/34-1.pdf", e[0].link)
    }

    @Test fun secSearchEncodesTheName() {
        assertEquals("https://www.sec.gov/enforcement-litigation/litigation-releases?populate=Goldman+Sachs", Verfahren.secSearchUrl(Verfahren.SEC_URTEILE, "Goldman Sachs Group, Inc."))
    }

    private val kennung = """{"Results":{"Message":"Success","QueryRows":"904","QueryID":"46"}}"""
    private val fehler = """{"Results":{"Error":{"ErrorMessage":"Rows Returned would be 313712. Queryset Limit would be exceeded"}}}"""
    private val anlagen = """{"Results":{"Message":"Working","Facilities":[
        {"FacName":"EXXONMOBIL BAYTOWN REFINERY","FacCity":"BAYTOWN","FacState":"TX","FacTotalPenalties":"${'$'}2,500,000","FacPenaltyCount":"2","FacDateLastPenalty":"11/06/2024","DfrUrl":"https://echo.epa.gov/detailed-facility-report?fid = 1100"},
        {"FacName":"EXXON MOBIL BULK TERMINAL","FacCity":"SAN FRANCISCO","FacState":"CA","FacTotalPenalties":"${'$'}0","FacPenaltyCount":null,"FacDateLastPenalty":null,"DfrUrl":"x"},
        {"FacName":"7-ELEVEN 34648","FacCity":"FORT WORTH","FacState":"TX","FacTotalPenalties":"${'$'}9,000","FacPenaltyCount":"1","FacDateLastPenalty":"01/02/2024","DfrUrl":"y"},
        {"FacName":"EXXONMOBIL BAYTOWN REFINERY","FacCity":"BAYTOWN","FacState":"TX","FacTotalPenalties":"${'$'}2,500,000","FacPenaltyCount":"2","FacDateLastPenalty":"11/06/2024","DfrUrl":"z"}
        ]}}"""

    @Test fun echoResponses() {
        assertEquals("46" to 904, Verfahren.parseEchoQueryId(kennung))
        assertNull(Verfahren.parseEchoQueryId(fehler))
        val a = Verfahren.parseEchoFacilities(anlagen)
        assertEquals(4, a.size)
        assertEquals(2_500_000.0, a[0].betrag, 0.0)
        assertEquals("https://echo.epa.gov/detailed-facility-report?fid=1100", a[0].adresse)
        val e = Verfahren.echoEntries("Exxon Mobil Corp", a)
        // only the facility with penalty and matching name, the second spelling of the same facility is dropped
        assertEquals(1, e.size)
        assertEquals("EPA, TX", e[0].stelle)
        assertEquals(2024, e[0].jahr)
        assertEquals(2_500_000.0, e[0].betrag!!, 0.0)
    }

    @Test fun echoSearchTerms() {
        assertEquals(listOf("Exxon Mobil", "ExxonMobil"), Verfahren.echoSearchTerms("Exxon Mobil Corp"))
        assertEquals(listOf("Visa"), Verfahren.echoSearchTerms("Visa Inc."))
    }

    @Test fun resultSortedByAmountThenYear() {
        val e = Verfahren.Ergebnis(
            listOf(
                Verfahren.Eintrag(Verfahren.Art.BERICHT, "Alt", "", 2019, null, ""),
                Verfahren.Eintrag(Verfahren.Art.UMWELT, "Klein", "EPA", 2021, 1_000.0, ""),
                Verfahren.Eintrag(Verfahren.Art.BERICHT, "Neu", "", 2024, null, ""),
                Verfahren.Eintrag(Verfahren.Art.UMWELT, "Gross", "EPA", 2020, 5_000_000.0, ""),
            ),
            null, null, null,
        )
        assertEquals(listOf("Gross", "Klein", "Neu", "Alt"), e.sortiert.map { it.titel })
        assertFalse(e.leer)
        assertTrue(Verfahren.Ergebnis(emptyList(), null, null, null).leer)
    }
}
