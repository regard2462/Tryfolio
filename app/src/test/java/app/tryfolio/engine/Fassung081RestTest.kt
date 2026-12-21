package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Bewertungsblick.Ampel
import app.tryfolio.engine.Widerspruch.Grund
import app.tryfolio.i18n.Rest081Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// remainders from the user tests (0.81): tickers of crypto assets, fee share, rotation with as many slots as stocks,
// traffic light of the finance row on a further loss, current price in multi-day periods, texts in both languages.
class Fassung081RestTest {

    // ------------------------------------------------------------ tickers

    @Test fun kryptoKuerzelOhneGegenwaehrung() {
        assertEquals("BTC", Rest081Logik.anzeigeKuerzel("BTC-EUR", true))
        assertEquals("ETH", Rest081Logik.anzeigeKuerzel("ETH-EUR", true))
        // not a crypto asset: the symbol stays
        assertEquals("SAP.DE", Rest081Logik.anzeigeKuerzel("SAP.DE", false))
        assertEquals("BRK-B", Rest081Logik.anzeigeKuerzel("BRK-B", false))
        // crypto without hyphen
        assertEquals("DOGE", Rest081Logik.anzeigeKuerzel("DOGE", true))
    }

    @Test fun grafikKuerzelNachArt() {
        assertEquals("BTC", Rest081Logik.grafikKuerzel("BTC-EUR", "Bitcoin", krypto = true, devise = false))
        assertEquals("EUR/USD", Rest081Logik.grafikKuerzel("EURUSD=X", "EUR/USD", krypto = false, devise = true))
        assertEquals("SAP", Rest081Logik.grafikKuerzel("SAP.DE", "SAP SE", krypto = false, devise = false))
        // without a name for a forex pair the symbol stays
        assertEquals("EURUSD=X", Rest081Logik.grafikKuerzel("EURUSD=X", "", krypto = false, devise = true))
    }

    // ------------------------------------------------------------ fee

    @Test fun gebuehrAlsAnteilAmGegenwert() {
        assertEquals(1.0 / 58.0 * 100.0, Rest081Logik.gebuehrAnteil(1.0, 58.0)!!, 1e-9)
        assertEquals(1.0, Rest081Logik.gebuehrAnteil(1.0, 100.0)!!, 1e-9)
        assertNull(Rest081Logik.gebuehrAnteil(1.0, 0.0))
        assertNull(Rest081Logik.gebuehrAnteil(-1.0, 100.0))
        assertNull(Rest081Logik.gebuehrAnteil(1.0, Double.NaN))
    }

    // ------------------------------------------------------------ rotation

    @Test fun rotationMitAllenWertenHaeltJedenWert() {
        assertTrue(Rest081Logik.rotationBleibtAlles(2, 2, absolut = false))
        assertTrue(Rest081Logik.rotationBleibtAlles(5, 3, absolut = false))
        assertFalse(Rest081Logik.rotationBleibtAlles(1, 2, absolut = false))
        // with absolute momentum the rotation can move into the fallback asset
        assertFalse(Rest081Logik.rotationBleibtAlles(2, 2, absolut = true))
        assertFalse(Rest081Logik.rotationBleibtAlles(2, 0, absolut = false))
    }

    @Test fun vorzeichenDerProzentpunkte() {
        assertEquals("+", Rest081Logik.vorzeichen(4.4, 1))
        assertEquals("−", Rest081Logik.vorzeichen(-0.7, 1))
        // rounds to zero: no sign
        assertEquals("", Rest081Logik.vorzeichen(0.04, 1))
    }

    // ------------------------------------------------------------ efficient frontier: positions not included

    @Test fun fehlendePositionenMitNamen() {
        val alle = listOf("EURUSD=X" to "EUR/USD", "BTC-EUR" to "Bitcoin", "ETH-EUR" to "Ethereum")
        val dabei = listOf("BTC-EUR" to "Bitcoin", "ETH-EUR" to "Ethereum")
        assertEquals(listOf("EUR/USD"), Rest081Logik.fehlende(alle, dabei))
        assertEquals(emptyList<String>(), Rest081Logik.fehlende(alle, alle))
    }

    // ------------------------------------------------------------ traffic light of the finance row

    @Test fun schrumpfenderVerlustIstNichtGruen() {
        // revenue up 8 %, loss of 3.65 billion after 4.75 billion the year before: earnings against previous year up 23 %, but still a loss
        val u = Widerspruch.urteil(8.0, 23.0, -3650.0, -4750.0, sonder = false)!!
        assertEquals(Ampel.GELB, u.ampel)
        assertEquals(listOf(Grund.VERLUST_BLEIBT), u.gruende)
    }

    @Test fun gewinnMitWachstumBleibtGruen() {
        val u = Widerspruch.urteil(8.0, 23.0, 100.0, 80.0, sonder = false)!!
        assertEquals(Ampel.GRUEN, u.ampel)
        assertTrue(u.gruende.isEmpty())
        // without data on earnings the previous rule stays
        assertEquals(Ampel.GRUEN, Widerspruch.urteil(10.0, null, null, null, sonder = false)!!.ampel)
    }

    @Test fun verlustNachGewinnBleibtRotMitSeinemGrund() {
        val u = Widerspruch.urteil(2.0, -433.0, -1500.0, 450.0, sonder = false)!!
        assertEquals(Ampel.ROT, u.ampel)
        assertEquals(listOf(Grund.VERLUST), u.gruende)
    }

    // ------------------------------------------------------------ current price in the chart with 5 days and one month

    @Test fun laufenderKursInMehrtaegigenZeitraeumenNurBeiOffenerBoerse() {
        val min = 60_000L
        val start = 1_000_000_000_000L
        // five days in 15-minute candles: the last candle lies just before the price
        fun k(i: Int, c: Double) = Candle(start + i * 15 * min, c, c, c, c)
        val serie = Series(listOf(k(0, 100.0), k(1, 101.0), k(2, 102.0)), 0L, 0L)
        // 16 minutes after the last candle: more than one candle step, so a new point instead of the continued candle
        val t = start + 2 * 15 * min + 16 * min
        val q = Quote(symbol = "X", name = "X", price = 103.0, marketTime = t, updatedAt = t)
        val offen = LivePunkt.anhaengen(serie, q, t + 1000, offen = true, mehrtaegig = true)
        assertEquals(4, offen.size)
        assertEquals(103.0, offen.last().close, 1e-9)
        // within one candle step the price continues the last candle
        val naeher = Quote(symbol = "X", name = "X", price = 102.5, marketTime = t - 10 * min, updatedAt = t - 10 * min)
        val fort = LivePunkt.anhaengen(serie, naeher, t, offen = true, mehrtaegig = true)
        assertEquals(3, fort.size)
        assertEquals(102.5, fort.last().close, 1e-9)
        // market closed: the series stays as it is
        assertEquals(3, LivePunkt.anhaengen(serie, q, t + 1000, offen = false, mehrtaegig = true).size)
        // more than twenty minutes after the last candle: a remembered state from earlier, nothing is appended
        val spaet = Quote(symbol = "X", name = "X", price = 103.0, marketTime = t + 60 * min, updatedAt = t + 60 * min)
        assertEquals(3, LivePunkt.anhaengen(serie, spaet, t + 61 * min, offen = true, mehrtaegig = true).size)
    }

    // ------------------------------------------------------------ Texts

    @Test fun texteInBeidenSprachen() {
        assertEquals(Rest081Texte.schluessel(true), Rest081Texte.schluessel(false))
        assertNotNull(Rest081Texte.schluessel(true).firstOrNull())
        for (k in Rest081Texte.schluessel(true)) for (d in listOf(true, false)) {
            val text = Rest081Texte.text(d, k, "1", "2", "3")
            assertTrue(k, text.isNotBlank())
            assertFalse(k, text.contains("{"))
            listOf("—", "–", ";", "…", "?").forEach { assertFalse("$k: $it", text.contains(it)) }
        }
    }

    @Test fun texteMitPlatzhaltern() {
        assertEquals("Feste Pauschale je Order, hier 1,9 % des Gegenwerts", Rest081Texte.text(true, "fee.hint", "1,9 %"))
        assertEquals("Flat fee per order, here 1.9% of the order value", Rest081Texte.text(false, "fee.hint", "1.9%"))
        assertEquals("Bezug 0,2", Rest081Texte.text(true, "ko.bezug", "0,2"))
        assertEquals("Ohne Kurse über den ganzen Zeitraum: EUR/USD", Rest081Texte.text(true, "g.ohne", "EUR/USD"))
        assertEquals("1 Person kauft", Rest081Texte.text(true, "wh.kauft1"))
        assertEquals("9 Personen kaufen", Rest081Texte.text(true, "wh.kauft", "9"))
    }
}
