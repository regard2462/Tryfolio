package app.tryfolio.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 1T: on quiet days the y axis covers at least plus minus 1 % around the previous day's close. Other periods and larger
// daily moves stay scaled as before.
class ChartSpanneTest {
    private val vortag = 200.0

    @Test fun ruhigerTagWirdAufEinProzentGeweitet() {
        val werte = listOf(199.9, 200.1, 200.05, 199.95)
        val (lo, hi) = kursBereich(werte, vortag, emptyList(), emptyList(), null, TAGES_MINDEST_ANTEIL)
        assertEquals(198.0, lo, 1e-9)
        assertEquals(202.0, hi, 1e-9)
    }

    @Test fun ohneMindestanteilBleibtDieAlteSkala() {
        val werte = listOf(199.9, 200.1)
        val (lo, hi) = kursBereich(werte, vortag, emptyList(), emptyList(), null)
        assertEquals(199.9, lo, 1e-9)
        assertEquals(200.1, hi, 1e-9)
    }

    @Test fun grosseBewegungSkaliertWieBisher() {
        val werte = listOf(196.0, 205.0, 203.0)
        val alt = kursBereich(werte, vortag, emptyList(), emptyList(), null)
        val neu = kursBereich(werte, vortag, emptyList(), emptyList(), null, TAGES_MINDEST_ANTEIL)
        assertEquals(alt, neu)
    }

    @Test fun einseitigeBewegungWeitetDieGegenseiteAufEinProzent() {
        // Price rises by 3 %: top as before, bottom at least 1 % below the previous day's close
        val werte = listOf(200.0, 206.0)
        val (lo, hi) = kursBereich(werte, vortag, emptyList(), emptyList(), null, TAGES_MINDEST_ANTEIL)
        assertEquals(198.0, lo, 1e-9)
        assertEquals(206.0, hi, 1e-9)
    }

    @Test fun ohneBezugslinieKeineWeitung() {
        val (lo, hi) = kursBereich(listOf(0.0, 0.0), 0.0, emptyList(), emptyList(), null, TAGES_MINDEST_ANTEIL)
        assertTrue(lo < hi)
    }
}
