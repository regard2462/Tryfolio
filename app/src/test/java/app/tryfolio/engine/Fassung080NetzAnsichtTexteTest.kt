package app.tryfolio.engine

import app.tryfolio.i18n.NetzTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Vollbild der Verflechtungen: Texte der eingeklappten Aussagenzeile und der Legende hinter dem Info-Symbol
class Fassung080NetzAnsichtTexteTest {

    @Test fun neueSchluesselInBeidenSprachen() {
        for (deutsch in listOf(true, false)) {
            for (k in listOf("aussagen.zahl", "kreis.kurz.bedingt", "legende.titel", "legende.info")) {
                assertTrue("$k fehlt", NetzTexte.text(deutsch, k, listOf("X")).isNotBlank())
            }
        }
    }

    @Test fun zahlUndKreisPlatzhalterWerdenGefuellt() {
        assertEquals("5 Aussagen", NetzTexte.text(true, "aussagen.zahl", listOf("5")))
        assertEquals("5 statements", NetzTexte.text(false, "aussagen.zahl", listOf("5")))
        assertEquals("Kreislauf A, B", NetzTexte.text(true, "kreis.name", listOf("A, B")))
        assertEquals("Angekündigter Kreislauf A, B", NetzTexte.text(true, "kreis.kurz.bedingt", listOf("A, B")))
    }

    @Test fun legendeHatSechsStichpunkte() {
        for (deutsch in listOf(true, false)) {
            assertEquals(6, NetzTexte.text(deutsch, "legende.info").lines().count { it.startsWith("• ") })
        }
    }
}
