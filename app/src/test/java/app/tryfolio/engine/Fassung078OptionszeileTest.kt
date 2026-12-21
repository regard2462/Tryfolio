package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Structure of the option rows: name in the header, decimals of the premium, warning threshold of the spread, columns of pairs and table.
class Fassung078OptionszeileTest {

    @Test
    fun nameStattKuerzel() {
        assertEquals("Novo Nordisk", Optionszeile.name("NOV.DE", null, null, "Novo Nordisk"))
        assertEquals("Novo Nordisk A/S", Optionszeile.name("NOV.DE", null, "Novo Nordisk A/S", "Novo Nordisk"))
        assertEquals("Apple", Optionszeile.name("AAPL", "Apple", "Apple Inc.", "Apple Inc"))
        // A name that only repeats the symbol does not count
        assertEquals("Novo Nordisk", Optionszeile.name("NOV.DE", "NOV.DE", "", "Novo Nordisk"))
        assertEquals("XYZ", Optionszeile.name("XYZ", null, " ", "XYZ"))
    }

    @Test
    fun praemieMitZweiStellenWennNichtFeiner() {
        assertEquals(2, Optionszeile.praemieStellen(0.48))
        assertEquals(2, Optionszeile.praemieStellen(0.35))
        assertEquals(2, Optionszeile.praemieStellen(3.2))
        assertEquals(2, Optionszeile.praemieStellen(12.0))
        assertEquals(2, Optionszeile.praemieStellen(0.0))
        assertEquals(3, Optionszeile.praemieStellen(0.125))
        assertEquals(4, Optionszeile.praemieStellen(0.0375))
        assertEquals(4, Optionszeile.praemieStellen(0.00005))
    }

    @Test
    fun spanneUeberZwanzigProzentWarnt() {
        assertFalse(Optionszeile.spanneHoch(null))
        assertFalse(Optionszeile.spanneHoch(0.099))
        assertFalse(Optionszeile.spanneHoch(0.20))
        assertTrue(Optionszeile.spanneHoch(0.201))
        assertTrue(Optionszeile.spanneHoch(0.803))
    }

    @Test
    fun paareJeZeileNachBreite() {
        // Four narrow pairs fit side by side: (800 - 3 * 30) / 4 = 177
        assertEquals(4, Optionszeile.spalten(listOf(100, 120, 90, 170), 800, 30))
        // The widest pair needs more than a quarter: two rows of two each
        assertEquals(2, Optionszeile.spalten(listOf(100, 120, 90, 300), 800, 30))
        // An exact fit counts as fitting: (800 - 30) / 2 = 385
        assertEquals(2, Optionszeile.spalten(listOf(385, 10, 10, 10), 800, 30))
        // Even half is not enough: one row per pair
        assertEquals(1, Optionszeile.spalten(listOf(386, 10, 10, 10), 800, 30))
        // Five pairs: all, otherwise three, otherwise two
        assertEquals(5, Optionszeile.spalten(listOf(50, 50, 50, 50, 50), 800, 30))
        assertEquals(3, Optionszeile.spalten(listOf(200, 50, 50, 50, 50), 800, 30))
        assertEquals(2, Optionszeile.spalten(listOf(300, 50, 50, 50, 50), 800, 30))
        // Three pairs
        assertEquals(3, Optionszeile.spalten(listOf(200, 200, 200), 800, 30))
        assertEquals(2, Optionszeile.spalten(listOf(300, 200, 200), 800, 30))
        // One pair or none
        assertEquals(1, Optionszeile.spalten(listOf(100), 800, 30))
        assertEquals(1, Optionszeile.spalten(emptyList(), 800, 30))
        // Large font on a narrow device: label wider than half the row
        assertEquals(1, Optionszeile.spalten(listOf(160, 250, 330, 380), 640, 24))
    }

    @Test
    fun tabelleNurWennAlleSpaltenPassen() {
        assertTrue(Optionszeile.tabellePasst(listOf(200, 200, 150, 160), 800, 30))
        assertTrue(Optionszeile.tabellePasst(listOf(200, 200, 150, 160), 800, 30))
        assertFalse(Optionszeile.tabellePasst(listOf(200, 200, 150, 161), 800, 30))
        assertFalse(Optionszeile.tabellePasst(emptyList(), 800, 30))
    }
}
