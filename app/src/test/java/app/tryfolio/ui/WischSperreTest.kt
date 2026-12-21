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

    private fun melden(seite: Any?, aktiv: () -> Boolean = { true }, rechteck: Rect? = flaeche) =
        WischSperre.anmelden(seite, aktiv) { rechteck }.also { angemeldet += it }

    @After
    fun aufraeumen() { angemeldet.forEach { WischSperre.abmelden(it) } }

    @Test
    fun sperrtNurInnerhalbDerFlaeche() {
        melden(seiteA)
        assertTrue(WischSperre.enthaelt(Offset(100f, 300f), seiteA))
        assertFalse(WischSperre.enthaelt(Offset(100f, 100f), seiteA))
        assertFalse(WischSperre.enthaelt(Offset(100f, 700f), seiteA))
    }

    @Test
    fun seiteDarueberIstNichtGesperrt() {
        // Globe on page A (markets), page B (stock) lies above it: B's swipe works there as everywhere
        melden(seiteA)
        assertFalse(WischSperre.enthaelt(Offset(100f, 300f), seiteB))
    }

    @Test
    fun inaktiveFlaecheSperrtNicht() {
        // Heatmap not zoomed
        var gezoomt = false
        melden(seiteA, { gezoomt })
        assertFalse(WischSperre.enthaelt(Offset(100f, 300f), seiteA))
        gezoomt = true
        assertTrue(WischSperre.enthaelt(Offset(100f, 300f), seiteA))
    }

    @Test
    fun abgemeldeteOderUnsichtbareFlaecheSperrtNicht() {
        val f = melden(seiteA)
        WischSperre.abmelden(f)
        assertFalse(WischSperre.enthaelt(Offset(100f, 300f), seiteA))
        melden(seiteA, rechteck = null)
        assertFalse(WischSperre.enthaelt(Offset(100f, 300f), seiteA))
    }

    @Test
    fun ohneStapelGehoertAllesDerselbenSeite() {
        melden(null)
        assertTrue(WischSperre.enthaelt(Offset(100f, 300f), null))
    }
}
