package app.tryfolio.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs
import kotlin.math.max

// Swiping with nested tabs (markets: outer tabs, inside them the Reddit pages of the trends):
//  1. Direction: a gesture that runs more vertically than horizontally already in the first millimeters belongs to
//     vertical scrolling. As long as the finger is down, the horizontal pagers are locked, so a tremble or a
//     slanted movement moves neither the inner nor the outer page.
//  2. Overreach: a gesture that has moved an inner page never passes on to the outer tabs, not even
//     when the inner view reaches its edge. Only a new gesture that starts at the edge pages the outer tabs.
internal class WischRichtung {
    var senkrecht by mutableStateOf(false)
}

internal val LocalWischRichtung = staticCompositionLocalOf<WischRichtung?> { null }

// From this ratio (vertical distance to horizontal distance) a gesture counts as vertical (about 37 degrees from the horizontal)
internal const val SENKRECHT_AB = 0.75f

internal fun istSenkrecht(dx: Float, dy: Float): Boolean = abs(dy) > abs(dx) * SENKRECHT_AB

// On the outer container of the pagers: observes every gesture in the initial pass without consuming anything.
internal fun Modifier.richtungErkennen(r: WischRichtung): Modifier = pointerInput(r) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        r.senkrecht = false
        val start = down.position
        val schwelle = viewConfiguration.touchSlop * 0.5f
        var entschieden = false
        while (true) {
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            val c = ev.changes.firstOrNull { it.id == down.id }
            if (c == null || !c.pressed) break
            if (!entschieden) {
                val d = c.position - start
                if (max(abs(d.x), abs(d.y)) >= schwelle) {
                    entschieden = true
                    r.senkrecht = istSenkrecht(d.x, d.y)
                }
            }
        }
        r.senkrecht = false
    }
}

// On an inner pager: a gesture that has moved it passes no remainder (drag or fling) on to outer pagers.
@Composable
internal fun Modifier.innenPagerBegrenzen(): Modifier {
    val bewegt = remember { booleanArrayOf(false) }
    val verbindung = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (consumed.x != 0f) bewegt[0] = true
                return if (bewegt[0]) Offset(available.x, 0f) else Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
                if (bewegt[0]) Velocity(available.x, 0f) else Velocity.Zero
        }
    }
    return this.nestedScroll(verbindung).pointerInput(bewegt) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            bewegt[0] = false
        }
    }
}
