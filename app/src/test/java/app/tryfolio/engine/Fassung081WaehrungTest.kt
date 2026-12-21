package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.Fmt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// display currency (0.81): money amounts of the booking follow the chosen currency, inputs are in it, allowances
// and home currency belong to the country.
class Fassung081WaehrungTest {

    @After
    fun zurueck() {
        Fmt.stufe = 0
        Fmt.basis = "EUR"
        Fmt.basisJeEuro = 0.0
        Fmt.usdJeEuro = 0.0
        I18n.lang = Lang.DE
        Steuerland.fx = { if (it == "EUR") 1.0 else 0.0 }
        Regionen.aktuell = Regionen.DE.code
    }

    private fun dollar() {
        I18n.lang = Lang.DE
        Fmt.basis = "USD"
        Fmt.usdJeEuro = 1.1
        Fmt.basisJeEuro = 1.1
        Fmt.stufe = 0
    }

    @Test
    fun euroBetraegeFolgenDerAnzeigeWaehrung() {
        dollar()
        assertEquals(Fmt.mitSymbol("110,00", "$"), Fmt.euro(100.0))
        assertEquals(Fmt.mitSymbol("+11,00", "$"), Fmt.signedEuro(10.0))
        assertEquals(Fmt.mitSymbol("1,10", "$"), Fmt.priceEuro(1.0))
        assertEquals(Fmt.money(1234.5), Fmt.euro(1234.5))
        assertEquals(Fmt.compactMoney(50_000.0), Fmt.compactEuro(50_000.0))
        // fixed in euros only for amounts that are professionally defined in euros
        assertEquals(Fmt.mitSymbol("100,00", "€"), Fmt.euroFest(100.0))
        assertEquals(Fmt.mitSymbol("+10,00", "€"), Fmt.signedEuroFest(10.0))
    }

    @Test
    fun ohneKursBleibtEsBeimEuro() {
        I18n.lang = Lang.DE
        Fmt.basis = "USD"
        Fmt.usdJeEuro = 0.0
        Fmt.stufe = 0
        assertEquals(Fmt.mitSymbol("100,00", "€"), Fmt.euro(100.0))
        assertEquals(1.0, Fmt.anzeigeJeEuro, 0.0)
    }

    @Test
    fun andereWaehrungAlsDollar() {
        I18n.lang = Lang.DE
        Fmt.basis = "CHF"
        Fmt.basisJeEuro = 0.9
        Fmt.stufe = 0
        assertEquals(Fmt.mitSymbol("90,00", "CHF"), Fmt.euro(100.0))
        assertEquals("CHF", Fmt.eingabeSymbol)
    }

    @Test
    fun eingabeGehtInEuroZurueck() {
        dollar()
        assertEquals(1000.0 / 1.1, Fmt.ausEingabe(1000.0), 1e-9)
        assertEquals(1100.0, Fmt.zurEingabe(1000.0), 1e-9)
        // there and back gives the same number that was typed
        assertEquals(10_000.0, Fmt.zurEingabe(Fmt.ausEingabe(10_000.0)), 1e-9)
        // without rate the input counts as euros
        assertEquals(50.0, Eingabegeld.inEuro(50.0, 0.0), 0.0)
        assertEquals(50.0, Eingabegeld.inAnzeige(50.0, Double.NaN), 0.0)
    }

    @Test
    fun eingabeTextMitKomma() {
        assertEquals("", Eingabegeld.alsText(0.0))
        assertEquals("100", Eingabegeld.alsText(100.0))
        assertEquals("12,5", Eingabegeld.alsText(12.5))
        assertEquals("12,05", Eingabegeld.alsText(12.05))
        assertEquals("0,99", Eingabegeld.alsText(0.99))
        // the whole balance is rounded down so that the payout never exceeds it
        assertEquals("33,33", Eingabegeld.alsText(33.339, abrunden = true))
        assertEquals("33,34", Eingabegeld.alsText(33.339))
        // when rounding down, the back calculation never exceeds the balance
        dollar()
        val guthaben = 9084.3
        val text = Eingabegeld.alsText(Fmt.zurEingabe(guthaben), abrunden = true).replace(',', '.').toDouble()
        assertTrue(Fmt.ausEingabe(text) <= guthaben + 1e-9)
    }

    @Test
    fun heimatWaehrungDesLandes() {
        Regionen.aktuell = "US"
        assertEquals("USD", Regionen.heimWaehrung())
        Regionen.aktuell = "DE"
        assertEquals("EUR", Regionen.heimWaehrung())
        Regionen.aktuell = "CH"
        assertEquals("CHF", Regionen.heimWaehrung())
    }

    // the forex limits of the tax data without own currency belong to the currency of the country (USA 200 USD)
    @Test
    fun devisenGrenzenInDerWaehrungDesLandes() {
        Steuerland.fx = { w -> when (w) { "EUR" -> 1.0; "USD" -> 1.1; "DKK" -> 7.5; "CZK" -> 25.0; else -> 0.0 } }
        val us = Steuerland.Regel("US", Steuerland.Eintrag(devAusnahme = 200.0), false, null)
        val dk = Steuerland.Regel("DK", Steuerland.Eintrag(devFreigrenze = 2000.0), false, null)
        val cz = Steuerland.Regel("CZ", Steuerland.Eintrag(devFreigrenze = 50_000.0), false, null)
        val lu = Steuerland.Regel("LU", Steuerland.Eintrag(devFreigrenze = 500.0), false, null)
        val gb = Steuerland.Regel("GB", Steuerland.Eintrag(fbW = "GBP", devFreigrenze = 500.0), false, null)
        assertEquals("USD", Steuerland.devWaehrung(us))
        assertEquals("DKK", Steuerland.devWaehrung(dk))
        assertEquals("CZK", Steuerland.devWaehrung(cz))
        assertEquals("EUR", Steuerland.devWaehrung(lu))
        assertEquals("GBP", Steuerland.devWaehrung(gb))
        assertEquals(200.0 / 1.1, Steuerland.inEuro(200.0, Steuerland.devWaehrung(us)), 1e-9)
        assertEquals(2000.0 / 7.5, Steuerland.inEuro(2000.0, Steuerland.devWaehrung(dk)), 1e-9)
        assertEquals(2000.0, Steuerland.inEuro(50_000.0, Steuerland.devWaehrung(cz)), 1e-9)
        assertFalse(Steuerland.inEuro(200.0, Steuerland.devWaehrung(us)) == 200.0)
    }

    // portfolio check: measured against the home currency of the country, a dollar portfolio in the USA is not a foreign currency
    @Test
    fun fremdwaehrungMisstGegenDieHeimatwaehrung() {
        val werte = listOf(
            DepotCheck.Wert("A", 100.0, DepotCheck.Art.AKTIE, "USD", null, 0.0, symbol = "A"),
            DepotCheck.Wert("B", 100.0, DepotCheck.Art.AKTIE, "USD", null, 0.0, symbol = "B"),
        )
        assertEquals(1.0, DepotCheck.fremdwaehrung(werte, "EUR"), 1e-9)
        assertEquals(0.0, DepotCheck.fremdwaehrung(werte, "USD"), 1e-9)
    }
}
