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

// Images of the desktop UI in widescreen (1280 x 800 dp and 1920 x 1080 dp, double density) without a window:
// sidebar, start page and a few areas. For looking at the layouts, the only check is that the sidebar is there.
// Images and sequence (breitbild.txt) under build/testbilder.
@OptIn(ExperimentalTestApi::class)
class BreitbildBilderOberflaecheTest : RundgangBasis("breitbild.txt") {

    private fun androidx.compose.ui.test.DesktopComposeUiTest.tourThroughScreens(name: String) {
        val c = launchWithPortfolio(name)
        assertTrue("Seitenleiste", awaitText(Ausbau085Texte.t("desktop.navMaerkte"), ms = 20_000))
        takeShot("$name-01-depot")
        for ((i, route) in listOf(MAERKTE_ROUTE, AKTIENFINDER_ROUTE, "news", "copytrading", "analytics", "knowledge", PROFIL_ERWEITERT).withIndex()) {
            c.state.jumpToRoute(route)
            timeOf(4_000)
            takeShot("$name-0${i + 2}-${route.replace('-', '_')}")
        }
        c.state.jumpTo(app.tryfolio.data.WidgetZiel.instrumentLink("AAPL"))
        timeOf(8_000)
        takeShot("$name-10-wertpapier")
    }

    @Test
    fun wide1280() = runDesktopComposeUiTest(width = 2560, height = 1600, testTimeout = 30.minutes) { tourThroughScreens("breit1280") }

    @Test
    fun wide1920() = runDesktopComposeUiTest(width = 3840, height = 2160, testTimeout = 30.minutes) { tourThroughScreens("breit1920") }
}
