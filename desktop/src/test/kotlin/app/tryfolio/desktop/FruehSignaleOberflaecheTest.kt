package app.tryfolio.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.tryfolio.data.WidgetZiel
import app.tryfolio.engine.Fruehindikatoren
import app.tryfolio.i18n.S
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

// Early signals without a window (5.92): section in the tab „Ausblick“ of the markets, the stocks on the page of crude oil
// (WTI) and the signal on the page of an airline. Real data from the network; images and sequence (fruehsignale.txt)
// under build/testbilder.
@OptIn(ExperimentalTestApi::class)
class FruehSignaleOberflaecheTest : RundgangBasis("fruehsignale.txt") {

    @Test
    fun earlySignals() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = launchWithPortfolio("fruehsignale")

        // Markets, tab Ausblick, down to the early signals
        showTile(S.maerkteTitel)
        tapText(S.maerkteTitel)
        assertTrue("Maerkte", awaitText(S.maerkteAusblick, ms = 10_000))
        closeBar(S.maerkteAusblick, S.maerkteBewegungen)
        tapText(S.maerkteAusblick)
        assertTrue("Ausblick", awaitText(S.agTitel, ms = 60_000))
        scrollToNode(S.fiTitel, anker = S.agTitel)
        assertTrue("Lager und Wirtschaftsdaten", sleepMillis(60_000) { da(S.fiName(Fruehindikatoren.ROHOEL)) })
        scrollToNode(S.fiName(Fruehindikatoren.DUERRE), anker = S.agTitel)
        tapText(S.fiName(Fruehindikatoren.ROHOEL))
        timeOf(1500)
        jotDown("Hinweis EU-Gas ohne Zugang: " + da(S.fiOhneZugang))
        takeShot("80-ausblick-fruehe-signale")
        escape()

        // Crude oil: stocks with five-year range below the commodity explanation
        c.state.jumpTo(WidgetZiel.instrumentLink("CL=F"))
        assertTrue("Seite Rohoel", awaitText(S.indButton, ms = 30_000))
        timeOf(4000)
        scrollToNode(S.fiName(Fruehindikatoren.CUSHING), anker = S.indButton)
        assertTrue("Lager", sleepMillis(60_000) { da(S.fiName(Fruehindikatoren.ROHOEL)) })
        scrollToNode(S.fiName(Fruehindikatoren.DESTILLAT), anker = S.indButton)
        timeOf(1500)
        takeShot("81-rohoel-lager")
        escape()

        // Airline: TSA airline passengers
        c.state.jumpTo(WidgetZiel.instrumentLink("DAL"))
        assertTrue("Seite Delta", awaitText(S.indButton, ms = 30_000))
        timeOf(6000)
        scrollToNode(S.fiName(Fruehindikatoren.FLUGGAESTE), anker = S.indButton)
        val flug = sleepMillis(60_000) { da(S.fiName(Fruehindikatoren.FLUGGAESTE)) }
        jotDown("Fluggaeste auf der Seite: $flug")
        timeOf(1000)
        takeShot("82-fluglinie")
    }
}
