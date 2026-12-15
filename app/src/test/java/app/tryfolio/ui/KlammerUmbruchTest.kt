package app.tryfolio.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class KlammerUmbruchTest {

    @Test
    fun klammerinhaltWirdGebunden() {
        assertEquals(
            "Schulden 60 % des Eigenkapitals (höchstens 80 %)",
            KlammerUmbruch.binden("Schulden 60 % des Eigenkapitals (höchstens 80 %)"),
        )
    }

    @Test
    fun textOhneKlammerBleibt() {
        assertEquals("Ohne Klammer hier", KlammerUmbruch.binden("Ohne Klammer hier"))
    }

    @Test
    fun langeOderOffeneKlammerBleibt() {
        val lang = "Text (" + "wort ".repeat(12) + "ende)"
        assertEquals(lang, KlammerUmbruch.binden(lang))
        assertEquals("a (b c", KlammerUmbruch.binden("a (b c"))
        assertEquals("a (b\nc d)", KlammerUmbruch.binden("a (b\nc d)"))
    }

    @Test
    fun mehrereKlammernUndVerschachtelung() {
        assertEquals("a (b c) d (e f)", KlammerUmbruch.binden("a (b c) d (e f)"))
        assertEquals("x (a (b c))", KlammerUmbruch.binden("x (a (b c))"))
    }
}
