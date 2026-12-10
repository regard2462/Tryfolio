package app.tryfolio.bild

import android.app.Application
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test

/*
 * Leiste unter der Wertpapierseite (InstrumentScreen, feste Aktionsleiste): FloatingPill mit Verkaufen, Sparplan und Kaufen,
 * aktiv und abgeschaltet. Die Zeile ist in Szenen.Leiste nachgebaut (gleiche Abstaende und weight(1f) wie in InstrumentScreen),
 * weil die Leiste dort mitten im Bildschirm mit AppState steht. Hinter der Leiste liegen Streifen: Ein durchsichtiger Knopf
 * wuerde sie zeigen.
 */
class LeisteBildTest : BildTestBasis() {

    @Test
    fun leisteAktivUndAbgeschaltet() {
        aufnehmen("leiste") { Szenen.MitStreifen { Szenen.LeisteAlle() } }
    }

    // Deckend: im linken Rand eines abgeschalteten Knopfes (zwischen Kante und Schrift) ist die Farbe ueber die Hoehe
    // gleich, obwohl dahinter Streifen liegen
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
