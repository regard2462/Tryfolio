package app.tryfolio.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.tryfolio.i18n.Ausbau085Texte
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

// Security page in the desktop window: from a content width of 1200 dp two columns, below that one. Images (double density, without a window)
// under build/testbilder, sequence in breitspalten.txt. Only checked that the page is built.
@OptIn(ExperimentalTestApi::class)
class BreitSpaltenOberflaecheTest : RundgangBasis("breitspalten.txt") {

    private fun androidx.compose.ui.test.DesktopComposeUiTest.securityIdentity(name: String) {
        val c = launchWithPortfolio(name)
        assertTrue("Seitenleiste", awaitText(Ausbau085Texte.t("desktop.navMaerkte"), ms = 20_000))
        c.state.jumpTo(app.tryfolio.data.WidgetZiel.instrumentLink("AAPL"))
        timeOf(10_000)
        takeShot("$name-wertpapier")
    }

    @Test
    fun wide1600() = runDesktopComposeUiTest(width = 3200, height = 2000, testTimeout = 30.minutes) { securityIdentity("spalten1600") }

    @Test
    fun narrow900() = runDesktopComposeUiTest(width = 1800, height = 2000, testTimeout = 30.minutes) { securityIdentity("spalten900") }
}
