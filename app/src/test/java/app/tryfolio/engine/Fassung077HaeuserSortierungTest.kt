package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.77] House ranking: secured hit share (Wilson) and the four orders.
class Fassung077HaeuserSortierungTest {

    private fun houseOf(name: String, urteile: Int, quote: Double, vorsprung: Double) =
        Haeuserliste.Haus(name, urteile, urteile / 2, urteile - urteile / 2, quote, null, null, null, vorsprung, 10, "2026-10")

    private val cleveland = houseOf("Cleveland Research", 39, 0.65, 4.0)
    private val stephens = houseOf("Stephens & Co.", 164, 0.58, 2.5)
    private val klein = houseOf("Klein", 20, 0.60, 6.0)
    private val alle = listOf(cleveland, stephens, klein)

    @Test fun wilsonLowerBound() {
        assertEquals(0.493, Haeuserliste.confidenceAdjustedRate(0.65, 39), 0.002)
        assertEquals(0.503, Haeuserliste.confidenceAdjustedRate(0.58, 164), 0.002)
        assertEquals(0.0, Haeuserliste.confidenceAdjustedRate(0.9, 0), 0.0)
    }

    @Test fun moreVerdictsRaiseSecuredValue() {
        assertTrue(Haeuserliste.confidenceAdjustedRate(0.6, 400) > Haeuserliste.confidenceAdjustedRate(0.6, 40))
        assertTrue(Haeuserliste.confidenceAdjustedRate(0.6, 40) < 0.6)
    }

    @Test fun sortOrders() {
        fun namesOf(s: Haeuserliste.Sortierung) = Haeuserliste.sortiert(alle, s).map { it.name }
        assertEquals(listOf("Cleveland Research", "Klein", "Stephens & Co."), namesOf(Haeuserliste.Sortierung.TREFFER))
        assertEquals(listOf("Stephens & Co.", "Cleveland Research", "Klein"), namesOf(Haeuserliste.Sortierung.GESICHERT))
        assertEquals(listOf("Klein", "Cleveland Research", "Stephens & Co."), namesOf(Haeuserliste.Sortierung.VORSPRUNG))
        assertEquals(listOf("Stephens & Co.", "Cleveland Research", "Klein"), namesOf(Haeuserliste.Sortierung.URTEILE))
    }

    @Test fun unknownStoredNameIsHitRate() {
        assertEquals(Haeuserliste.Sortierung.TREFFER, Haeuserliste.Sortierung.von(""))
        assertEquals(Haeuserliste.Sortierung.TREFFER, Haeuserliste.Sortierung.von("x"))
        assertEquals(Haeuserliste.Sortierung.GESICHERT, Haeuserliste.Sortierung.von("GESICHERT"))
    }
}
