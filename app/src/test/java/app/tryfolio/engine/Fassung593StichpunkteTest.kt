package app.tryfolio.engine

import androidx.compose.ui.unit.sp
import app.tryfolio.ui.bulletPoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.93: bullet points indented. In system notifications the bullet is at the margin, in the app as a
// hanging indent (restLine larger than firstLine).
class Fassung593StichpunkteTest {

    @Test fun linesKnowHeadingAndBullets() {
        assertEquals(
            listOf(false to "Kopf", true to "eins", true to "zwei"),
            Stichpunkte.linesFor("Kopf\n• eins\n• zwei"),
        )
    }

    @Test fun notificationPutsBulletAtMargin() {
        assertEquals("•\u00A0a\nB", Stichpunkte.textForNotification("• a\nB"))
    }

    @Test fun displayKeepsFollowingLinesUnderText() {
        val a = bulletPoints("• lang\nX", 18.sp)
        assertTrue(a.text.startsWith("•"))
        val einzug = a.paragraphStyles.first().item.textIndent!!
        assertTrue(einzug.restLine > einzug.firstLine)
    }
}
