package app.tryfolio.engine

import app.tryfolio.ui.ersteZeile
import app.tryfolio.ui.ersterSatz
import app.tryfolio.ui.zugeklappt
import org.junit.Assert.*
import org.junit.Test

// Tests for the fade on expandable texts (0.68).
class Fassung068AufklappTest {

    // The visible beginning is a real, shorter beginning of the text without ellipsis.
    @Test
    fun anfangIstEchterAnfang() {
        val text = "Dieser erste Satz ist deutlich laenger als vierzig Zeichen und steht allein am Anfang. " +
            "Weiterer Satz mit Inhalt. ".repeat(10)
        val anfang = zugeklappt(ersterSatz(text).first)
        assertTrue(text.startsWith(anfang))
        assertFalse(anfang.contains("…"))
        assertTrue(anfang.length < text.length)
    }

    // For a list the header stays without a line break.
    @Test
    fun listenkopfOhneUmbruch() {
        val kopf = zugeklappt(ersteZeile("Kopf\n" + "• Punkt mit etwas Text\n".repeat(10)).first)
        assertFalse(kopf.contains("\n"))
    }

    // Whitespace at the end is dropped.
    @Test
    fun leerraumAmEndeEntfaellt() {
        assertEquals("Text", zugeklappt("Text \n "))
    }
}
