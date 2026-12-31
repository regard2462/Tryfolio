package app.tryfolio.engine

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Sectors (0.77): the expanded history „Aus 1.000 € waeren …“ (from 1,000 € would be) ends on the same value as the row's percentage.
class Fassung077BranchenBezugTest {
    private val tag = 86_400_000L
    private fun candleAt(t: Long, c: Double) = Candle(t, c, c, c, c, 0.0)

    @Test
    fun historyEndsLikePercentage() {
        // Daily closes: seven days ago 100, today 100.71
        val taeglich = listOf(candleAt(0, 99.0), candleAt(1 * tag, 100.0), candleAt(2 * tag, 101.2), candleAt(6 * tag, 100.9), candleAt(8 * tag, 100.71))
        val prozent = Branchentrends.changeBetween(taeglich, 7)!!
        assertEquals(0.71, prozent, 1e-9)
        // Intraday only starts on the second day above the reference price and ends on the latest price
        val intraday = listOf(candleAt(1 * tag + 1, 101.2), candleAt(4 * tag, 100.4), candleAt(8 * tag, 100.71))
        val bezug = Branchentrends.benchmarkRatio(taeglich, 7)!! * intraday.last().close
        val verlauf = Verlaufsdarstellung.historyOf(intraday, Verlaufsdarstellung.startOf(intraday, 7), bezug)
        assertEquals(1000 * (1 + prozent / 100), verlauf.last().second, 1e-6)
    }

    @Test
    fun oneDayUsesPreviousClose() {
        val taeglich = listOf(candleAt(0, 50.0), candleAt(tag, 51.0))
        assertEquals(Verlaufsdarstellung.previousDayClose(taeglich, 102.0)!!, Branchentrends.benchmarkRatio(taeglich, 1)!! * 102.0, 1e-9)
    }

    @Test
    fun noReferenceWithoutPrices() {
        assertNull(Branchentrends.benchmarkRatio(emptyList(), 7))
    }
}
