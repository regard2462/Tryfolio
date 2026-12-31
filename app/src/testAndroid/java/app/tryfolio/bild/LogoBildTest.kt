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
 * Logos (InstrumentLogo) in all display modes: colour or black and white, with or without background, light and dark.
 * The images are self-drawn test logos under app/src/test/resources/bild/logos (no third-party brands), each loaded via
 * file:// so that nothing comes from the network. They reproduce the problem cases:
 *  1 schriftzug_flaeche: white lettering on its own green area
 *  2 rahmen_balken: dark green hexagon frame with a horizontal bar on white ground
 *  3 zeichen_klein_flaeche: small dark mark on a large light area
 *  4 frei_bunt: free-standing multicoloured mark on transparent ground
 *  5 frei_hell: free-standing white mark (invisible in light mode without recolouring)
 *  6 frei_dunkel: free-standing almost black mark (invisible in dark mode without recolouring)
 *  7 rahmen_mehrfarbig: dark blue frame with yellow and orange edge on white ground (in dark mode only the
 *     dark parts become light, the coloured ones stay)
 * Order of the rows in the image: colour with background, colour without background, black and white with background,
 * black and white without background. Columns as above. The image is only saved once it no longer changes,
 * because the logos are loaded and evaluated asynchronously.
 */
class LogoBildTest : BildTestBasis() {

    private val dateien = listOf("schriftzug_flaeche", "rahmen_balken", "zeichen_klein_flaeche", "frei_bunt", "frei_hell", "frei_dunkel", "rahmen_mehrfarbig")
    private val symbole = listOf("LGA", "LGB", "LGC", "LGD", "LGE", "LGF", "LGG")

    @Before
    fun startTestPlatform() {
        Plattform.init(ApplicationProvider.getApplicationContext<Application>())
    }

    // kennung: per logo its own address and its own symbol (run R or E, row 1 to 4). The logo caches (Coil, appearance, cut-out)
    // are shared throughout the test run and keyed by address and symbol: with its own keys every logo starts cold,
    // regardless of which test ran before and which row finishes first. Coil does not read the query after the file name.
    private fun addressFrom(name: String, kennung: String): String {
        val res = checkNotNull(javaClass.classLoader?.getResource("bild/logos/$name.png")) { "Testlogo fehlt: $name" }
        return File(res.toURI()).toURI().toString() + "?test=" + kennung
    }

    @Composable
    private fun Zeile(zeile: Int, farbig: Boolean, ohneHintergrund: Boolean, rund: Boolean) {
        val kennung = (if (rund) "R" else "E") + zeile
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            dateien.forEachIndexed { i, d ->
                InstrumentLogo(
                    symbole[i] + kennung, "Testfirma ${i + 1}", 44, CompanyInfo(symbole[i] + kennung, logoUrl = addressFrom(d, kennung)),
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

    // The logos are loaded asynchronously at varying resolution; the edges differ by one pixel from run to run (about 2 % of the
    // pixels). One whole wrongly rendered logo is about 2 % per logo, several logos or rows are above that.
    private val LOGO_TOLERANZ = 0.035f

    private val hellUndDunkel = listOf(Variante(Lang.DE, false, 1.0f), Variante(Lang.DE, true, 1.0f))

    @Test
    fun roundLogos() {
        capture("logos_rund", hellUndDunkel, stabil = true, toleranz = LOGO_TOLERANZ) { Raster(rund = true) }
    }

    @Test
    fun squareLogos() {
        capture("logos_eckig", hellUndDunkel, stabil = true, toleranz = LOGO_TOLERANZ) { Raster(rund = false) }
    }
}
