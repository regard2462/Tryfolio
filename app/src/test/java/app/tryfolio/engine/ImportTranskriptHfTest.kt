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

// Import der Transkripte des Datensatzes defeatbeta aus einer kleinen Parquet-Datei (erfundener Text, gleiches Schema, mehrere Zeilengruppen
// und Seiten, Woerterbuch mit Rueckfall, Seitenform 1 und 2). Die erwartete Ausgabe erzeugt tools/transkripte/hf_bauen.py auf derselben
// Datei (siehe tools/transkripte/fixture_bauen.py); der Vergleich liest beide Seiten als JSON.
class ImportTranskriptHfTest {
    private lateinit var ziel: File

    private fun datei(vararg pfade: String): File = pfade.map { File(it) }.first { it.exists() }
    private fun probe(name: String) = datei("src/test/resources/import/transkript-hf/$name", "../app/src/test/resources/import/transkript-hf/$name")
    private fun quelle(name: String): ParquetQuelle = ByteQuelle(name, probe(name).readBytes())

    @Before fun vorher() {
        ziel = File.createTempFile("tphf", "").also { it.delete() }
        ParquetKompression.zstd = null
    }

    @After fun nachher() {
        ziel.deleteRecursively()
        ParquetKompression.zstd = null
        TranskriptPaket.fuerTest(null)
    }

    private val universum: Set<String> by lazy {
        ImportTranskriptHf.universum { probe("assets/$it").readBytes() }
    }

    private fun gunzip(f: File) = GZIPInputStream(f.inputStream()).use { it.readBytes() }.decodeToString()

    private fun lauf(name: String, fortschritt: (Long, Long) -> Unit = { _, _ -> }): ImportTranskriptHf.Ergebnis = runBlocking {
        val d = ImportTranskriptHf.erkennen(quelle(name))!!
        ImportTranskriptHf.importieren(d, ziel, "2026-11-27", universum, fortschritt = fortschritt)
    }

    private fun vergleichen() {
        val erwartet = probe("erwartet").listFiles { f -> f.name.endsWith(".json.gz") }!!.sortedBy { it.name }
        val ist = ziel.listFiles { f -> f.name.endsWith(".json.gz") }!!.sortedBy { it.name }
        assertEquals(erwartet.map { it.name }, ist.map { it.name })
        for ((e, i) in erwartet.zip(ist)) assertEquals(e.name, Json.parseToJsonElement(gunzip(e)), Json.parseToJsonElement(gunzip(i)))
        assertEquals(File(probe("erwartet"), "stand.txt").readText(), File(ziel, "stand.txt").readText())
    }

    @Test fun universumAusDenMitgliederlisten() {
        // Eintraege mit Austrittstag (OLD) und fremde Laender (BBBX) gehoeren nicht dazu
        assertEquals(setOf("AAA", "BRK.B", "DDD", "CCC", "NOPE"), universum)
    }

    @Test fun snappySeitenform1MitGleicherAusgabeWieDasBezugswerkzeug() {
        val e = lauf("mini_snappy_v1.parquet")
        assertEquals(4, e.werte)
        assertEquals(7, e.transkripte)
        assertEquals("2026-08-01", e.stand)
        assertEquals(listOf("NOPE"), e.ohneTreffer)
        assertEquals(38, e.defekt)
        vergleichen()
    }

    @Test fun gzipSeitenform2MitGleicherAusgabe() {
        lauf("mini_gzip_v2.parquet")
        vergleichen()
    }

    @Test fun zstdOhneBibliothekMeldetDieKompression() {
        val d = ImportTranskriptHf.erkennen(quelle("mini_zstd_v1.parquet"))!!
        try {
            runBlocking { ImportTranskriptHf.importieren(d, ziel, "2026-11-27", universum) }
            fail("ZSTD ohne Bibliothek muss scheitern")
        } catch (e: ParquetFehler) {
            assertEquals("kompression", e.art)
        }
    }

    @Test fun andereDateienWerdenNichtErkannt() {
        assertNull(ImportTranskriptHf.erkennen(ByteQuelle("a.csv", "a,b\n1,2\n".toByteArray())))
        assertNull(ImportTranskriptHf.erkennen(ByteQuelle("leer", ByteArray(0))))
        assertNull(ImportTranskriptHf.erkennen(ByteQuelle("x.parquet", "PAR1".toByteArray() + ByteArray(40) + "PAR1".toByteArray())))
        // Parquet mit anderem Schema (Optionskette)
        val b = datei("src/test/resources/import/optionen/databento_AAPL_zstd.parquet", "../app/src/test/resources/import/optionen/databento_AAPL_zstd.parquet").readBytes()
        assertNull(ImportTranskriptHf.erkennen(ByteQuelle("o.parquet", b)))
        assertNotNull(ImportTranskriptHf.erkennen(quelle("mini_snappy_v1.parquet")))
    }

    @Test fun fortschrittSteigtUndEndetBeiDerDateigroesse() {
        val werte = ArrayList<Long>()
        var gesamt = 0L
        lauf("mini_snappy_v1.parquet") { g, ges -> werte.add(g); gesamt = ges }
        assertEquals(probe("mini_snappy_v1.parquet").length(), gesamt)
        assertEquals(gesamt, werte.last())
        assertTrue(werte.all { it in 0..gesamt })
        assertTrue(werte.zipWithNext().all { it.first <= it.second })
    }

    @Test fun abbruchWirftUndLaesstKeinenStandStehen() {
        val d = ImportTranskriptHf.erkennen(quelle("mini_snappy_v1.parquet"))!!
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

    @Test fun bereinigenWieImBezugswerkzeug() {
        assertEquals("it's fine" to 1, ImportTranskriptHf.bereinigen("it�s fine "))
        assertEquals("ab" to 1, ImportTranskriptHf.bereinigen("ab�"))
        assertEquals("1 2" to 1, ImportTranskriptHf.bereinigen("1� 2"))
        assertEquals("a'b'c" to 2, ImportTranskriptHf.bereinigen("a�b�c"))
        assertEquals("x" to 0, ImportTranskriptHf.bereinigen("  x\n"))
        // Nur lateinische Buchstaben ohne Akzent zaehlen als Buchstaben
        assertEquals("üa" to 1, ImportTranskriptHf.bereinigen("ü�a"))
    }

    // ------------------------------------------------------------ Speicher der App

    @Test fun paketImportLegtDieDateienAbUndTranskripteHfLiestSie() {
        TranskriptPaket.fuerTest(ziel)
        val e = runBlocking { TranskriptPaket.importieren(quelle("mini_snappy_v1.parquet"), "2026-11-27", universum) }!!
        assertEquals(4, e.werte)
        val z = TranskriptPaket.zustand.value as TranskriptPaket.Zustand.Da
        assertEquals("2026-08-01", z.stand)
        assertTrue(z.bytes > 0)
        assertFalse(File(ziel, "transkripte.neu").exists())
        val p = runBlocking { TranskripteHf.quelle.lesen("BRK-B") }!!
        assertEquals("2026-08-01", p.datum)
        assertTrue(p.absaetze.isNotEmpty())
        assertEquals(2, TranskripteHf.quelle.alle("AAA").size)
        assertEquals("2026-08-01", TranskripteHf.stand())
    }

    @Test fun falscheDateiLaesstEinenVorhandenenStandStehen() {
        TranskriptPaket.fuerTest(ziel)
        assertNotNull(runBlocking { TranskriptPaket.importieren(quelle("mini_snappy_v1.parquet"), "2026-11-27", universum) })
        val vorher = File(ziel, "transkripte").list()!!.sorted()
        assertNull(runBlocking { TranskriptPaket.importieren(ByteQuelle("x.csv", "a,b\n".toByteArray()), "2026-11-27", universum) })
        assertTrue(TranskriptPaket.zustand.value is TranskriptPaket.Zustand.Da)
        assertEquals(vorher, File(ziel, "transkripte").list()!!.sorted())
        assertFalse(File(ziel, "transkripte.neu").exists())
    }

    @Test fun falscheDateiOhneStandMeldetDenFehler() {
        TranskriptPaket.fuerTest(ziel)
        assertNull(runBlocking { TranskriptPaket.importieren(ByteQuelle("x.csv", "a,b\n".toByteArray()), "2026-11-27", universum) })
        assertEquals(TranskriptPaket.Fehler.DATEI, (TranskriptPaket.zustand.value as TranskriptPaket.Zustand.Misslungen).art)
        assertNull(runBlocking { TranskriptPaket.importieren(quelle("mini_zstd_v1.parquet"), "2026-11-27", universum) })
        assertEquals(TranskriptPaket.Fehler.KOMPRESSION, (TranskriptPaket.zustand.value as TranskriptPaket.Zustand.Misslungen).art)
        assertFalse(File(ziel, "transkripte").exists())
        assertFalse(File(ziel, "transkripte.neu").exists())
    }

    @Test fun neuerImportErsetztDenAltenStandUndLoeschenRaeumtAuf() {
        TranskriptPaket.fuerTest(ziel)
        assertNotNull(runBlocking { TranskriptPaket.importieren(quelle("mini_gzip_v2.parquet"), "2026-11-27", universum) })
        assertNotNull(TranskriptPaket.datei("AAA.json.gz"))
        // Anderer Zeitpunkt: weniger Werte, kein Rest des alten Standes
        assertNotNull(runBlocking { TranskriptPaket.importieren(quelle("mini_gzip_v2.parquet"), "2026-03-15", setOf("DDD")) })
        assertNull(TranskriptPaket.datei("AAA.json.gz"))
        assertNotNull(TranskriptPaket.datei("DDD.json.gz"))
        assertEquals(setOf("DDD.json.gz", "stand.txt"), File(ziel, "transkripte").list()!!.toSet())
        TranskriptPaket.loeschen()
        assertTrue(TranskriptPaket.zustand.value is TranskriptPaket.Zustand.Fehlt)
        assertFalse(File(ziel, "transkripte").exists())
        assertNull(TranskriptPaket.datei("DDD.json.gz"))
    }

    @Test fun dateinamenMitPfadwerdenNichtGelesen() {
        TranskriptPaket.fuerTest(ziel)
        assertNotNull(runBlocking { TranskriptPaket.importieren(quelle("mini_snappy_v1.parquet"), "2026-11-27", universum) })
        assertNull(TranskriptPaket.datei("../transkripte/AAA.json.gz"))
        assertNull(TranskriptPaket.datei("a/AAA.json.gz"))
        assertNull(TranskriptPaket.datei("a\\AAA.json.gz"))
    }

    @Test fun startenLiestNurDenStandUndRaeumtResteAuf() {
        File(ziel, "transkripte.neu").mkdirs()
        File(ziel, "transkripte.neu/x.json.gz").writeBytes(byteArrayOf(1))
        TranskriptPaket.starten(ziel)
        assertFalse(File(ziel, "transkripte.neu").exists())
        assertTrue(TranskriptPaket.zustand.value is TranskriptPaket.Zustand.Fehlt)
        assertNull(TranskriptPaket.datei("AAA.json.gz"))
    }

    // Nichts startet den Import von selbst: nur die Karte und der Importbereich (Aufrufe von transkriptDateiImport)
    @Test fun nurDieOberflaecheStartetDenImport() {
        val java = listOf("src/main/java", "app/src/main/java", "../app/src/main/java").map { File(it) }.first { File(it, "app/tryfolio/AppState.kt").isFile }
        val treffer = java.walkTopDown().filter { it.isFile && it.extension == "kt" }.filter { f ->
            f.readLines().any { z -> !z.trimStart().startsWith("//") && (z.contains("transkriptDateiImport(") || z.contains("TranskriptPaket.importieren(")) }
        }.map { it.name }.toSet()
        assertEquals(setOf("AppState.kt", "TranskriptPaketKarte.kt", "ImportBereich.kt"), treffer)
    }

    // Die App holt die Datei nie selbst: im Quelltext der App steht keine Anfrage an Hugging Face ausser dem Link, den der Browser oeffnet
    @Test fun dieAppRuftHuggingFaceNichtAb() {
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
