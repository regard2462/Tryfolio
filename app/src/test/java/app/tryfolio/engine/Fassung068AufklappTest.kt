package app.tryfolio.engine

import app.tryfolio.ui.splitFirstLine
import app.tryfolio.ui.firstSentence
import app.tryfolio.ui.collapsedText
import org.junit.Assert.*
import org.junit.Test

// Tests for the fade on expandable texts (0.68).
class Fassung068AufklappTest {

    // The visible beginning is a real, shorter beginning of the text without ellipsis.
    @Test
    fun beginningIsTrueBeginning() {
        val text = "Dieser erste Satz ist deutlich laenger als vierzig Zeichen und steht allein am Anfang. " +
            "Weiterer Satz mit Inhalt. ".repeat(10)
        val anfang = collapsedText(firstSentence(text).first)
        assertTrue(text.startsWith(anfang))
        assertFalse(anfang.contains("…"))
        assertTrue(anfang.length < text.length)
    }

    // For a list the header stays without a line break.
    @Test
    fun listHeaderWithoutWrap() {
        val kopf = collapsedText(splitFirstLine("Kopf\n" + "• Punkt mit etwas Text\n".repeat(10)).first)
        assertFalse(kopf.contains("\n"))
    }

    // Whitespace at the end is dropped.
    @Test
    fun trailingWhitespaceIsDropped() {
        assertEquals("Text", collapsedText("Text \n "))
    }
}
