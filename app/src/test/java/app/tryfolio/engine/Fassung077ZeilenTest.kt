package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Rows of label and value (0.77): the value stays on the right next to the label, even if both do not fit on one
// line. Plus a search test so that no building block gets its own "value below" fallback again.
class Fassung077ZeilenTest {
    @Test
    fun sideBySideWhenBothFit() {
        assertEquals(ZeilenLayout.Art.NEBEN, ZeilenLayout.kindFor(200, 100, 320, 12))
        assertEquals(ZeilenLayout.Art.NEBEN, ZeilenLayout.kindFor(208, 100, 320, 12))
    }

    @Test
    fun longLabelWrapsAndValueStaysRight() {
        // "erwartet laut Yahoo Finance, 13 Analysten" with "2,30 C$" at 320 dp
        assertEquals(ZeilenLayout.Art.BEZEICHNUNG_BRICHT, ZeilenLayout.kindFor(290, 60, 320, 12))
        // "Spanne der Schaetzungen" with "4,10 Mrd. C$ bis 4,17 Mrd. C$"
        assertEquals(ZeilenLayout.Art.BEZEICHNUNG_BRICHT, ZeilenLayout.kindFor(170, 200, 320, 12))
        assertTrue(ZeilenLayout.isValueOnRight(170, 200, 320, 12))
        // A value taking three quarters of the row stays on the right, the label wraps (0.79)
        assertEquals(ZeilenLayout.Art.BEZEICHNUNG_BRICHT, ZeilenLayout.kindFor(120, 230, 320, 12))
    }

    @Test
    fun onlyVeryWideValueGoesBelow() {
        assertEquals(ZeilenLayout.Art.WERT_DARUNTER, ZeilenLayout.kindFor(120, 260, 320, 12))
        assertFalse(ZeilenLayout.isValueOnRight(120, 260, 320, 12))
    }

    // Every building block that measures label and value and then branches must use the shared rule.
    @Test
    fun noComponentWithOwnFallback() {
        val wurzel = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "app/src/main/java").isDirectory }
        val ui = File(wurzel, "app/src/main/java/app/tryfolio/ui")
        val verstoesse = ui.walkTopDown().filter { it.extension == "kt" }.filter { f ->
            val t = f.readText()
            (Regex("val \\(?nebeneinander").containsMatchIn(t) && !t.contains("ZeilenLayout.kindFor(")) ||
                Regex("fun \\w*(InEigeneZeile|WertDarunter|wertUnten)\\w*\\(").containsMatchIn(t)
        }.map { it.name }.toList()
        assertEquals(emptyList<String>(), verstoesse)
    }

    @Test
    fun longestWordMustFitBesideValue() {
        // Label wraps, but its longest word (130) does not fit next to the value (190): value below
        assertEquals(ZeilenLayout.Art.WERT_DARUNTER, ZeilenLayout.kindFor(300, 190, 320, 12, 130))
        // If the word fits, the label wraps between words
        assertEquals(ZeilenLayout.Art.BEZEICHNUNG_BRICHT, ZeilenLayout.kindFor(300, 190, 320, 12, 100))
        // Without a specification only the minimum space applies, as before
        assertEquals(ZeilenLayout.Art.BEZEICHNUNG_BRICHT, ZeilenLayout.kindFor(300, 190, 320, 12))
        assertEquals(ZeilenLayout.Art.NEBEN, ZeilenLayout.kindFor(100, 190, 320, 12, 100))
    }
}
