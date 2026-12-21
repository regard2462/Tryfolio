package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.Backup
import app.tryfolio.data.Lot
import app.tryfolio.data.Quote
import app.tryfolio.data.Settings
import app.tryfolio.data.TaxState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

// Foreign currencies as a cash holding (0.80): buying and selling with spread, valuation at the rate, trading hours, tax, backup.
class Fassung080DevisenTest {

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()
    private val jetzt = ms("2026-06-15T10:00:00Z")
    private val paar = "EURUSD=X"

    // EURUSD=X reports dollars per euro; the app computes price divided by today's rate, so 1.0
    private fun priceQuoteOf(usdJeEuro: Double, vortag: Double = usdJeEuro, now: Long = jetzt) = mapOf(
        paar to Quote(
            symbol = paar, price = 1.0, prevClose = vortag / usdJeEuro, nativeCurrency = "USD", nativePrice = usdJeEuro, updatedAt = now,
        ),
    )

    @After fun navigateBack() {
        Steuerland.setTo(null)
        Steuerland.einstellen("DE", -1.0)
    }

    @Test fun version080RecognizesForexPairs() {
        assertTrue(Devisen.isForexPair("EURUSD=X"))
        assertTrue(Devisen.isForexPair("EURCHF=X"))
        assertFalse(Devisen.isForexPair("USDJPY=X"))
        assertFalse(Devisen.isForexPair("EUREUR=X"))
        assertFalse(Devisen.isForexPair("AAPL"))
        assertEquals("USD", Devisen.currencyOf(paar))
        assertTrue(AssetType.CURRENCY.devisenHandel)
        assertFalse(AssetType.CURRENCY.directlyTradable)
        assertFalse(AssetType.COMMODITY.devisenHandel)
        assertFalse(AssetType.INDEX.devisenHandel)
    }

    @Test fun version080ForexSpreadPerGroup() {
        assertEquals(Devisen.SPANNE_HAUPT, Devisen.spreadBpsFor("EURUSD=X"), 0.0)
        assertEquals(Devisen.SPANNE_NEBEN, Devisen.spreadBpsFor("EURSEK=X"), 0.0)
        assertEquals(Devisen.SPANNE_SCHWELLEN, Devisen.spreadBpsFor("EURTRY=X"), 0.0)
        assertTrue(Devisen.spreadBpsFor("EURUSD=X") < Devisen.spreadBpsFor("EURSEK=X"))
    }

    @Test fun version080ForexBuyAndSellWithSpread() {
        val q = priceQuoteOf(1.25)
        val brief = Trading.tradePrice(paar, null, q, jetzt, Trading.Spread(), true)
        val geld = Trading.tradePrice(paar, null, q, jetzt, Trading.Spread(), false)
        // Mid rate 0.80 euros per dollar, spread 3 basis points
        assertEquals(0.8 * (1 + 3.0 / 20_000.0), brief, 1e-12)
        assertEquals(0.8 * (1 - 3.0 / 20_000.0), geld, 1e-12)
        val acc = Account(cash = 10_000.0, deposited = 10_000.0)
        val gekauft = Trading.buy(acc, paar, "EUR/USD", paar, 1000.0, brief, now = jetzt)
        assertTrue(gekauft.ok)
        val pos = gekauft.account.positions.single()
        assertEquals(1000.0, pos.qty, 1e-9)
        assertEquals(AssetType.CURRENCY.name, pos.art)
        assertEquals(10_000.0 - 1000.0 * brief - Trading.FEE, gekauft.account.cash, 1e-9)
        // Straight back: the spread and the flat fee cost money
        val verkauft = Trading.sell(gekauft.account, paar, 1000.0, geld, now = jetzt)
        assertTrue(verkauft.ok)
        assertTrue(verkauft.account.positions.isEmpty())
        assertEquals(10_000.0 - 1000.0 * (brief - geld) - 2 * Trading.FEE, verkauft.account.cash, 1e-9)
    }

    @Test fun version080ForexValuationAtRate() {
        val acc = Trading.buy(Account(cash = 10_000.0, deposited = 10_000.0), paar, "EUR/USD", paar, 1000.0, 0.8, now = jetzt).account
        // The dollar gets more expensive: 1.0 dollars per euro, so one euro per dollar
        val w = Trading.value(acc, priceQuoteOf(1.0, vortag = 1.25), jetzt)
        val vp = w.positions.single()
        assertEquals(1.0, vp.price, 1e-12)
        assertEquals(1000.0, vp.value, 1e-9)
        assertEquals(800.0, vp.invested, 1e-9)
        assertEquals(200.0, vp.profit, 1e-9)
        // Previous day: 1.25 dollars per euro
        assertEquals(0.8, vp.prevPrice, 1e-9)
        assertEquals(acc.cash + 1000.0, w.total, 1e-9)
    }

    @Test fun version080ForexTradingHours() {
        val mittwoch = ms("2026-06-17T03:00:00Z")
        val samstag = ms("2026-06-13T12:00:00Z")
        val sonntagFrueh = ms("2026-06-14T10:00:00Z")
        val sonntagAbend = ms("2026-06-14T22:30:00Z")
        val freitagAbend = ms("2026-06-12T22:30:00Z")
        assertTrue(MarketHours.isOpen(AssetType.CURRENCY, false, mittwoch))
        assertFalse(MarketHours.isOpen(AssetType.CURRENCY, false, samstag))
        assertFalse(MarketHours.isOpen(AssetType.CURRENCY, false, sonntagFrueh))
        assertTrue(MarketHours.isOpen(AssetType.CURRENCY, false, sonntagAbend))
        assertFalse(MarketHours.isOpen(AssetType.CURRENCY, false, freitagAbend))
    }

    @Test fun version080ForexProfitWithinOneYearWithoutDeduction() {
        val kauf = ms("2026-01-10T10:00:00Z")
        val acc = Trading.buy(Account(cash = 10_000.0, deposited = 10_000.0), paar, "EUR/USD", paar, 1000.0, 0.8, now = kauf).account
        val r = Trading.sell(acc, paar, 1000.0, 1.0, now = jetzt, fee = 1.0)
        assertTrue(r.ok)
        // Private sale transaction: gain noted, no tax deduction
        assertEquals(0.0, r.account.tax.taxPaid, 0.0)
        assertEquals(200.0 - 1.0 - 1.0, r.account.tax.devisenGains, 1e-9)
        assertEquals(0.0, r.account.tax.privateGains, 0.0)
    }

    @Test fun version080ForexProfitAfterOneYearTaxFree() {
        val kauf = ms("2025-05-10T10:00:00Z")
        val acc = Trading.buy(Account(cash = 10_000.0, deposited = 10_000.0), paar, "EUR/USD", paar, 1000.0, 0.8, now = kauf).account
        val r = Trading.sell(acc, paar, 1000.0, 1.0, now = jetzt)
        assertTrue(r.ok)
        assertEquals(0.0, r.account.tax.devisenGains, 1e-9)
        assertEquals(0.0, r.account.tax.taxPaid, 0.0)
    }

    @Test fun version080ForexFifoByLot() {
        val alt = ms("2025-01-10T10:00:00Z")
        val neu = ms("2026-03-10T10:00:00Z")
        var acc = Trading.buy(Account(cash = 10_000.0, deposited = 10_000.0), paar, "EUR/USD", paar, 500.0, 0.8, now = alt, fee = 0.0).account
        acc = Trading.buy(acc, paar, "EUR/USD", paar, 500.0, 0.8, now = neu, fee = 0.0).account
        // sell 500: the old ones go first, tax-free
        val r = Trading.sell(acc, paar, 500.0, 1.0, now = jetzt, fee = 0.0)
        assertEquals(0.0, r.account.tax.devisenGains, 1e-9)
        // The remaining 500 are less than a year old
        val r2 = Trading.sell(r.account, paar, 500.0, 1.0, now = jetzt, fee = 0.0)
        assertEquals(100.0, r2.account.tax.devisenGains, 1e-9)
    }

    @Test fun version080ForexOtherCountriesDefaultLikeCapitalGains() {
        val r = Steuerland.Regel("XX", Steuerland.Eintrag(kurs = 20.0, belegt = "teil"), false, null)
        val teile = listOf(Lot(100.0, 0.8, ms("2026-01-10T10:00:00Z")))
        val dev = DevisenSteuer.saleOf(TaxState(), teile, 1.0, 0.0, 20.0, 0.0, jetzt, r)
        val kurs = Steuerland.apply(TaxState(), 20.0, Steuerland.Art.KURS, jetzt, r)
        assertEquals(kurs.tax, dev.tax, 1e-9)
        assertEquals(4.0, dev.tax, 1e-9)
    }

    @Test fun version080ForexCountryWithoutTaxAndWithExemptionLimit() {
        val frei = Steuerland.Regel("XX", Steuerland.Eintrag(kurs = 20.0, devArt = "FREI"), false, null)
        val teile = listOf(Lot(100.0, 0.8, ms("2026-01-10T10:00:00Z")))
        assertEquals(0.0, DevisenSteuer.saleOf(TaxState(), teile, 1.0, 0.0, 20.0, 0.0, jetzt, frei).tax, 0.0)
        // Exemption limit 100 euros: below it nothing, from the limit on the whole sum
        val grenze = Steuerland.Regel("XX", Steuerland.Eintrag(kurs = 20.0, devFreigrenze = 100.0, devArt = "KURS"), false, null)
        val drunter = DevisenSteuer.saleOf(TaxState(), teile, 1.0, 0.0, 20.0, 0.0, jetzt, grenze)
        assertEquals(0.0, drunter.tax, 0.0)
        assertEquals(20.0, drunter.state.devisenGains, 1e-9)
        val drueber = DevisenSteuer.saleOf(drunter.state, teile, 1.0, 0.0, 90.0, 0.0, jetzt, grenze)
        assertEquals(22.0, drueber.tax, 1e-9)
        // Exception per trade
        val ausnahme = Steuerland.Regel("XX", Steuerland.Eintrag(kurs = 20.0, devAusnahme = 50.0, fbW = "EUR"), false, null)
        assertEquals(0.0, DevisenSteuer.saleOf(TaxState(), teile, 1.0, 0.0, 20.0, 0.0, jetzt, ausnahme).tax, 0.0)
        assertTrue(DevisenSteuer.saleOf(TaxState(), teile, 1.0, 0.0, 80.0, 0.0, jetzt, ausnahme).tax > 0.0)
    }

    @Test fun version080ForexBackupRoundTripAndOldFile() {
        val acc = Trading.buy(Account(cash = 5_000.0, deposited = 5_000.0), paar, "EUR/USD", paar, 1000.0, 0.8, now = jetzt).account
            .let { it.copy(tax = it.tax.copy(devisenGains = 42.5)) }
        val text = Backup.export(acc, Settings(), jetzt)
        val zurueck = (Backup.parse(text) as Backup.Outcome.Ok).payload.account
        assertEquals(acc.positions, zurueck.positions)
        assertEquals(42.5, zurueck.tax.devisenGains, 0.0)
        assertEquals(acc.cash, zurueck.cash, 0.0)
        // Old backup without the new fields
        val alt = Backup.parse("""{"app":"tryfolio","format":2,"account":{"cash":500.0,"tax":{"year":2025}}}""")
        assertNotNull(alt as? Backup.Outcome.Ok)
        val konto = (alt as Backup.Outcome.Ok).payload.account
        assertTrue(konto.cfds.isEmpty())
        assertEquals(0.0, konto.tax.devisenGains, 0.0)
    }
}
