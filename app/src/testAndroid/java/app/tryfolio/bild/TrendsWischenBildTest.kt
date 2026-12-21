package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import app.tryfolio.ui.LocalWischRichtung
import app.tryfolio.ui.TryfolioTheme
import app.tryfolio.ui.WischRichtung
import app.tryfolio.ui.confineInnerPager
import app.tryfolio.ui.detectSwipeDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * Markets, trends tab: outer tabs (pager), inside them a vertical list with the inner view of the Reddit pages
 * (pager). Same structure and same building blocks as in the app (WischRichtung, confineInnerPager).
 *  - The inner view snaps in completely after every swipe.
 *  - At the edge a running gesture is never passed on to the outer tabs, only a new gesture is.
 *  - Jitter or a slanted, mostly vertical movement moves neither the inner nor the outer page.
 *  - Every inner page has its own height.
 */
class TrendsWischenBildTest : BildTestBasis() {

    private lateinit var aussen: PagerState
    private lateinit var innen: PagerState

    private fun showIt(innenStart: Int = 0) {
        compose.setContent {
            TryfolioTheme(dark = true) {
                aussen = rememberPagerState { 3 }
                innen = rememberPagerState(initialPage = innenStart) { 2 }
                val richtung = remember { WischRichtung() }
                CompositionLocalProvider(LocalWischRichtung provides richtung) {
                    HorizontalPager(
                        state = aussen, userScrollEnabled = !richtung.senkrecht,
                        modifier = Modifier.fillMaxSize().testTag("aussen").detectSwipeDirection(richtung),
                    ) { seite ->
                        if (seite == 0) {
                            LazyColumn(Modifier.fillMaxSize()) {
                                item(key = "innen") {
                                    HorizontalPager(
                                        state = innen, verticalAlignment = Alignment.Top, userScrollEnabled = !richtung.senkrecht,
                                        modifier = Modifier.fillMaxWidth().confineInnerPager().testTag("innen"),
                                    ) { q ->
                                        // Page 0: three short rows, page 1: six tall ones
                                        Column(Modifier.fillMaxWidth()) {
                                            repeat(if (q == 0) 3 else 6) { Box(Modifier.fillMaxWidth().height(if (q == 0) 40.dp else 60.dp)) }
                                        }
                                    }
                                }
                                items(60, key = { "z$it" }, contentType = { "zeile" }) { Box(Modifier.fillMaxWidth().height(48.dp)) }
                            }
                        } else Box(Modifier.fillMaxSize())
                    }
                }
            }
        }
        waitTimeFor()
    }

    private fun waitTimeFor() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
    }

    private fun dp(wert: Float): Float = wert * compose.density.density

    // Calm gesture: the finger moves in ten steps, stays still and then lifts (velocity zero on release)
    private fun TouchInjectionScope.dragTarget(von: Offset, dx: Float, dy: Float) {
        down(von)
        repeat(10) { moveBy(Offset(dx / 10f, dy / 10f), delayMillis = 16) }
        advanceEventTime(400)
        up()
    }

    private fun swipeHorizontally(dx: Float) = compose.onNodeWithTag("innen", useUnmergedTree = true).performTouchInput {
        dragTarget(Offset(width * 0.5f, height * 0.5f), dx = dx, dy = 0f)
    }

    private fun innerHeightDp(): Float = compose.onNodeWithTag("innen", useUnmergedTree = true).getUnclippedBoundsInRoot().let { it.bottom.value - it.top.value }

    @Test
    fun innerViewSnapsFully() {
        showIt()
        val breite = compose.onNodeWithTag("innen", useUnmergedTree = true).getUnclippedBoundsInRoot().let { it.right.value - it.left.value }
        // Short drag: back to page 0, fully snapped in
        swipeHorizontally(-dp(breite * 0.15f))
        waitTimeFor()
        assertEquals(0, innen.currentPage)
        assertEquals(0f, innen.currentPageOffsetFraction, 0.001f)
        assertFalse(innen.isScrollInProgress)
        assertEquals(0, aussen.currentPage)
        // Long drag: on to page 1, fully snapped in
        swipeHorizontally(-dp(breite * 0.6f))
        waitTimeFor()
        assertEquals(1, innen.currentPage)
        assertEquals(0f, innen.currentPageOffsetFraction, 0.001f)
        assertEquals(1, innen.settledPage)
        assertEquals(0, aussen.currentPage)
        assertEquals(0f, aussen.currentPageOffsetFraction, 0.001f)
    }

    @Test
    fun eachPageHasOwnHeight() {
        showIt()
        assertEquals(120f, innerHeightDp(), 1f)
        val breite = compose.onNodeWithTag("innen", useUnmergedTree = true).getUnclippedBoundsInRoot().let { it.right.value - it.left.value }
        swipeHorizontally(-dp(breite * 0.6f))
        waitTimeFor()
        assertEquals(1, innen.currentPage)
        assertEquals(360f, innerHeightDp(), 1f)
        swipeHorizontally(dp(breite * 0.6f))
        waitTimeFor()
        assertEquals(0, innen.currentPage)
        assertEquals(120f, innerHeightDp(), 1f)
    }

    @Test
    fun runningGestureAtEdgeStaysOffOuterTabs() {
        showIt()
        val breite = compose.onNodeWithTag("innen", useUnmergedTree = true).getUnclippedBoundsInRoot().let { it.right.value - it.left.value }
        // A gesture that goes far beyond the last inner page
        swipeHorizontally(-dp(breite * 1.6f))
        waitTimeFor()
        assertEquals(1, innen.currentPage)
        assertEquals(0f, innen.currentPageOffsetFraction, 0.001f)
        assertEquals("aeussere Reiter bleiben", 0, aussen.currentPage)
        assertEquals(0f, aussen.currentPageOffsetFraction, 0.001f)
        // A new gesture at the edge pages the outer tabs
        swipeHorizontally(-dp(breite * 0.6f))
        waitTimeFor()
        assertEquals(1, aussen.currentPage)
        assertEquals(0f, aussen.currentPageOffsetFraction, 0.001f)
        assertEquals(1, innen.currentPage)
    }

    @Test
    fun newGestureAtFirstEdgePagesOuterTabs() {
        showIt(innenStart = 0)
        // To the right at the first inner edge: there is no outer tab on the left, nothing moves
        val breite = compose.onNodeWithTag("innen", useUnmergedTree = true).getUnclippedBoundsInRoot().let { it.right.value - it.left.value }
        swipeHorizontally(dp(breite * 0.6f))
        waitTimeFor()
        assertEquals(0, innen.currentPage)
        assertEquals(0, aussen.currentPage)
        assertEquals(0f, aussen.currentPageOffsetFraction, 0.001f)
    }

    @Test
    fun jitterDuringVerticalScrollMovesNothing() {
        showIt()
        // Mostly vertical (about 73 degrees), plus sideways jitter: 60 pixels to the left, 200 up
        compose.onNodeWithTag("innen", useUnmergedTree = true).performTouchInput {
            dragTarget(Offset(width * 0.5f, height * 0.5f), dx = -60f, dy = -200f)
        }
        waitTimeFor()
        assertEquals(0, innen.currentPage)
        assertEquals(0f, innen.currentPageOffsetFraction, 0.001f)
        assertEquals(0, aussen.currentPage)
        assertEquals(0f, aussen.currentPageOffsetFraction, 0.001f)
        // Jittering back and forth during a vertical drag
        compose.onNodeWithTag("innen", useUnmergedTree = true).performTouchInput {
            down(Offset(width * 0.5f, height * 0.5f))
            repeat(12) { i -> moveBy(Offset(if (i % 2 == 0) -30f else 30f, -20f), delayMillis = 16) }
            advanceEventTime(300)
            up()
        }
        waitTimeFor()
        assertEquals(0, innen.currentPage)
        assertEquals(0f, innen.currentPageOffsetFraction, 0.001f)
        assertEquals(0, aussen.currentPage)
        assertEquals(0f, aussen.currentPageOffsetFraction, 0.001f)
        // Afterwards horizontal movement works again
        val breite = compose.onNodeWithTag("innen", useUnmergedTree = true).getUnclippedBoundsInRoot().let { it.right.value - it.left.value }
        swipeHorizontally(-dp(breite * 0.6f))
        waitTimeFor()
        assertTrue(innen.currentPage == 1)
    }
}
