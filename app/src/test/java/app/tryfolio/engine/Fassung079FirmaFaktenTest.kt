package app.tryfolio.engine

import app.tryfolio.i18n.FirmaFaktenTexte
import app.tryfolio.market.Behoerden
import app.tryfolio.market.FirmaEmissionen
import app.tryfolio.market.FirmaEntlassungen
import app.tryfolio.market.FirmaName
import app.tryfolio.market.FirmaPatente
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Company building blocks layoffs, patents and emissions: name matching, calculation parts, readers with short own excerpts.
class Fassung079FirmaFaktenTest {

    @Test
    fun nameMatchingOnlyWhenUnambiguous() {
        val apple = FirmaName.keyOf(listOf("Apple"))
        assertTrue(FirmaName.fitsTo("Apple Inc.", apple))
        assertFalse(FirmaName.fitsTo("Applied Materials, Inc.", apple))
        assertFalse(FirmaName.fitsTo("Apple Hospitality REIT", apple))
        val amazon = FirmaName.keyOf(listOf("Amazon"))
        assertTrue(FirmaName.fitsTo("Amazon.com Services LLC", amazon))
        val exxon = FirmaName.keyOf(listOf("Exxon Mobil"))
        assertTrue(FirmaName.fitsTo("ExxonMobil Corporation", exxon))
        val chevron = FirmaName.keyOf(listOf("Chevron"))
        assertTrue(FirmaName.fitsTo("Chevron U.S.A. Inc.", chevron))
        assertFalse(FirmaName.fitsTo("Chevron Phillips Chemical", chevron))
        assertEquals("", FirmaName.keyOf("AB"))
    }

    private fun e(d: String, s: String, n: Int, t: String = "") = Behoerden.Entlassung(d, s, n, "Ort", "", t)

    @Test
    fun layoffsTwelveMonthsAndQuarters() {
        val heute = LocalDate.of(2026, 11, 13)
        val liste = listOf(
            e("2026-10-01", "CA", 100, "A"), e("2026-10-01", "CA", 100, "A"), e("2026-08-15", "TX", 50, "S"),
            e("2026-02-01", "WA", 10), e("2025-10-01", "NY", 999), e("2026-12-01", "CA", 5),
        )
        val a = FirmaEntlassungen.evaluate(liste, heute)!!
        // Duplicates and filings after today do not count, the filing of 01.10.2025 lies outside the twelve months
        assertEquals(3, a.meldungen)
        assertEquals(160, a.stellen)
        assertEquals(1, a.schliessungen)
        assertEquals("2026-10-01", a.liste.first().d)
        assertEquals(FirmaEntlassungen.QUARTALE, a.quartale.size)
        val q4 = a.quartale.last()
        assertEquals(2026, q4.jahr); assertEquals(4, q4.q); assertEquals(100, q4.stellen)
        assertEquals(50, a.quartale[a.quartale.size - 2].stellen)
        assertEquals(2025, a.quartale.first().jahr)
        assertNull(FirmaEntlassungen.evaluate(listOf(e("2024-01-01", "CA", 5)), heute))
    }

    private val emissionen = """{"format":1,"stand":"2026-11-13","jahr0":2012,"jahre":3,"firmen":[
        {"n":"Exxon Mobil Corporation","e":[100,160,150],"z":[1,2,2],"s":[["Baytown","TX","Baytown",120,100],["Beaumont","TX","Beaumont",30,60]]},
        {"n":"ExxonMobil Corp.","e":[0,0,50],"z":[0,0,1],"s":[["Joliet","IL","Joliet",50,100]]},
        {"n":"Tote Firma","e":[10,10,0],"z":[1,1,0],"s":[]}]}"""

    @Test
    fun emissionsParseAssignEvaluate() {
        val d = FirmaEmissionen.readFrom(emissionen)!!
        // Same key (ExxonMobil) is added up
        assertEquals(2, d.firmen.size)
        val f = FirmaEmissionen.forItem(d, listOf("Exxon Mobil"))!!
        assertEquals(200.0, f.tonnen.last(), 0.0)
        assertEquals(160.0, f.tonnen[1], 0.0)
        assertNull(FirmaEmissionen.forItem(d, listOf("Shell")))
        val s = FirmaEmissionen.evaluate(d, f)!!
        assertEquals(2014, s.jahr)
        assertEquals(25.0, s.aenderung!!, 0.001)
        assertEquals(3, s.reihe.size)
        assertEquals("Baytown", s.standorte.first().name)
        // No filing in the last year: no state
        assertNull(FirmaEmissionen.evaluate(d, FirmaEmissionen.forItem(d, listOf("Tote Firma"))!!))
        assertNull(FirmaEmissionen.readFrom("""{"format":2}"""))
        assertNull(FirmaEmissionen.readFrom("kaputt"))
    }

    private val emissionenEu = """{"format":1,"gebiet":"EU","stand":"2026-11-14","jahr0":2013,"jahre":3,"firmen":[
        {"y":["RWE.DE"],"n":"RWE","e":[300,200,100],"z":[3,2,2],"s":[["Kraftwerk A","DE","",70,80,90],["Kraftwerk B","NL","",30,20,10]]},
        {"y":["EXAMPLE"],"n":"Beispiel","e":[0,0,50],"z":[0,0,1],"s":[]}]}"""

    private val emissionenMitKuerzel = """{"format":1,"stand":"2026-11-13","jahr0":2012,"jahre":2,"firmen":[
        {"n":"Shell Petroleum Inc","y":["SHEL.L"],"e":[40,50],"z":[1,1],"s":[["Norco","LA","Norco",50,100]]},
        {"n":"SHELL PETROLEUM INC","y":["SHEL.L"],"e":[0,10],"z":[0,1],"s":[["Deer Park","TX","Deer Park",10,100]]}]}"""

    @Test
    fun euEmissionsTickerAndSharedYear() {
        val eu = FirmaEmissionen.readFrom(emissionenEu)!!
        assertEquals("EU", eu.gebiet)
        // Assignment via the symbol, not via the name
        assertNull(FirmaEmissionen.forItem(eu, listOf("RWE")))
        val rwe = FirmaEmissionen.forItem(eu, listOf("RWE"), "RWE.DE")!!
        assertNull(FirmaEmissionen.forItem(eu, listOf("RWE"), "SIE.DE"))
        val allein = FirmaEmissionen.evaluate(eu, rwe)!!
        assertEquals(2015, allein.jahr)
        assertEquals(listOf("EU"), allein.gebiete)
        assertEquals("Kraftwerk A", allein.standorte.first().name)
        assertEquals(70.0, allein.standorte.first().tonnen, 0.0)
        assertEquals(2, allein.anlagen)
        assertEquals(-50.0, allein.aenderung!!, 0.001)
        // A company with a symbol and no name can be found via the symbol
        assertNotNull(FirmaEmissionen.forItem(eu, emptyList(), "EXAMPLE"))
        // Symbol with the same company from the US file: name variants are added up, both areas compute in the common year
        val us = FirmaEmissionen.readFrom(emissionenMitKuerzel)!!
        val shell = FirmaEmissionen.forItem(us, emptyList(), "SHEL.L")!!
        assertEquals(60.0, shell.tonnen.last(), 0.0)
        assertEquals(2, shell.standorte.size)
        val teile = listOf(FirmaEmissionen.Teil(us, shell), FirmaEmissionen.Teil(eu, rwe))
        val beide = FirmaEmissionen.evaluate(teile)!!
        // US file ends 2013, EU 2015: 2013 is computed, EU sites with the tonnes from two years before
        assertEquals(2013, beide.jahr)
        assertEquals(60.0 + 300.0, beide.tonnen, 0.0)
        assertEquals(listOf("US", "EU"), beide.gebiete)
        assertEquals(4, beide.standorte.size)
        assertEquals("Kraftwerk A", beide.standorte.first().name)
        assertEquals(90.0, beide.standorte.first().tonnen, 0.0)
        assertEquals(listOf(2013), beide.reihe.map { it.first })
        // No previous year if not all files cover it
        assertNull(beide.aenderung)
        assertEquals(1, FirmaEmissionen.partsOf("RWE.DE", emptyList(), listOf(eu, us, null)).size)
    }

    @Test
    fun patentFacetsNamesFieldsCore() {
        val facetten = FirmaPatente.parseFacets(
            """{"count":900,"facets":[{"applicationMetaData.firstApplicantName":[{"value":"Applied Materials, Inc.","count":500},{"value":"Apple Inc.","count":300},{"value":"Apple Hospitality REIT, Inc.","count":2}]}]}""",
        )
        assertEquals(3, facetten.size)
        assertEquals("Applied Materials, Inc.", facetten.first().first)
        assertEquals(listOf("Apple Inc."), FirmaPatente.ownNames(facetten, FirmaName.keyOf(listOf("Apple"))))
        assertEquals(42, FirmaPatente.parseNumberInput("""{"count":42,"patentFileWrapperDataBag":[]}"""))
        val felder = FirmaPatente.parsePatentFields(
            """{"count":3,"patentFileWrapperDataBag":[
            {"applicationMetaData":{"cpcClassificationBag":["H01L29/66325","H01L27/0623","G06F3/01"]}},
            {"applicationMetaData":{"cpcClassificationBag":["H01L 21/8249"]}},
            {"applicationMetaData":{"cpcClassificationBag":["G06F9/44","H04N5/225"]}}]}""",
        )!!
        assertEquals(3, felder.patente)
        assertEquals("G06F" to 2, felder.klassen[0])
        assertEquals("H01L" to 2, felder.klassen[1])
        val kern = FirmaPatente.coreOf(listOf(2024 to 100, 2025 to 108), 2025)!!
        assertEquals(8.0, kern.aenderung!!, 0.001)
        assertNull(FirmaPatente.coreOf(listOf(2024 to 100), 2025))
        assertEquals(10.0, FirmaPatente.patentsPerBillion(100, 10e9)!!, 1e-9)
        assertNull(FirmaPatente.patentsPerBillion(100, null))
        assertEquals(listOf("Exxon", "Mobil"), FirmaPatente.searchWords("Exxon Mobil Corporation"))
        val url = FirmaPatente.patentYearUrl(listOf("Apple Inc."), 2025)
        assertTrue(url.contains("rangeFilters=") && url.contains("2025-01-01"))
        assertNotNull(FirmaPatente.assigneeNamesUrl(listOf("Apple"), 2016, 2026))
    }

    @Test
    fun textsBothLanguages() {
        assertEquals(FirmaFaktenTexte.keyOf(true), FirmaFaktenTexte.keyOf(false))
        for (k in FirmaFaktenTexte.keyOf(true)) {
            assertTrue(k, FirmaFaktenTexte.text(true, k).isNotBlank())
            assertTrue(k, FirmaFaktenTexte.text(false, k).isNotBlank())
        }
        assertEquals("Halbleiterbauelemente", FirmaFaktenTexte.cpcName(true, "H01L"))
        assertEquals("Semiconductor devices", FirmaFaktenTexte.cpcName(false, "H01L"))
        assertEquals("Elektrotechnik", FirmaFaktenTexte.cpcName(true, "H99Z"))
        assertEquals("in den USA", FirmaFaktenTexte.text(true, "emi.g.us"))
        assertEquals("in den USA und der EU", FirmaFaktenTexte.text(true, "emi.g.useu"))
        assertEquals("in the US and the EU", FirmaFaktenTexte.text(false, "emi.g.useu"))
        assertEquals("nur gemeldete Anlagen in der EU", FirmaFaktenTexte.text(true, "emi.unten", listOf("in der EU")))
    }
}
