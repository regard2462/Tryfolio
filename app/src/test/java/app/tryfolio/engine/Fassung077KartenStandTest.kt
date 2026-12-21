package app.tryfolio.engine

import app.tryfolio.data.WidgetKarte
import app.tryfolio.widgetCardBytes
import app.tryfolio.readWidgetCards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Remembered widget cards are valid only for the version that computed them.
class Fassung077KartenStandTest {
    private val karten = mapOf("meistgekauft" to WidgetKarte("Meistgekauft", am = 5L))

    @Test
    fun sameVersionStays() {
        assertEquals(karten, readWidgetCards(widgetCardBytes(karten, "0.77"), "0.77"))
    }

    @Test
    fun otherVersionIsRecomputed() {
        assertTrue(readWidgetCards(widgetCardBytes(karten, "0.76"), "0.77").isEmpty())
    }

    @Test
    fun cardsFromAppStayWithExpiredDeadline() {
        val alt = mapOf("vorschlag" to WidgetKarte("Vorschlagsdepot", am = 5L), "meistgekauft" to WidgetKarte("Meistgekauft", am = 5L))
        val neu = readWidgetCards(widgetCardBytes(alt, "0.76"), "0.77")
        assertEquals(setOf("vorschlag"), neu.keys)
        assertEquals(1L, neu.getValue("vorschlag").am)
    }

    @Test
    fun storageWithoutVersionIsRecomputed() {
        val alt = """{"meistgekauft":{"titel":"Meistgekauft","am":5}}""".toByteArray(Charsets.UTF_8)
        assertTrue(readWidgetCards(alt, "0.77").isEmpty())
    }

    @Test
    fun companyNameWithoutLegalForm() {
        assertEquals("ADARx Pharmaceuticals", app.tryfolio.widgetCompanyName("ADARx Pharmaceuticals, Inc."))
        assertEquals("Kodiak Sciences", app.tryfolio.widgetCompanyName("Kodiak Sciences Inc."))
        assertEquals("Amrize", app.tryfolio.widgetCompanyName("Amrize Ltd"))
        assertEquals("Howard Hughes Holdings", app.tryfolio.widgetCompanyName("Howard Hughes Holdings"))
        assertEquals("Cemex SAB DE CV", app.tryfolio.widgetCompanyName("Cemex SAB DE CV"))
    }

    @Test
    fun brokenStorageIsEmpty() {
        assertTrue(readWidgetCards("x".toByteArray(Charsets.UTF_8), "0.77").isEmpty())
    }
}
