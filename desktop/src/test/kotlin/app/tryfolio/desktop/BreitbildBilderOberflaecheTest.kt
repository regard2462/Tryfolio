package app.tryfolio.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.tryfolio.i18n.Ausbau085Texte
import app.tryfolio.ui.AKTIENFINDER_ROUTE
import app.tryfolio.ui.MAERKTE_ROUTE
import app.tryfolio.ui.PROFIL_ERWEITERT
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

// Bilder der Desktop-Oberflaeche im Breitbild (1280 x 800 dp und 1920 x 1080 dp, doppelte Dichte) ohne Fenster:
// Seitenleiste, Startseite und einige Bereiche. Zum Ansehen der Layouts, die Pruefung ist nur, dass die Seitenleiste da ist.
// Bilder und Ablauf (breitbild.txt) unter build/testbilder.
@OptIn(ExperimentalTestApi::class)
class BreitbildBilderOberflaecheTest : RundgangBasis("breitbild.txt") {

    private fun androidx.compose.ui.test.DesktopComposeUiTest.rundgang(name: String) {
        val c = starteMitDepot(name)
        assertTrue("Seitenleiste", warteText(Ausbau085Texte.t("desktop.navMaerkte"), ms = 20_000))
        foto("$name-01-depot")
        for ((i, route) in listOf(MAERKTE_ROUTE, AKTIENFINDER_ROUTE, "news", "copytrading", "analytics", "knowledge", PROFIL_ERWEITERT).withIndex()) {
            c.state.springeDirekt(route)
            zeit(4_000)
            foto("$name-0${i + 2}-${route.replace('-', '_')}")
        }
        c.state.springeZu(app.tryfolio.data.WidgetZiel.instrument("AAPL"))
        zeit(8_000)
        foto("$name-10-wertpapier")
    }

    @Test
    fun breit1280() = runDesktopComposeUiTest(width = 2560, height = 1600, testTimeout = 30.minutes) { rundgang("breit1280") }

    @Test
    fun breit1920() = runDesktopComposeUiTest(width = 3840, height = 2160, testTimeout = 30.minutes) { rundgang("breit1920") }
}
