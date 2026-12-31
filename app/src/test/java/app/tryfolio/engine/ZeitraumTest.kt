package app.tryfolio.engine

import app.tryfolio.data.Range
import org.junit.Assert.assertEquals
import org.junit.Test

class ZeitraumTest {
    private val tag = Zeitraum.TAG
    private val heute = 20_745L // 19.10.2026
    private val jetzt = heute * tag + 15 * 3_600_000L

    @Test fun boundsCoverWholeDaysAndEndNow() {
        assertEquals((heute - 10) * tag to (heute - 4) * tag, Zeitraum.boundsOf(heute - 10, heute - 5, jetzt))
        // chosen swapped
        assertEquals((heute - 10) * tag to (heute - 4) * tag, Zeitraum.boundsOf(heute - 5, heute - 10, jetzt))
        // until today: the end is now, not midnight
        assertEquals((heute - 3) * tag to jetzt, Zeitraum.boundsOf(heute - 3, heute, jetzt))
    }

    @Test fun intervalByLengthAndAge() {
        fun iv(vonTag: Long, bisTag: Long): String {
            val (von, bis) = Zeitraum.boundsOf(vonTag, bisTag, jetzt)
            return Zeitraum.intervalOf(von, bis, jetzt)
        }
        assertEquals("15m", iv(heute - 3, heute))
        assertEquals("30m", iv(heute - 30, heute))
        // 15 and 30 minutes exist at Yahoo only for the last 60 days
        assertEquals("1h", iv(heute - 200, heute - 197))
        assertEquals("1h", iv(heute - 90, heute))
        assertEquals("1d", iv(heute - 400, heute))
        // Hours only for two years
        assertEquals("1d", iv(heute - 1000, heute - 990))
        assertEquals("1wk", iv(heute - 3000, heute))
    }

    @Test fun coarseReachesToTheStart() {
        assertEquals(Range.W1, Zeitraum.coarseRange(jetzt - 3 * tag, jetzt))
        assertEquals(Range.M1, Zeitraum.coarseRange(jetzt - 20 * tag, jetzt))
        assertEquals(Range.M3, Zeitraum.coarseRange(jetzt - 80 * tag, jetzt))
        assertEquals(Range.M6, Zeitraum.coarseRange(jetzt - 150 * tag, jetzt))
        assertEquals(Range.Y1, Zeitraum.coarseRange(jetzt - 200 * tag, jetzt))
        assertEquals(Range.MAX, Zeitraum.coarseRange(jetzt - 800 * tag, jetzt))
    }

    @Test fun intraday() {
        assertEquals(true, Zeitraum.intraday("15m"))
        assertEquals(true, Zeitraum.intraday("1h"))
        assertEquals(false, Zeitraum.intraday("1d"))
        assertEquals(false, Zeitraum.intraday("1wk"))
    }
}
