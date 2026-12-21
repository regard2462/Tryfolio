package app.tryfolio.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class KlammerUmbruchTest {

    @Test
    fun parenthesisContentIsBound() {
        assertEquals(
            "Schulden 60 % des Eigenkapitals (höchstens 80 %)",
            KlammerUmbruch.bindBrackets("Schulden 60 % des Eigenkapitals (höchstens 80 %)"),
        )
    }

    @Test
    fun textWithoutParenthesisStays() {
        assertEquals("Ohne Klammer hier", KlammerUmbruch.bindBrackets("Ohne Klammer hier"))
    }

    @Test
    fun longOrOpenParenthesisStays() {
        val lang = "Text (" + "wort ".repeat(12) + "ende)"
        assertEquals(lang, KlammerUmbruch.bindBrackets(lang))
        assertEquals("a (b c", KlammerUmbruch.bindBrackets("a (b c"))
        assertEquals("a (b\nc d)", KlammerUmbruch.bindBrackets("a (b\nc d)"))
    }

    @Test
    fun severalAndNestedParentheses() {
        assertEquals("a (b c) d (e f)", KlammerUmbruch.bindBrackets("a (b c) d (e f)"))
        assertEquals("x (a (b c))", KlammerUmbruch.bindBrackets("x (a (b c))"))
    }
}
