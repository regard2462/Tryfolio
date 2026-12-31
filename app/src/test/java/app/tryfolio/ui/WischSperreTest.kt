package app.tryfolio.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// The swipe lock applies only to the page the area is on, and only while it is active.
class WischSperreTest {
    private val angemeldet = ArrayList<WischSperre.Flaeche>()
    private val seiteA = Any()
    private val seiteB = Any()
    private val flaeche = Rect(0f, 200f, 400f, 600f)

    private fun reportIt(seite: Any?, aktiv: () -> Boolean = { true }, rechteck: Rect? = flaeche) =
        WischSperre.signIn(seite, aktiv) { rechteck }.also { angemeldet += it }

    @After
    fun cleanUp() { angemeldet.forEach { WischSperre.unregister(it) } }

    @Test
    fun blocksOnlyInsideTheArea() {
        reportIt(seiteA)
        assertTrue(WischSperre.containsAny(Offset(100f, 300f), seiteA))
        assertFalse(WischSperre.containsAny(Offset(100f, 100f), seiteA))
        assertFalse(WischSperre.containsAny(Offset(100f, 700f), seiteA))
    }

    @Test
    fun pageAboveIsNotBlocked() {
        // Globe on page A (markets), page B (stock) lies above it: B's swipe works there as everywhere
        reportIt(seiteA)
        assertFalse(WischSperre.containsAny(Offset(100f, 300f), seiteB))
    }

    @Test
    fun inactiveAreaDoesNotBlock() {
        // Heatmap not zoomed
        var gezoomt = false
        reportIt(seiteA, { gezoomt })
        assertFalse(WischSperre.containsAny(Offset(100f, 300f), seiteA))
        gezoomt = true
        assertTrue(WischSperre.containsAny(Offset(100f, 300f), seiteA))
    }

    @Test
    fun removedOrInvisibleAreaDoesNotBlock() {
        val f = reportIt(seiteA)
        WischSperre.unregister(f)
        assertFalse(WischSperre.containsAny(Offset(100f, 300f), seiteA))
        reportIt(seiteA, rechteck = null)
        assertFalse(WischSperre.containsAny(Offset(100f, 300f), seiteA))
    }

    @Test
    fun withoutStackAllBelongsToSamePage() {
        reportIt(null)
        assertTrue(WischSperre.containsAny(Offset(100f, 300f), null))
    }
}
