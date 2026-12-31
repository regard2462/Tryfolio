package app.tryfolio.engine

import app.tryfolio.i18n.DiagrammTexte
import app.tryfolio.ui.highLowIndices
import app.tryfolio.ui.selectMarkers
import app.tryfolio.ui.markerLeftEdge
import app.tryfolio.ui.timeEdgeLabels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// labeling of the charts (package F, 0.81): selection of edge marks without overlap, time edge, high and low,
// start years of the recessions, text keys in both languages.
class Fassung081DiagrammTest {

    @Test
    fun labels_never_overlap() {
        // three years, 40 wide; the middle one lies 30 next to the first and is dropped
        val a = selectMarkers(listOf(50f, 80f, 300f), listOf(40f, 40f, 40f), 400f, emptyList(), 6f)
        assertEquals(listOf(0, 2), a)
    }

    @Test
    fun blocked_stretches_are_avoided() {
        // edge texts left (0 to 70) and right (330 to 400) block their neighborhood
        val a = selectMarkers(listOf(60f, 200f, 350f), listOf(40f, 40f, 40f), 400f, listOf(0f to 70f, 330f to 400f), 8f)
        assertEquals(listOf(1), a)
    }

    @Test
    fun priority_keeps_the_most_important_label() {
        // the last mark first: it stays, the first one gives way
        val a = selectMarkers(listOf(20f, 40f), listOf(30f, 30f), 200f, emptyList(), 4f, vorrang = listOf(1, 0))
        assertEquals(listOf(1), a)
    }

    @Test
    fun too_wide_label_is_dropped_and_stays_in_frame() {
        assertTrue(selectMarkers(listOf(10f), listOf(300f), 200f, emptyList(), 4f).isEmpty())
        assertEquals(0f, markerLeftEdge(5f, 40f, 200f), 0f)
        assertEquals(160f, markerLeftEdge(198f, 40f, 200f), 0f)
        assertEquals(80f, markerLeftEdge(100f, 40f, 200f), 0f)
    }

    @Test
    fun day_time_axis_shows_times_otherwise_dates() {
        val datum = { t: Long -> "d$t" }
        val uhr = { t: Long -> "u$t" }
        val h = 3_600_000L
        assertEquals("u0" to "u${8 * h}", timeEdgeLabels(0L, 8 * h, true, datum, uhr))
        assertEquals("d0" to "d${48 * h}", timeEdgeLabels(0L, 48 * h, true, datum, uhr))
        assertEquals("d0" to "d${8 * h}", timeEdgeLabels(0L, 8 * h, false, datum, uhr))
        // same text at both edges: only right
        assertEquals("" to "x", timeEdgeLabels(1L, 2L, false, { "x" }, { "x" }))
    }

    @Test
    fun high_and_low_of_the_series() {
        assertEquals(2 to 0, highLowIndices(listOf(1.0, 2.0, 5.0, 3.0)))
        assertEquals(1 to 2, highLowIndices(listOf(3.0, 9.0, 1.0)))
        assertNull(highLowIndices(listOf(4.0, 4.0, 4.0)))
        assertNull(highLowIndices(listOf(4.0)))
    }

    @Test
    fun texts_structured_alike_in_both_languages() {
        assertEquals(DiagrammTexte.keyOf(true), DiagrammTexte.keyOf(false))
        for (k in DiagrammTexte.keyOf(true)) {
            assertTrue(k, DiagrammTexte.text(true, k, "A", "B").isNotBlank())
            assertTrue(k, DiagrammTexte.text(false, k, "A", "B").isNotBlank())
            // no dashes
            assertTrue(k, !DiagrammTexte.text(true, k).contains('—') && !DiagrammTexte.text(false, k).contains('—'))
        }
    }
}
