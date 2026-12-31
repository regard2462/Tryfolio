package app.tryfolio.ui

import app.tryfolio.i18n.HinweisTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Text pass 0.78: notes show one key line, the method is behind the info icon.
class Fassung078HinweisTest {

    @Test
    fun shortTextShownInFull() {
        assertNull(splitNote("Stand letzter Handelstag, offene Kontrakte vom Vortag.", null))
    }

    @Test
    fun firstLineBecomesKeyLine() {
        val t = splitNote("Historisch und hypothetisch, nicht tatsächlich erzielt.\n\n• Eins\n• Zwei", null)!!
        assertEquals("Historisch und hypothetisch, nicht tatsächlich erzielt.", t.first)
        assertTrue(t.second.startsWith("• Eins"))
    }

    @Test
    fun firstSentenceBecomesKeyLine() {
        val text = "Jeder Handelstag ist ein Startzeitpunkt. Kasten: mittlere Hälfte der Ergebnisse. Strich: Median. Linie: schlechtestes bis bestes Ergebnis. Die Zeiträume überlappen sich."
        val t = splitNote(text, null)!!
        assertEquals("Jeder Handelstag ist ein Startzeitpunkt.", t.first)
        assertFalse(t.second.startsWith("Jeder"))
    }

    @Test
    fun bulletsOnlyHaveNoKeyLine() {
        val t = splitNote("• Eins\n• Zwei", null)!!
        assertNull(t.first)
    }

    @Test
    fun explicitKeyLineKeptAndFullTextInSheet() {
        val text = "Rückrechnung auf Tagesschlusskursen. Historisch und hypothetisch. Steuern sind nicht eingerechnet."
        val t = splitNote(text, "Kern")!!
        assertEquals("Kern", t.first)
        assertEquals(text, t.second)
    }

    @Test
    fun noteTextsMatchInBothLanguages() {
        assertEquals(HinweisTexte.keyOf(true), HinweisTexte.keyOf(false))
        listOf(true, false).forEach { de ->
            HinweisTexte.keyOf(de).forEach { k ->
                val s = HinweisTexte.text(de, k)
                assertNotNull(k, s)
                assertTrue(k, s.isNotBlank())
                assertFalse(k, s.any { it in "–—" })
            }
        }
    }
}
