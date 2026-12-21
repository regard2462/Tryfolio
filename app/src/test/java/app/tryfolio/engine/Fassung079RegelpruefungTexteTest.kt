package app.tryfolio.engine

import app.tryfolio.i18n.Regel079R2Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Rule check 0.79, part 2: texts in both languages, without leftover placeholders and without a dash as a placeholder.
class Fassung079RegelpruefungTexteTest {

    @Test
    fun texteInBeidenSprachen() {
        assertEquals(Regel079R2Texte.schluessel(true), Regel079R2Texte.schluessel(false))
        for (k in Regel079R2Texte.schluessel(true)) for (d in listOf(true, false)) {
            val t = Regel079R2Texte.text(d, k, listOf("1", "2"))
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('{'))
            assertFalse(k, t.contains('—') || t.contains(';'))
        }
        assertEquals("Neu", Regel079R2Texte.text(true, "g13.neu"))
        assertEquals("to", Regel079R2Texte.text(false, "bis"))
    }
}
