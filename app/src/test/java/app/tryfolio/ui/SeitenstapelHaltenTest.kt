package app.tryfolio.ui

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// If the finger grabs a page while it is running out and brings it back, it stays open and keeps counting.
class SeitenstapelHaltenTest {

    private class Takt : MonotonicFrameClock {
        var t = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            t += 16_000_000L
            return onFrame(t)
        }
    }

    @Test(timeout = 20_000)
    fun seiteImAuslaufGreifenHeisstOffen() {
        val s = Seitenstapel(CoroutineScope(Dispatchers.Unconfined + Takt()), emptyList()).also { it.hoehe = 2000f }
        s.oeffnen("search")
        val e = s.oberste()!!
        // Run-out in progress: the page counts as leaving, the back button would be blocked
        e.geht = true
        assertTrue(s.leer)
        e.halten()
        assertFalse(e.geht)
        assertFalse(s.leer)
        assertEquals(e, s.oberste())
        e.zurueck()
        assertEquals(0f, e.y, 0.001f)
        assertEquals(listOf("search"), s.offen.map { it.route })
    }
}
