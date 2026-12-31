package app.tryfolio.engine

import app.tryfolio.market.LmeLagerAbruf
import app.tryfolio.market.MarketApi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class Fassung078LmeEinlesenTest {

    private fun text(ref: String, t: String) = "<c r=\"$ref\" t=\"inlineStr\"><is><t>$t</t></is></c>"
    private fun numberFrom(ref: String, v: Long) = "<c r=\"$ref\" t=\"n\"><v>$v</v></c>"

    private fun excelFixture(d: LocalDate) = d.toEpochDay() + 25_569L

    // Header row and per date one row with copper and tin
    private fun xlsx(tage: List<Pair<LocalDate, Long>>): ByteArray {
        val zeilen = ArrayList<String>()
        zeilen += text("A1", "BusinessDate") + text("B1", "CA") + text("C1", "SN")
        for ((i, t) in tage.withIndex()) zeilen += numberFrom("A${i + 2}", excelFixture(t.first)) + numberFrom("B${i + 2}", t.second) + numberFrom("C${i + 2}", 100)
        val blatt = "<worksheet><sheetData>" + zeilen.mapIndexed { i, z -> "<row r=\"${i + 1}\">$z</row>" }.joinToString("") + "</sheetData></worksheet>"
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml")); z.write(blatt.toByteArray()); z.closeEntry()
        }
        return out.toByteArray()
    }

    private fun fetchRun(ordner: File) = LmeLagerAbruf(MarketApi(), ordner)

    @Test fun importAndLoadTwoMonths(): Unit = runBlocking {
        val ordner = Files.createTempDirectory("lme").toFile()
        val a = fetchRun(ordner)
        val daten = xlsx(
            listOf(
                LocalDate.of(2026, 9, 29) to 1_000L, LocalDate.of(2026, 9, 30) to 1_100L,
                LocalDate.of(2026, 10, 1) to 1_200L, LocalDate.of(2026, 10, 30) to 1_300L,
            ),
        )
        assertEquals(4, a.readIn(daten))
        // A new instance reads from disk
        val e = fetchRun(ordner).loadFrom(LocalDate.of(2026, 11, 12))
        assertEquals(4, e.tage.size)
        assertEquals(setOf(9, 10), e.tage.map { LocalDate.ofEpochDay(it.tag).monthValue }.toSet())
        val stand = LmeLager.evaluate(e.tage)!!
        assertEquals(1_300.0, stand.metalle.first().tonnen, 1e-9)
        assertEquals(setOf("stocks-2026-09.txt", "stocks-2026-10.txt"), ordner.list()!!.toSet())

        // New days are added to the month, the other days stay
        assertEquals(1, a.readIn(xlsx(listOf(LocalDate.of(2026, 10, 15) to 5L))))
        val neu = a.loadFrom(LocalDate.of(2026, 11, 12))
        assertEquals(5, neu.tage.size)
        assertTrue(neu.tage.any { it.bestand["CA"] == 5.0 })
        // Same day is replaced
        assertEquals(1, a.readIn(xlsx(listOf(LocalDate.of(2026, 10, 15) to 6L))))
        val ersetzt = a.loadFrom(LocalDate.of(2026, 11, 12))
        assertEquals(5, ersetzt.tage.size)
        assertEquals(6.0, ersetzt.tage.first { it.tag == LocalDate.of(2026, 10, 15).toEpochDay() }.bestand.getValue("CA"), 0.0)
        ordner.deleteRecursively()
    }

    // A file with only one day of the previous month does not delete the previous month
    @Test fun neighboringDayDoesNotDeleteMonth() = runBlocking<Unit> {
        val ordner = Files.createTempDirectory("lme").toFile()
        val a = fetchRun(ordner)
        a.readIn(xlsx((1..20).map { LocalDate.of(2026, 9, it) to 100L + it }))
        a.readIn(xlsx(listOf(LocalDate.of(2026, 9, 30) to 900L, LocalDate.of(2026, 10, 1) to 910L)))
        val e = a.loadFrom(LocalDate.of(2026, 11, 12))
        assertEquals(22, e.tage.size)
        assertEquals(21, e.tage.count { LocalDate.ofEpochDay(it.tag).monthValue == 9 })
        ordner.deleteRecursively()
    }

    // The current month appears in the history
    @Test fun currentMonthIsLoaded() = runBlocking<Unit> {
        val ordner = Files.createTempDirectory("lme").toFile()
        val a = fetchRun(ordner)
        a.readIn(xlsx(listOf(LocalDate.of(2026, 10, 30) to 1L, LocalDate.of(2026, 11, 2) to 2L, LocalDate.of(2026, 11, 10) to 3L)))
        val e = a.loadFrom(LocalDate.of(2026, 11, 12))
        assertEquals(3, e.tage.size)
        assertEquals(LocalDate.of(2026, 11, 10).toEpochDay(), LmeLager.evaluate(e.tage)!!.tag)
        ordner.deleteRecursively()
    }

    @Test fun nonXlsxYieldsNull() {
        val ordner = Files.createTempDirectory("lme").toFile()
        val a = fetchRun(ordner)
        assertEquals(0, a.readIn("a;b\n1;2".toByteArray()))
        assertEquals(0, a.readIn(ByteArray(0)))
        assertEquals(0, a.readIn(xlsx(emptyList())))
        assertTrue(ordner.list().isNullOrEmpty())
        ordner.deleteRecursively()
    }

    @Test fun noMonthUrlInSource() {
        val wurzel = listOf("src/main/java", "app/src/main/java", "../app/src/main/java").map { File(it) }.first { it.isDirectory }
        val treffer = wurzel.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { "stocks-summary/stocks-" in it.readText() }.map { it.name }.toList()
        assertFalse("Monatsadresse gefunden: $treffer", treffer.isNotEmpty())
    }
}
