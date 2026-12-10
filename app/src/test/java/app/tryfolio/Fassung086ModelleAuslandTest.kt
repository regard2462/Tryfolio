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

// Aktie mit Notierung und Abschluessen in einer Fremdwaehrung (erfundene Waehrung XYZ, 7,5 je Euro): Der Boersenwert der Notierung
// steht schon in Euro. Die Plausibilitaetspruefung braucht ihn in der Waehrung des Kurses, sonst sperrt sie Gewinn je Aktie und Modelle.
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

    // Levermann: ohne Kerzen (beim Start noch kein Wechselkurs) sind die vier Kursgroessen leer; das gilt nicht als fertiger Abruf
    @Test
    fun kursgroessenOhneKerzenWerdenWiederholt() {
        assertTrue(app.tryfolio.ui.LevermannKurse(null, null, null, null).ohneKursdaten())
        assertFalse(app.tryfolio.ui.LevermannKurse(12.0, null, null, null).ohneKursdaten())
        assertFalse(app.tryfolio.ui.LevermannKurse(null, null, listOf(1.0, 2.0, 3.0), null).ohneKursdaten())
    }
}
