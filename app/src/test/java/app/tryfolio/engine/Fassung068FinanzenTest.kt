package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Financials (0.68): quarter labels and table layout
class Fassung068FinanzenTest {

    @Test
    fun periodFromDate() {
        assertEquals("Q3 2026", FinanzTabelle.periodLabel("2026-09-30"))
        assertEquals("Q1 2025", FinanzTabelle.periodLabel("2025-01-31"))
        assertEquals("Q2 2025", FinanzTabelle.periodLabel("2025-06-30"))
        assertEquals("Q4 2025", FinanzTabelle.periodLabel("2025-12-31"))
    }

    @Test
    fun periodFromLongerText() {
        assertEquals("Q4 2024", FinanzTabelle.periodLabel("bis 2024-12-31"))
    }

    @Test
    fun periodFromQuarterNotation() {
        assertEquals("Q3 2026", FinanzTabelle.periodLabel("3Q2026"))
    }

    @Test
    fun periodYearAndOther() {
        assertEquals("2025", FinanzTabelle.periodLabel("2025"))
        assertEquals("Hallo", FinanzTabelle.periodLabel("  Hallo  "))
    }

    @Test
    fun periodMonthThirteenStaysUnchanged() {
        assertEquals("2026-13-30", FinanzTabelle.periodLabel("2026-13-30"))
    }

    @Test
    fun columnsFitExactly() {
        assertTrue(FinanzTabelle.columnsFit(listOf(100, 50, 50), 16, 232))
    }

    @Test
    fun columnsDoNotFit() {
        assertFalse(FinanzTabelle.columnsFit(listOf(100, 50, 50), 16, 231))
    }

    @Test
    fun columnsFitEmptyList() {
        assertTrue(FinanzTabelle.columnsFit(emptyList(), 16, 0))
    }

    @Test
    fun gridTwoColumns() {
        assertEquals(2, FinanzTabelle.gridColumnCount(100, 16, 216))
    }

    @Test
    fun gridOneColumn() {
        assertEquals(1, FinanzTabelle.gridColumnCount(100, 16, 215))
    }

    @Test
    fun gridTooNarrowGivesOne() {
        assertEquals(1, FinanzTabelle.gridColumnCount(100, 16, 50))
    }

    @Test
    fun gridAtMostThree() {
        assertEquals(3, FinanzTabelle.gridColumnCount(100, 16, 332, max = 3))
        assertEquals(2, FinanzTabelle.gridColumnCount(100, 16, 332))
    }
}
