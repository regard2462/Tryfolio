package app.tryfolio.engine

import app.tryfolio.engine.Investorenbriefe.Fundstelle
import org.junit.Assert.assertEquals
import org.junit.Test

// Investor letters (0.77): count per direction and selection by tapping a section of the overview.
class Fassung077InvestorenbriefeZaehlungTest {

    private fun f(name: String, r: Int) = Fundstelle(absender = "a", name = name, link = "https://x/$name", auszug = "Text", richtung = r)

    private val liste = listOf(f("A", 1), f("B", -1), f("C", 0), f("D", 1), f("E", 1), f("F", -1))

    @Test
    fun countsPerDirection() {
        val z = Investorenbriefe.directionCounts(liste)
        assertEquals(3, z.positiv)
        assertEquals(1, z.neutral)
        assertEquals(2, z.negativ)
        assertEquals(6, z.summe)
        assertEquals(3, z.von(5))
        assertEquals(2, z.von(-3))
        assertEquals(1, z.von(0))
    }

    @Test
    fun emptyListCountsZero() {
        val z = Investorenbriefe.directionCounts(emptyList())
        assertEquals(0, z.summe)
    }

    @Test
    fun selectionFiltersAndKeepsOrder() {
        assertEquals(listOf("A", "D", "E"), Investorenbriefe.selectionOf(liste, 1) { it.richtung }.map { it.name })
        assertEquals(listOf("B", "F"), Investorenbriefe.selectionOf(liste, -1) { it.richtung }.map { it.name })
        assertEquals(listOf("C"), Investorenbriefe.selectionOf(liste, 0) { it.richtung }.map { it.name })
    }

    @Test
    fun withoutSelectionEverythingStays() {
        assertEquals(liste, Investorenbriefe.selectionOf(liste, null) { it.richtung })
    }

    @Test
    fun selectionMatchesCount() {
        val z = Investorenbriefe.directionCounts(liste)
        for (r in listOf(1, 0, -1)) assertEquals(z.von(r), Investorenbriefe.selectionOf(liste, r) { it.richtung }.size)
    }
}
