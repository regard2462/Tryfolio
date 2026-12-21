package app.tryfolio.ui

import app.tryfolio.engine.Durchbrueche
import app.tryfolio.engine.TrendListe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Every row of "Branchen und Themen" (sectors and themes) has its own icon; unknown ids get none (letter circle).
class TrendSymboleTest {

    @Test
    fun everyRowHasAnIcon() {
        val ohne = TrendListe.EINTRAEGE.filter { trendIcon(it.id) == null }.map { it.id }
        assertTrue("Zeilen ohne Symbol: $ohne", ohne.isEmpty())
    }

    @Test
    fun noIconTwice() {
        val je = TrendListe.EINTRAEGE.groupBy { trendIcon(it.id) }.filterValues { it.size > 1 }.values.map { l -> l.map { it.id } }
        assertTrue("Gleiches Symbol bei: $je", je.isEmpty())
    }

    @Test
    fun everyBreakthroughTopicInRowWithIcon() {
        for (t in Durchbrueche.THEMEN) {
            val zeile = TrendListe.entryForBreakthrough(t.id)
            assertNotNull("Thema ohne Zeile: ${t.id}", zeile)
            assertNotNull("Thema ohne Symbol: ${t.id}", trendIcon(zeile!!.id))
        }
    }

    @Test
    fun unknownTopicKeepsLetterCircle() {
        assertNull(trendIcon("gibt-es-nicht"))
        assertNull(trendIcon(""))
    }

    @Test
    fun ownIconsUseThe24Grid() {
        for (s in listOf(DnaSymbol, AtomSymbol, WasserstoffH2, Spitzhacke, Goldbarren, Sonne, Kapsel, Personenwaage, Regenschirm, Oelfass)) {
            assertEquals(24f, s.viewportWidth, 0f)
            assertEquals(24f, s.viewportHeight, 0f)
        }
    }
}
