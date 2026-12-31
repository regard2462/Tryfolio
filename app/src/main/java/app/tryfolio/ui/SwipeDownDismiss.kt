package app.tryfolio.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.math.abs

// Pages that lie like a sheet over the previous one can be swiped away downwards. The page follows the
// finger frame by frame, the page below is ready in the page stack. On release it runs out with the
// finger's velocity, all the way out or back. Without LocalSeite nothing moves, the swipe only calls fallback.
class SwipeDownDismiss internal constructor(
    internal val seite: Seitenstapel.Eintrag?,
    private val fallback: () -> Unit,
) {
    private var started = false
    private var ohneStapel = 0f

    val aktiv: Boolean get() = started

    private val hoehe: Float get() = seite?.hoehe ?: 2000f

    // delta in pixels, positive = downwards. Returns the consumed portion.
    fun drag(delta: Float): Float {
        val s = seite
        val jetzt = s?.y ?: ohneStapel
        val next = (jetzt + delta).coerceIn(0f, hoehe)
        val consumed = next - jetzt
        if (consumed == 0f) return 0f
        if (s != null) {
            // A finger catches the page again while it is sliding in or back.
            s.buyAndHold()
            s.y = next
        } else ohneStapel = next
        started = true
        return consumed
    }

    // velocityY in pixels per second, positive = downwards. fertig runs when everything is over.
    fun release(velocityY: Float, fertig: () -> Unit = {}) {
        val s = seite
        val lage = s?.y ?: ohneStapel
        if (!started && lage <= 0f) { fertig(); return }
        started = false
        val close = lage / hoehe > CLOSE_FRACTION || (velocityY > CLOSE_VELOCITY && lage > MIN_OFFSET)
        if (s == null) {
            ohneStapel = 0f
            if (close) fallback()
            fertig()
            return
        }
        if (close) s.closeIt(velocityY, fertig) else s.navigateBack(velocityY, fertig)
    }

    private companion object {
        const val CLOSE_FRACTION = 0.22f
        const val CLOSE_VELOCITY = 1200f
        const val MIN_OFFSET = 24f
    }
}

// Pure decision: does a swipe from touchdown (gesamt in pixels) belong to the page? Downwards, clearly vertical, content at the top, not consumed.
internal fun swipeBelongsToPage(gesamtX: Float, gesamtY: Float, oben: Boolean, verbraucht: Boolean): Boolean =
    gesamtY > 0 && gesamtY > abs(gesamtX) * 1.2f && oben && !verbraucht

@Composable
fun rememberSwipeDownDismiss(onDismiss: () -> Unit): SwipeDownDismiss {
    val dismiss by rememberUpdatedState(onDismiss)
    val seite = LocalSeite.current
    return remember(seite) { SwipeDownDismiss(seite) { dismiss() } }
}

// The gesture belongs to the page as soon as the finger drags downwards and the content is at the top. If the content scrolls
// up to the top within the same drag, it stays with rolling the content (new swipe to close). Horizontal movements and taps stay untouched.
// Measurement is in window coordinates, because the page slides along and page coordinates would distort the movement.
@Composable
fun Modifier.sheetDismiss(dismiss: SwipeDownDismiss, amOberenRand: () -> Boolean = { true }): Modifier {
    val oben by rememberUpdatedState(amOberenRand)
    val lage = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return this
        .onGloballyPositioned { lage[0] = it }
        .pointerInput(dismiss) {
            val slop = viewConfiguration.touchSlop
            awaitEachGesture {
                val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val id = first.id
                fun windowOf(p: Offset): Offset = lage[0]?.takeIf { it.isAttached }?.localToWindow(p) ?: p
                val tracker = VelocityTracker()
                val start = windowOf(first.position)
                // [Globus Gesten 0.73] Globe and zoomed heatmap of this page: dragging them never closes the page
                if (WischSperre.containsAny(start, dismiss.seite)) return@awaitEachGesture
                var letzte = start
                // If the content is not at the top on touchdown, the swipe only rolls it upwards and never closes the page:
                // a quick swipe down to the top of the page otherwise carried the rest of the movement into the page and closed it
                val startOben = oben()
                tracker.addPosition(first.uptimeMillis, start)
                // 0 = open, 1 = belongs to the page, -1 = belongs to the content
                var modus = 0
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val ch = ev.changes.firstOrNull { it.id == id } ?: break
                    val pos = windowOf(ch.position)
                    tracker.addPosition(ch.uptimeMillis, pos)
                    if (!ch.pressed) {
                        if (modus == 1) {
                            ch.consume()
                            dismiss.release(tracker.calculateVelocity().y)
                        }
                        break
                    }
                    if (ev.changes.count { it.pressed } > 1) {
                        if (modus == 1) dismiss.release(0f)
                        break
                    }
                    val dy = pos.y - letzte.y
                    letzte = pos
                    when (modus) {
                        1 -> { ch.consume(); dismiss.drag(dy) }
                        0 -> {
                            val gesamt = pos - start
                            if (abs(gesamt.x) > slop || abs(gesamt.y) > slop) {
                                modus = if (swipeBelongsToPage(gesamt.x, gesamt.y, oben(), ch.isConsumed)) 1 else -1
                                if (modus == 1) { ch.consume(); dismiss.drag(gesamt.y - slop) }
                                else if (abs(gesamt.x) > abs(gesamt.y)) break // horizontal: belongs to the content
                            }
                        }
                        else -> {
                            // Only someone who touched down at the top hands the drag back to the page after a counter-drag.
                            if (dy > 0f && startOben && oben()) { modus = 1; ch.consume(); dismiss.drag(dy) }
                        }
                    }
                }
            }
        }
}
