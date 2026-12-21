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

    private fun liste(n: Int) = (1..n).joinToString(",", "[", "]") { it.toString() }
    private fun datei(stand: String?, n: Int, extra: String = "") =
        "{" + (if (stand != null) "\"stand\":\"$stand\"," else "") + "\"a\":${liste(n)}$extra}"

    @Test fun zeilenZaehlenListenUndObjekte() {
        assertEquals(5, DatenPlausibel.zeilen(DatenPlausibel.objekt("""{"a":[1,2,3],"b":{"x":1,"y":2},"c":"text"}""")))
        assertEquals(1, DatenPlausibel.zeilen(DatenPlausibel.objekt("""{"stand":"2026-11-01"}""")))
        assertEquals(0, DatenPlausibel.zeilen(null))
    }

    @Test fun standAusDenStandfeldern() {
        assertEquals("2026-11-17", DatenPlausibel.standVon(DatenPlausibel.objekt("""{"stand":"2026-11-17"}""")))
        assertEquals("2026-10-01", DatenPlausibel.standVon(DatenPlausibel.objekt("""{"stand":"2026-10"}""")))
        assertEquals("2026-06-30", DatenPlausibel.standVon(DatenPlausibel.objekt("""{"stichtag":"2026-06-30"}""")))
        assertEquals("", DatenPlausibel.standVon(DatenPlausibel.objekt("""{"stand":"gestern"}""")))
        assertEquals("", DatenPlausibel.standVon(DatenPlausibel.objekt("""{"a":[1]}""")))
    }

    @Test fun alterInTagen() {
        val heute = LocalDate.parse("2026-11-23")
        assertEquals(6, DatenPlausibel.alterTage("2026-11-17", heute))
        assertEquals(53, DatenPlausibel.alterTage("2026-10-01", heute))
        assertEquals(0, DatenPlausibel.alterTage("2026-11-23", heute))
        assertNull(DatenPlausibel.alterTage("", heute))
        assertNull(DatenPlausibel.alterTage("unlesbar", heute))
    }

    @Test fun fristIstMindestensVierzehnTage() {
        assertEquals(14, DatenPlausibel.frist(1))
        assertEquals(14, DatenPlausibel.frist(7))
        assertEquals(30, DatenPlausibel.frist(30))
        assertEquals(91, DatenPlausibel.frist(0))
        val heute = LocalDate.parse("2026-11-23")
        assertFalse(DatenPlausibel.zuAlt("2026-11-09", 7, heute))
        assertTrue(DatenPlausibel.zuAlt("2026-11-08", 7, heute))
        assertFalse(DatenPlausibel.zuAlt("2026-10-25", 30, heute))
        assertTrue(DatenPlausibel.zuAlt("", 30, heute))
    }

    @Test fun planbareDateiBestehtDiePruefung() {
        assertNull(DatenPlausibel.pruefen(datei("2026-11-01", 100), datei("2026-11-20", 120), minZeilen = 50, pflicht = listOf("a")))
    }

    @Test fun keinObjektOderPflichtfeldFehltOderZuWenigZeilen() {
        assertEquals("kein JSON-Objekt", DatenPlausibel.pruefen(null, "[1,2]"))
        assertEquals("kein JSON-Objekt", DatenPlausibel.pruefen(null, "<html>"))
        assertNotNull(DatenPlausibel.pruefen(null, datei("2026-11-20", 10), pflicht = listOf("b")))
        assertNotNull(DatenPlausibel.pruefen(null, datei("2026-11-20", 10), minZeilen = 400))
        assertNull(DatenPlausibel.pruefen(null, datei("2026-11-20", 400), minZeilen = 400))
    }

    @Test fun zeilenDuerfenNichtUmMehrAlsDreissigProzentFallen() {
        assertNull(DatenPlausibel.pruefen(datei("2026-11-01", 100), datei("2026-11-20", 70)))
        assertNotNull(DatenPlausibel.pruefen(datei("2026-11-01", 100), datei("2026-11-20", 69)))
    }

    @Test fun groesseDarfNichtUnterDieHaelfteFallen() {
        // same number of rows, but bytes halved: "xxxxxxxx" instead of short numbers
        val alt = datei("2026-11-01", 10, ",\"text\":\"" + "x".repeat(1000) + "\"")
        val neu = datei("2026-11-20", 10)
        assertEquals("Groesse unter 50 Prozent", DatenPlausibel.pruefen(alt, neu))
        assertNull(DatenPlausibel.pruefen(alt, datei("2026-11-20", 10, ",\"text\":\"" + "x".repeat(600) + "\"")))
    }

    @Test fun standDarfNichtAelterWerdenAberGleichIstErlaubt() {
        assertNotNull(DatenPlausibel.pruefen(datei("2026-11-17", 10), datei("2026-11-16", 10)))
        assertNull(DatenPlausibel.pruefen(datei("2026-11-17", 10), datei("2026-11-17", 10)))
        assertNotNull(DatenPlausibel.pruefen(datei("2026-11-17", 10), datei(null, 10)))
        assertNull(DatenPlausibel.pruefen(datei(null, 10), datei(null, 10)))
        // YYYY-MM counts as the first of the month
        assertNull(DatenPlausibel.pruefen(datei("2026-10", 10), datei("2026-11", 10)))
        assertNotNull(DatenPlausibel.pruefen(datei("2026-11", 10), datei("2026-10", 10)))
    }

    // the delivered files themselves must pass the rules against themselves (form, status readable). Fixed statuses or
    // row counts are deliberately not checked here, so that a run of the update does not break the test.
    @Test fun gelieferteCopytradingDateienSindFormgerecht() {
        val ordner = listOf("app/src/main/assets/copytrading", "src/main/assets/copytrading", "../app/src/main/assets/copytrading").map { File(it) }.firstOrNull { it.isDirectory }
        assertNotNull(ordner)
        for (name in listOf("kongress.json", "personen.json", "investoren.json", "senat.json", "haus.json")) {
            val text = File(ordner, name).readText(Charsets.UTF_8)
            assertNull(name, DatenPlausibel.pruefen(text, text))
            assertTrue(name, DatenPlausibel.standVon(DatenPlausibel.objekt(text)).isNotEmpty())
        }
    }
}
