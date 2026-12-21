package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Structure of the option rows: name in the header, decimals of the premium, warning threshold of the spread, columns of pairs and table.
class Fassung078OptionszeileTest {

    @Test
    fun nameInsteadOfTicker() {
        assertEquals("Novo Nordisk", Optionszeile.name("NOV.DE", null, null, "Novo Nordisk"))
        assertEquals("Novo Nordisk A/S", Optionszeile.name("NOV.DE", null, "Novo Nordisk A/S", "Novo Nordisk"))
        assertEquals("Apple", Optionszeile.name("AAPL", "Apple", "Apple Inc.", "Apple Inc"))
        // A name that only repeats the symbol does not count
        assertEquals("Novo Nordisk", Optionszeile.name("NOV.DE", "NOV.DE", "", "Novo Nordisk"))
        assertEquals("XYZ", Optionszeile.name("XYZ", null, " ", "XYZ"))
    }

    @Test
    fun premiumWithTwoDecimalsUnlessFiner() {
        assertEquals(2, Optionszeile.premiumDecimals(0.48))
        assertEquals(2, Optionszeile.premiumDecimals(0.35))
        assertEquals(2, Optionszeile.premiumDecimals(3.2))
        assertEquals(2, Optionszeile.premiumDecimals(12.0))
        assertEquals(2, Optionszeile.premiumDecimals(0.0))
        assertEquals(3, Optionszeile.premiumDecimals(0.125))
        assertEquals(4, Optionszeile.premiumDecimals(0.0375))
        assertEquals(4, Optionszeile.premiumDecimals(0.00005))
    }

    @Test
    fun spreadOverTwentyPercentWarns() {
        assertFalse(Optionszeile.isSpreadHigh(null))
        assertFalse(Optionszeile.isSpreadHigh(0.099))
        assertFalse(Optionszeile.isSpreadHigh(0.20))
        assertTrue(Optionszeile.isSpreadHigh(0.201))
        assertTrue(Optionszeile.isSpreadHigh(0.803))
    }

    @Test
    fun pairsPerRowByWidth() {
        // Four narrow pairs fit side by side: (800 - 3 * 30) / 4 = 177
        assertEquals(4, Optionszeile.columnsOf(listOf(100, 120, 90, 170), 800, 30))
        // The widest pair needs more than a quarter: two rows of two each
        assertEquals(2, Optionszeile.columnsOf(listOf(100, 120, 90, 300), 800, 30))
        // An exact fit counts as fitting: (800 - 30) / 2 = 385
        assertEquals(2, Optionszeile.columnsOf(listOf(385, 10, 10, 10), 800, 30))
        // Even half is not enough: one row per pair
        assertEquals(1, Optionszeile.columnsOf(listOf(386, 10, 10, 10), 800, 30))
        // Five pairs: all, otherwise three, otherwise two
        assertEquals(5, Optionszeile.columnsOf(listOf(50, 50, 50, 50, 50), 800, 30))
        assertEquals(3, Optionszeile.columnsOf(listOf(200, 50, 50, 50, 50), 800, 30))
        assertEquals(2, Optionszeile.columnsOf(listOf(300, 50, 50, 50, 50), 800, 30))
        // Three pairs
        assertEquals(3, Optionszeile.columnsOf(listOf(200, 200, 200), 800, 30))
        assertEquals(2, Optionszeile.columnsOf(listOf(300, 200, 200), 800, 30))
        // One pair or none
        assertEquals(1, Optionszeile.columnsOf(listOf(100), 800, 30))
        assertEquals(1, Optionszeile.columnsOf(emptyList(), 800, 30))
        // Large font on a narrow device: label wider than half the row
        assertEquals(1, Optionszeile.columnsOf(listOf(160, 250, 330, 380), 640, 24))
    }

    @Test
    fun tableOnlyWhenAllColumnsFit() {
        assertTrue(Optionszeile.doesTableFit(listOf(200, 200, 150, 160), 800, 30))
        assertTrue(Optionszeile.doesTableFit(listOf(200, 200, 150, 160), 800, 30))
        assertFalse(Optionszeile.doesTableFit(listOf(200, 200, 150, 161), 800, 30))
        assertFalse(Optionszeile.doesTableFit(emptyList(), 800, 30))
    }
}
