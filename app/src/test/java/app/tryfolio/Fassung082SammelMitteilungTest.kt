package app.tryfolio

import app.tryfolio.data.WidgetZiel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Tap on „6 neue Schlagzeilen“ (6 new headlines): the target carries all headlines of the notification, the page shows exactly these.
class Fassung082SammelMitteilungTest {
    private val ids = (1..6).map { "https://beispiel.test/artikel/$it" }

    @Test
    fun zielMitSechsKennungenWirdAngenommen() {
        val ziel = WidgetZiel.nachrichten(ids)
        assertEquals(ziel, WidgetZiel.pruefen(ziel))
        assertEquals(6, ziel.substringAfter("nachricht/").split(',').size)
    }

    @Test
    fun einzelnesZielBleibtGleich() {
        assertEquals("nachricht/" + WidgetZiel.nachrichtKennung(ids[0]), WidgetZiel.nachricht(ids[0]))
        assertEquals(WidgetZiel.nachricht(ids[0]), WidgetZiel.pruefen(WidgetZiel.nachricht(ids[0])))
    }

    @Test
    fun hoechstensZwanzigKennungen() {
        val viele = (1..40).map { "https://beispiel.test/a/$it" }
        assertEquals(20, WidgetZiel.nachrichten(viele).substringAfter("nachricht/").split(',').size)
        assertEquals(WidgetZiel.nachrichten(viele), WidgetZiel.pruefen(WidgetZiel.nachrichten(viele)))
    }

    @Test
    fun ungueltigeKennungenWerdenVerworfen() {
        assertNull(WidgetZiel.pruefen("nachricht/abc,,def"))
        assertNull(WidgetZiel.pruefen("nachricht/ABC,def"))
        assertNull(WidgetZiel.pruefen("nachricht/"))
    }
}
