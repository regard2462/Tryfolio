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

    private fun androidx.compose.ui.test.DesktopComposeUiTest.wertpapier(name: String) {
        val c = starteMitDepot(name)
        assertTrue("Seitenleiste", warteText(Ausbau085Texte.t("desktop.navMaerkte"), ms = 20_000))
        c.state.springeZu(app.tryfolio.data.WidgetZiel.instrument("AAPL"))
        zeit(10_000)
        foto("$name-wertpapier")
    }

    @Test
    fun breit1600() = runDesktopComposeUiTest(width = 3200, height = 2000, testTimeout = 30.minutes) { wertpapier("spalten1600") }

    @Test
    fun schmal900() = runDesktopComposeUiTest(width = 1800, height = 2000, testTimeout = 30.minutes) { wertpapier("spalten900") }
}
