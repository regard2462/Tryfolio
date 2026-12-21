package app.tryfolio.engine

import app.tryfolio.data.WidgetDaten
import app.tryfolio.data.WidgetZiel
import app.tryfolio.ui.MAERKTE_ROUTE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Home page and navigation: the quick access leads to the Maerkte (markets) page, older widgets with the heatmap still apply.
class Fassung591StartseiteTest {
    @Test fun schnellzugriff() {
        assertTrue(MAERKTE_ROUTE in WidgetDaten.SCHNELL_ZIELE)
        assertFalse("heatmap" in WidgetDaten.SCHNELL_ZIELE)
        assertEquals(4, WidgetDaten.SCHNELL_ZIELE.size)
        assertEquals(MAERKTE_ROUTE, WidgetZiel.pruefen(MAERKTE_ROUTE))
        // Target of older widgets until the next refresh
        assertEquals("heatmap", WidgetZiel.pruefen("heatmap"))
        assertNull(WidgetZiel.pruefen("maerkte/x"))
        assertNull(WidgetZiel.pruefen("statistics"))
    }
}
