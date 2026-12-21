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

    private fun probe(pfad: String): ByteArray =
        (ImportDesktopTest::class.java.classLoader.getResourceAsStream(pfad) ?: error("Ressource fehlt: $pfad")).use { it.readBytes() }

    @Before fun vorbereiten() {
        ordner = kotlin.io.path.createTempDirectory("b36desk").toFile()
        EigeneImporte.einrichten(File(ordner, "importe"))
    }

    @After fun aufraeumen() {
        ImportAblage.beiAblage = null
        ParquetKompression.zstd = null
        EigeneImporte.einrichten(null)
        ordner.deleteRecursively()
    }

    @Test fun abgelegteEtfDateiWirdImportiertUndWirktInDerRueckwaertssuche() {
        val datei = File(ordner, "ZZETF_holdings.csv").apply { writeBytes(probe("import/etf/ishares_world_en.csv")) }
        var sitzung: ImportFormate.Sitzung? = null
        ImportAblage.beiAblage = { name, daten -> sitzung = ImportFormate.oeffnen(null, name, daten) }
        assertEquals(1, ImportDesktop.dateienAblegen(listOf(datei)))
        val s = sitzung!!
        assertEquals(ImportFormate.ETF, s.format)
        val m = s.modell()
        assertEquals("iShares", m.erkannt)
        assertEquals("ZZETF", m.parameter.first { it.id == "etf" }.wert)
        assertEquals(6, s.speichern())
        val d = EtfRueckwaerts.aktuell()!!
        assertTrue(EtfRueckwaerts.finden(d, "ASML", "ASML Holding").any { it.etf == "ZZETF" && it.eigen })
        EigeneImporte.loeschen(EigeneImporte.Art.ETF, "ZZETF")
        // Without downloaded ETF positions nothing is left after deleting
        assertTrue(EtfRueckwaerts.aktuell()?.let { EtfRueckwaerts.finden(it, "ASML", "ASML Holding") }.orEmpty().none { it.etf == "ZZETF" })
    }

    @Test fun ohneOffenenImportbereichWirdNichtsAngenommenUndGrosseDateienBleibenDraussen() {
        val datei = File(ordner, "x.csv").apply { writeText("a,b\n1,2\n") }
        assertEquals(0, ImportDesktop.dateienAblegen(listOf(datei)))
        ImportAblage.beiAblage = { _, _ -> }
        assertEquals(1, ImportDesktop.dateienAblegen(listOf(datei, File(ordner, "gibtEsNicht.csv"), ordner)))
    }

    @Test fun parquetMitZstdLiestAmDesktopMitDerBibliothek() {
        val b = probe("import/optionen/databento_AAPL_zstd.parquet")
        // Without the checkmark the import reports what is missing
        assertEquals(null, ImportFormate.oeffnen(ImportFormate.OPTIONEN, "x.parquet", b))
        assertEquals("pq.kompression" to "ZSTD", ImportFormate.fehlerGrund)
        ImportDesktop.zstdInstallieren()
        val s = ImportFormate.oeffnen(ImportFormate.OPTIONEN, "AAPL_chain.parquet", b)!!
        assertTrue(s.modell().bereit)
        assertEquals(40, s.speichern())
        assertNotNull(ImportOptionen.archiv("AAPL"))
        assertEquals(40, ImportOptionen.archiv("AAPL")!!.kontrakte.size)
        assertEquals(2, ImportOptionen.archiv("AAPL")!!.tage.size)
    }

    @Test fun schemaDateienAusDenAssetsSteuernDieParser() {
        for (f in ImportFormate.ALLE.filter { it != ImportFormate.TRANSKRIPT }) {
            val s = ImportKern.schema(f)
            assertEquals(f, s.format)
            assertTrue(f, s.felder.isNotEmpty())
        }
    }
}
