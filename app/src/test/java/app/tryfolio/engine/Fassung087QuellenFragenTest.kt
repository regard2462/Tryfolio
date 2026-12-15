package app.tryfolio.engine

import app.tryfolio.engine.QuellenFragen.Frage
import org.junit.Assert.assertEquals
import org.junit.Test

// Reihenfolge der einmaligen Fragen, auch nach dem Ueberspringen der Kurzanleitung
class Fassung087QuellenFragenTest {
    @Test fun nachDemUeberspringenKommtErstYahoo() {
        // Kurzanleitung uebersprungen: eingerichtet, keine Frage beantwortet
        assertEquals(Frage.YAHOO, QuellenFragen.naechste(true, false, false, false))
    }

    @Test fun danachDieLogoFrage() {
        assertEquals(Frage.LOGOS, QuellenFragen.naechste(true, true, false, false))
    }

    @Test fun nieZweiZugleichUndNichtVorDerEinrichtung() {
        assertEquals(Frage.KEINE, QuellenFragen.naechste(false, false, false, false))
        for (y in listOf(false, true)) for (l in listOf(false, true)) for (e in listOf(false, true)) {
            val f = QuellenFragen.naechste(true, y, l, e)
            if (!y) assertEquals(Frage.YAHOO, f)
        }
    }

    @Test fun beantwortetBleibtRuhe() {
        assertEquals(Frage.KEINE, QuellenFragen.naechste(true, true, true, false))
        assertEquals(Frage.KEINE, QuellenFragen.naechste(true, true, false, true))
    }
}
