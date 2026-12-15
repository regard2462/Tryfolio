package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.engine.Verlaufsdarstellung
import app.tryfolio.i18n.I18n
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * "Aus 1.000 € wären …" in den Trends: Der Startbetrag ist in jeder Anzeigewaehrung ein runder Betrag (1.000, bei Yen 100.000),
 * nie 1.000 Euro umgerechnet (kein "1.088 $"). Der Endbetrag folgt dem Verhaeltnis der Reihe.
 */
class Fassung086StartBetragTest {

    @After
    fun zurueck() {
        Fmt.basis = "EUR"; Fmt.basisJeEuro = 0.0; Fmt.usdJeEuro = 0.0; Fmt.stufe = 0; Fmt.kurse = emptyMap()
        I18n.lang = Lang.DE
    }

    private fun zeile(): Pair<String, String> {
        val start = Verlaufsdarstellung.startBetrag(Fmt.anzeigeJeEuro)
        val faktor = start / 1000.0
        // Das Waehrungszeichen steht nach einem geschuetzten Leerzeichen
        return Fmt.rund(start, 0).replace(' ', ' ') to Fmt.rund(1091.0 * faktor, 0).replace(' ', ' ')
    }

    @Test
    fun euro() {
        I18n.lang = Lang.DE
        assertEquals("1.000 €" to "1.091 €", zeile())
    }

    @Test
    fun dollar() {
        I18n.lang = Lang.DE
        Fmt.basis = "USD"; Fmt.usdJeEuro = 1.0875; Fmt.basisJeEuro = 1.0875
        assertEquals("1.000 $" to "1.091 $", zeile())
    }

    @Test
    fun yen() {
        I18n.lang = Lang.DE
        Fmt.basis = "JPY"; Fmt.basisJeEuro = 165.0
        val (start, ende) = zeile()
        assertTrue(start, start.startsWith("100.000"))
        assertTrue(ende, ende.startsWith("109.100"))
    }

    @Test
    fun ohneKursBleibtEsBeiTausend() {
        assertEquals(1000.0, Verlaufsdarstellung.startBetrag(0.0), 0.0)
        assertEquals(1000.0, Verlaufsdarstellung.startBetrag(Double.NaN), 0.0)
        assertEquals(1000.0, Verlaufsdarstellung.startBetrag(1.0875), 0.0)
        assertEquals(100_000.0, Verlaufsdarstellung.startBetrag(165.0), 0.0)
    }
}
