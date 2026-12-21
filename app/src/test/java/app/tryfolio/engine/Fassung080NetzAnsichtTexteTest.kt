package app.tryfolio.engine

import app.tryfolio.i18n.NetzTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Full screen of the interconnections: texts of the collapsed statement line and of the legend behind the info icon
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
