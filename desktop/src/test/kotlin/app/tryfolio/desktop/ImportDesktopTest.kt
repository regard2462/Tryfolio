package app.tryfolio.desktop

import app.tryfolio.engine.EtfRueckwaerts
import app.tryfolio.engine.ImportFormate
import app.tryfolio.engine.ImportKern
import app.tryfolio.engine.ImportOptionen
import app.tryfolio.engine.ParquetKompression
import app.tryfolio.market.EigeneImporte
import app.tryfolio.plattform.ImportDesktop
import app.tryfolio.ui.ImportAblage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

// Import on the desktop: files that drop onto the window go through the same chain as the file dialog (ImportAblage, session,
// storage) and take effect in the app. The schema files come from the bundled assets on the classpath, not from a substitute.
class ImportDesktopTest {
    private lateinit var ordner: File

    private fun liveProbe(pfad: String): ByteArray =
        (ImportDesktopTest::class.java.classLoader.getResourceAsStream(pfad) ?: error("Ressource fehlt: $pfad")).use { it.readBytes() }

    @Before fun prepareFor() {
        ordner = kotlin.io.path.createTempDirectory("b36desk").toFile()
        EigeneImporte.setUp(File(ordner, "importe"))
    }

    @After fun cleanUp() {
        ImportAblage.beiAblage = null
        ParquetKompression.zstd = null
        EigeneImporte.setUp(null)
        ordner.deleteRecursively()
    }

    @Test fun droppedEtfFileImportedAndUsedInReverseSearch() {
        val datei = File(ordner, "ZZETF_holdings.csv").apply { writeBytes(liveProbe("import/etf/ishares_world_en.csv")) }
        var sitzung: ImportFormate.Sitzung? = null
        ImportAblage.beiAblage = { name, daten -> sitzung = ImportFormate.openResource(null, name, daten) }
        assertEquals(1, ImportDesktop.importDroppedFiles(listOf(datei)))
        val s = sitzung!!
        assertEquals(ImportFormate.ETF, s.format)
        val m = s.modelOf()
        assertEquals("iShares", m.erkannt)
        assertEquals("ZZETF", m.parameter.first { it.id == "etf" }.wert)
        assertEquals(6, s.persist())
        val d = EtfRueckwaerts.currentOne()!!
        assertTrue(EtfRueckwaerts.findHits(d, "ASML", "ASML Holding").any { it.etf == "ZZETF" && it.eigen })
        EigeneImporte.deleteItem(EigeneImporte.Art.ETF, "ZZETF")
        // Without downloaded ETF positions nothing is left after deleting
        assertTrue(EtfRueckwaerts.currentOne()?.let { EtfRueckwaerts.findHits(it, "ASML", "ASML Holding") }.orEmpty().none { it.etf == "ZZETF" })
    }

    @Test fun nothingAcceptedWithoutImportAreaLargeFilesStayOut() {
        val datei = File(ordner, "x.csv").apply { writeText("a,b\n1,2\n") }
        assertEquals(0, ImportDesktop.importDroppedFiles(listOf(datei)))
        ImportAblage.beiAblage = { _, _ -> }
        assertEquals(1, ImportDesktop.importDroppedFiles(listOf(datei, File(ordner, "gibtEsNicht.csv"), ordner)))
    }

    @Test fun parquetWithZstdReadsOnDesktopWithLibrary() {
        val b = liveProbe("import/optionen/databento_AAPL_zstd.parquet")
        // Without the checkmark the import reports what is missing
        assertEquals(null, ImportFormate.openResource(ImportFormate.OPTIONEN, "x.parquet", b))
        assertEquals("pq.kompression" to "ZSTD", ImportFormate.fehlerGrund)
        ImportDesktop.installZstd()
        val s = ImportFormate.openResource(ImportFormate.OPTIONEN, "AAPL_chain.parquet", b)!!
        assertTrue(s.modelOf().bereit)
        assertEquals(40, s.persist())
        assertNotNull(ImportOptionen.optionArchive("AAPL"))
        assertEquals(40, ImportOptionen.optionArchive("AAPL")!!.kontrakte.size)
        assertEquals(2, ImportOptionen.optionArchive("AAPL")!!.tage.size)
    }

    @Test fun schemaFilesFromAssetsDriveParsers() {
        for (f in ImportFormate.ALLE.filter { it != ImportFormate.TRANSKRIPT }) {
            val s = ImportKern.importSchema(f)
            assertEquals(f, s.format)
            assertTrue(f, s.felder.isNotEmpty())
        }
    }
}
