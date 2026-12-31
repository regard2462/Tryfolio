package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned

// [Globus Gesten 0.73] Areas on which a downward swipe never closes its own page (globe, zoomed
// heatmap): dragging there only moves the content. An area belongs to the page in the page stack on which it lies,
// and only applies to that page's swipe. Pages lying above can be swiped away there as everywhere.
internal object WischSperre {
    class Flaeche internal constructor(val seite: Any?, val aktiv: () -> Boolean, val rechteck: () -> Rect?)

    private val flaechen = ArrayList<Flaeche>()

    fun signIn(seite: Any?, aktiv: () -> Boolean, rechteck: () -> Rect?): Flaeche =
        Flaeche(seite, aktiv, rechteck).also { flaechen += it }

    fun unregister(f: Flaeche) { flaechen.remove(f) }

    // pos in window coordinates, seite: the page whose swipe is currently being checked
    fun containsAny(pos: Offset, seite: Any?): Boolean {
        for (f in flaechen) {
            if (f.seite !== seite || !f.aktiv()) continue
            val r = f.rechteck() ?: continue
            if (pos.x >= r.left && pos.x <= r.right && pos.y >= r.top && pos.y <= r.bottom) return true
        }
        return false
    }
}

// aktiv: whether the lock currently applies (heatmap: only when zoomed in). The page comes from LocalSeite.
@Composable
internal fun Modifier.swipeLock(aktiv: () -> Boolean = { true }): Modifier {
    val seite = LocalSeite.current
    val lage = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val jetzt by rememberUpdatedState(aktiv)
    DisposableEffect(lage, seite) {
        val f = WischSperre.signIn(seite, { jetzt() }) {
            val c = lage[0]?.takeIf { it.isAttached }
            c?.let { Rect(it.localToWindow(Offset.Zero), androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())) }
        }
        onDispose { WischSperre.unregister(f) }
    }
    return this.onGloballyPositioned { lage[0] = it }
}
