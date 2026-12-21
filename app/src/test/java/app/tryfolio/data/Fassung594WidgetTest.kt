package app.tryfolio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Widgets (5.94): freely assignable quick access and target of an important headline.
class Fassung594WidgetTest {

    @Test
    fun quickTargetsAreAccepted() {
        WidgetDaten.SCHNELL_AUSWAHL.forEach { assertEquals(it, WidgetZiel.verify(it)) }
        assertNull(WidgetZiel.verify("einstellungen"))
    }

    @Test
    fun newsTargetIsShort() {
        val z = WidgetZiel.messageFor("https://example.org/artikel/sehr-lange-adresse-mit-vielen-teilen?x=1")
        assertEquals(z, WidgetZiel.verify(z))
    }
}
