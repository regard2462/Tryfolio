package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Runde3Texte
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.KursFormat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// corrections after the third test round (0.81): exchange rates of forex pairs, value of a currency holding over time,
// starting balance on reset, limit on the passive side, warrants near the price, dividend situation, texts.
class Fassung081Runde3Test {

    @After
    fun navigateBack() {
        Fmt.stufe = 0
        Fmt.basis = "EUR"
        Fmt.basisJeEuro = 0.0
        Fmt.usdJeEuro = 0.0
        I18n.lang = Lang.DE
    }

    private fun dollar() {
        I18n.lang = Lang.DE
        Fmt.basis = "USD"
        Fmt.usdJeEuro = 1.1007
        Fmt.basisJeEuro = 1.1007
        Fmt.stufe = 0
    }

    // 162, 161, 124: an exchange rate is not an amount of money

    @Test
    fun exchangeRateHasFourDecimalsAndNoCurrencySign() {
        I18n.lang = Lang.DE
        assertEquals("1,1007", Fmt.pairRateText(1.1007))
        assertEquals("1,1015", Fmt.pairRateText(1.1015))
        assertEquals("163,46", Fmt.pairRateText(163.4567))
        assertEquals("25,123", Fmt.pairRateText(25.1234))
        assertEquals("0,85310", Fmt.pairRateText(0.8531))
        I18n.lang = Lang.EN
        assertEquals("1.1007", Fmt.pairRateText(1.1007))
    }

    @Test
    fun pairShowsRateNotOnePointOneInDollarDisplay() {
        dollar()
        val eurusd = Quote(symbol = "EURUSD=X", price = 1.0, nativeCurrency = "USD", nativePrice = 1.1007)
        // all EUR pairs previously went with price = 1.0 through the money display and showed „1,10 $“
        assertEquals("1,1007", Fmt.quotePriceText(eurusd))
        val eurjpy = Quote(symbol = "EURJPY=X", price = 1.0, nativeCurrency = "JPY", nativePrice = 163.45)
        assertEquals("163,45", Fmt.quotePriceText(eurjpy))
        val eurgbp = Quote(symbol = "EURGBP=X", price = 1.0, nativeCurrency = "GBP", nativePrice = 0.8731)
        assertEquals("0,87310", Fmt.quotePriceText(eurgbp))
        // other values stay with the price in the display currency
        val aapl = Quote(symbol = "AAPL", price = 100.0, nativeCurrency = "USD", nativePrice = 110.07)
        assertEquals(Fmt.price(100.0), Fmt.quotePriceText(aapl))
    }

    @Test
    fun priceFormatConvertsEuroPriceBackToExchangeRate() {
        dollar()
        val faktor = 1.1007 / 1.0
        val kf = KursFormat(null, null, faktor)
        assertTrue(kf.paar)
        assertEquals("1,1007", kf.priceFor(1.0))
        // high and low differ in the fourth place (before both „1,10 $“)
        assertEquals("1,1045", kf.priceFor(1.1045 / 1.1007))
        assertEquals("1,0980", kf.priceFor(1.0980 / 1.1007))
        assertEquals("0,00270", kf.changeOf(0.0027 / 1.1007))
        // without pair everything stays as before
        val normal = KursFormat(null, null)
        assertFalse(normal.paar)
        assertEquals(Fmt.price(1.0), normal.priceFor(1.0))
    }

    @Test
    fun pairBookingsShowTheExchangeRate() {
        dollar()
        // buy at the euro price 1 / 1.1007 per dollar: booking, message and mark show 1.1007 instead of „1,00 $“
        assertEquals("1,1007", Fmt.exchangeRateText("EURUSD=X", 1.0 / 1.1007))
        assertEquals(Fmt.priceEuro(100.0), Fmt.exchangeRateText("AAPL", 100.0))
        // a derivative on a pair stays a price
        assertEquals(Fmt.priceEuro(0.5), Fmt.exchangeRateText("EURUSD=X", 0.5, abgeleitet = true))
        assertEquals(Fmt.priceEuro(0.0), Fmt.exchangeRateText("EURUSD=X", 0.0))
    }

    @Test
    fun forexBuyStillUsesEuroPerUnit() {
        // 1,000 dollars at the ask: the exchange rate is the reciprocal of the euro price
        val q = mapOf("EURUSD=X" to Quote(symbol = "EURUSD=X", price = 1.0, nativeCurrency = "USD", nativePrice = 1.25))
        val brief = Trading.tradePrice("EURUSD=X", null, q, 0L, Trading.Spread(), true)
        val geld = Trading.tradePrice("EURUSD=X", null, q, 0L, Trading.Spread(), false)
        assertEquals(0.8, (brief + geld) / 2, 1e-9)
        // ask and bid as exchange rate: the reciprocal, with the two swapping places
        assertTrue(1.0 / brief < 1.25 && 1.0 / geld > 1.25)
        assertEquals("1,2500", Fmt.pairRateText(1.0 / ((brief + geld) / 2)))
    }

    // 166: the portfolio history values a currency holding with the reciprocal of the exchange rate

    @Test
    fun forexHoldingInHistoryAtReciprocal() {
        // today 1.25 dollars per euro, series in euro conversion at today's rate
        assertEquals(0.8, Devisen.unitValue(1.0, 1.25), 1e-12)
        // a year ago 1.20: series value 1.20 / 1.25 = 0.96, value per dollar 1 / 1.20
        assertEquals(1.0 / 1.2, Devisen.unitValue(0.96, 1.25), 1e-12)
        // 1,000 dollars were worth 800 euros today, not 1,000 (that was the wrong minus 9 percent at 1.10)
        assertEquals(1000.0 / 1.1, 1000.0 * Devisen.unitValue(1.0, 1.1), 1e-9)
        // without rate or with unusable value 0
        assertEquals(0.0, Devisen.unitValue(0.0, 1.25), 0.0)
        assertEquals(0.0, Devisen.unitValue(1.0, 0.0), 0.0)
        assertEquals(0.0, Devisen.unitValue(Double.NaN, 1.25), 0.0)
    }

    // 186, 180: starting balance on reset

    @Test
    fun resetRestoresTheOpeningBalance() {
        val eigenes = Trading.fresh(now = 1_000L, capital = 54_511.0)
        assertEquals(54_511.0, Trading.startingCapital(eigenes), 1e-9)
        // later deposits do not change it
        val mehr = Trading.deposit(eigenes, 5_000.0, now = 2_000L)
        assertEquals(54_511.0, Trading.startingCapital(mehr), 1e-9)
        // without opening booking the default
        assertEquals(Trading.START_CASH, Trading.startingCapital(app.tryfolio.data.Account()), 0.0)
        assertEquals(Trading.START_CASH, Trading.startingCapital(Trading.fresh(now = 1L)), 0.0)
    }

    // 144: limit far on the passive side

    @Test
    fun laterTriggeringLimitGetsANote() {
        // buy limit 50 at price 155.69: 68 percent below
        assertEquals(67.9, Runde2Logik.pendingLimitGap(true, 50.0, 155.69)!!, 0.1)
        // just below and above: no note
        assertNull(Runde2Logik.pendingLimitGap(true, 150.0, 155.69))
        assertNull(Runde2Logik.pendingLimitGap(true, 160.0, 155.69))
        // sell clearly above the bid
        assertEquals(100.0, Runde2Logik.pendingLimitGap(false, 200.0, 100.0)!!, 1e-9)
        assertNull(Runde2Logik.pendingLimitGap(false, 90.0, 100.0))
        // the warning of the unfavorable side stays a different one
        assertNull(Runde2Logik.limitDeviation(true, 50.0, 155.69))
        assertNull(Runde2Logik.pendingLimitGap(true, 0.0, 10.0))
        assertNull(Runde2Logik.pendingLimitGap(true, Double.NaN, 10.0))
    }

    // 156: near the price means strike near the price

    @Test
    fun warrantsNearPriceSortedByStrike() {
        data class S(val id: String, val strike: Double, val expiry: Long)
        val liste = listOf(
            S("a485", 485.0, 3L) to 0.50,
            S("b390", 390.0, 3L) to 0.56,
            S("c377spaet", 377.0, 3L) to 0.55,
            S("c377frueh", 377.0, 1L) to 0.51,
            S("d360", 360.0, 3L) to 0.45,
        )
        val r = DerivateListe.atSpot(liste, 377.0, { it.strike }, { it.expiry }).map { it.first.id }
        assertEquals(listOf("c377frueh", "c377spaet", "b390", "d360", "a485"), r)
        assertEquals(0.0, DerivateListe.strikeDistance(377.0, 377.0), 1e-12)
        assertEquals(28.65, DerivateListe.strikeDistance(485.0, 377.0), 0.01)
        assertEquals(Double.MAX_VALUE, DerivateListe.strikeDistance(100.0, 0.0), 0.0)
    }

    // 131: no old dividend data without a current dividend

    @Test
    fun oldDividendDroppedWithoutCurrentDividend() {
        assertFalse(Dividendenlage.paysDividend(0.0, 0.0))
        assertFalse(Dividendenlage.paysDividend(Double.NaN, Double.NaN))
        assertTrue(Dividendenlage.paysDividend(1.2, 0.0))
        assertTrue(Dividendenlage.paysDividend(0.0, 0.5))
    }

    // date: a period follows the day

    @Test
    fun shortDateHasDotAfterDay() {
        I18n.lang = Lang.DE
        val s = Fmt.shortDate(1_800_000_000_000L)
        assertTrue(s, s.matches(Regex("^[0-9]{2}\\. .+ [0-9]{2}$")))
    }

    // Texts

    @Test
    fun textsInBothLanguages() {
        assertEquals(Runde3Texte.keyOf(true), Runde3Texte.keyOf(false))
        for (k in Runde3Texte.keyOf(true)) {
            val de = Runde3Texte.text(true, k, "1", "2", "3")
            val en = Runde3Texte.text(false, k, "1", "2", "3")
            assertTrue(k, de.isNotBlank() && en.isNotBlank())
            for (t in listOf(de, en)) {
                assertFalse(k, t.contains("—") || t.contains("–") || t.contains(";"))
                assertFalse(k, t.contains("{"))
            }
            assertFalse(k, de.contains("?"))
        }
        assertNotNull(Runde3Texte.text(true, "su.derivate"))
    }
}
