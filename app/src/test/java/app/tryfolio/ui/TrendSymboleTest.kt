package app.tryfolio.ui

import app.tryfolio.engine.Durchbrueche
import app.tryfolio.engine.TrendListe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Jede Zeile von "Branchen und Themen" hat ein eigenes Symbol; unbekannte Kennungen bekommen keines (Buchstabenkreis).
class TrendSymboleTest {

    @Test
    fun jedeZeileHatEinSymbol() {
        val ohne = TrendListe.EINTRAEGE.filter { trendSymbol(it.id) == null }.map { it.id }
        assertTrue("Zeilen ohne Symbol: $ohne", ohne.isEmpty())
    }

    @Test
    fun keinSymbolDoppelt() {
        val je = TrendListe.EINTRAEGE.groupBy { trendSymbol(it.id) }.filterValues { it.size > 1 }.values.map { l -> l.map { it.id } }
        assertTrue("Gleiches Symbol bei: $je", je.isEmpty())
    }

    @Test
    fun jedesThemaDerDurchbruecheLiegtInEinerZeileMitSymbol() {
        for (t in Durchbrueche.THEMEN) {
            val zeile = TrendListe.zuDurchbruch(t.id)
            assertNotNull("Thema ohne Zeile: ${t.id}", zeile)
            assertNotNull("Thema ohne Symbol: ${t.id}", trendSymbol(zeile!!.id))
        }
    }

    @Test
    fun unbekanntesThemaBleibtBeimBuchstabenkreis() {
        assertNull(trendSymbol("gibt-es-nicht"))
        assertNull(trendSymbol(""))
    }

    @Test
    fun eigeneSymboleSindImRaster24() {
        for (s in listOf(DnaSymbol, AtomSymbol, WasserstoffH2, Spitzhacke, Goldbarren, Sonne, Kapsel, Personenwaage, Regenschirm, Oelfass)) {
            assertEquals(24f, s.viewportWidth, 0f)
            assertEquals(24f, s.viewportHeight, 0f)
        }
    }
}
