package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.i18n.I18n
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// 0.86: Dividende je Aktie im Ereignisse-Blatt. Der Marktdienst liefert Euro je Stueck (Betrag in Handelswaehrung durch den Kurs
// der Waehrung je Euro). Das Blatt darf diesen Euro-Betrag nicht noch einmal aus der Handelswaehrung umrechnen. Erfundene Werte.
class Fassung0112DividendeWaehrungTest {

    // Kurse: Einheiten der Waehrung je Euro
    private val fx = mapOf("JPY" to 180.0, "DKK" to 7.46, "CHF" to 0.93, "USD" to 1.08)

    @Before fun sprache() { I18n.lang = Lang.DE }
    @After fun zurueck() { I18n.lang = Lang.DE }

    // Wie MarketRepository.dividends: Betrag je Stueck in Euro
    private fun marktdienst(betrag: Double, waehrung: String): Double = betrag / ExchangeRates.rate(waehrung, fx)!!

    private fun wert(betragEuro: Double, ziel: String): Double = SeitenWaehrung(ziel, fx).umrechnen(betragEuro, EreignisAnzeige.DIVIDENDE_WAEHRUNG).first

    @Test fun yenWerdenEinmalUmgerechnet() {
        val euro = marktdienst(23.0, "JPY")
        assertEquals(0.1278, wert(euro, "EUR"), 1e-4)
        // Der alte Weg (Euro-Betrag noch einmal als Yen behandeln) lag um den Kurs von rund 180 zu tief
        val doppelt = SeitenWaehrung("EUR", fx).umrechnen(euro, "JPY").first
        assertEquals(180.0, wert(euro, "EUR") / doppelt, 1e-6)
        assertTrue(EreignisAnzeige.dividendeText(euro, SeitenWaehrung("EUR", fx)).contains("0,1278"))
    }

    @Test fun kronenUndFrankenWerdenEinmalUmgerechnet() {
        assertEquals(7.95 / 7.46, wert(marktdienst(7.95, "DKK"), "EUR"), 1e-9)
        assertEquals(3.1 / 0.93, wert(marktdienst(3.1, "CHF"), "EUR"), 1e-9)
    }

    @Test fun dollarSeiteRechnetVomEuroBetrag() {
        // Seite in Dollar: Euro-Betrag mal Dollar je Euro, also wieder der Betrag in Yen geteilt durch Yen je Dollar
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
        // Seite in Yen ohne Kurstabelle: der Euro-Betrag bleibt Euro und wird nicht als Yen ausgegeben
        val ohne = SeitenWaehrung("JPY", emptyMap())
        val (v, w) = ohne.umrechnen(0.1278, EreignisAnzeige.DIVIDENDE_WAEHRUNG)
        assertEquals(0.1278, v, 1e-12)
        assertEquals("EUR", w)
    }
}
