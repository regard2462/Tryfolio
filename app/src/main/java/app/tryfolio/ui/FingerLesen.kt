package app.tryfolio.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs

// Shared gesture for charts where the finger reads off time and value. One finger shows the spot immediately,
// dragging horizontally reads along and consumes the movement, so that neither the tab pager nor the list moves with it.
// Vertical swiping releases the selection, the list then scrolls as everywhere. On release null is passed.
// onLesen: position in pixels of the area and its size.
@Composable
internal fun Modifier.fingerScrub(vararg schluessel: Any?, onLesen: (Offset?, IntSize) -> Unit): Modifier {
    val aktuell = rememberUpdatedState(onLesen)
    return pointerInput(*schluessel) {
        awaitEachGesture {
            val start = awaitFirstDown(requireUnconsumed = false)
            val slop = viewConfiguration.touchSlop * 0.6f
            aktuell.value(start.position, size)
            var horizontal: Boolean? = null
            while (true) {
                val ev = awaitPointerEvent()
                val c = ev.changes.firstOrNull { it.id == start.id } ?: break
                if (!c.pressed) break
                val d = c.position - start.position
                if (horizontal == null && (abs(d.x) > slop || abs(d.y) > slop)) horizontal = abs(d.x) >= abs(d.y)
                if (horizontal == false) break
                if (horizontal == true) c.consume()
                aktuell.value(c.position, size)
            }
            aktuell.value(null, size)
        }
    }
}
