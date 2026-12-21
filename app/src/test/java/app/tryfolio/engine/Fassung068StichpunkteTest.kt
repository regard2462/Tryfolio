package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Test

// Version 0.68: bullet points in system notifications. The bullet is at the edge, the following lines get a hanging
// indent on Android via the ranges of the bullet paragraphs.
class Fassung068StichpunkteTest {

    @Test fun punktOhneLeerraumDavor() {
        assertEquals("Kopf\n• eins\n• zwei", Stichpunkte.fuerMitteilung("Kopf\n  • eins\n• zwei"))
    }

    @Test fun bereicheDerPunktAbsaetze() {
        val text = Stichpunkte.fuerMitteilung("Kopf\n• eins\n• zwei")
        assertEquals(listOf(5 until 11, 12 until 18), Stichpunkte.punktAbsaetze(text))
        assertEquals("• eins", text.substring(5, 11))
        assertEquals("• zwei", text.substring(12, 18))
    }

    @Test fun ohnePunkteKeineBereiche() {
        assertEquals(emptyList<IntRange>(), Stichpunkte.punktAbsaetze("eins\nzwei"))
    }
}
