package app.tryfolio.desktop

import app.tryfolio.engine.ImportTranskriptHf
import app.tryfolio.engine.ParquetKompression
import app.tryfolio.plattform.DateiQuelle
import app.tryfolio.plattform.ImportDesktop
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

// Import of the real file stock_earning_call_transcripts.parquet on the desktop (several GB, ZSTD, over 2 GB in size). Only with the environment variable
// TRYFOLIO_HF_PARQUET (path of the file); without it the test is skipped. Optional: TRYFOLIO_HF_ERWARTET (folder with the output of
// tools/transkripte/hf_bauen.py, same data and same day in TRYFOLIO_HF_HEUTE) for the file-by-file comparison,
// TRYFOLIO_HF_BERICHT (file for duration and memory usage). With -Ptryfolio.testheap=384m the test JVM runs with a small heap.
class ImportTranskriptHfEchtTest {
    @After fun nachher() {
        ParquetKompression.zstd = null
    }

    private fun gunzip(f: File) = GZIPInputStream(f.inputStream()).use { it.readBytes() }.decodeToString()

    @Test fun echteDateiGibtDieAusgabeDesBezugswerkzeugs() {
        val pfad = System.getenv("TRYFOLIO_HF_PARQUET")
        assumeTrue("TRYFOLIO_HF_PARQUET nicht gesetzt", !pfad.isNullOrBlank())
        ImportDesktop.zstdInstallieren()
        val heute = System.getenv("TRYFOLIO_HF_HEUTE") ?: "2026-11-27"
        val ziel = File.createTempFile("hfecht", "").also { it.delete() }
        val assets = listOf("src/main/assets", "../app/src/main/assets").map { File(it) }.first { File(it, "katalog.json").isFile }
        val universum = ImportTranskriptHf.universum { File(assets, it).readBytes() }
        val rt = Runtime.getRuntime()
        val ende = java.util.concurrent.atomic.AtomicBoolean(false)
        val spitzeRef = java.util.concurrent.atomic.AtomicLong(0)
        val messer = Thread {
            while (!ende.get()) { spitzeRef.accumulateAndGet(rt.totalMemory() - rt.freeMemory()) { a, b -> maxOf(a, b) }; Thread.sleep(25) }
        }.apply { isDaemon = true; start() }
        val quelle = DateiQuelle(File(pfad))
        val t0 = System.nanoTime()
        val letzter = LongArray(1)
        val erg = try {
            runBlocking {
                val d = ImportTranskriptHf.erkennen(quelle)!!
                ImportTranskriptHf.importieren(d, ziel, heute, universum) { g, _ -> letzter[0] = g }
            }
        } finally {
            ende.set(true)
            quelle.schliessen()
        }
        val dauer = (System.nanoTime() - t0) / 1_000_000_000.0
        val dateien = ziel.listFiles { f -> f.name.endsWith(".json.gz") }!!.sortedBy { it.name }
        val spitze = spitzeRef.get()
        val bericht = "dauer=%.1fs heapMax=%dMB heapSpitze=%dMB werte=%d transkripte=%d bytes=%d stand=%s defekt=%d ohneTreffer=%s"
            .format(dauer, rt.maxMemory() shr 20, spitze shr 20, erg.werte, erg.transkripte, erg.bytes, erg.stand, erg.defekt, erg.ohneTreffer)
        System.getenv("TRYFOLIO_HF_BERICHT")?.let { File(it).writeText(bericht + "\n") }
        assertEquals(dateien.size, erg.werte)
        assertEquals(quelle.laenge, letzter[0])
        val erwartetOrdner = System.getenv("TRYFOLIO_HF_ERWARTET")?.takeIf { it.isNotBlank() }?.let { File(it) }
        try {
            if (erwartetOrdner != null) {
                val erwartet = erwartetOrdner.listFiles { f -> f.name.endsWith(".json.gz") }!!.sortedBy { it.name }
                assertEquals(erwartet.map { it.name }, dateien.map { it.name })
                for ((e, i) in erwartet.zip(dateien)) assertEquals(e.name, Json.parseToJsonElement(gunzip(e)), Json.parseToJsonElement(gunzip(i)))
                assertEquals(File(erwartetOrdner, "stand.txt").readText(), File(ziel, "stand.txt").readText())
            } else assertTrue(erg.werte > 400)
        } finally {
            if (System.getenv("TRYFOLIO_HF_BEHALTEN") == null) ziel.deleteRecursively()
            else File(System.getenv("TRYFOLIO_HF_BEHALTEN")).let { it.deleteRecursively(); ziel.copyRecursively(it); ziel.deleteRecursively() }
        }
    }
}
