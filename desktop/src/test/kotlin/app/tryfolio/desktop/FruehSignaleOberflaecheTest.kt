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
    fun fruehSignale() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = starteMitDepot("fruehsignale")

        // Markets, tab Ausblick, down to the early signals
        kachelZeigen(S.maerkteTitel)
        tippe(S.maerkteTitel)
        assertTrue("Maerkte", warteText(S.maerkteAusblick, ms = 10_000))
        leisteZu(S.maerkteAusblick, S.maerkteBewegungen)
        tippe(S.maerkteAusblick)
        assertTrue("Ausblick", warteText(S.agTitel, ms = 60_000))
        rolleZu(S.fiTitel, anker = S.agTitel)
        assertTrue("Lager und Wirtschaftsdaten", warte(60_000) { da(S.fiName(Fruehindikatoren.ROHOEL)) })
        rolleZu(S.fiName(Fruehindikatoren.DUERRE), anker = S.agTitel)
        tippe(S.fiName(Fruehindikatoren.ROHOEL))
        zeit(1500)
        notiere("Hinweis EU-Gas ohne Zugang: " + da(S.fiOhneZugang))
        foto("80-ausblick-fruehe-signale")
        escape()

        // Crude oil: stocks with five-year range below the commodity explanation
        c.state.springeZu(WidgetZiel.instrument("CL=F"))
        assertTrue("Seite Rohoel", warteText(S.indButton, ms = 30_000))
        zeit(4000)
        rolleZu(S.fiName(Fruehindikatoren.CUSHING), anker = S.indButton)
        assertTrue("Lager", warte(60_000) { da(S.fiName(Fruehindikatoren.ROHOEL)) })
        rolleZu(S.fiName(Fruehindikatoren.DESTILLAT), anker = S.indButton)
        zeit(1500)
        foto("81-rohoel-lager")
        escape()

        // Airline: TSA airline passengers
        c.state.springeZu(WidgetZiel.instrument("DAL"))
        assertTrue("Seite Delta", warteText(S.indButton, ms = 30_000))
        zeit(6000)
        rolleZu(S.fiName(Fruehindikatoren.FLUGGAESTE), anker = S.indButton)
        val flug = warte(60_000) { da(S.fiName(Fruehindikatoren.FLUGGAESTE)) }
        notiere("Fluggaeste auf der Seite: $flug")
        zeit(1000)
        foto("82-fluglinie")
    }
}
