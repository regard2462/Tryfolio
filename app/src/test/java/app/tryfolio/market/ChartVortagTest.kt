package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

// [Chart-Rueckfall 0.73] Previous day's close from real chart responses of Yahoo (09.11.2026, range=5d, interval=1d)
class ChartVortagTest {
    private fun answerFor(name: String) = javaClass.classLoader!!.getResource("boerse/$name.json")!!.readText()

    private fun prev(name: String, symbol: String) = MarketApi().chartQuoteAus(symbol, answerFor(name))!!.prevClose

    // Asia in the morning: today's candle without close, price already from today; previous day is Friday's close (Yahoo: +2.33 %)
    @Test(timeout = 20_000)
    fun nikkeiCurrentDayWithoutClose() {
        val q = MarketApi().chartQuoteAus("^N225", answerFor("chart_n225"))!!
        assertEquals(57434.77, q.prevClose, 0.01)
        assertEquals(2.33, q.changePct, 0.01)
        // the candle before (Thursday) was the wrong previous day of the old calculation
        assertNotEquals(61077.9, q.prevClose, 0.01)
    }

    @Test(timeout = 20_000)
    fun hangSengAfterCloseWithoutTodayCandle() = assertEquals(24481.86, prev("chart_hsi", "^HSI"), 0.01)

    // Candle of the current day with price: the previous day is the candle before (result +0.099 % as at the exchange)
    @Test(timeout = 20_000)
    fun australiaCurrentDayWithCandle() {
        val q = MarketApi().chartQuoteAus("^AXJO", answerFor("chart_axjo"))!!
        assertEquals(9020.8, q.prevClose, 0.01)
        assertEquals(0.099, q.changePct, 0.001)
    }

    // USA after the close: today's candle has the close, previous day is Thursday
    @Test(timeout = 20_000)
    fun usAfterHours() = assertEquals(7376.86, prev("chart_gspc", "^GSPC"), 0.01)

    @Test(timeout = 20_000)
    fun daxWithTodayCandle() = assertEquals(25820.36, prev("chart_dax", "^GDAXI"), 0.01)

    // Index with only one daily candle: chartPreviousClose is the real previous day's close
    @Test(timeout = 20_000)
    fun singleCandle() {
        val q = MarketApi().chartQuoteAus("FPXAA.PR", answerFor("chart_px"))!!
        assertEquals(2630.37, q.prevClose, 0.01)
        assertEquals(1.01, q.changePct, 0.01)
    }

    // Weekend: market time Friday evening, last candle Friday; previous day is Thursday
    @Test(timeout = 20_000)
    fun isFriday() {
        val tag = 86_400L
        val mo = 1_793_664_000L // Monday 02.11.2026 00:00 UTC
        val zeiten = (0L..4L).map { mo + it * tag + 9 * 3600 }
        val schluesse = listOf(100.0, 101.0, 102.0, 103.0, 104.0)
        val freitagAbend = mo + 4 * tag + 17 * 3600
        assertEquals(103.0, ChartVortag.priorDayClose(zeiten, schluesse, freitagAbend, 3600L, null, 99.0, 104.0), 1e-9)
    }

    @Test(timeout = 20_000)
    fun asiaInTheMorningFromCandles() {
        val tag = 86_400L
        val mo = 1_793_664_000L
        val zeiten = (0L..3L).map { mo + it * tag + 3600 }
        val schluesse = listOf(100.0, 101.0, 102.0, 103.0) // until Thursday
        // Friday 09:05 local time (UTC+9): market time belongs to Friday, the last candle to Thursday
        val freitagMorgen = mo + 4 * tag + 5 * 60
        assertEquals(103.0, ChartVortag.priorDayClose(zeiten, schluesse, freitagMorgen, 32_400L, null, 99.0, 104.0), 1e-9)
    }

    @Test(timeout = 20_000)
    fun secondToLastCandleAppliesWithoutMarketTime() =
        assertEquals(101.0, ChartVortag.priorDayClose(listOf(1L, 2L, 3L), listOf(100.0, 101.0, 102.0), null, null, null, 99.0, 103.0), 1e-9)

    @Test(timeout = 20_000)
    fun previousCloseTakesPrecedence() = assertEquals(98.0, ChartVortag.priorDayClose(listOf(1L), listOf(100.0), 5L, 0L, 98.0, 99.0, 103.0), 1e-9)

    @Test(timeout = 20_000)
    fun chartPreviousCloseWithoutCandles() = assertEquals(99.0, ChartVortag.priorDayClose(emptyList(), emptyList(), 5L, 0L, null, 99.0, 103.0), 1e-9)
}
