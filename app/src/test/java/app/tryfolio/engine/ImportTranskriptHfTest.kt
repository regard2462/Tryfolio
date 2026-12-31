package app.tryfolio.engine

import app.tryfolio.market.TranskripteHf
import app.tryfolio.market.TranskriptPaket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

// Import of the transcripts of the defeatbeta dataset from a small Parquet file (invented text, same schema, several row groups
// and pages, dictionary with fallback, page format 1 and 2). The expected output is produced by tools/transkripte/hf_bauen.py from the
// same file (see tools/transkripte/fixture_bauen.py); the comparison reads both sides as JSON.
class ImportTranskriptHfTest {
    private lateinit var ziel: File

    private fun fileOf(vararg pfade: String): File = pfade.map { File(it) }.first { it.exists() }
    private fun liveProbe(name: String) = fileOf("src/test/resources/import/transkript-hf/$name", "../app/src/test/resources/import/transkript-hf/$name")
    private fun quelle(name: String): ParquetQuelle = ByteQuelle(name, liveProbe(name).readBytes())

    @Before fun beforeState() {
        ziel = File.createTempFile("tphf", "").also { it.delete() }
        ParquetKompression.zstd = null
    }

    @After fun afterState() {
        ziel.deleteRecursively()
        ParquetKompression.zstd = null
        TranskriptPaket.resetForTest(null)
    }

    private val universum: Set<String> by lazy {
        ImportTranskriptHf.universeReturn { liveProbe("assets/$it").readBytes() }
    }

    private fun gunzip(f: File) = GZIPInputStream(f.inputStream()).use { it.readBytes() }.decodeToString()

    private fun runOnce(name: String, fortschritt: (Long, Long) -> Unit = { _, _ -> }): ImportTranskriptHf.Ergebnis = runBlocking {
        val d = ImportTranskriptHf.recognize(quelle(name))!!
        ImportTranskriptHf.importieren(d, ziel, "2026-11-27", universum, fortschritt = fortschritt)
    }

    private fun compareWith() {
        val erwartet = liveProbe("erwartet").listFiles { f -> f.name.endsWith(".json.gz") }!!.sortedBy { it.name }
        val ist = ziel.listFiles { f -> f.name.endsWith(".json.gz") }!!.sortedBy { it.name }
        assertEquals(erwartet.map { it.name }, ist.map { it.name })
        for ((e, i) in erwartet.zip(ist)) assertEquals(e.name, Json.parseToJsonElement(gunzip(e)), Json.parseToJsonElement(gunzip(i)))
        assertEquals(File(liveProbe("erwartet"), "stand.txt").readText(), File(ziel, "stand.txt").readText())
    }

    @Test fun universeFromMemberLists() {
        // Entries with an exit date (OLD) and foreign countries (BBBX) do not belong
        assertEquals(setOf("AAA", "BRK.B", "DDD", "CCC", "NOPE"), universum)
    }

    @Test fun snappyPageFormat1SameOutputAsReferenceTool() {
        val e = runOnce("mini_snappy_v1.parquet")
        assertEquals(4, e.werte)
        assertEquals(7, e.transkripte)
        assertEquals("2026-08-01", e.stand)
        assertEquals(listOf("NOPE"), e.ohneTreffer)
        assertEquals(38, e.defekt)
        compareWith()
    }

    @Test fun gzipPageFormat2SameOutput() {
        runOnce("mini_gzip_v2.parquet")
        compareWith()
    }

    @Test fun zstdWithoutLibraryReportsCompression() {
        val d = ImportTranskriptHf.recognize(quelle("mini_zstd_v1.parquet"))!!
        try {
            runBlocking { ImportTranskriptHf.importieren(d, ziel, "2026-11-27", universum) }
            fail("ZSTD ohne Bibliothek muss scheitern")
        } catch (e: ParquetFehler) {
            assertEquals("kompression", e.art)
        }
    }

    @Test fun otherFilesAreNotRecognized() {
        assertNull(ImportTranskriptHf.recognize(ByteQuelle("a.csv", "a,b\n1,2\n".toByteArray())))
        assertNull(ImportTranskriptHf.recognize(ByteQuelle("leer", ByteArray(0))))
        assertNull(ImportTranskriptHf.recognize(ByteQuelle("x.parquet", "PAR1".toByteArray() + ByteArray(40) + "PAR1".toByteArray())))
        // Parquet with a different schema (option chain)
        val b = fileOf("src/test/resources/import/optionen/databento_AAPL_zstd.parquet", "../app/src/test/resources/import/optionen/databento_AAPL_zstd.parquet").readBytes()
        assertNull(ImportTranskriptHf.recognize(ByteQuelle("o.parquet", b)))
        assertNotNull(ImportTranskriptHf.recognize(quelle("mini_snappy_v1.parquet")))
    }

    @Test fun progressRisesAndEndsAtFileSize() {
        val werte = ArrayList<Long>()
        var gesamt = 0L
        runOnce("mini_snappy_v1.parquet") { g, ges -> werte.add(g); gesamt = ges }
        assertEquals(liveProbe("mini_snappy_v1.parquet").length(), gesamt)
        assertEquals(gesamt, werte.last())
        assertTrue(werte.all { it in 0..gesamt })
        assertTrue(werte.zipWithNext().all { it.first <= it.second })
    }

    @Test fun cancelThrowsAndLeavesNoState() {
        val d = ImportTranskriptHf.recognize(quelle("mini_snappy_v1.parquet"))!!
        val job = kotlinx.coroutines.Job()
        try {
            runBlocking(job) {
                ImportTranskriptHf.importieren(d, ziel, "2026-11-27", universum) { g, _ -> if (g > 0) job.cancel() }
            }
            fail("Abbruch erwartet")
        } catch (e: CancellationException) {
            assertFalse(File(ziel, "stand.txt").exists())
        }
    }

    @Test fun cleaningLikeReferenceTool() {
        assertEquals("it's fine" to 1, ImportTranskriptHf.tidyUp("it�s fine "))
        assertEquals("ab" to 1, ImportTranskriptHf.tidyUp("ab�"))
        assertEquals("1 2" to 1, ImportTranskriptHf.tidyUp("1� 2"))
        assertEquals("a'b'c" to 2, ImportTranskriptHf.tidyUp("a�b�c"))
        assertEquals("x" to 0, ImportTranskriptHf.tidyUp("  x\n"))
        // Only Latin letters without accents count as letters
        assertEquals("üa" to 1, ImportTranskriptHf.tidyUp("ü�a"))
    }

    // ------------------------------------------------------------ App storage

    @Test fun packageImportStoresFilesAndTranscriptsHfReadsThem() {
        TranskriptPaket.resetForTest(ziel)
        val e = runBlocking { TranskriptPaket.importieren(quelle("mini_snappy_v1.parquet"), "2026-11-27", universum) }!!
        assertEquals(4, e.werte)
        val z = TranskriptPaket.zustand.value as TranskriptPaket.Zustand.Da
        assertEquals("2026-08-01", z.stand)
        assertTrue(z.bytes > 0)
        assertFalse(File(ziel, "transkripte.neu").exists())
        val p = runBlocking { TranskripteHf.quelle.readFrom("BRK-B") }!!
        assertEquals("2026-08-01", p.datum)
        assertTrue(p.absaetze.isNotEmpty())
        assertEquals(2, TranskripteHf.quelle.allOf("AAA").size)
        assertEquals("2026-08-01", TranskripteHf.stateOf())
    }

    @Test fun wrongFileKeepsExistingState() {
        TranskriptPaket.resetForTest(ziel)
        assertNotNull(runBlocking { TranskriptPaket.importieren(quelle("mini_snappy_v1.parquet"), "2026-11-27", universum) })
        val vorher = File(ziel, "transkripte").list()!!.sorted()
        assertNull(runBlocking { TranskriptPaket.importieren(ByteQuelle("x.csv", "a,b\n".toByteArray()), "2026-11-27", universum) })
        assertTrue(TranskriptPaket.zustand.value is TranskriptPaket.Zustand.Da)
        assertEquals(vorher, File(ziel, "transkripte").list()!!.sorted())
        assertFalse(File(ziel, "transkripte.neu").exists())
    }

    @Test fun wrongFileWithoutStateReportsError() {
        TranskriptPaket.resetForTest(ziel)
        assertNull(runBlocking { TranskriptPaket.importieren(ByteQuelle("x.csv", "a,b\n".toByteArray()), "2026-11-27", universum) })
        assertEquals(TranskriptPaket.Fehler.DATEI, (TranskriptPaket.zustand.value as TranskriptPaket.Zustand.Misslungen).art)
        assertNull(runBlocking { TranskriptPaket.importieren(quelle("mini_zstd_v1.parquet"), "2026-11-27", universum) })
        assertEquals(TranskriptPaket.Fehler.KOMPRESSION, (TranskriptPaket.zustand.value as TranskriptPaket.Zustand.Misslungen).art)
        assertFalse(File(ziel, "transkripte").exists())
        assertFalse(File(ziel, "transkripte.neu").exists())
    }

    @Test fun newImportReplacesOldStateAndDeleteCleansUp() {
        TranskriptPaket.resetForTest(ziel)
        assertNotNull(runBlocking { TranskriptPaket.importieren(quelle("mini_gzip_v2.parquet"), "2026-11-27", universum) })
        assertNotNull(TranskriptPaket.fileOf("AAA.json.gz"))
        // Different point in time: fewer values, no leftover from the old state
        assertNotNull(runBlocking { TranskriptPaket.importieren(quelle("mini_gzip_v2.parquet"), "2026-03-15", setOf("DDD")) })
        assertNull(TranskriptPaket.fileOf("AAA.json.gz"))
        assertNotNull(TranskriptPaket.fileOf("DDD.json.gz"))
        assertEquals(setOf("DDD.json.gz", "stand.txt"), File(ziel, "transkripte").list()!!.toSet())
        TranskriptPaket.deleteItem()
        assertTrue(TranskriptPaket.zustand.value is TranskriptPaket.Zustand.Fehlt)
        assertFalse(File(ziel, "transkripte").exists())
        assertNull(TranskriptPaket.fileOf("DDD.json.gz"))
    }

    @Test fun fileNamesWithPathAreNotRead() {
        TranskriptPaket.resetForTest(ziel)
        assertNotNull(runBlocking { TranskriptPaket.importieren(quelle("mini_snappy_v1.parquet"), "2026-11-27", universum) })
        assertNull(TranskriptPaket.fileOf("../transkripte/AAA.json.gz"))
        assertNull(TranskriptPaket.fileOf("a/AAA.json.gz"))
        assertNull(TranskriptPaket.fileOf("a\\AAA.json.gz"))
    }

    @Test fun startupReadsOnlyStateAndCleansLeftovers() {
        File(ziel, "transkripte.neu").mkdirs()
        File(ziel, "transkripte.neu/x.json.gz").writeBytes(byteArrayOf(1))
        TranskriptPaket.startUp(ziel)
        assertFalse(File(ziel, "transkripte.neu").exists())
        assertTrue(TranskriptPaket.zustand.value is TranskriptPaket.Zustand.Fehlt)
        assertNull(TranskriptPaket.fileOf("AAA.json.gz"))
    }

    // Nothing starts the import on its own: only the card and the import section (calls of importTranscriptFile)
    @Test fun onlyTheUiStartsTheImport() {
        val java = listOf("src/main/java", "app/src/main/java", "../app/src/main/java").map { File(it) }.first { File(it, "app/tryfolio/AppState.kt").isFile }
        val treffer = java.walkTopDown().filter { it.isFile && it.extension == "kt" }.filter { f ->
            f.readLines().any { z -> !z.trimStart().startsWith("//") && (z.contains("importTranscriptFile(") || z.contains("TranskriptPaket.importieren(")) }
        }.map { it.name }.toSet()
        assertEquals(setOf("AppState.kt", "TranskriptPaketKarte.kt", "ImportBereich.kt"), treffer)
    }

    // The app never fetches the file itself: the app's source code contains no request to Hugging Face except the link the browser opens
    @Test fun appDoesNotFetchHuggingFace() {
        val java = listOf("src/main/java", "app/src/main/java", "../app/src/main/java").map { File(it) }.first { File(it, "app/tryfolio/AppState.kt").isFile }
        val treffer = java.walkTopDown().filter { it.isFile && it.extension == "kt" }.filter { f ->
            f.readLines().any { z -> !z.trimStart().startsWith("//") && z.contains("huggingface.co") }
        }.map { it.name }.toSet()
        assertTrue(treffer.toString(), "TranskriptPaket.kt" in treffer)
        assertFalse("TranskriptPaketKarte.kt" in treffer || "AppState.kt" in treffer || "ImportBereich.kt" in treffer)
        val karte = java.walkTopDown().first { it.name == "TranskriptPaketKarte.kt" }.readText()
        assertTrue(karte.contains("uri.openUri(TranskriptPaket.DATEISEITE)"))
        assertFalse(karte.contains("MarketApi"))
    }
}
