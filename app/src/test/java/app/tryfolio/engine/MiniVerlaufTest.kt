package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Series
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniVerlaufTest {
    private fun k(t: Long, c: Double) = Candle(t, c, c, c, c)
    private val min = 60_000L

    @Test fun emptyOrTooShortSeriesGivesNull() {
        assertNull(MiniVerlauf.prepareSparkline(Series(emptyList()), 100.0))
        assertNull(MiniVerlauf.prepareSparkline(Series(listOf(k(0, 1.0))), 100.0))
        assertNull(MiniVerlauf.prepareSparkline(Series(listOf(k(0, Double.NaN), k(min, 0.0))), 1.0))
    }

    @Test fun normalizationAndPreviousCloseLine() {
        val s = Series((0..4).map { k(it * min, 100.0 + it) })
        val d = MiniVerlauf.prepareSparkline(s, 100.0)!!
        assertEquals(0f, d.punkte.first().first, 0f)
        assertEquals(1f, d.punkte.last().first, 0f)
        // highest price at top (0), lowest at bottom (1), previous day's close equal to the lowest: bottom
        assertEquals(0f, d.punkte.last().second, 0f)
        assertEquals(1f, d.punkte.first().second, 0f)
        assertEquals(1f, d.vortagY!!, 0f)
        assertEquals(true, d.steigend)
    }

    @Test fun fallingAgainstPreviousDayFarCloseDropped() {
        val s = Series((0..4).map { k(it * min, 100.0 - it * 0.1) })
        assertEquals(false, MiniVerlauf.prepareSparkline(s, 100.0)!!.steigend)
        val weg = MiniVerlauf.prepareSparkline(s, 150.0)!!
        assertNull(weg.vortagY)
        assertEquals(false, weg.steigend)
    }

    @Test fun colorAgainstFirstPriceWithoutPreviousDay() {
        val s = Series(listOf(k(0, 10.0), k(min, 12.0)))
        val d = MiniVerlauf.prepareSparkline(s, 0.0)!!
        assertNull(d.vortagY)
        assertEquals(true, d.steigend)
    }

    @Test fun onlyTheLastTradingDayCounts() {
        val tag = 24L * 60 * min
        val s = Series(listOf(k(0, 500.0), k(min, 510.0), k(tag, 100.0), k(tag + min, 101.0)))
        val d = MiniVerlauf.prepareSparkline(s, 100.0)!!
        assertEquals(2, d.punkte.size)
        assertEquals(true, d.steigend)
    }

    @Test fun timeWindowSpansTheAxis() {
        val s = Series(listOf(k(110 * min, 1.0), k(120 * min, 2.0)), dayStart = 100 * min, dayEnd = 140 * min)
        val d = MiniVerlauf.prepareSparkline(s, 1.5)!!
        assertEquals(0.25f, d.punkte.first().first, 0f)
        assertEquals(0.5f, d.punkte.last().first, 0f)
    }

    @Test fun longSeriesSampledToAtMostMaxPoints() {
        val s = Series((0 until 500).map { k(it * min, 100.0 + (it % 7)) })
        val d = MiniVerlauf.prepareSparkline(s, 100.0)!!
        assertEquals(MiniVerlauf.MAX_PUNKTE, d.punkte.size)
        assertTrue(d.punkte.all { it.second in 0f..1f })
    }

    @Test fun lastPointStaysRealPriceDespiteAveraging() {
        val s = Series((0 until 300).map { k(it * min, if (it == 299) 90.0 else 100.0) })
        val d = MiniVerlauf.prepareSparkline(s, 100.0)!!
        assertEquals(1f, d.punkte.last().second, 0f)
        assertEquals(MiniVerlauf.MAX_PUNKTE, d.punkte.size)
    }

    @Test fun strongDropOmitsPreviousCloseAndUsesHeight() {
        // Day between 90 and 95 (range 5), previous day 100: distance 5 to the nearest day value, more than half of the range
        val s = Series((0..4).map { k(it * min, 95.0 - it) })
        val d = MiniVerlauf.prepareSparkline(s, 100.0)!!
        assertNull(d.vortagY)
        assertEquals(false, d.steigend)
        assertEquals(0f, d.punkte.first().second, 0f)
        assertEquals(1f, d.punkte.last().second, 0f)
    }

    @Test fun strongRiseOmitsPreviousCloseAndUsesHeight() {
        val s = Series((0..4).map { k(it * min, 105.0 + it) })
        val d = MiniVerlauf.prepareSparkline(s, 100.0)!!
        assertNull(d.vortagY)
        assertEquals(true, d.steigend)
        assertEquals(1f, d.punkte.first().second, 0f)
        assertEquals(0f, d.punkte.last().second, 0f)
    }

    @Test fun nearPreviousCloseStaysInFrame() {
        // Day 100 to 104 (range 4): previous day 98 is 2 below the low (exactly half), 97.9 just beyond
        val s = Series((0..4).map { k(it * min, 100.0 + it) })
        assertEquals(1f, MiniVerlauf.prepareSparkline(s, 98.0)!!.vortagY!!, 0f)
        assertNull(MiniVerlauf.prepareSparkline(s, 97.9)!!.vortagY)
        assertEquals(0f, MiniVerlauf.prepareSparkline(s, 106.0)!!.vortagY!!, 0f)
        assertNull(MiniVerlauf.prepareSparkline(s, 106.1)!!.vortagY)
    }
}
