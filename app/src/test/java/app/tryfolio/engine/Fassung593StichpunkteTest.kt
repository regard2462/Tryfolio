package app.tryfolio.engine

import androidx.compose.ui.unit.sp
import app.tryfolio.ui.stichpunkte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.93: bullet points indented. In system notifications the bullet is at the margin, in the app as a
// hanging indent (restLine larger than firstLine).
class Fassung593StichpunkteTest {

    @Test fun zeilenKennenKopfUndPunkte() {
        assertEquals(
            listOf(false to "Kopf", true to "eins", true to "zwei"),
            Stichpunkte.zeilen("Kopf\n• eins\n• zwei"),
        )
    }

    @Test fun mitteilungSetztPunktAnDenRand() {
        assertEquals("•\u00A0a\nB", Stichpunkte.fuerMitteilung("• a\nB"))
    }

    @Test fun anzeigeHaeltFolgezeilenUnterDemText() {
        val a = stichpunkte("• lang\nX", 18.sp)
        assertTrue(a.text.startsWith("•"))
        val einzug = a.paragraphStyles.first().item.textIndent!!
        assertTrue(einzug.restLine > einzug.firstLine)
    }
}
