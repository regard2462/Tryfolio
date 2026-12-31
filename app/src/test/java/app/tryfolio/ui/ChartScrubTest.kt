package app.tryfolio.ui

import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Dragging through the chart, time axis of the day chart.
class ChartScrubTest {

    private fun c(t: Long, v: Double = 100.0) = Candle(t, v, v, v, v)

    // Friday, 25.09.2026: trading window of a US stock from 10:00 to 2:00 Berlin time (8:00 to 24:00 UTC)
    private val start = 1_790_323_200_000L
    private val end = 1_790_380_800_000L
    private val day = (0 until 480).map { c(start + it * 120_000L) }

    @Test
    fun dayAxisIsTheTradingWindowAndIgnoresTheClock() {
        // After the close (Saturday afternoon) the axis remains Friday's window and does not depend on the
        // current time, otherwise dragging would break off.
        assertEquals(start to end, dayAxis(Range.D1, start, end, day)?.let { it.first to it.second })
        // The live point of the portfolio curve is later; the axis stays the same, it sits at the right edge.
        val withLive = day + c(end + 13 * 3_600_000L)
        assertEquals(start to end, dayAxis(Range.D1, start, end, withLive)?.let { it.first to it.second })
        assertEquals(dayAxis(Range.D1, start, end, withLive), dayAxis(Range.D1, start, end, withLive))
    }

    @Test
    fun dayChartStartsAtTheFirstPrice() {
        // First price one hour after the start of the window (ETF at the secondary listing): the line starts at the far left
        val spaet = day.drop(30)
        assertEquals(spaet.first().t to end, dayAxis(Range.D1, start, end, spaet)?.let { it.first to it.second })
    }

    @Test
    fun dayAxisOnlyForTheDayChartWithPricesInTheWindow() {
        assertNull(dayAxis(Range.W1, start, end, day))
        assertNull(dayAxis(Range.D1, 0L, end, day))
        assertNull(dayAxis(Range.D1, end, start, day))
        assertNull(dayAxis(Range.D1, start, end, day.take(1)))
        // Yahoo already reports the window of the next trading day, the prices are still from the last one:
        // then evenly spread instead of all points at the left edge
        val nextStart = start + 3 * 86_400_000L
        assertNull(dayAxis(Range.D1, nextStart, nextStart + 57_600_000L, day))
        assertNull(dayAxis(Range.D1, start - 86_400_000L, start - 3_600_000L, day))
    }

    @Test
    fun fingerFindsTheNearestPoint() {
        val xs = floatArrayOf(0f, 10f, 20f, 30f)
        assertEquals(0, nearestX(xs, -5f))
        assertEquals(0, nearestX(xs, 4f))
        assertEquals(1, nearestX(xs, 6f))
        assertEquals(1, nearestX(xs, 15f))      // exactly in between: the earlier one
        assertEquals(2, nearestX(xs, 15.1f))
        assertEquals(3, nearestX(xs, 29f))
        assertEquals(3, nearestX(xs, 400f))     // beyond the right edge: the last one
        assertEquals(-1, nearestX(FloatArray(0), 3f))
        // Several points at the same position (held at the edge): left of it the first, right of it the last
        val clamped = floatArrayOf(0f, 50f, 100f, 100f)
        assertEquals(2, nearestX(clamped, 99f))
        assertEquals(3, nearestX(clamped, 101f))
    }

    @Test
    fun fingerFollowsEveryPointOfTheDay() {
        // At 1080 pixels width 480 points are a good 2 pixels apart. One drag across the whole width
        // pixel by pixel hits every point of the series, none is skipped.
        val w = 1080f
        val xs = FloatArray(day.size) { ((day[it].t - start).toFloat() / (end - start)) * w }
        val hit = HashSet<Int>()
        var last = -1
        for (px in 0..1080) {
            val i = nearestX(xs, px.toFloat())
            assertTrue("rueckwaerts bei $px", i >= last)
            last = i
            hit += i
        }
        assertEquals(day.size, hit.size)
    }

    @Test
    fun crosshairFindsTheNearestPointInTime() {
        val list = listOf(c(1_000L), c(2_000L), c(4_000L))
        assertEquals(0, nearestIndex(list, 0L))
        assertEquals(1, nearestIndex(list, 2_000L))
        assertEquals(1, nearestIndex(list, 2_900L))
        assertEquals(2, nearestIndex(list, 3_100L))
        // After new prices the live point carries a new time: the old one stays at the end
        assertEquals(2, nearestIndex(list, 9_000L))
        assertEquals(-1, nearestIndex(emptyList(), 5L))
    }
}
