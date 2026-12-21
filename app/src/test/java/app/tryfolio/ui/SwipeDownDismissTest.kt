package app.tryfolio.ui

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Sheets close with a swipe down. The gesture moves the page in the page stack itself,
// frame by frame from the finger position.
class SwipeDownDismissTest {

    // Frame clock for animations in the test: every frame 16 ms, immediately.
    private class Takt : MonotonicFrameClock {
        var t = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            t += 16_000_000L
            return onFrame(t)
        }
    }

    // Frame clock that never delivers a frame: animations stay at the start.
    private class Stillstand : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = suspendCancellableCoroutine { }
    }

    private fun pageStack(): Seitenstapel =
        Seitenstapel(CoroutineScope(Dispatchers.Unconfined + Takt()), emptyList()).also { it.hoehe = 2000f }

    // Without a stack (fallback)

    private class Geste {
        var geschlossen = false
        var fertig = 0
        val swipe = SwipeDownDismiss(null) { geschlossen = true }
    }

    @Test
    fun downSwipePastThresholdCloses() {
        val g = Geste()
        g.swipe.drag(300f)
        g.swipe.drag(300f)
        g.swipe.release(0f) { g.fertig++ }
        assertTrue(g.geschlossen)
        assertEquals(1, g.fertig)
    }

    @Test
    fun shortOrUpwardSwipeKeepsPageOpen() {
        val g = Geste()
        // Nothing moves upward
        assertEquals(0f, g.swipe.drag(-200f), 0.001f)
        g.swipe.drag(100f)
        g.swipe.release(-300f) { g.fertig++ }
        assertFalse(g.geschlossen)
        assertEquals(1, g.fertig)
    }

    @Test
    fun fastFlickDownClosesEvenWhenShort() {
        val g = Geste()
        g.swipe.drag(60f)
        g.swipe.release(2500f)
        assertTrue(g.geschlossen)
    }

    @Test
    fun releaseWithoutDragOnlyReportsDone() {
        val g = Geste()
        g.swipe.release(3000f) { g.fertig++ }
        assertFalse(g.geschlossen)
        assertEquals(1, g.fertig)
    }

    // In the stack

    @Test
    fun pageFollowsTheFingerPixelForPixel() {
        val s = pageStack()
        s.openResource("instrument/AAPL")
        val e = s.topEntry()!!
        assertEquals(0f, e.y, 0.01f)
        val geste = SwipeDownDismiss(e) {}
        // Every finger step shifts the page by exactly that amount, without running ahead and without lagging
        var summe = 0f
        for (schritt in listOf(3f, 12f, 40f, 7f, 90f)) {
            assertEquals(schritt, geste.drag(schritt), 0.001f)
            summe += schritt
            assertEquals(summe, e.y, 0.001f)
        }
        // Never upward beyond its place
        assertEquals(-summe, geste.drag(-5000f), 0.001f)
        assertEquals(0f, e.y, 0.001f)
    }

    @Test
    fun releasedFarEnoughTheSheetLeavesTheStack() {
        val s = pageStack()
        s.openResource("search")
        s.openResource("instrument/AAPL")
        val oben = s.topEntry()!!
        val geste = SwipeDownDismiss(oben) {}
        geste.drag(600f)
        var fertig = 0
        geste.release(1500f) { fertig++ }
        assertEquals(1, fertig)
        assertEquals(listOf("search"), s.eintraege.map { it.route })
        assertFalse(s.eintraege.any { it === oben })
    }

    @Test
    fun releasedTooEarlyTheSheetReturns() {
        val s = pageStack()
        s.openResource("tax")
        val e = s.topEntry()!!
        val geste = SwipeDownDismiss(e) {}
        geste.drag(200f)
        geste.release(100f)
        assertEquals(0f, e.y, 0.01f)
        assertEquals(1, s.eintraege.size)
    }

    @Test
    fun fingerCatchesAnEnteringSheet() {
        // A finger that grabs the page sliding in stops it and moves it from there
        val s = Seitenstapel(CoroutineScope(Dispatchers.Unconfined + Stillstand()), emptyList()).also { it.hoehe = 2000f }
        s.openResource("orders")
        val e = s.topEntry()!!
        // The fade-in waits for its first frame; the page is still at the bottom
        assertEquals(2000f, e.y, 0.01f)
        val geste = SwipeDownDismiss(e) {}
        geste.drag(-300f)
        assertEquals(1700f, e.y, 0.01f)
        assertFalse(e.eingang)
    }
}
