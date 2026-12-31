package app.tryfolio.engine

import app.tryfolio.data.WidgetDaten
import app.tryfolio.data.WidgetZiel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Widgets 0.76: default choice of the mood, rotation of the globe, tile count of the quick access.
class Fassung076WidgetStimmungGlobusTest {
    @Test fun sentimentDefaultIsOverall() {
        assertEquals(WidgetDaten.STIMMUNG_GESAMT, WidgetWahl.moodOf(null))
        assertEquals(WidgetDaten.STIMMUNG_GESAMT, WidgetWahl.moodOf(""))
        assertEquals(WidgetDaten.STIMMUNG_GESAMT, WidgetWahl.moodOf("unbekannt"))
    }

    @Test fun storedSentimentStays() {
        assertEquals(WidgetDaten.STIMMUNG_AKTIEN, WidgetWahl.moodOf(WidgetDaten.STIMMUNG_AKTIEN))
        assertEquals(WidgetDaten.STIMMUNG_KRYPTO, WidgetWahl.moodOf(WidgetDaten.STIMMUNG_KRYPTO))
        assertEquals(WidgetDaten.STIMMUNG_ALLE, WidgetWahl.moodOf(WidgetDaten.STIMMUNG_ALLE))
        assertEquals(WidgetDaten.STIMMUNG_GESAMT, WidgetWahl.moodOf(WidgetDaten.STIMMUNG_GESAMT))
    }

    @Test fun saveRotationAndKeepRotating() {
        assertEquals(0, WidgetWahl.rotationFrom(null))
        assertEquals(0, WidgetWahl.rotationFrom("abc"))
        var d = 0
        d = WidgetWahl.rotateFurther(d, 1)
        assertEquals(30, d)
        d = WidgetWahl.rotateFurther(d, 1)
        assertEquals(60, d)
        // Saved and read again
        assertEquals(60, WidgetWahl.rotationFrom(d.toString()))
        d = WidgetWahl.rotateFurther(d, -1)
        assertEquals(30, d)
        d = WidgetWahl.rotateFurther(d, -1)
        d = WidgetWahl.rotateFurther(d, -1)
        assertEquals(-30, d)
    }

    @Test fun rotationWrapAround() {
        // Once around the globe: after twelve steps back at the start
        var d = 0
        repeat(12) { d = WidgetWahl.rotateFurther(d, 1) }
        assertEquals(0, d)
        var w = 150
        w = WidgetWahl.rotateFurther(w, 1)
        assertEquals(180, w)
        w = WidgetWahl.rotateFurther(w, 1)
        assertEquals(-150, w)
        assertEquals(180, WidgetWahl.rotateFurther(-150, -1))
        // An invalid direction counts as a simple step
        assertEquals(30, WidgetWahl.rotateFurther(0, 5))
    }

    @Test fun longitudeFromCenterAndRotation() {
        assertEquals(12.0, WidgetWahl.patternLength(12.0, 0), 1e-9)
        assertEquals(-18.0, WidgetWahl.patternLength(12.0, -30), 1e-9)
        assertEquals(42.0, WidgetWahl.patternLength(12.0, 30), 1e-9)
        // Asia (95) eastward across the date line
        assertEquals(-175.0, WidgetWahl.patternLength(95.0, 90), 1e-9)
        assertEquals(175.0, WidgetWahl.patternLength(-95.0, -90), 1e-9)
        assertTrue(WidgetWahl.patternLength(-80.0, -150) in -180.0..180.0)
    }

    @Test fun tilesPerWidthAndHeight() {
        assertEquals(1, WidgetWahl.columnsOf(110))
        assertEquals(2, WidgetWahl.columnsOf(180))
        assertEquals(3, WidgetWahl.columnsOf(200))
        assertEquals(4, WidgetWahl.columnsOf(300))
        assertEquals(4, WidgetWahl.columnsOf(900))
        assertEquals(1, WidgetWahl.columnsOf(0))
        assertEquals(1, WidgetWahl.linesFor(60))
        assertEquals(2, WidgetWahl.linesFor(120))
        // Four tiles in one row for a wide widget, two rows for a narrow and tall one
        assertEquals(4, WidgetWahl.tilesOf(300, 70))
        assertEquals(4, WidgetWahl.tilesOf(180, 120))
        assertEquals(2, WidgetWahl.tilesOf(110, 120))
        assertEquals(1, WidgetWahl.tilesOf(110, 70))
    }

    @Test fun countryTargetAndGrid() {
        assertEquals("land/DE", WidgetZiel.verify(WidgetZiel.countryOf("DE")))
        assertEquals(null, WidgetZiel.verify("land/de"))
        assertEquals(null, WidgetZiel.verify("land/DEU"))
        assertEquals(null, WidgetZiel.verify("land/"))
        // The grid lies between the margins and covers the height completely
        val (x0, y0) = WidgetWahl.cellCenter(0, 0)
        val (x1, y1) = WidgetWahl.cellCenter(WidgetWahl.GLOBUS_SPALTEN - 1, WidgetWahl.GLOBUS_ZEILEN - 1)
        assertTrue(x0 > WidgetWahl.GLOBUS_RAND && x1 < 1 - WidgetWahl.GLOBUS_RAND)
        assertEquals(1.0 - x1, x0, 1e-9)
        assertEquals(1.0 - y1, y0, 1e-9)
    }
}
