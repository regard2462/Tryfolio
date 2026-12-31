package app.tryfolio.engine

import app.tryfolio.data.DepotRegeln
import app.tryfolio.i18n.RisikoTexte
import org.junit.Assert.assertEquals
import org.junit.Test

// counting the enabled own rules and text of the key statement (0.80)
class Fassung080RegelnKernaussageTest {

    @Test
    fun version080CountsActiveRules() {
        assertEquals(0, DepotRegeln().anzahlAktiv)
        assertEquals(1, DepotRegeln(keineHebel = true).anzahlAktiv)
        assertEquals(3, DepotRegeln(maxPosition = 20.0, minBargeld = 5.0, maxGeschaefteTag = 3).anzahlAktiv)
        assertEquals(7, DepotRegeln(10.0, true, 5.0, 1.0, 2.0, 3, 1.5).anzahlAktiv)
    }

    @Test
    fun version080HeadlineText() {
        assertEquals("Keine Regel aktiv", RisikoTexte.rulesActive(true, 0))
        assertEquals("1 Regel aktiv", RisikoTexte.rulesActive(true, 1))
        assertEquals("3 Regeln aktiv", RisikoTexte.rulesActive(true, 3))
        assertEquals("No rule active", RisikoTexte.rulesActive(false, 0))
        assertEquals("1 rule active", RisikoTexte.rulesActive(false, 1))
        assertEquals("3 rules active", RisikoTexte.rulesActive(false, 3))
    }
}
