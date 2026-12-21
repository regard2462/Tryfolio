package app.tryfolio.bild

import android.app.Application
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test

/*
 * Bar below the security page (InstrumentScreen, fixed action bar): FloatingPill with sell, savings plan and buy,
 * enabled and disabled. The row is rebuilt in Szenen.Leiste (same spacing and weight(1f) as in InstrumentScreen)
 * because the bar there sits in the middle of the screen with AppState. Behind the bar are stripes: a transparent button
 * would show them.
 */
class LeisteBildTest : BildTestBasis() {

    @Test
    fun leisteAktivUndAbgeschaltet() {
        aufnehmen("leiste") { Szenen.MitStreifen { Szenen.LeisteAlle() } }
    }

    // Opaque: in the left margin of a disabled button (between edge and text) the colour is the same over the height,
    // although there are stripes behind it
    @Test
    fun abgeschalteteKnoepfeSindDeckend() {
        val dichte = ApplicationProvider.getApplicationContext<Application>().resources.displayMetrics.density
        pruefen(
            inhalt = { Szenen.MitStreifen { Szenen.Leiste(mitPosition = false, aktiv = false) } },
            pruefung = { v ->
                val (px, breite, _) = knotenPixel()
                val x = (30.dp.value * dichte).toInt()
                val farben = (28..52 step 2).map { yDp -> px[(yDp * dichte).toInt() * breite + x] }
                val erste = farben.first()
                farben.forEachIndexed { i, f -> assertEquals("Knopf durchsichtig (${v.dateiTeil}, Zeile $i)", erste, f) }
            },
        )
    }
}
