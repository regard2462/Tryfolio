package app.tryfolio.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.tryfolio.i18n.Ausbau085Texte
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

// Wertpapierseite im Desktop-Fenster: ab 1200 dp Inhaltsbreite zwei Spalten, darunter eine. Bilder (doppelte Dichte, ohne Fenster)
// unter build/testbilder, Ablauf in breitspalten.txt. Geprueft wird nur, dass die Seite aufgebaut ist.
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
