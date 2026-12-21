package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.Fmt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Display in US dollars: prices, values and booking amounts converted; only allowances stay fixed in euros.
class AnzeigeWaehrungTest {

    @After
    fun navigateBack() {
        Fmt.stufe = 0
        Fmt.usdJeEuro = 0.0
        I18n.lang = Lang.DE
    }

    @Test
    fun withoutRateItStaysEuro() {
        I18n.lang = Lang.DE
        Fmt.stufe = 1
        assertFalse(Fmt.inUsd)
        assertEquals("€", Fmt.symbol)
        assertEquals("1.234,56 €", Fmt.money(1234.56))
    }

    @Test
    fun dollarWithRateGerman() {
        I18n.lang = Lang.DE
        Fmt.stufe = 1
        Fmt.usdJeEuro = 1.1
        assertTrue(Fmt.inUsd)
        assertEquals("$", Fmt.symbol)
        assertEquals("1.358,02 $", Fmt.money(1234.56))
        assertEquals("+11,00 $", Fmt.signedMoney(10.0))
        assertEquals("−5,50 $", Fmt.money(-5.0))
        assertEquals("0,5500 $", Fmt.price(0.5))
        assertEquals("55,0 Tsd. $", Fmt.compactMoney(50_000.0))
        // Euro amounts of the booking follow the display currency (since 0.81)
        assertEquals("1.358,02 $", Fmt.parseEuroAmount(1234.56))
        assertEquals("+11,00 $", Fmt.signedEuro(10.0))
        assertEquals("11,00 $", Fmt.priceEuro(10.0))
        assertEquals("55,0 Tsd. $", Fmt.compactEuro(50_000.0))
        // Only what applies in euros by its nature stays fixed in euros (allowance)
        assertEquals("1.234,56 €", Fmt.fixedEuro(1234.56))
        assertEquals("+10,00 €", Fmt.fixedSignedEuro(10.0))
        assertEquals("10,00 €", Fmt.fixedEuroPrice(10.0))
        assertEquals("50,0 Tsd. €", Fmt.fixedCompactEuro(50_000.0))
        // Prices with their own currency (home exchange, metrics) stay as they are
        assertEquals("200,00 $", Fmt.price(200.0, "$"))
        assertEquals("3,10 CHF", Fmt.price(3.1, "CHF"))
    }

    @Test
    fun dollarWithRateEnglish() {
        I18n.lang = Lang.EN
        Fmt.stufe = 1
        Fmt.usdJeEuro = 1.1
        assertEquals("$1,358.02", Fmt.money(1234.56))
        assertEquals("−$5.50", Fmt.money(-5.0))
        assertEquals("$1,358.02", Fmt.parseEuroAmount(1234.56))
        assertEquals("€1,234.56", Fmt.fixedEuro(1234.56))
    }

    @Test
    fun turningOffShowsEuroAgain() {
        I18n.lang = Lang.DE
        Fmt.usdJeEuro = 1.1
        Fmt.stufe = 1
        assertEquals("110,00 $", Fmt.money(100.0))
        Fmt.stufe = 0
        assertEquals("100,00 €", Fmt.money(100.0))
        assertEquals(100.0, Fmt.displayOf(100.0), 0.0)
    }
}
