package app.tryfolio.bild

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.tryfolio.data.CompanyInfo
import app.tryfolio.data.Lang
import app.tryfolio.plattform.Plattform
import app.tryfolio.ui.InstrumentLogo
import org.junit.Before
import org.junit.Test
import java.io.File

/*
 * Logos (InstrumentLogo) in allen Darstellungsarten: farbig oder schwarz-weiss, mit oder ohne Hintergrund, hell und dunkel.
 * Die Bilder sind selbst gezeichnete Testlogos unter app/src/test/resources/bild/logos (keine fremden Marken), jedes ueber
 * file:// geladen, damit nichts aus dem Netz kommt. Sie stellen die Problemfaelle nach:
 *  1 schriftzug_flaeche: weisser Schriftzug auf eigener gruener Flaeche
 *  2 rahmen_balken: dunkelgruener Sechseckrahmen mit waagerechtem Balken auf weissem Grund
 *  3 zeichen_klein_flaeche: kleines dunkles Zeichen auf grosser heller Flaeche
 *  4 frei_bunt: freistehendes buntes Zeichen auf durchsichtigem Grund
 *  5 frei_hell: freistehendes weisses Zeichen (im hellen Modus ohne Umfaerben unsichtbar)
 *  6 frei_dunkel: freistehendes fast schwarzes Zeichen (im dunklen Modus ohne Umfaerben unsichtbar)
 *  7 rahmen_mehrfarbig: dunkelblauer Rahmen mit gelber und oranger Kante auf weissem Grund (im dunklen Modus werden nur die
 *     dunklen Teile hell, die bunten bleiben)
 * Reihenfolge der Zeilen im Bild: farbig mit Hintergrund, farbig ohne Hintergrund, schwarz-weiss mit Hintergrund,
 * schwarz-weiss ohne Hintergrund. Spalten wie oben. Das Bild wird erst gespeichert, wenn es sich nicht mehr aendert,
 * weil die Logos asynchron geladen und ausgewertet werden.
 */
class LogoBildTest : BildTestBasis() {

    private val dateien = listOf("schriftzug_flaeche", "rahmen_balken", "zeichen_klein_flaeche", "frei_bunt", "frei_hell", "frei_dunkel", "rahmen_mehrfarbig")
    private val symbole = listOf("LGA", "LGB", "LGC", "LGD", "LGE", "LGF", "LGG")

    @Before
    fun plattformStarten() {
        Plattform.init(ApplicationProvider.getApplicationContext<Application>())
    }

    // kennung: je Logo eine eigene Adresse und ein eigenes Symbol (Ausfuehrung R oder E, Zeile 1 bis 4). Die Zwischenspeicher der Logos (Coil, Darstellung, Freistellen)
    // sind im ganzen Testlauf gemeinsam und nach Adresse und Symbol geordnet: Mit eigenen Schluesseln faengt jedes Logo kalt an,
    // unabhaengig davon, welcher Test vorher lief und welche Zeile zuerst fertig wird. Die Abfrage hinter dem Dateinamen liest Coil nicht mit.
    private fun adresse(name: String, kennung: String): String {
        val res = checkNotNull(javaClass.classLoader?.getResource("bild/logos/$name.png")) { "Testlogo fehlt: $name" }
        return File(res.toURI()).toURI().toString() + "?test=" + kennung
    }

    @Composable
    private fun Zeile(zeile: Int, farbig: Boolean, ohneHintergrund: Boolean, rund: Boolean) {
        val kennung = (if (rund) "R" else "E") + zeile
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            dateien.forEachIndexed { i, d ->
                InstrumentLogo(
                    symbole[i] + kennung, "Testfirma ${i + 1}", 44, CompanyInfo(symbole[i] + kennung, logoUrl = adresse(d, kennung)),
                    farbig = farbig, rund = rund, ohneHintergrund = ohneHintergrund,
                )
            }
        }
    }

    @Composable
    private fun Raster(rund: Boolean) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Zeile(1, farbig = true, ohneHintergrund = false, rund = rund)
            Zeile(2, farbig = true, ohneHintergrund = true, rund = rund)
            Zeile(3, farbig = false, ohneHintergrund = false, rund = rund)
            Zeile(4, farbig = false, ohneHintergrund = true, rund = rund)
        }
    }

    // Die Logos werden asynchron in wechselnder Aufloesung geladen; die Kanten weichen je Lauf um ein Pixel ab (etwa 2 % der
    // Pixel). Ein ganzes falsch dargestelltes Logo sind etwa 2 % je Logo, mehrere Logos oder Zeilen liegen darueber.
    private val LOGO_TOLERANZ = 0.035f

    private val hellUndDunkel = listOf(Variante(Lang.DE, false, 1.0f), Variante(Lang.DE, true, 1.0f))

    @Test
    fun logosRund() {
        aufnehmen("logos_rund", hellUndDunkel, stabil = true, toleranz = LOGO_TOLERANZ) { Raster(rund = true) }
    }

    @Test
    fun logosEckig() {
        aufnehmen("logos_eckig", hellUndDunkel, stabil = true, toleranz = LOGO_TOLERANZ) { Raster(rund = false) }
    }
}
