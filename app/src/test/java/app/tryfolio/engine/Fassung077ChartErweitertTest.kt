package app.tryfolio.engine

import org.junit.Assert.*
import org.junit.Test

// Tests for the extended chart (0.77): presentation, marks and axis numbers, candle geometry.
class Fassung077ChartErweitertTest {

    @Test
    fun heikinAshiWithoutChoice() {
        assertEquals("heikin", ChartLayout.kindFor(""))
        assertEquals("heikin", ChartLayout.kindFor("unbekannt"))
        assertEquals("kerzen", ChartLayout.kindFor("kerzen"))
        assertEquals("linie", ChartLayout.kindFor("linie"))
    }

    @Test
    fun axisTextStaysInImage() {
        // Room there: directly to the right of the drawing area
        assertEquals(304f, ChartLayout.axisTextX(300f, 360f, 40f, 4f, 2f), 0.001f)
        // Too wide: pushed to the left, right edge stays free
        assertEquals(360f - 70f - 2f, ChartLayout.axisTextX(300f, 360f, 70f, 4f, 2f), 0.001f)
        // Never out of the image on the left
        assertEquals(0f, ChartLayout.axisTextX(10f, 20f, 80f, 4f, 2f), 0.001f)
    }

    @Test
    fun marksDoNotOverlap() {
        val m = ChartLayout.labelCenters(listOf(100f, 104f, 108f), 14f, 340f)
        val s = m.sorted()
        assertTrue(s[1] - s[0] >= 14f - 1e-3f)
        assertTrue(s[2] - s[1] >= 14f - 1e-3f)
        // Input order stays: the middle target position stays the middle one
        assertTrue(m[0] < m[1] && m[1] < m[2])
    }

    @Test
    fun marksAtEdgeStayInRange() {
        val unten = ChartLayout.labelCenters(listOf(338f, 339f, 340f), 14f, 340f)
        assertTrue(unten.all { it <= 340f - 7f + 1e-3f })
        assertTrue(unten.sorted().zipWithNext().all { (a, b) -> b - a >= 14f - 1e-3f })
        val oben = ChartLayout.labelCenters(listOf(0f, 1f), 14f, 340f)
        assertTrue(oben.all { it >= 7f - 1e-3f })
        assertTrue(ChartLayout.labelCenters(emptyList(), 14f, 340f).isEmpty())
    }

    @Test
    fun singleMarkStays() {
        assertEquals(120f, ChartLayout.labelCenters(listOf(120f), 14f, 340f)[0], 0.001f)
    }

    @Test
    fun axisNumberMakesWayForMark() {
        val sichtbar = ChartLayout.visibleAxisLabels(listOf(50f, 100f, 150f), 12f, listOf(104f), 14f)
        assertEquals(listOf(true, false, true), sichtbar)
        assertEquals(listOf(true, true), ChartLayout.visibleAxisLabels(listOf(10f, 20f), 12f, emptyList(), 14f))
    }

    @Test
    fun labelOnlyWithSpace() {
        assertFalse(ChartLayout.labelFits(60f, 30f, 45f, 4f))
        assertTrue(ChartLayout.labelFits(120f, 30f, 45f, 4f))
    }

    @Test
    fun purchasePriceInsideCandle() {
        assertEquals(304.61, ChartLayout.markerPrice(304.61, 300.0, 310.0, 305.0), 1e-9)
        assertEquals(310.0, ChartLayout.markerPrice(320.0, 300.0, 310.0, 305.0), 1e-9)
        assertEquals(300.0, ChartLayout.markerPrice(290.0, 300.0, 310.0, 305.0), 1e-9)
        assertEquals(305.0, ChartLayout.markerPrice(0.0, 300.0, 310.0, 305.0), 1e-9)
        assertEquals(305.0, ChartLayout.markerPrice(Double.NaN, 300.0, 310.0, 305.0), 1e-9)
    }

    @Test
    fun bodyAbout70PercentAndWickCentered() {
        val dp = 2.75f
        val schritt = 10f
        val s = ChartLayout.columnOf(5f, schritt, dp)
        assertEquals(7f, s.breite, 0.001f)
        // Wick in whole pixels, centered in the body
        assertEquals(s.links + s.breite / 2f, s.dochtLinks + s.dochtBreite / 2f, 0.001f)
        assertEquals(s.links, Math.rint(s.links.toDouble()).toFloat(), 0.0001f)
        assertEquals(s.dochtLinks, Math.rint(s.dochtLinks.toDouble()).toFloat(), 0.0001f)
        assertTrue(s.dochtBreite >= 1f && s.dochtBreite <= s.breite)
    }

    @Test
    fun denseCandlesWithoutGap() {
        val schritt = 1.37f
        var rechtsVorher: Float? = null
        for (i in 0 until 400) {
            val s = ChartLayout.columnOf((i + 0.5f) * schritt, schritt, 2.75f)
            assertTrue(s.breite >= 1f)
            rechtsVorher?.let { assertTrue("Luecke bei $i", s.links <= it) }
            rechtsVorher = s.links + s.breite
        }
    }

    @Test
    fun mediumCandlesStaySeparate() {
        val a = ChartLayout.columnOf(5f, 10f, 2.75f)
        val b = ChartLayout.columnOf(15f, 10f, 2.75f)
        assertTrue(b.links >= a.links + a.breite)
    }

    @Test
    fun dojiIsALine() {
        assertEquals(2.75f, ChartLayout.bodyHeight(100f, 100f, 2.75f), 0.001f)
        assertEquals(30f, ChartLayout.bodyHeight(100f, 130f, 2.75f), 0.001f)
    }
}
