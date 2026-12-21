package app.tryfolio.engine

import app.tryfolio.data.WidgetDaten
import app.tryfolio.data.WidgetStimmung
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Widget "Stimmung" 0.77: carrying over the choice, selection list and rows of the "Alle" view.
class Fassung077StimmungWidgetTest {
    private fun w(titel: String, wert: Int = 50) = WidgetStimmung(titel, wert, "Neutral", 2)

    private val alleDaten = WidgetDaten.STIMMUNG_REIHE.associateWith { w("T_$it") }

    @Test fun migrationSetsStocksToOverall() {
        assertEquals(WidgetDaten.STIMMUNG_GESAMT, WidgetWahl.migration077(WidgetDaten.STIMMUNG_AKTIEN))
    }

    @Test fun migrationKeepsOtherSelectionsAndNewWidgets() {
        assertNull(WidgetWahl.migration077(null))
        assertNull(WidgetWahl.migration077(WidgetDaten.STIMMUNG_GESAMT))
        assertNull(WidgetWahl.migration077(WidgetDaten.STIMMUNG_KRYPTO))
        assertNull(WidgetWahl.migration077(WidgetDaten.STIMMUNG_ALLE))
        assertNull(WidgetWahl.migration077(WidgetDaten.STIMMUNG_VIX))
    }

    @Test fun newWidgetShowsOverallSentiment() {
        assertEquals(WidgetDaten.STIMMUNG_GESAMT, WidgetWahl.moodOf(null))
        assertEquals(WidgetDaten.STIMMUNG_GESAMT, WidgetWahl.moodOf("gibtEsNicht"))
    }

    @Test fun everyBarometerChoiceIsKept() {
        for (k in WidgetDaten.STIMMUNG_REIHE) assertEquals(k, WidgetWahl.moodOf(k))
        assertEquals(WidgetDaten.STIMMUNG_ALLE, WidgetWahl.moodOf(WidgetDaten.STIMMUNG_ALLE))
    }

    @Test fun selectionListLikeApp() {
        assertEquals(
            listOf("gesamt", "aktien", "aaii", "krypto", "wsb", "sorgen", "vix", "sicher", "putcall", "alle"),
            WidgetWahl.STIMMUNG_WAHL,
        )
        assertEquals(WidgetDaten.STIMMUNG_ALLE, WidgetWahl.STIMMUNG_WAHL.last())
    }

    @Test fun allShowsOverallSentimentFirstInAppOrder() {
        val z = WidgetWahl.allMoodRows(alleDaten, 400, false)
        assertEquals(WidgetDaten.STIMMUNG_REIHE.map { "T_$it" }, z.map { it.titel })
        assertEquals("T_gesamt", z.first().titel)
    }

    @Test fun allOmitsMissingBarometers() {
        val daten = mapOf("krypto" to w("Krypto"), "gesamt" to w("Gesamtstimmung"), "vix" to w("Schwankung"))
        assertEquals(listOf("Gesamtstimmung", "Krypto", "Schwankung"), WidgetWahl.allMoodRows(daten, 400, false).map { it.titel })
        assertTrue(WidgetWahl.allMoodRows(emptyMap(), 400, false).isEmpty())
    }

    @Test fun allShowsEqualNamesOnlyOnce() {
        // US stocks falls back to the overall sentiment without CNN and would then carry its name
        val daten = mapOf("gesamt" to w("Gesamtstimmung", 37), "aktien" to w("Gesamtstimmung", 37), "krypto" to w("Krypto"))
        assertEquals(listOf("Gesamtstimmung", "Krypto"), WidgetWahl.allMoodRows(daten, 400, false).map { it.titel })
    }

    @Test fun allRowCountByHeight() {
        assertEquals(1, WidgetWahl.visibleRowCount(80, false))
        assertEquals(2, WidgetWahl.visibleRowCount(110, false))
        assertEquals(2, WidgetWahl.visibleRowCount(100, false))
        assertEquals(1, WidgetWahl.visibleRowCount(100, true))
        assertEquals(5, WidgetWahl.visibleRowCount(180, false))
        assertEquals(WidgetWahl.ALLE_MAX, WidgetWahl.visibleRowCount(1000, false))
        assertEquals(3, WidgetWahl.allMoodRows(alleDaten, 118, false).size)
    }

    @Test fun levelOnlyWithEnoughWidth() {
        assertFalse(WidgetWahl.showsLevelColumn(110))
        assertFalse(WidgetWahl.showsLevelColumn(249))
        assertTrue(WidgetWahl.showsLevelColumn(250))
    }

    @Test fun storedOlderWidgetDataStaysReadable() {
        // State before 0.77: only gesamt, aktien, krypto; without the new fields and with unknown fields
        val roh = """{"stimmung":{"gesamt":{"titel":"Gesamtstimmung","wert":37,"stufe":"Angst","stufeNr":1,"quelle":"Alle Barometer"},"aktien":{"titel":"Aktien USA","wert":41,"stufe":"Neutral","stufeNr":2}},"zukunft":1}"""
        val d = Json { ignoreUnknownKeys = true }.decodeFromString(WidgetDaten.serializer(), roh)
        assertEquals(setOf("gesamt", "aktien"), d.stimmung.keys)
        assertEquals(37, d.stimmung.getValue("gesamt").wert)
        assertEquals(listOf("Gesamtstimmung", "Aktien USA"), WidgetWahl.allMoodRows(d.stimmung, 400, false).map { it.titel })
    }
}
