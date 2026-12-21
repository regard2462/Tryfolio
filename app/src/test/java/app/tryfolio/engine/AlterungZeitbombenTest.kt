package app.tryfolio.engine

import app.tryfolio.data.TaxState
import app.tryfolio.market.Behoerden
import app.tryfolio.market.RegierungOge
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// Time bombs in the code: government and president from data, tax values per year, ordinal numbers. After one, three and five
// years for all parts.
class AlterungZeitbombenTest {

    @After fun navigateBack() {
        RegierungOge.applyOfficeTerm(null)
        Steuerwerte.setTo(null)
        Uhr.advanceDays(0)
    }

    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }.readText(Charsets.UTF_8)
    private fun dayOf(s: String): Long = LocalDate.parse(s).toEpochDay() * 86_400_000L + 3_600_000L

    private fun ogeFixturePage(vararg eintraege: Pair<String, String>): String =
        """{"recordsFiltered":"${eintraege.size}","data":[""" + eintraege.joinToString(",") { (name, tag) ->
            """{"type":"<a href='https://x.gov/${name.take(3)}.pdf'>Transaction</a>","name":"$name","docDate":"${tag}T00:00:00","agency":"A","title":"T"}"""
        } + "]}"

    // ------------------------------------------------------------ Government from data

    @Test fun officeFileMatchesBundled() {
        val a = RegierungOge.parseOfficeTerm(asset(RegierungOge.AMT_DATEI))
        assertNotNull(a)
        assertEquals(RegierungOge.Amt(), a)
    }

    @Test fun officeParsingValidatesFormat() {
        assertNull(RegierungOge.parseOfficeTerm("kein json"))
        assertNull(RegierungOge.parseOfficeTerm("""{"seit":"gestern"}"""))
        assertNull(RegierungOge.parseOfficeTerm("""{"seit":"2029-01-20","nachname":"Muster(.*)"}"""))
        assertNull(RegierungOge.parseOfficeTerm("""{"seit":"2029-01-20","nachname":""}"""))
        assertNotNull(RegierungOge.parseOfficeTerm("""{"seit":"2029-01-20","bis":"","nachname":"Muster","vorname":"Max","praesidentId":"muster","vizeId":"beispiel","vize":"Beispiel","neuesFeld":1}"""))
    }

    @Test fun ogeFilterFromData() {
        val seite = ogeFixturePage("Trump, Donald J" to "2027-03-02", "Kupor, Scott A" to "2027-03-03", "Neu, Nora" to "2029-03-04", "Alt, Alex" to "2024-12-01")
        // Current term: the president and everything before the start of office are missing
        val jetzt = RegierungOge.parseOgeList(seite).second.map { it.name }
        assertEquals(listOf("Kupor, Scott A", "Neu, Nora"), jetzt)
        // Change of office January 2029: new president, new start, no fixed name
        RegierungOge.applyOfficeTerm(RegierungOge.Amt(seit = "2029-01-20", bis = "2033-01-20", praesidentId = "neu", nachname = "Neu", vorname = "Nora", vizeId = "v", vize = "Vize"))
        val danach = RegierungOge.parseOgeList(seite).second.map { it.name }
        assertEquals(emptyList<String>(), danach)
        val seite2 = ogeFixturePage("Trump, Donald J" to "2029-03-02", "Neu, Nora" to "2029-03-03", "Kupor, Scott A" to "2029-03-04")
        assertEquals(listOf("Trump, Donald J", "Kupor, Scott A"), RegierungOge.parseOgeList(seite2).second.map { it.name })
    }

    @Test fun wealthYearsFromStartOfOffice() {
        assertEquals("Annual (2025)</a>", RegierungOge.findOgeAssetReports(2026).first())
        assertEquals(listOf("Annual (2025)</a>", "Annual (2026)</a>", "Annual (2027)</a>", "Nominee 278</a>", "Termination</a>"), RegierungOge.findOgeAssetReports(2026))
        RegierungOge.applyOfficeTerm(RegierungOge.Amt(seit = "2029-01-20"))
        assertEquals(listOf("Annual (2029)</a>", "Annual (2030)</a>", "Annual (2031)</a>", "Annual (2032)</a>", "Nominee 278</a>", "Termination</a>"), RegierungOge.findOgeAssetReports(2031))
        // Year before the start of office: no backwards loop
        assertEquals(listOf("Annual (2029)</a>", "Annual (2030)</a>", "Nominee 278</a>", "Termination</a>"), RegierungOge.findOgeAssetReports(2027))
    }

    @Test fun whiteHouseWithoutPresidentFromData() {
        val html = """<a href="/x/Borg-Jared-Periodic-Transaction-Report-05.08.25.pdf">a</a>
            <a href="/x/Trump-Donald-Periodic-Transaction-Report-05.08.25.pdf">b</a>
            <a href="/x/Neu-Nora-Periodic-Transaction-Report-05.08.29.pdf">c</a>"""
        assertEquals(listOf("Borg, Jared", "Neu, Nora"), RegierungOge.parseWhiteHouseFilings(html).map { it.name })
        RegierungOge.applyOfficeTerm(RegierungOge.Amt(seit = "2029-01-20", nachname = "Neu", vorname = "Nora", vize = "Vize"))
        assertEquals(listOf("Borg, Jared", "Trump, Donald"), RegierungOge.parseWhiteHouseFilings(html).map { it.name })
    }

    @Test fun officeIsOverAfterEnd() {
        val a = RegierungOge.Amt()
        assertFalse(a.isOver("2028-12-31"))
        assertTrue(a.isOver("2029-01-20"))
        assertFalse(RegierungOge.Amt(bis = "").isOver("2040-01-01"))
    }

    // ------------------------------------------------------------ Ordinal numbers

    @Test fun congressLinksAfterOneThreeAndFiveYears() {
        listOf(1, 3, 5).forEach { j ->
            Uhr.advanceDays(365L * j)
            val jahr = Uhr.heute().year
            val url = Behoerden.billUrl("H.R. 1", jahr)!!
            assertTrue(url, url.contains("-congress/house-bill/1"))
            assertEquals(Behoerden.ordinal(Behoerden.congressNumber(jahr)) + "-congress", url.substringAfter("/bill/").substringBefore("/"))
        }
        assertEquals(119, Behoerden.congressNumber(2026))
        assertEquals(121, Behoerden.congressNumber(2029))
        assertEquals(124, Behoerden.congressNumber(2035))
    }

    // ------------------------------------------------------------ Tax values

    @Test fun taxValuesFileMatchesBundled() {
        val d = Steuerwerte.readFrom(asset(Steuerwerte.DATEI))
        assertNotNull(d)
        assertEquals(Steuerwerte.EINGEBAUT.jahre, d!!.jahre)
    }

    @Test fun valuesForYearsWithoutEntry() {
        assertEquals(0.26375, Steuerwerte.forItem(2026).satz, 1e-12)
        assertFalse(Steuerwerte.isEstimated(2026))
        assertTrue(Steuerwerte.isEstimated(2029))
        assertEquals(Steuerwerte.forItem(2026), Steuerwerte.forItem(2029))
        assertEquals(2.55, Steuerwerte.forItem(2023).basiszins!!, 0.0)
        // Before the oldest entry the oldest applies
        assertEquals(Steuerwerte.forItem(2023), Steuerwerte.forItem(2010))
        assertEquals(2026, Steuerwerte.latestCommonYear())
    }

    @Test fun taxValuesFromRemoteFile() {
        val neu = Steuerwerte.readFrom("""{"v":1,"stand":"2028-01-01","jahre":{"2026":{"pauschbetrag":1000,"pauschbetragPaar":2000},"2028":{"pauschbetrag":1500,"pauschbetragPaar":3000,"abgeltung":26.0,"soli":0.0,"basiszins":2.0},"neuesFeld":1}}""")
        assertNull(neu)
        val d = Steuerwerte.readFrom("""{"v":1,"stand":"2028-01-01","jahre":{"2026":{"pauschbetrag":1000,"pauschbetragPaar":2000},"2028":{"pauschbetrag":1500,"pauschbetragPaar":3000,"abgeltung":26.0,"soli":0.0,"basiszins":2.0,"neu":1}}}""")!!
        Steuerwerte.setTo(d)
        assertEquals(0.26, Steuerwerte.forItem(2028).satz, 1e-12)
        // 2027 has no entry: 2026 applies; for 2029, 2028 applies
        assertEquals(1000.0, Steuerwerte.forItem(2027).pauschbetrag, 0.0)
        assertEquals(1500.0, Steuerwerte.forItem(2029).pauschbetrag, 0.0)
        // The tax in 2028: 5,000 income, allowance 1,500 (order 3,000, capped at 3,000 for couples, used up to 3,000)
        val r = Tax.apply(TaxState(2028), 5_000.0, Tax.Kind.GENERAL, 3_000.0, dayOf("2028-06-01"))
        assertEquals(Tax.taxOf(2_000.0, Steuerwerte.forItem(2028)), r.tax, 1e-9)
        assertEquals(520.0, r.tax, 1e-9)
    }

    @Test fun brokenTaxFileIsNull() {
        assertNull(Steuerwerte.readFrom("kein json"))
        assertNull(Steuerwerte.readFrom("""{"v":1,"jahre":{}}"""))
        assertNull(Steuerwerte.readFrom("""{"v":1,"jahre":{"zwanzig":{}}}"""))
        assertNull(Steuerwerte.readFrom("""{"v":1,"jahre":{"2026":{"abgeltung":250.0}}}"""))
    }

    @Test fun taxComputesAfterOneThreeAndFiveYears() {
        listOf(1, 3, 5).forEach { j ->
            Uhr.advanceDays(365L * j)
            val jahr = Uhr.heute().year
            val r = Tax.apply(TaxState(jahr), 2_000.0, Tax.Kind.STOCK, 1_000.0, Uhr.nowValue())
            // With the values of the latest known year: 1,000 tax-free, 1,000 at 26.375 %
            assertEquals(263.75, r.tax, 1e-9)
            assertTrue(Steuerwerte.isEstimated(jahr))
            assertEquals(0.26375, Tax.RATE, 1e-12)
        }
    }
}
