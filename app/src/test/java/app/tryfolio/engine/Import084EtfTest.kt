package app.tryfolio.engine

import app.tryfolio.market.Daten
import app.tryfolio.market.EigeneImporte
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

// Import of ETF holdings lists (iShares, Xtrackers, Vanguard) and its effect on the reverse search.
class Import084EtfTest {
    private fun fileOf(vararg pfade: String): File = pfade.map { File(it) }.first { it.exists() }
    private fun liveProbe(name: String) =
        fileOf("src/test/resources/import/etf/$name", "../app/src/test/resources/import/etf/$name").readBytes()

    private fun asset(name: String) = fileOf("src/main/assets/$name", "../app/src/main/assets/$name")

    private var vorher: (String) -> ByteArray = { ByteArray(0) }

    @Before fun prepareFor() {
        vorher = Daten.assetLeser
        ImportKern.schemaLeser = { asset(it).readText() }
        Daten.assetLeser = { asset(it).readBytes() }
        Daten.resetForTest()
    }

    @After fun cleanUp() {
        Daten.assetLeser = vorher
        EigeneImporte.setUp(null)
    }

    private fun readFrom(name: String, etf: String): ImportKern.Ergebnis<ImportEtf.Bestand> {
        val v = ImportEtf.previewOf(liveProbe(name))!!
        return ImportEtf.readFrom(v, etf, "")
    }

    @Test fun isharesEnglishWithPreambleBomAndErrorRow() {
        val v = ImportEtf.previewOf(liveProbe("ishares_world_en.csv"))!!
        assertEquals("iShares", v.anbieter)
        assertEquals("2026-11-20", v.stand)
        assertTrue(v.fondsname.startsWith("iShares Core MSCI World"))
        val e = ImportEtf.readFrom(v, "EUNL", "")
        val b = e.daten
        assertEquals(listOf("AAPL", "MSFT", "SAP", "NOVOB", "NVDA", "ASML"), b.positionen.map { it.ticker })
        assertEquals(5.2, b.positionen[0].gewicht, 1e-9)
        // Broken row with the file's line number (preamble counts), cash and footer are not errors
        assertEquals(1, e.fehler.size)
        assertEquals(13, e.fehler[0].zeile)
        assertEquals("gewicht", e.fehler[0].grund)
        assertEquals("abc", e.fehler[0].wert)
        assertTrue(b.uebersprungen >= 2)
    }

    @Test fun isharesGermanWithDecimalCommaAndWindowsCharset() {
        val v = ImportEtf.previewOf(liveProbe("ishares_dax_de.csv"))!!
        assertEquals("iShares", v.anbieter)
        assertEquals("2026-11-20", v.stand)
        val b = ImportEtf.readFrom(v, "EXS1", "").daten
        assertEquals(listOf("SAP", "SIE", "ALV"), b.positionen.map { it.ticker })
        assertEquals(11.2, b.positionen[0].gewicht, 1e-9)
        assertEquals("Informationstechnologie", b.positionen[0].sektor)
    }

    @Test fun xtrackersSemicolonDecimalCommaFractionsAndIsinCheck() {
        assertTrue(ImportKern.isValidIsin("DE0007164600"))
        assertTrue(ImportKern.isValidIsin("US0378331005"))
        assertFalse(ImportKern.isValidIsin("DE000FALSCH12"))
        val v = ImportEtf.previewOf(liveProbe("xtrackers_world.csv"))!!
        assertEquals("Xtrackers", v.anbieter)
        assertEquals(';', v.tabelle.trenner)
        val e = ImportEtf.readFrom(v, "XDWD", "Xtrackers MSCI World")
        assertEquals(5, e.daten.positionen.size)
        // Share 0.0512 becomes 5.12 percent
        assertEquals(5.12, e.daten.positionen[0].gewicht, 1e-9)
        assertEquals("US0378331005", e.daten.positionen[0].isin)
        assertEquals(1, e.fehler.size)
        assertEquals("isin", e.fehler[0].grund)
        assertEquals("Xtrackers MSCI World", e.daten.name)
    }

    @Test fun vanguardDetectedAndNumbersWithDot() {
        val v = ImportEtf.previewOf(liveProbe("vanguard_all_world.csv"))!!
        assertEquals("Vanguard", v.anbieter)
        val b = ImportEtf.readFrom(v, "VWCE", "").daten
        assertEquals(4, b.positionen.size)
        assertEquals(2.0, b.positionen[2].gewicht, 1e-9)
        assertEquals("2330", b.positionen[2].ticker)
    }

    @Test fun tickerInFileName() {
        assertEquals("IVV", ImportEtf.tickerFromFileName("IVV_holdings.csv"))
        assertEquals("EUNL", ImportEtf.tickerFromFileName("C:\\Downloads\\EUNL-holdings-20261120.csv"))
    }

    @Test fun storageFormRoundTrip() {
        val b = readFrom("ishares_world_en.csv", "EUNL").daten
        val z = ImportEtf.decodeText(ImportEtf.encodeText(b))!!
        assertEquals(b.positionen.size, z.positionen.size)
        assertEquals(b.positionen[1].name, z.positionen[1].name)
        assertEquals(b.stand, z.stand)
        assertNull(ImportEtf.decodeText("kein json"))
    }

    @Test fun ownDataTakesPrecedenceAndMatchesNameWithoutSuffix() {
        val basis = EtfRueckwaerts.readFrom(
            """{"stand":"2026-11-11","tiefe":10,"etfs":[["EUNL","Basis World"],["VWCE","Basis All"]],"aktien":{"AAPL":[[0,9.0],[1,4.0]],"SAP.DE":[[1,1.5]]}}""",
        )!!
        val b = readFrom("ishares_world_en.csv", "EUNL").daten
        val d = EtfRueckwaerts.joinTogether(basis, listOf(b))!!
        val t = EtfRueckwaerts.findHits(d, "AAPL", "Apple")
        // EUNL comes from the import (5.2) instead of the file (9.0), VWCE stays
        assertEquals(listOf("EUNL" to 5.2, "VWCE" to 4.0), t.map { it.etf to it.gewicht })
        assertTrue(t.first().name.startsWith("iShares Core"))
        // SAP.DE: the file knows VWCE, the import lists SAP without a suffix
        val s = EtfRueckwaerts.findHits(d, "SAP.DE", "SAP SE")
        assertEquals(setOf("EUNL", "VWCE"), s.map { it.etf }.toSet())
        // Without an import everything stays as before
        assertEquals(basis, EtfRueckwaerts.joinTogether(basis, emptyList()))
    }

    @Test fun importAppliesWithoutRestartAndVanishesOnDelete() {
        val ordner = kotlin.io.path.createTempDirectory("b36etf").toFile()
        try {
            EigeneImporte.setUp(ordner)
            // Without self-fetched holdings (the app only fetches them with Yahoo) there is no data at first
            val vorher = EtfRueckwaerts.currentOne()
            assertTrue(vorher == null || EtfRueckwaerts.findHits(vorher, "ASML").none { it.etf == "ZZETF" })
            val s = ImportFormate.openResource(ImportFormate.ETF, "ZZETF_holdings.csv", liveProbe("ishares_world_en.csv"))!!
            val m = s.modelOf()
            assertTrue(m.bereit)
            assertEquals("iShares", m.erkannt)
            assertEquals("ZZETF", m.parameter.first { it.id == "etf" }.wert)
            assertEquals(6, s.persist())
            val nachher = EtfRueckwaerts.currentOne()!!
            assertTrue(EtfRueckwaerts.findHits(nachher, "ASML", "ASML Holding").any { it.etf == "ZZETF" && Math.abs(it.gewicht - 1.7) < 1e-9 })
            // Set up again (app restart): the import is still there
            EigeneImporte.setUp(ordner)
            assertEquals(1, EigeneImporte.entriesOfKind(EigeneImporte.Art.ETF).size)
            assertTrue(EtfRueckwaerts.findHits(EtfRueckwaerts.currentOne()!!, "ASML", "ASML Holding").any { it.etf == "ZZETF" })
            EigeneImporte.deleteItem(EigeneImporte.Art.ETF, "ZZETF")
            assertTrue(EtfRueckwaerts.currentOne()?.let { EtfRueckwaerts.findHits(it, "ASML", "ASML Holding") }.orEmpty().none { it.etf == "ZZETF" })
            assertTrue(ordner.walkTopDown().none { it.extension == "dat" })
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test fun columnMappingCanBeChanged() {
        val s = ImportFormate.openResource(ImportFormate.ETF, "x.csv", liveProbe("vanguard_all_world.csv"))!!
        val m0 = s.modelOf()
        val gewicht = m0.felder.first { it.id == "gewicht" }
        assertTrue(gewicht.spalte >= 0)
        // Repoint weight to the column Shares
        val shares = m0.spalten.indexOf("Shares")
        s.columnOf("gewicht", shares)
        val m1 = s.modelOf()
        assertEquals(shares, m1.felder.first { it.id == "gewicht" }.spalte)
        // No import without a required field
        s.columnOf("gewicht", null)
        assertFalse(s.modelOf().bereit)
    }

    @Test fun formatDetectionAndBrokenFiles() {
        assertEquals(ImportFormate.ETF, ImportFormate.recognize("a.csv", liveProbe("ishares_world_en.csv")))
        assertEquals(ImportFormate.ETF, ImportFormate.recognize("a.csv", liveProbe("xtrackers_world.csv")))
        assertNull(ImportFormate.openResource(ImportFormate.ETF, "leer.csv", ByteArray(0)))
        assertNull(ImportFormate.openResource(ImportFormate.ETF, "mist.csv", "a,b\n1,2\n".toByteArray()))
        assertNull(ImportEtf.decodeText(""))
    }
}
