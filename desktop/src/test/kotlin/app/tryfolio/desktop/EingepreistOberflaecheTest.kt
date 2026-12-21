package app.tryfolio.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.tryfolio.data.WidgetZiel
import app.tryfolio.engine.Fruehindikatoren
import app.tryfolio.i18n.S
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

// „Im Preis?“ without a window (5.92): the row below the stocks on the page of crude oil (WTI), expanded with the
// futures curve, and the rows in the section „Fruehe Signale“ (early signals) of the outlook. Real data from the network; images and sequence
// (eingepreist.txt) under build/testbilder.
@OptIn(ExperimentalTestApi::class)
class EingepreistOberflaecheTest : RundgangBasis("eingepreist.txt") {

    @Test
    fun pricedInSignals() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = launchWithPortfolio("eingepreist")

        // Crude oil: stocks with „Im Preis?“, the first row expanded
        c.state.jumpTo(WidgetZiel.instrumentLink("CL=F"))
        assertTrue("Seite Rohoel", awaitText(S.indButton, ms = 30_000))
        timeOf(4000)
        scrollToNode(S.fiName(Fruehindikatoren.CUSHING), anker = S.indButton)
        assertTrue("Lager", sleepMillis(60_000) { da(S.fiName(Fruehindikatoren.ROHOEL)) })
        val imPreis = sleepMillis(120_000) { da(S.epTitel) }
        jotDown("Im Preis auf der Seite von Rohoel: $imPreis")
        if (imPreis) {
            tapText(S.epTitel)
            timeOf(1500)
            // Review (5.92): track record below the trend, expanded the periods
            jotDown("Rueckblick: ohne Vorteil " + da(S.trOhneVorteil) + ", belegt " + da("Früher:", teil = true) + ", Einzelheiten " + da(S.trDetailTitel) +
                ", Vorschlag " + da("Übungsidee", teil = true))
        }
        scrollToNode(S.fiName(Fruehindikatoren.ROHOEL), anker = S.indButton)
        timeOf(1000)
        takeShot("90-rohoel-im-preis")
        escape()

        // Outlook of the markets: stocks and economic data with „Im Preis?“
        showTile(S.maerkteTitel)
        tapText(S.maerkteTitel)
        assertTrue("Maerkte", awaitText(S.maerkteAusblick, ms = 10_000))
        closeBar(S.maerkteAusblick, S.maerkteBewegungen)
        tapText(S.maerkteAusblick)
        assertTrue("Ausblick", awaitText(S.agTitel, ms = 60_000))
        scrollToNode(S.fiTitel, anker = S.agTitel)
        assertTrue("Lager und Wirtschaftsdaten", sleepMillis(60_000) { da(S.fiName(Fruehindikatoren.ROHOEL)) })
        jotDown("Im Preis im Ausblick: " + sleepMillis(120_000) { da(S.epKeine) || da(S.epTitel) })
        scrollToNode(S.fiName(Fruehindikatoren.ERSTANTRAEGE), anker = S.agTitel)
        timeOf(1500)
        takeShot("91-ausblick-im-preis")
    }
}
