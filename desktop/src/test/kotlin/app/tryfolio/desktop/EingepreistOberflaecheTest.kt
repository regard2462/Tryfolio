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
    fun imPreis() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = starteMitDepot("eingepreist")

        // Crude oil: stocks with „Im Preis?“, the first row expanded
        c.state.springeZu(WidgetZiel.instrument("CL=F"))
        assertTrue("Seite Rohoel", warteText(S.indButton, ms = 30_000))
        zeit(4000)
        rolleZu(S.fiName(Fruehindikatoren.CUSHING), anker = S.indButton)
        assertTrue("Lager", warte(60_000) { da(S.fiName(Fruehindikatoren.ROHOEL)) })
        val imPreis = warte(120_000) { da(S.epTitel) }
        notiere("Im Preis auf der Seite von Rohoel: $imPreis")
        if (imPreis) {
            tippe(S.epTitel)
            zeit(1500)
            // Review (5.92): track record below the trend, expanded the periods
            notiere("Rueckblick: ohne Vorteil " + da(S.trOhneVorteil) + ", belegt " + da("Früher:", teil = true) + ", Einzelheiten " + da(S.trDetailTitel) +
                ", Vorschlag " + da("Übungsidee", teil = true))
        }
        rolleZu(S.fiName(Fruehindikatoren.ROHOEL), anker = S.indButton)
        zeit(1000)
        foto("90-rohoel-im-preis")
        escape()

        // Outlook of the markets: stocks and economic data with „Im Preis?“
        kachelZeigen(S.maerkteTitel)
        tippe(S.maerkteTitel)
        assertTrue("Maerkte", warteText(S.maerkteAusblick, ms = 10_000))
        leisteZu(S.maerkteAusblick, S.maerkteBewegungen)
        tippe(S.maerkteAusblick)
        assertTrue("Ausblick", warteText(S.agTitel, ms = 60_000))
        rolleZu(S.fiTitel, anker = S.agTitel)
        assertTrue("Lager und Wirtschaftsdaten", warte(60_000) { da(S.fiName(Fruehindikatoren.ROHOEL)) })
        notiere("Im Preis im Ausblick: " + warte(120_000) { da(S.epKeine) || da(S.epTitel) })
        rolleZu(S.fiName(Fruehindikatoren.ERSTANTRAEGE), anker = S.agTitel)
        zeit(1500)
        foto("91-ausblick-im-preis")
    }
}
