package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.i18n.I18n
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// 0.86: dividend per share in the events sheet. The market service delivers euros per share (amount in trading currency divided by the rate
// of the currency per euro). The sheet must not convert this euro amount from the trading currency once more. Invented values.
class Fassung0112DividendeWaehrungTest {

    // Rates: units of the currency per euro
    private val fx = mapOf("JPY" to 180.0, "DKK" to 7.46, "CHF" to 0.93, "USD" to 1.08)

    @Before fun sprache() { I18n.lang = Lang.DE }
    @After fun zurueck() { I18n.lang = Lang.DE }

    // As MarketRepository.dividends: amount per share in euros
    private fun marktdienst(betrag: Double, waehrung: String): Double = betrag / ExchangeRates.rate(waehrung, fx)!!

    private fun wert(betragEuro: Double, ziel: String): Double = SeitenWaehrung(ziel, fx).umrechnen(betragEuro, EreignisAnzeige.DIVIDENDE_WAEHRUNG).first

    @Test fun yenWerdenEinmalUmgerechnet() {
        val euro = marktdienst(23.0, "JPY")
        assertEquals(0.1278, wert(euro, "EUR"), 1e-4)
        // The old way (treating the euro amount once more as yen) was too low by the rate of around 180
        val doppelt = SeitenWaehrung("EUR", fx).umrechnen(euro, "JPY").first
        assertEquals(180.0, wert(euro, "EUR") / doppelt, 1e-6)
        assertTrue(EreignisAnzeige.dividendeText(euro, SeitenWaehrung("EUR", fx)).contains("0,1278"))
    }

    @Test fun kronenUndFrankenWerdenEinmalUmgerechnet() {
        assertEquals(7.95 / 7.46, wert(marktdienst(7.95, "DKK"), "EUR"), 1e-9)
        assertEquals(3.1 / 0.93, wert(marktdienst(3.1, "CHF"), "EUR"), 1e-9)
    }

    @Test fun dollarSeiteRechnetVomEuroBetrag() {
        // Page in dollars: euro amount times dollars per euro, so again the amount in yen divided by yen per dollar
        val euro = marktdienst(23.0, "JPY")
        assertEquals(23.0 / (180.0 / 1.08), wert(euro, "USD"), 1e-9)
    }

    @Test fun seiteInHandelswaehrungZeigtDenUrsprungsbetrag() {
        assertEquals(23.0, wert(marktdienst(23.0, "JPY"), "JPY"), 1e-9)
        assertEquals(7.95, wert(marktdienst(7.95, "DKK"), "DKK"), 1e-9)
        assertEquals(3.1, wert(marktdienst(3.1, "CHF"), "CHF"), 1e-9)
    }

    @Test fun betraegeMitSoWenigStellenWieNoetigMindestensZwei() {
        val euro = SeitenWaehrung("EUR", fx)
        assertEquals("0,98 €", EreignisAnzeige.dividendeText(0.98, euro).replace(Char(160), ' '))
        assertEquals("0,27 €", EreignisAnzeige.dividendeText(0.27, euro).replace(Char(160), ' '))
        assertEquals("0,1317 €", EreignisAnzeige.dividendeText(0.1317, euro).replace(Char(160), ' '))
        assertEquals("4,89 €", EreignisAnzeige.dividendeText(4.89, euro).replace(Char(160), ' '))
        assertEquals("0,121 €", EreignisAnzeige.dividendeText(0.121, euro).replace(Char(160), ' '))
        I18n.lang = Lang.EN
        assertEquals("€0.98", EreignisAnzeige.dividendeText(0.98, euro))
        assertEquals("€0.1317", EreignisAnzeige.dividendeText(0.1317, euro))
    }

    @Test fun jahrNurWennNichtLaufend() {
        val zone = java.time.ZoneId.systemDefault()
        fun ms(j: Int, m: Int, d: Int) = java.time.LocalDate.of(j, m, d).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val jetzt = ms(2026, 12, 1)
        assertEquals(null, EreignisAnzeige.jahrZusatz(ms(2026, 11, 19), jetzt))
        assertEquals(null, EreignisAnzeige.jahrZusatz(ms(2026, 1, 2), jetzt))
        assertEquals("2025", EreignisAnzeige.jahrZusatz(ms(2025, 11, 19), jetzt))
    }

    @Test fun euroWertBleibtUnveraendert() {
        assertEquals(0.5, wert(0.5, "EUR"), 1e-12)
    }

    @Test fun ohneWechselkursBleibtDerEuroBetrag() {
        // Page in yen without rate table: the euro amount stays euro and is not output as yen
        val ohne = SeitenWaehrung("JPY", emptyMap())
        val (v, w) = ohne.umrechnen(0.1278, EreignisAnzeige.DIVIDENDE_WAEHRUNG)
        assertEquals(0.1278, v, 1e-12)
        assertEquals("EUR", w)
    }
}
