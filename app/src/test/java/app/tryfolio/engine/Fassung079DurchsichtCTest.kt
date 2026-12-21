package app.tryfolio.engine

import app.tryfolio.i18n.Durchsicht079CTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Review 0.79, part C: texts in both languages, without leftover placeholders.
class Fassung079DurchsichtCTest {

    @Test
    fun textsInBothLanguages() {
        assertEquals(Durchsicht079CTexte.keyOf(true), Durchsicht079CTexte.keyOf(false))
        for (k in Durchsicht079CTexte.keyOf(true)) for (d in listOf(true, false)) {
            val t = Durchsicht079CTexte.text(d, k, listOf("1,2 %"))
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('{'))
            assertFalse(k, t.contains('—') || t.contains(';'))
        }
        assertEquals("Insider 1,2 %", Durchsicht079CTexte.text(true, "hl.insider", listOf("1,2 %")))
        assertEquals("Other 1,2 %", Durchsicht079CTexte.text(false, "hl.rest", listOf("1,2 %")))
    }
}
