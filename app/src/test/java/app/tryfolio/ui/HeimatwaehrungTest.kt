package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeimatwaehrungTest {

    // Units per euro, as the app loads them from Yahoo.
    private val kurse = mapOf("EUR" to 1.0, "USD" to 1.10, "CNY" to 8.0, "HKD" to 8.5, "GBP" to 0.85, "DKK" to 7.46)

    @After
    fun navigateBack() {
        Fmt.stufe = 0
        Fmt.usdJeEuro = 0.0
        Fmt.basis = "EUR"
        Fmt.basisJeEuro = 0.0
        I18n.lang = Lang.DE
    }

    @Test fun homeCurrencyOnlyWhenNeitherEuroNorDollar() {
        assertEquals("CNY", Heimatwaehrung.currencyOf("CNY", kurse))
        assertEquals("HKD", Heimatwaehrung.currencyOf("HKD", kurse))
        assertEquals("DKK", Heimatwaehrung.currencyOf("DKK", kurse))
        assertNull(Heimatwaehrung.currencyOf("EUR", kurse))
        assertNull(Heimatwaehrung.currencyOf("USD", kurse))
        assertNull(Heimatwaehrung.currencyOf(null, kurse))
        // Pence count as pounds, US cents as dollars.
        assertEquals("GBP", Heimatwaehrung.currencyOf("GBp", kurse))
        assertNull(Heimatwaehrung.currencyOf("USX", kurse))
        // Without an exchange rate it stays at euro and dollar.
        assertNull(Heimatwaehrung.currencyOf("ILA", kurse))
    }

    @Test fun sequenceEuroDollarHome() {
        // Euro as currency: euro, dollar, home currency, euro again.
        var a = 0 to false
        val folge = (1..4).map { a = Heimatwaehrung.nextAfter(a.first, 2, heimatMoeglich = true, inHeimat = a.second); a }
        assertEquals(listOf(1 to false, 1 to true, 0 to false, 1 to false), folge)
        // Values in euro or dollar: only euro and dollar.
        assertEquals(0 to false, Heimatwaehrung.nextAfter(1, 2, heimatMoeglich = false, inHeimat = false))
    }

    @Test fun yuanAsCurrency() {
        I18n.lang = Lang.DE
        Fmt.basis = "CNY"
        Fmt.basisJeEuro = 8.0
        Fmt.usdJeEuro = 1.1
        // Levels yuan, dollar, euro. The euro is then not a home currency of German stocks, it is already a level.
        assertEquals(listOf("CNY", "USD", "EUR"), Fmt.stufen)
        assertEquals("80,00 CNY", Fmt.money(10.0))
        Fmt.stufe = 1
        assertEquals("11,00 $", Fmt.money(10.0))
        Fmt.stufe = 2
        assertEquals("10,00 €", Fmt.money(10.0))
        assertTrue(Fmt.letzteStufe)
        assertNull(Heimatwaehrung.currencyOf("EUR", kurse))
        assertNull(Heimatwaehrung.currencyOf("CNY", kurse))
        assertEquals("HKD", Heimatwaehrung.currencyOf("HKD", kurse))
        // Without a rate for yuan it stays at euro.
        Fmt.stufe = 0
        Fmt.basisJeEuro = 0.0
        assertEquals("10,00 €", Fmt.money(10.0))
        // US dollar as currency: dollar, then euro.
        Fmt.basis = "USD"
        assertEquals(listOf("USD", "EUR"), Fmt.stufen)
        assertEquals("11,00 $", Fmt.money(10.0))
    }

    @Test fun amountsInHomeCurrency() {
        I18n.lang = Lang.DE
        val yuan = KursFormat("CNY", 8.0)
        assertTrue(yuan.inHeimat)
        assertEquals("80,00 CNY", yuan.priceFor(10.0))
        assertEquals("8.000,00 CNY", yuan.moneyText(1000.0))
        assertEquals("+40,00 CNY", yuan.moneyWithSign(5.0))
        assertEquals("−40,00 CNY", yuan.moneyWithSign(-5.0))
        assertEquals("8,00 Mio. CNY", yuan.compacted(1_000_000.0))
        assertEquals("850,00 HK$", KursFormat("HKD", 8.5).priceFor(100.0))
        // Without home currency as everywhere: euro, with dollar switched on in dollar.
        val sonst = KursFormat(null, null)
        assertFalse(sonst.inHeimat)
        assertEquals("10,00 €", sonst.priceFor(10.0))
        Fmt.stufe = 1
        Fmt.usdJeEuro = 1.1
        assertEquals("11,00 $", sonst.priceFor(10.0))
        assertEquals("80,00 CNY", yuan.priceFor(10.0))
        I18n.lang = Lang.EN
        assertEquals("80.00 CNY", yuan.priceFor(10.0))
        assertEquals("850.00 HK$", KursFormat("HKD", 8.5).priceFor(100.0))
    }
}
