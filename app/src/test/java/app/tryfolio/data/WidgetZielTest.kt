package app.tryfolio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Targets from widgets: only known pages, price line thinned out.
class WidgetZielTest {

    @Test
    fun onlyKnownTargets() {
        WidgetDaten.SCHNELL_ZIELE.forEach { assertEquals(it, WidgetZiel.verify(it)) }
        assertEquals("instrument/SAP.DE", WidgetZiel.verify(WidgetZiel.instrumentLink("SAP.DE")))
        assertEquals("instrument/^GDAXI", WidgetZiel.verify("instrument/^GDAXI"))
        assertEquals("instrument/BTC-EUR", WidgetZiel.verify("instrument/BTC-EUR"))
        assertEquals("derivative/ko-nvda-1", WidgetZiel.verify(WidgetZiel.derivativeOf("ko-nvda-1")))
        // nothing else: other pages, paths, empty or too long symbols
        assertNull(WidgetZiel.verify(null))
        assertNull(WidgetZiel.verify(""))
        assertNull(WidgetZiel.verify("broker"))
        assertNull(WidgetZiel.verify("sperre"))
        assertNull(WidgetZiel.verify("instrument/"))
        assertNull(WidgetZiel.verify("instrument/../broker"))
        assertNull(WidgetZiel.verify("instrument/SAP/x"))
        assertNull(WidgetZiel.verify("instrument/" + "A".repeat(41)))
        assertNull(WidgetZiel.verify("https://example.com"))
    }

    @Test
    fun globeTarget() {
        assertEquals("marktphase", WidgetZiel.verify(WidgetZiel.STIMMUNG))
        assertEquals("globus", WidgetZiel.verify(WidgetZiel.GLOBUS))
        assertNull(WidgetZiel.verify("globus/x"))
    }

    @Test
    fun widgetDataWithGlobeStaysReadable() {
        val d = WidgetDaten(
            globus = mapOf("BOERSE" to mapOf("DEU" to 1.25)), globusTitel = mapOf("BOERSE" to "Börse heute"),
        )
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val zurueck = json.decodeFromString(WidgetDaten.serializer(), json.encodeToString(WidgetDaten.serializer(), d))
        assertEquals(d, zurueck)
        // old storage without the new fields
        assertEquals(emptyMap<String, Map<String, Double>>(), json.decodeFromString(WidgetDaten.serializer(), "{}").globus)
    }

    @Test
    fun thinOutCurve() {
        val werte = (0 until 400).map { it.toDouble() }
        val aus = WidgetZiel.thinOut(werte, 80)
        assertEquals(80, aus.size)
        assertEquals(0.0, aus.first(), 0.0)
        assertEquals(399.0, aus.last(), 0.0)
        assertEquals(aus.sorted(), aus)
        // short series stay, invalid values are dropped
        assertEquals(listOf(1.0, 2.0), WidgetZiel.thinOut(listOf(1.0, Double.NaN, 2.0)))
    }
}
