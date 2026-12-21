package app.tryfolio.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import app.tryfolio.engine.HeatmapZoomLage

// [0.78] Zoom and offset of a heatmap, shared by the markets heatmap and the company heatmap in the
// country sheet. Screen = area times zoom plus offset; only the position of the tiles is magnified, never the text.
@Stable
class KartenZoom {
    var zoom by mutableFloatStateOf(1f)
    var versatz by mutableStateOf(Offset.Zero)

    val vergroessert: Boolean get() = zoom > 1.01f

    fun navigateBack() { zoom = 1f; versatz = Offset.Zero }

    internal fun candleWindow() = HeatmapZoomLage.Ausschnitt(zoom, versatz.x, versatz.y)

    internal fun setTo(a: HeatmapZoomLage.Ausschnitt) { zoom = a.zoom; versatz = Offset(a.vx, a.vy) }
}

// Two fingers zoom and pan; once zoomed, one finger also pans. One finger at zoom 1
// is left alone and belongs to page scrolling, swiping and tapping. On a computer the mouse wheel zooms with Ctrl (Strg).
fun Modifier.mapZoom(z: KartenZoom, max: Float): Modifier = this
    .pointerInput(z, max) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val ev = awaitPointerEvent()
                val finger = ev.changes.count { it.pressed }
                // On release the event no longer has a pressed finger; the centre is then undefined
                val mitte = ev.calculateCentroid(useCurrent = true)
                if (HeatmapZoomLage.belongsToMap(finger, z.candleWindow()) && mitte.isSpecified) {
                    val pan = ev.calculatePan()
                    z.setTo(HeatmapZoomLage.zoomViewport(z.candleWindow(), mitte.x, mitte.y, ev.calculateZoom(), pan.x, pan.y, size.width.toFloat(), size.height.toFloat(), max))
                    ev.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } while (ev.changes.any { it.pressed })
        }
    }
    .pointerInput(z, max) {
        awaitPointerEventScope {
            while (true) {
                val ev = awaitPointerEvent()
                // Always with Ctrl; without Ctrl only while zoomed in (otherwise the wheel scrolls the page), so you can get back out with the wheel
                if (ev.type != PointerEventType.Scroll || !(ev.keyboardModifiers.isCtrlPressed || z.candleWindow().zoom > 1f)) continue
                val c = ev.changes.firstOrNull() ?: continue
                z.setTo(HeatmapZoomLage.wheelZoom(z.candleWindow(), c.position.x, c.position.y, c.scrollDelta.y, size.width.toFloat(), size.height.toFloat(), max))
                ev.changes.forEach { it.consume() }
            }
        }
    }
