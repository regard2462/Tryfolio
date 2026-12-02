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

// Reste aus den Nutzertests (0.81): Kuerzel von Kryptowerten, Gebuehrenanteil, Rotation mit so vielen Plaetzen wie Werten,
// Ampel der Finanzen-Zeile bei weiterem Verlust, laufender Kurs in mehrtaegigen Zeitraeumen, Texte in beiden Sprachen.
class Fassung081RestTest {

    // ------------------------------------------------------------ Kuerzel

    @Test fun kryptoKuerzelOhneGegenwaehrung() {
        assertEquals("BTC", Rest081Logik.anzeigeKuerzel("BTC-EUR", true))
        assertEquals("ETH", Rest081Logik.anzeigeKuerzel("ETH-EUR", true))
        // Kein Kryptowert: das Symbol bleibt
        assertEquals("SAP.DE", Rest081Logik.anzeigeKuerzel("SAP.DE", false))
        assertEquals("BRK-B", Rest081Logik.anzeigeKuerzel("BRK-B", false))
        // Krypto ohne Bindestrich
        assertEquals("DOGE", Rest081Logik.anzeigeKuerzel("DOGE", true))
    }

    @Test fun grafikKuerzelNachArt() {
        assertEquals("BTC", Rest081Logik.grafikKuerzel("BTC-EUR", "Bitcoin", krypto = true, devise = false))
        assertEquals("EUR/USD", Rest081Logik.grafikKuerzel("EURUSD=X", "EUR/USD", krypto = false, devise = true))
        assertEquals("SAP", Rest081Logik.grafikKuerzel("SAP.DE", "SAP SE", krypto = false, devise = false))
        // Ohne Namen bei einer Devise bleibt das Symbol
        assertEquals("EURUSD=X", Rest081Logik.grafikKuerzel("EURUSD=X", "", krypto = false, devise = true))
    }

    // ------------------------------------------------------------ Gebuehr

    @Test fun gebuehrAlsAnteilAmGegenwert() {
        assertEquals(1.0 / 58.0 * 100.0, Rest081Logik.gebuehrAnteil(1.0, 58.0)!!, 1e-9)
        assertEquals(1.0, Rest081Logik.gebuehrAnteil(1.0, 100.0)!!, 1e-9)
        assertNull(Rest081Logik.gebuehrAnteil(1.0, 0.0))
        assertNull(Rest081Logik.gebuehrAnteil(-1.0, 100.0))
        assertNull(Rest081Logik.gebuehrAnteil(1.0, Double.NaN))
    }

    // ------------------------------------------------------------ Rotation

    @Test fun rotationMitAllenWertenHaeltJedenWert() {
        assertTrue(Rest081Logik.rotationBleibtAlles(2, 2, absolut = false))
        assertTrue(Rest081Logik.rotationBleibtAlles(5, 3, absolut = false))
        assertFalse(Rest081Logik.rotationBleibtAlles(1, 2, absolut = false))
        // Mit absolutem Momentum kann die Rotation in den Ausweichwert gehen
        assertFalse(Rest081Logik.rotationBleibtAlles(2, 2, absolut = true))
        assertFalse(Rest081Logik.rotationBleibtAlles(2, 0, absolut = false))
    }

    @Test fun vorzeichenDerProzentpunkte() {
        assertEquals("+", Rest081Logik.vorzeichen(4.4, 1))
        assertEquals("−", Rest081Logik.vorzeichen(-0.7, 1))
        // Rundet auf null: kein Vorzeichen
        assertEquals("", Rest081Logik.vorzeichen(0.04, 1))
    }

    // ------------------------------------------------------------ Effizienzgrenze: nicht eingerechnete Positionen

    @Test fun fehlendePositionenMitNamen() {
        val alle = listOf("EURUSD=X" to "EUR/USD", "BTC-EUR" to "Bitcoin", "ETH-EUR" to "Ethereum")
        val dabei = listOf("BTC-EUR" to "Bitcoin", "ETH-EUR" to "Ethereum")
        assertEquals(listOf("EUR/USD"), Rest081Logik.fehlende(alle, dabei))
        assertEquals(emptyList<String>(), Rest081Logik.fehlende(alle, alle))
    }

    // ------------------------------------------------------------ Ampel der Finanzen-Zeile

    @Test fun schrumpfenderVerlustIstNichtGruen() {
        // Umsatz plus 8 %, Verlust von 3,65 Mrd. nach 4,75 Mrd. im Vorjahr: Gewinn gegen Vorjahr plus 23 %, aber weiter Verlust
        val u = Widerspruch.urteil(8.0, 23.0, -3650.0, -4750.0, sonder = false)!!
        assertEquals(Ampel.GELB, u.ampel)
        assertEquals(listOf(Grund.VERLUST_BLEIBT), u.gruende)
    }

    @Test fun gewinnMitWachstumBleibtGruen() {
        val u = Widerspruch.urteil(8.0, 23.0, 100.0, 80.0, sonder = false)!!
        assertEquals(Ampel.GRUEN, u.ampel)
        assertTrue(u.gruende.isEmpty())
        // Ohne Angabe zum Gewinn bleibt die bisherige Regel
        assertEquals(Ampel.GRUEN, Widerspruch.urteil(10.0, null, null, null, sonder = false)!!.ampel)
    }

    @Test fun verlustNachGewinnBleibtRotMitSeinemGrund() {
        val u = Widerspruch.urteil(2.0, -433.0, -1500.0, 450.0, sonder = false)!!
        assertEquals(Ampel.ROT, u.ampel)
        assertEquals(listOf(Grund.VERLUST), u.gruende)
    }

    // ------------------------------------------------------------ Laufender Kurs im Chart mit 5 Tagen und einem Monat

    @Test fun laufenderKursInMehrtaegigenZeitraeumenNurBeiOffenerBoerse() {
        val min = 60_000L
        val start = 1_000_000_000_000L
        // Fuenf Tage in 15-Minuten-Kerzen: die letzte Kerze liegt knapp vor dem Kurs
        fun k(i: Int, c: Double) = Candle(start + i * 15 * min, c, c, c, c)
        val serie = Series(listOf(k(0, 100.0), k(1, 101.0), k(2, 102.0)), 0L, 0L)
        // 16 Minuten nach der letzten Kerze: mehr als ein Kerzenschritt, also ein neuer Punkt statt der fortgefuehrten Kerze
        val t = start + 2 * 15 * min + 16 * min
        val q = Quote(symbol = "X", name = "X", price = 103.0, marketTime = t, updatedAt = t)
        val offen = LivePunkt.anhaengen(serie, q, t + 1000, offen = true, mehrtaegig = true)
        assertEquals(4, offen.size)
        assertEquals(103.0, offen.last().close, 1e-9)
        // Innerhalb eines Kerzenschritts fuehrt der Kurs die letzte Kerze fort
        val naeher = Quote(symbol = "X", name = "X", price = 102.5, marketTime = t - 10 * min, updatedAt = t - 10 * min)
        val fort = LivePunkt.anhaengen(serie, naeher, t, offen = true, mehrtaegig = true)
        assertEquals(3, fort.size)
        assertEquals(102.5, fort.last().close, 1e-9)
        // Boerse zu: die Reihe bleibt, wie sie ist
        assertEquals(3, LivePunkt.anhaengen(serie, q, t + 1000, offen = false, mehrtaegig = true).size)
        // Mehr als zwanzig Minuten nach der letzten Kerze: ein gemerkter Stand von vorher, nichts wird angehaengt
        val spaet = Quote(symbol = "X", name = "X", price = 103.0, marketTime = t + 60 * min, updatedAt = t + 60 * min)
        assertEquals(3, LivePunkt.anhaengen(serie, spaet, t + 61 * min, offen = true, mehrtaegig = true).size)
    }

    // ------------------------------------------------------------ Texte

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
