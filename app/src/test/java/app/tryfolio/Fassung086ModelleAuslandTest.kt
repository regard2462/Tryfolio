package app.tryfolio

import app.tryfolio.data.Quote
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Stock with listing and statements in a foreign currency (invented currency XYZ, 7.5 per euro): the market value of the listing
// is already in euros. The plausibility check needs it in the currency of the price, otherwise it blocks EPS and models.
class Fassung086ModelleAuslandTest {
    private val kurse = mapOf("XYZ" to 7.5)
    private val quote = Quote(
        symbol = "TEST.XY", price = 280.0 / 7.5, nativePrice = 280.0, nativeCurrency = "XYZ", currency = "EUR",
        marketCap = 1.12e12 / 7.5,
    )
    private val profil = MarketApi.Profile(
        financialCurrency = "XYZ", eps = 25.0, netIncome = 1.0e11, marketCap = 1.12e12,
        mehr = MarketApi.MehrKennzahlen(aktien = 4.0e9),
    )

    @Test
    fun boersenwertKommtInDerWaehrungDesKursesAn() {
        assertEquals(1.12e12, ExchangeRates.boersenwertNativ(quote, kurse)!!, 1.0)
    }

    @Test
    fun ohneWechselkursKeinBoersenwert() {
        assertNull(ExchangeRates.boersenwertNativ(quote, emptyMap()))
        assertNull(ExchangeRates.boersenwertNativ(null, kurse))
    }

    @Test
    fun euroNotierungBleibtUnveraendert() {
        val q = quote.copy(nativeCurrency = "EUR", nativePrice = quote.price, marketCap = 5.0e10)
        assertEquals(5.0e10, ExchangeRates.boersenwertNativ(q, kurse)!!, 1.0)
    }

    @Test
    fun gewinnJeAktieBleibtMitUmgerechnetemBoersenwertErhalten() {
        val ok = ProfilPlausibel.bereinigt(
            profil, kurs = 280.0, boersenwert = ExchangeRates.boersenwertNativ(quote, kurse), handelsWaehrung = "XYZ", aktie = true,
        )
        assertFalse(ok.jeAktieGesperrt)
        assertEquals(25.0, ok.eps, 1e-9)
    }

    @Test
    fun euroBoersenwertGegenKursInFremdwaehrungSperrteZuUnrecht() {
        val falsch = ProfilPlausibel.bereinigt(profil, kurs = 280.0, boersenwert = quote.marketCap, handelsWaehrung = "XYZ", aktie = true)
        assertTrue(falsch.jeAktieGesperrt)
    }

    // Levermann: without candles (no exchange rate yet at start) the four price factors are empty; that does not count as a finished fetch
    @Test
    fun kursgroessenOhneKerzenWerdenWiederholt() {
        assertTrue(app.tryfolio.ui.LevermannKurse(null, null, null, null).ohneKursdaten())
        assertFalse(app.tryfolio.ui.LevermannKurse(12.0, null, null, null).ohneKursdaten())
        assertFalse(app.tryfolio.ui.LevermannKurse(null, null, listOf(1.0, 2.0, 3.0), null).ohneKursdaten())
    }
}
