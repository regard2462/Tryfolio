package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

// plausibility rules of the update run (tools/aktualisieren.py) and status calculation. The same test vectors are
// in tools/test_aktualisieren.py, so that script and app compute identically.
class Fassung083DatenstandTest {

    private fun listOfItems(n: Int) = (1..n).joinToString(",", "[", "]") { it.toString() }
    private fun fileOf(stand: String?, n: Int, extra: String = "") =
        "{" + (if (stand != null) "\"stand\":\"$stand\"," else "") + "\"a\":${listOfItems(n)}$extra}"

    @Test fun rowCountForListsAndObjects() {
        assertEquals(5, DatenPlausibel.linesFor(DatenPlausibel.asObject("""{"a":[1,2,3],"b":{"x":1,"y":2},"c":"text"}""")))
        assertEquals(1, DatenPlausibel.linesFor(DatenPlausibel.asObject("""{"stand":"2026-11-01"}""")))
        assertEquals(0, DatenPlausibel.linesFor(null))
    }

    @Test fun dateFromTheDateFields() {
        assertEquals("2026-11-17", DatenPlausibel.asOfDateOf(DatenPlausibel.asObject("""{"stand":"2026-11-17"}""")))
        assertEquals("2026-10-01", DatenPlausibel.asOfDateOf(DatenPlausibel.asObject("""{"stand":"2026-10"}""")))
        assertEquals("2026-06-30", DatenPlausibel.asOfDateOf(DatenPlausibel.asObject("""{"stichtag":"2026-06-30"}""")))
        assertEquals("", DatenPlausibel.asOfDateOf(DatenPlausibel.asObject("""{"stand":"gestern"}""")))
        assertEquals("", DatenPlausibel.asOfDateOf(DatenPlausibel.asObject("""{"a":[1]}""")))
    }

    @Test fun daysOld() {
        val heute = LocalDate.parse("2026-11-23")
        assertEquals(6, DatenPlausibel.ageInDays("2026-11-17", heute))
        assertEquals(53, DatenPlausibel.ageInDays("2026-10-01", heute))
        assertEquals(0, DatenPlausibel.ageInDays("2026-11-23", heute))
        assertNull(DatenPlausibel.ageInDays("", heute))
        assertNull(DatenPlausibel.ageInDays("unlesbar", heute))
    }

    @Test fun deadlineIsAtLeastFourteenDays() {
        assertEquals(14, DatenPlausibel.maxAgeDays(1))
        assertEquals(14, DatenPlausibel.maxAgeDays(7))
        assertEquals(30, DatenPlausibel.maxAgeDays(30))
        assertEquals(91, DatenPlausibel.maxAgeDays(0))
        val heute = LocalDate.parse("2026-11-23")
        assertFalse(DatenPlausibel.isTooOld("2026-11-09", 7, heute))
        assertTrue(DatenPlausibel.isTooOld("2026-11-08", 7, heute))
        assertFalse(DatenPlausibel.isTooOld("2026-10-25", 30, heute))
        assertTrue(DatenPlausibel.isTooOld("", 30, heute))
    }

    @Test fun schedulableFilePassesValidation() {
        assertNull(DatenPlausibel.verify(fileOf("2026-11-01", 100), fileOf("2026-11-20", 120), minZeilen = 50, pflicht = listOf("a")))
    }

    @Test fun noObjectMissingRequiredFieldOrTooFewRows() {
        assertEquals("kein JSON-Objekt", DatenPlausibel.verify(null, "[1,2]"))
        assertEquals("kein JSON-Objekt", DatenPlausibel.verify(null, "<html>"))
        assertNotNull(DatenPlausibel.verify(null, fileOf("2026-11-20", 10), pflicht = listOf("b")))
        assertNotNull(DatenPlausibel.verify(null, fileOf("2026-11-20", 10), minZeilen = 400))
        assertNull(DatenPlausibel.verify(null, fileOf("2026-11-20", 400), minZeilen = 400))
    }

    @Test fun rowsMayNotDropByMoreThanThirtyPercent() {
        assertNull(DatenPlausibel.verify(fileOf("2026-11-01", 100), fileOf("2026-11-20", 70)))
        assertNotNull(DatenPlausibel.verify(fileOf("2026-11-01", 100), fileOf("2026-11-20", 69)))
    }

    @Test fun sizeMayNotFallBelowHalf() {
        // same number of rows, but bytes halved: "xxxxxxxx" instead of short numbers
        val alt = fileOf("2026-11-01", 10, ",\"text\":\"" + "x".repeat(1000) + "\"")
        val neu = fileOf("2026-11-20", 10)
        assertEquals("Groesse unter 50 Prozent", DatenPlausibel.verify(alt, neu))
        assertNull(DatenPlausibel.verify(alt, fileOf("2026-11-20", 10, ",\"text\":\"" + "x".repeat(600) + "\"")))
    }

    @Test fun dateMayNotGoBackButEqualIsAllowed() {
        assertNotNull(DatenPlausibel.verify(fileOf("2026-11-17", 10), fileOf("2026-11-16", 10)))
        assertNull(DatenPlausibel.verify(fileOf("2026-11-17", 10), fileOf("2026-11-17", 10)))
        assertNotNull(DatenPlausibel.verify(fileOf("2026-11-17", 10), fileOf(null, 10)))
        assertNull(DatenPlausibel.verify(fileOf(null, 10), fileOf(null, 10)))
        // YYYY-MM counts as the first of the month
        assertNull(DatenPlausibel.verify(fileOf("2026-10", 10), fileOf("2026-11", 10)))
        assertNotNull(DatenPlausibel.verify(fileOf("2026-11", 10), fileOf("2026-10", 10)))
    }

    // the delivered files themselves must pass the rules against themselves (form, status readable). Fixed statuses or
    // row counts are deliberately not checked here, so that a run of the update does not break the test.
    @Test fun shippedCopytradingFilesAreWellFormed() {
        val ordner = listOf("app/src/main/assets/copytrading", "src/main/assets/copytrading", "../app/src/main/assets/copytrading").map { File(it) }.firstOrNull { it.isDirectory }
        assertNotNull(ordner)
        for (name in listOf("kongress.json", "personen.json", "investoren.json", "senat.json", "haus.json")) {
            val text = File(ordner, name).readText(Charsets.UTF_8)
            assertNull(name, DatenPlausibel.verify(text, text))
            assertTrue(name, DatenPlausibel.asOfDateOf(DatenPlausibel.asObject(text)).isNotEmpty())
        }
    }
}
