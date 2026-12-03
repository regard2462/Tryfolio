package app.tryfolio.engine

import app.tryfolio.ui.Geldanzeige
import org.junit.Assert.assertEquals
import org.junit.Test

// B9 Befund 2: Das Kursziel der Analysten (Karte Chancen und Risiken) stand nach dem Start in Euro, die Seite in Dollar. Das Kursziel
// hielt die Waehrung des ersten Aufbaus fest (Einstellungen und Wechselkurse laden erst danach) und rechnete nur mit den Kursen der
// Wechselkurstabelle. Jetzt folgt es der Waehrung der Seite und rechnet bis zum Eintreffen der Tabelle mit dem Kurs der Anzeige.
class Fassung084KurszielWaehrungTest {
    private val folge = listOf("USD", "EUR", Waehrungsfolge.ORIGINAL)
    private val ersatz: (String) -> Double? = { w -> if (w == "USD") 1.0976 else null }

    @Test
    fun ohneTabelleRechnetDerErsatzkurs() {
        val euro = Geldanzeige(emptyMap(), "EUR", {}, folge, ersatz)
        val (v, w) = euro.umrechnen(347.76, "USD")
        assertEquals("EUR", w)
        assertEquals(316.84, v, 0.01)
        val dollar = Geldanzeige(emptyMap(), "USD", {}, folge, ersatz)
        assertEquals(347.76 to "USD", dollar.umrechnen(347.76, "USD"))
    }

    @Test
    fun ohneErsatzBleibtDerBetragInSeinerWaehrung() {
        val euro = Geldanzeige(emptyMap(), "EUR", {}, folge)
        assertEquals(347.76 to "USD", euro.umrechnen(347.76, "USD"))
    }

    @Test
    fun tabelleHatVorrangVorDemErsatz() {
        val euro = Geldanzeige(mapOf("USD" to 1.10), "EUR", {}, folge, ersatz)
        assertEquals(100.0, euro.umrechnen(110.0, "USD").first, 1e-9)
    }

    @Test
    fun wahlOriginalBleibtInDerWaehrungDesBetrags() {
        val g = Geldanzeige(emptyMap(), Waehrungsfolge.ORIGINAL, {}, folge, ersatz)
        assertEquals(347.76 to "USD", g.umrechnen(347.76, "USD"))
    }
}
