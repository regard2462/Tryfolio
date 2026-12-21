package app.tryfolio

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Range
import app.tryfolio.data.Series
import app.tryfolio.engine.ChartTag
import app.tryfolio.market.Zweitnotiz
import app.tryfolio.market.Zweitnotiz.mitBezugDesNeuenTags
import app.tryfolio.ui.dayAxis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

// 0.83: the 1T chart shows the newest trading day, also in pre-market and after-hours. Fixed times according to the Yahoo responses for NVDA
// of 23.11.2026 (Monday): pre-market from 10:00 CET (window 10:00 to 02:00), Friday close 125.53, Thursday close 145.98.
class Fassung083ChartTagTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private fun ms(tag: Int, std: Int, min: Int = 0): Long = ZonedDateTime.of(2026, 11, tag, std, min, 0, 0, berlin).toInstant().toEpochMilli()
    private fun kerzen(von: Long, bis: Long, schritt: Long = 120_000L): List<Candle> =
        generateSequence(von) { it + schritt }.takeWhile { it <= bis }.map { Candle(it, 130.0, 131.0, 129.0, 130.0) }.toList()

    // Friday 20.11.: window pre-market 10:00 to after-hours Saturday 02:00
    private val freitag = Series(kerzen(ms(20, 10), ms(21, 1, 58)), ms(20, 10), ms(21, 2))
    // Monday 23.11. pre-market: 29 candles from 10:00 to 10:56
    private val montag = Series(kerzen(ms(23, 10), ms(23, 10, 56)), ms(23, 10), ms(24, 2))

    @Test fun freitagBleibtStandAmWochenende() {
        assertFalse(ChartTag.neuerTagMoeglich(freitag, ms(21, 9), berlin))
        assertFalse(ChartTag.neuerTagMoeglich(freitag, ms(22, 20), berlin))
        // Monday early before pre-market (with lead time of the German venues)
        assertFalse(ChartTag.neuerTagMoeglich(freitag, ms(23, 7), berlin))
    }

    @Test fun freitagIstMontagVormittagKeinStandMehr() {
        assertTrue(ChartTag.neuerTagMoeglich(freitag, ms(23, 10, 53), berlin))
        assertTrue(ChartTag.neuerTagMoeglich(freitag, ms(23, 8, 30), berlin))
    }

    @Test fun laufenderTagIstStand() {
        assertFalse(ChartTag.neuerTagMoeglich(montag, ms(23, 10, 56), berlin))
        assertFalse(ChartTag.neuerTagMoeglich(montag, ms(23, 23), berlin))
        assertTrue(ChartTag.neuerTagMoeglich(montag, ms(24, 10), berlin))
    }

    @Test fun keinDatenpunktKeinNeuerTag() {
        assertFalse(ChartTag.neuerTagMoeglich(Series(emptyList()), ms(23, 11), berlin))
        assertFalse(ChartTag.fensterLaeuft(Series(emptyList()), ms(23, 11)))
    }

    @Test fun rundUmDieUhrBeginntJedenTagNeu() {
        // Bitcoin: window 24 hours (Saturday 00:00 to Sunday 00:00), on Sunday morning the next day begins
        val bitcoin = Series(kerzen(ms(21, 0), ms(21, 23, 58), 300_000L), ms(21, 0), ms(22, 0))
        assertTrue(ChartTag.neuerTagMoeglich(bitcoin, ms(22, 9), berlin))
        assertFalse(ChartTag.neuerTagMoeglich(bitcoin, ms(21, 23), berlin))
    }

    @Test fun feiertagTokioLaedtNachUndZeigtDenAltenTagMitDatum() {
        // Tokyo Friday 20.11., window 01:00 to 07:00 CET. Monday 23.11. is a holiday, there the new day counts as possible;
        // the fetch brings the same Friday prices and replaces the placeholder (no false new day).
        val tokio = Series(kerzen(ms(20, 1), ms(20, 6, 58), 300_000L), ms(20, 1), ms(20, 7))
        assertFalse(ChartTag.neuerTagMoeglich(tokio, ms(22, 12), berlin))
        assertTrue(ChartTag.neuerTagMoeglich(tokio, ms(23, 2), berlin))
    }

    @Test fun ohneHandelsfensterZaehltDieLetzteKerze() {
        val ohne = Series(kerzen(ms(20, 9), ms(20, 17)))
        assertFalse(ChartTag.neuerTagMoeglich(ohne, ms(21, 10), berlin))
        assertTrue(ChartTag.neuerTagMoeglich(ohne, ms(23, 9), berlin))
    }

    @Test fun fensterLaeuftInVorUndNachboerse() {
        assertTrue(ChartTag.fensterLaeuft(montag, ms(23, 10, 56)))
        assertTrue(ChartTag.fensterLaeuft(montag, ms(24, 1)))
        assertFalse(ChartTag.fensterLaeuft(montag, ms(24, 3)))
        assertFalse(ChartTag.fensterLaeuft(freitag, ms(23, 11)))
    }

    @Test fun tagesrahmenBeiVorboerseBeginntGanzLinksUndReichtBisZumEnde() {
        // All 29 candles lie before regular hours (15:30), the window reaches from pre-market to after-hours
        val rahmen = dayAxis(Range.D1, montag.dayStart, montag.dayEnd, montag.candles)
        assertNotNull(rahmen)
        assertEquals(ms(23, 10), rahmen!!.first)
        assertEquals(ms(24, 2), rahmen.second)
    }

    @Test fun tagesrahmenOhneKerzenOderMitAltemFensterIstNull() {
        assertNull(dayAxis(Range.D1, montag.dayStart, montag.dayEnd, emptyList()))
        assertNull(dayAxis(Range.D1, montag.dayStart, montag.dayEnd, montag.candles.take(1)))
        // Candles of Friday with the window of Monday: not the same axis
        assertNull(dayAxis(Range.D1, montag.dayStart, montag.dayEnd, freitag.candles))
        assertNull(dayAxis(Range.W1, montag.dayStart, montag.dayEnd, montag.candles))
    }

    private fun vorboerse(letzteSitzung: Boolean, fx: Double = 0.9) = Quote(
        symbol = "NVDA", price = 125.53 * fx, prevClose = 145.98 * fx, nativePrice = 125.53, nativeCurrency = "USD",
        regularPrice = 125.53, marketState = "PRE", marketTime = ms(20, 22), letzteSitzung = letzteSitzung,
    )

    @Test fun bezugBeiVorboerseIstDerFreitagsschlussNichtDerDonnerstag() {
        // Price from a German venue (09:11) replaces the Friday close, still without a pre-market price in New York
        val eigen = vorboerse(letzteSitzung = true)
        val deutsch = Quote(symbol = "NVD.F", price = 134.76 * 0.9, marketTime = ms(23, 9, 11), marketState = "REGULAR", exchange = "Frankfurt")
        val neu = Zweitnotiz.frischer(eigen, listOf(deutsch))
        assertEquals(134.76 * 0.9, neu.price, 1e-9)
        assertEquals(125.53 * 0.9, neu.prevClose, 1e-9)
        assertFalse(neu.letzteSitzung)
        assertEquals((134.76 / 125.53 - 1.0) * 100.0, neu.changePct, 1e-9)
        val ueber = Zweitnotiz.waehle(eigen, deutsch)
        assertEquals(125.53 * 0.9, ueber.prevClose, 1e-9)
    }

    @Test fun bezugBleibtOhneLetzteSitzungUndOhneErsatz() {
        // After-hours in the evening: the reference is the day's close, nothing changes
        val nach = vorboerse(letzteSitzung = false).copy(marketState = "POST", prevClose = 130.0)
        val spaeter = Quote(symbol = "NVD.F", price = 120.0, marketTime = ms(20, 23), marketState = "CLOSED", exchange = "Frankfurt")
        assertEquals(130.0, Zweitnotiz.frischer(nach, listOf(spaeter)).prevClose, 1e-9)
        // Without a newer price the display of the last session stays unchanged (Friday against Thursday)
        val eigen = vorboerse(letzteSitzung = true)
        val aeltere = Quote(symbol = "NVD.F", price = 125.0, marketTime = ms(20, 21), exchange = "Frankfurt")
        val gleich = Zweitnotiz.frischer(eigen, listOf(aeltere))
        assertEquals(eigen.prevClose, gleich.prevClose, 1e-9)
        assertTrue(gleich.letzteSitzung)
        // Securities with 24-hour trading (letzteSitzung never set): unchanged
        val btc = Quote(symbol = "BTC-USD", price = 90_000.0, prevClose = 88_000.0, regularPrice = 90_000.0)
        assertEquals(88_000.0, btc.mitBezugDesNeuenTags(btc).prevClose, 1e-9)
    }
}
