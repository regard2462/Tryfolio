package app.tryfolio.engine

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Heikin-Ashi by the standard calculation: close = (O+H+L+C)/4, open = midpoint of the previous HA candle (first: (O+C)/2),
// high = maximum of high, HA open, HA close; low correspondingly the minimum.
class Fassung0812HeikinAshiTest {

    private val k = listOf(
        Candle(0, 10.0, 12.0, 9.0, 11.0, 100.0),
        Candle(1, 11.0, 13.0, 10.0, 12.0, 200.0),
        Candle(2, 12.0, 12.5, 7.0, 8.0, 300.0),
        Candle(3, 8.0, 14.0, 8.0, 13.0, 400.0),
    )

    @Test fun rechnungStimmtKerzeFuerKerze() {
        val ha = Indikatoren.heikinAshi(k)
        assertEquals(4, ha.size)
        // 0: close 10.5; open (10+11)/2 = 10.5
        assertEquals(10.5, ha[0].close, 1e-9); assertEquals(10.5, ha[0].open, 1e-9)
        assertEquals(12.0, ha[0].high, 1e-9); assertEquals(9.0, ha[0].low, 1e-9)
        // 1: close 11.5; open (10.5+10.5)/2 = 10.5
        assertEquals(11.5, ha[1].close, 1e-9); assertEquals(10.5, ha[1].open, 1e-9)
        assertEquals(13.0, ha[1].high, 1e-9); assertEquals(10.0, ha[1].low, 1e-9)
        // 2: close 9.875; open (10.5+11.5)/2 = 11
        assertEquals(9.875, ha[2].close, 1e-9); assertEquals(11.0, ha[2].open, 1e-9)
        assertEquals(12.5, ha[2].high, 1e-9); assertEquals(7.0, ha[2].low, 1e-9)
        // 3: close 10.75; open (11+9.875)/2 = 10.4375
        assertEquals(10.75, ha[3].close, 1e-9); assertEquals(10.4375, ha[3].open, 1e-9)
        assertEquals(14.0, ha[3].high, 1e-9); assertEquals(8.0, ha[3].low, 1e-9)
    }

    @Test fun hochUndTiefUmschliessenKoerperAuchOhneEchtesHoch() {
        // open of the HA candle lies above the real high: the HA high follows it
        val reihe = listOf(Candle(0, 100.0, 101.0, 99.0, 100.0), Candle(1, 80.0, 81.0, 79.0, 80.0))
        val ha = Indikatoren.heikinAshi(reihe)
        assertEquals(100.0, ha[1].open, 1e-9)
        assertEquals(100.0, ha[1].high, 1e-9)
        assertTrue(ha.all { it.high >= maxOf(it.open, it.close) && it.low <= minOf(it.open, it.close) })
    }

    @Test fun zeitUndMengeBleiben() {
        val ha = Indikatoren.heikinAshi(k)
        assertEquals(k.map { it.t }, ha.map { it.t })
        assertEquals(k.map { it.volume }, ha.map { it.volume })
        assertTrue(Indikatoren.heikinAshi(emptyList()).isEmpty())
    }
}
