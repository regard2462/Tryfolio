package app.tryfolio.engine

import app.tryfolio.ui.HintergrundReihenfolge
import app.tryfolio.ui.KartenZustand.GELADEN
import app.tryfolio.ui.KartenZustand.LEER
import app.tryfolio.ui.KartenZustand.OFFEN
import org.junit.Test
import org.junit.Assert.assertEquals

class Fassung081R26HintergrundReihenfolgeTest {
    @Test fun lateCardDoesNotJumpAhead() {
        // card 3 is finished first: nothing appears while 1 and 2 are open
        assertEquals(emptyList<Int>(), HintergrundReihenfolge.isShown(listOf(OFFEN, OFFEN, GELADEN)))
    }

    @Test fun prefixIsReleased() {
        assertEquals(listOf(0), HintergrundReihenfolge.isShown(listOf(GELADEN, OFFEN, GELADEN)))
        assertEquals(listOf(0, 1, 2), HintergrundReihenfolge.isShown(listOf(GELADEN, GELADEN, GELADEN)))
    }

    @Test fun emptyCardsRelease() {
        assertEquals(listOf(2), HintergrundReihenfolge.isShown(listOf(LEER, LEER, GELADEN)))
        assertEquals(listOf(1, 3), HintergrundReihenfolge.isShown(listOf(LEER, GELADEN, LEER, GELADEN)))
    }

    @Test fun visibleSetGrowsOnlyAtTheEnd() {
        // whatever order the cards finish in: the visible list is always a prefix of the final list
        val ende = listOf(GELADEN, LEER, GELADEN, GELADEN)
        val endListe = HintergrundReihenfolge.isShown(ende)
        val ablauf = listOf(
            listOf(OFFEN, OFFEN, OFFEN, GELADEN),
            listOf(OFFEN, LEER, OFFEN, GELADEN),
            listOf(GELADEN, LEER, OFFEN, GELADEN),
            ende,
        )
        var davor = emptyList<Int>()
        for (z in ablauf) {
            val jetzt = HintergrundReihenfolge.isShown(z)
            assertEquals(davor, jetzt.take(davor.size))
            assertEquals(endListe.take(jetzt.size), jetzt)
            davor = jetzt
        }
        assertEquals(endListe, davor)
    }

    @Test fun releasePerCard() {
        assertEquals(listOf(true, true, false, false), HintergrundReihenfolge.releasedCards(listOf(GELADEN, OFFEN, GELADEN, LEER)))
    }
}
