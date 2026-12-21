package app.tryfolio.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Company list of the Damodaran sectors (0.86): reading, app tickers, highlighting of the shown stock, matching the number on the
// card with the list. Excerpts invented; the test of the shipped files checks that number and list per sector fit.
class Fassung0112BranchenFirmenTest {

    private val ausschnitt = """
        {"stand":"2026-12-01","schema":1,"ausgabe":"2026-01-08","jahr":2025,
         "b":{
          "Handel Beispiel":[["Alpha Markt, Inc.","NasdaqGS:ALPH"],["Beta Laden Corp.","OTCPK:BETA"],["Gamma Kette","NYSE:GAM.B"],
                              ["Delta Nordland Ltd.","TSXV:DLT"],["Epsilon Pleite Inc.","OTCPK:EPS.Q"],["Zeta ohne Kuerzel",""]],
          "Software Beispiel":[["Eta Systeme AG","NYSE:ETA"]]}}
    """.trimIndent()

    private val datei = DamodaranFirmen.readFrom(ausschnitt)!!

    @Test fun parsingSplitsExchangeAndTickerAndKeepsOrder() {
        val h = DamodaranFirmen.companiesOf(datei, "Handel Beispiel")
        assertEquals(6, h.size)
        assertEquals("Alpha Markt, Inc.", h[0].name)
        assertEquals("NasdaqGS", h[0].boerse)
        assertEquals("ALPH", h[0].kuerzel)
        assertEquals("", h[5].boerse)
        assertEquals(2025, datei.jahr)
        assertEquals("2026-01-08", datei.ausgabe)
        assertTrue(DamodaranFirmen.companiesOf(datei, "Unbekannt").isEmpty())
    }

    @Test fun appTickerOnlyForUsExchanges() {
        val h = DamodaranFirmen.companiesOf(datei, "Handel Beispiel")
        assertEquals("ALPH", h[0].symbol)
        assertEquals("BETA", h[1].symbol)
        // Second share class: dot becomes hyphen as at Yahoo
        assertEquals("GAM-B", h[2].symbol)
        // Other exchange, OTC ticker with suffix and missing ticker have no safe equivalent
        assertNull(h[3].symbol)
        assertNull(h[4].symbol)
        assertNull(h[5].symbol)
        assertNull(DamodaranFirmen.symbolForExchange("NYSE", "-"))
    }

    @Test fun displayedStockIsFoundDespiteShareClassAndSpelling() {
        val h = DamodaranFirmen.companiesOf(datei, "Handel Beispiel")
        assertEquals(0, DamodaranFirmen.position(h, "ALPH"))
        assertEquals(0, DamodaranFirmen.position(h, "alph"))
        assertEquals(2, DamodaranFirmen.position(h, "GAM-B"))
        assertEquals(-1, DamodaranFirmen.position(h, "ETA"))
        assertEquals(-1, DamodaranFirmen.position(h, ""))
        // Stock from another exchange: no hit, the list stays without highlighting
        assertEquals(-1, DamodaranFirmen.position(h, "ALPH.DE"))
    }

    @Test fun sameCompanyOnOtherExchangeIsFoundByName() {
        val h = DamodaranFirmen.companiesOf(datei, "Handel Beispiel")
        // Ticker with the suffix of another exchange, name as Yahoo delivers it (different punctuation, without legal form)
        assertEquals(0, DamodaranFirmen.position(h, "ALPH.DE", "Alpha Markt"))
        assertEquals(1, DamodaranFirmen.position(h, "BETA.F", "BETA LADEN CORPORATION"))
        // Too short or unrelated name, no hit
        assertEquals(-1, DamodaranFirmen.position(h, "XYZ.DE", "Alp"))
        assertEquals(-1, DamodaranFirmen.position(h, "XYZ.DE", "Anderer Handel Inc."))
        assertEquals("alphamarkt", DamodaranFirmen.normalizedName("Alpha Markt, Inc."))
    }

    @Test fun comparisonReportsMatchAndDeviation() {
        val h = DamodaranFirmen.companiesOf(datei, "Handel Beispiel")
        val gleich = DamodaranFirmen.matchUp(6, 2025, h, datei.jahr)
        assertTrue(gleich.gleich)
        val abw = DamodaranFirmen.matchUp(5, 2024, h, datei.jahr)
        assertFalse(abw.gleich)
        assertEquals(5, abw.karteZahl)
        assertEquals(2024, abw.karteJahr)
        assertEquals(6, abw.listeZahl)
        assertEquals(2025, abw.listeJahr)
    }

    @Test fun brokenFilesAreRejected() {
        assertNull(DamodaranFirmen.readFrom("{}"))
        assertNull(DamodaranFirmen.readFrom("""{"stand":"2026-12-01","jahr":2025,"b":{"X":[["nur Name"]]}}"""))
        assertNull(DamodaranFirmen.readFrom("""{"stand":"gestern","jahr":2025,"b":{"X":[["Name","NYSE:X"]]}}"""))
        assertNull(DamodaranFirmen.readFrom("""{"stand":"2026-12-01","jahr":2025,"b":{}}"""))
    }

    private fun asset(name: String): String {
        val f = listOf("src/main/assets/$name", "app/src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }
        return f.readText(Charsets.UTF_8)
    }

    // The shipped files: every sector of the card with a company count has a list of equal length, of the same date
    @Test fun cardCountAndListAgreePerIndustry() {
        val karte = Damodaran.readFrom(asset(Damodaran.DATEI))
        val liste = DamodaranFirmen.readFrom(asset(DamodaranFirmen.DATEI))
        assertNotNull(karte)
        assertNotNull(liste)
        assertEquals(karte!!.jahre.last(), liste!!.jahr)
        var geprueft = 0
        for ((name, b) in karte.branchen) {
            if (b.firmen <= 0 || name !in liste.branchen) continue
            assertEquals("Branche $name", b.firmen, DamodaranFirmen.companiesOf(liste, name).size)
            geprueft++
        }
        assertTrue("zu wenige Branchen geprueft: $geprueft", geprueft >= 90)
    }

    // The sector a retail group shows on the security page (Yahoo „Internet Retail“): 23 companies with the group among them
    @Test fun tradeIndustryWithShownStockIsHighlighted() {
        val karte = Damodaran.readFrom(asset(Damodaran.DATEI))!!
        val liste = DamodaranFirmen.readFrom(asset(DamodaranFirmen.DATEI))!!
        val b = Damodaran.sectorOf(karte, "Internet Retail")!!
        assertEquals("Retail (General)", b.name)
        val firmen = DamodaranFirmen.companiesOf(liste, b.name)
        assertEquals(b.firmen, firmen.size)
        val i = DamodaranFirmen.position(firmen, "AMZN")
        assertTrue(i >= 0)
        assertEquals("Amazon.com, Inc.", firmen[i].name)
        assertEquals(firmen.map { it.name.lowercase() }.sorted(), firmen.map { it.name.lowercase() })
    }

    @Test fun everyCompanyHasNameAndTickerWithoutSuffix() {
        val liste = DamodaranFirmen.readFrom(asset(DamodaranFirmen.DATEI))!!
        for (f in liste.branchen.values.flatten()) {
            assertTrue(f.name.isNotBlank())
            assertFalse("Name mit Boersenzusatz: ${f.name}", f.name.endsWith(":${f.kuerzel})") && f.kuerzel.isNotEmpty())
        }
    }
}
