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
    private fun datei(vararg pfade: String): File = pfade.map { File(it) }.first { it.exists() }
    private fun probe(name: String) =
        datei("src/test/resources/import/etf/$name", "../app/src/test/resources/import/etf/$name").readBytes()

    private fun asset(name: String) = datei("src/main/assets/$name", "../app/src/main/assets/$name")

    private var vorher: (String) -> ByteArray = { ByteArray(0) }

    @Before fun vorbereiten() {
        vorher = Daten.assetLeser
        ImportKern.schemaLeser = { asset(it).readText() }
        Daten.assetLeser = { asset(it).readBytes() }
        Daten.fuerTest()
    }

    @After fun aufraeumen() {
        Daten.assetLeser = vorher
        EigeneImporte.einrichten(null)
    }

    private fun lesen(name: String, etf: String): ImportKern.Ergebnis<ImportEtf.Bestand> {
        val v = ImportEtf.vorschau(probe(name))!!
        return ImportEtf.lesen(v, etf, "")
    }

    @Test fun ishareEnglischMitVorspannBomUndFehlerzeile() {
        val v = ImportEtf.vorschau(probe("ishares_world_en.csv"))!!
        assertEquals("iShares", v.anbieter)
        assertEquals("2026-11-20", v.stand)
        assertTrue(v.fondsname.startsWith("iShares Core MSCI World"))
        val e = ImportEtf.lesen(v, "EUNL", "")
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

    @Test fun ishareDeutschMitDezimalkommaUndWindowsZeichensatz() {
        val v = ImportEtf.vorschau(probe("ishares_dax_de.csv"))!!
        assertEquals("iShares", v.anbieter)
        assertEquals("2026-11-20", v.stand)
        val b = ImportEtf.lesen(v, "EXS1", "").daten
        assertEquals(listOf("SAP", "SIE", "ALV"), b.positionen.map { it.ticker })
        assertEquals(11.2, b.positionen[0].gewicht, 1e-9)
        assertEquals("Informationstechnologie", b.positionen[0].sektor)
    }

    @Test fun xtrackersSemikolonDezimalkommaBruchteileUndIsinPruefung() {
        assertTrue(ImportKern.isinGueltig("DE0007164600"))
        assertTrue(ImportKern.isinGueltig("US0378331005"))
        assertFalse(ImportKern.isinGueltig("DE000FALSCH12"))
        val v = ImportEtf.vorschau(probe("xtrackers_world.csv"))!!
        assertEquals("Xtrackers", v.anbieter)
        assertEquals(';', v.tabelle.trenner)
        val e = ImportEtf.lesen(v, "XDWD", "Xtrackers MSCI World")
        assertEquals(5, e.daten.positionen.size)
        // Share 0.0512 becomes 5.12 percent
        assertEquals(5.12, e.daten.positionen[0].gewicht, 1e-9)
        assertEquals("US0378331005", e.daten.positionen[0].isin)
        assertEquals(1, e.fehler.size)
        assertEquals("isin", e.fehler[0].grund)
        assertEquals("Xtrackers MSCI World", e.daten.name)
    }

    @Test fun vanguardErkanntUndZahlenMitPunkt() {
        val v = ImportEtf.vorschau(probe("vanguard_all_world.csv"))!!
        assertEquals("Vanguard", v.anbieter)
        val b = ImportEtf.lesen(v, "VWCE", "").daten
        assertEquals(4, b.positionen.size)
        assertEquals(2.0, b.positionen[2].gewicht, 1e-9)
        assertEquals("2330", b.positionen[2].ticker)
    }

    @Test fun kuerzelAusDateiname() {
        assertEquals("IVV", ImportEtf.kuerzelAusName("IVV_holdings.csv"))
        assertEquals("EUNL", ImportEtf.kuerzelAusName("C:\\Downloads\\EUNL-holdings-20261120.csv"))
    }

    @Test fun speicherformGehtHinUndZurueck() {
        val b = lesen("ishares_world_en.csv", "EUNL").daten
        val z = ImportEtf.dekodieren(ImportEtf.kodieren(b))!!
        assertEquals(b.positionen.size, z.positionen.size)
        assertEquals(b.positionen[1].name, z.positionen[1].name)
        assertEquals(b.stand, z.stand)
        assertNull(ImportEtf.dekodieren("kein json"))
    }

    @Test fun eigeneDatenHabenVorrangUndFindenNachNamenOhneBoersenendung() {
        val basis = EtfRueckwaerts.lesen(
            """{"stand":"2026-11-11","tiefe":10,"etfs":[["EUNL","Basis World"],["VWCE","Basis All"]],"aktien":{"AAPL":[[0,9.0],[1,4.0]],"SAP.DE":[[1,1.5]]}}""",
        )!!
        val b = lesen("ishares_world_en.csv", "EUNL").daten
        val d = EtfRueckwaerts.zusammen(basis, listOf(b))!!
        val t = EtfRueckwaerts.finden(d, "AAPL", "Apple")
        // EUNL comes from the import (5.2) instead of the file (9.0), VWCE stays
        assertEquals(listOf("EUNL" to 5.2, "VWCE" to 4.0), t.map { it.etf to it.gewicht })
        assertTrue(t.first().name.startsWith("iShares Core"))
        // SAP.DE: the file knows VWCE, the import lists SAP without a suffix
        val s = EtfRueckwaerts.finden(d, "SAP.DE", "SAP SE")
        assertEquals(setOf("EUNL", "VWCE"), s.map { it.etf }.toSet())
        // Without an import everything stays as before
        assertEquals(basis, EtfRueckwaerts.zusammen(basis, emptyList()))
    }

    @Test fun importWirktOhneNeustartUndVerschwindetNachDemLoeschen() {
        val ordner = kotlin.io.path.createTempDirectory("b36etf").toFile()
        try {
            EigeneImporte.einrichten(ordner)
            // Without self-fetched holdings (the app only fetches them with Yahoo) there is no data at first
            val vorher = EtfRueckwaerts.aktuell()
            assertTrue(vorher == null || EtfRueckwaerts.finden(vorher, "ASML").none { it.etf == "ZZETF" })
            val s = ImportFormate.oeffnen(ImportFormate.ETF, "ZZETF_holdings.csv", probe("ishares_world_en.csv"))!!
            val m = s.modell()
            assertTrue(m.bereit)
            assertEquals("iShares", m.erkannt)
            assertEquals("ZZETF", m.parameter.first { it.id == "etf" }.wert)
            assertEquals(6, s.speichern())
            val nachher = EtfRueckwaerts.aktuell()!!
            assertTrue(EtfRueckwaerts.finden(nachher, "ASML", "ASML Holding").any { it.etf == "ZZETF" && Math.abs(it.gewicht - 1.7) < 1e-9 })
            // Set up again (app restart): the import is still there
            EigeneImporte.einrichten(ordner)
            assertEquals(1, EigeneImporte.eintraegeDer(EigeneImporte.Art.ETF).size)
            assertTrue(EtfRueckwaerts.finden(EtfRueckwaerts.aktuell()!!, "ASML", "ASML Holding").any { it.etf == "ZZETF" })
            EigeneImporte.loeschen(EigeneImporte.Art.ETF, "ZZETF")
            assertTrue(EtfRueckwaerts.aktuell()?.let { EtfRueckwaerts.finden(it, "ASML", "ASML Holding") }.orEmpty().none { it.etf == "ZZETF" })
            assertTrue(ordner.walkTopDown().none { it.extension == "dat" })
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test fun spaltenZuordnungLaesstSichAendern() {
        val s = ImportFormate.oeffnen(ImportFormate.ETF, "x.csv", probe("vanguard_all_world.csv"))!!
        val m0 = s.modell()
        val gewicht = m0.felder.first { it.id == "gewicht" }
        assertTrue(gewicht.spalte >= 0)
        // Repoint weight to the column Shares
        val shares = m0.spalten.indexOf("Shares")
        s.spalte("gewicht", shares)
        val m1 = s.modell()
        assertEquals(shares, m1.felder.first { it.id == "gewicht" }.spalte)
        // No import without a required field
        s.spalte("gewicht", null)
        assertFalse(s.modell().bereit)
    }

    @Test fun formatErkennungUndKaputteDateien() {
        assertEquals(ImportFormate.ETF, ImportFormate.erkennen("a.csv", probe("ishares_world_en.csv")))
        assertEquals(ImportFormate.ETF, ImportFormate.erkennen("a.csv", probe("xtrackers_world.csv")))
        assertNull(ImportFormate.oeffnen(ImportFormate.ETF, "leer.csv", ByteArray(0)))
        assertNull(ImportFormate.oeffnen(ImportFormate.ETF, "mist.csv", "a,b\n1,2\n".toByteArray()))
        assertNull(ImportEtf.dekodieren(""))
    }
}
