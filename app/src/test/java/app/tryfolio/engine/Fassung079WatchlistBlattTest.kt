package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Page of the pager and watchlist in the watchlist sheet.
class Fassung079WatchlistBlattTest {

    @Test
    fun activeStaysWithinBounds() {
        assertEquals(0, WatchBlatt.activeOnes(-3, 2))
        assertEquals(1, WatchBlatt.activeOnes(1, 2))
        assertEquals(1, WatchBlatt.activeOnes(7, 2))
        assertEquals(0, WatchBlatt.activeOnes(5, 0))
    }

    @Test
    fun plusIsNoPage() {
        assertEquals(0, WatchBlatt.pageForTab(0, 2))
        assertEquals(1, WatchBlatt.pageForTab(1, 2))
        assertNull(WatchBlatt.pageForTab(2, 2))
        assertNull(WatchBlatt.pageForTab(-1, 2))
    }

    @Test
    fun slowSwipeSnapsToNearestPage() {
        assertEquals(0, WatchBlatt.targetPage(0, 0.3f, 0f, 3))
        assertEquals(1, WatchBlatt.targetPage(0, 0.6f, 0f, 3))
        assertEquals(1, WatchBlatt.targetPage(1, -0.3f, 0f, 3))
        assertEquals(0, WatchBlatt.targetPage(1, -0.6f, 0f, 3))
    }

    @Test
    fun fastSwipeJumpsToNeighborPage() {
        assertEquals(1, WatchBlatt.targetPage(0, 0.1f, 900f, 3))
        assertEquals(1, WatchBlatt.targetPage(1, -0.1f, 900f, 3))
        assertEquals(1, WatchBlatt.targetPage(1, 0.1f, -900f, 3))
        assertEquals(0, WatchBlatt.targetPage(1, -0.1f, -900f, 3))
        assertEquals(2, WatchBlatt.targetPage(1, 0f, 900f, 3))
        assertEquals(0, WatchBlatt.targetPage(1, 0f, -900f, 3))
    }

    @Test
    fun neverBeyondTheEnds() {
        assertEquals(0, WatchBlatt.targetPage(0, 0f, -900f, 3))
        assertEquals(2, WatchBlatt.targetPage(2, 0f, 900f, 3))
        assertEquals(0, WatchBlatt.targetPage(0, -0.4f, 0f, 1))
        assertEquals(0, WatchBlatt.targetPage(0, 0f, 900f, 0))
    }
}
