package app.tryfolio.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Density
import app.tryfolio.data.Lang
import app.tryfolio.data.WidgetZiel
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.plattform.Plattform
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.time.Duration.Companion.minutes

// Analysis on the security page without a window (5.92): valuation and metrics with three traffic lights, opportunities and risks with
// analysts and sentiment, the analysts sheet with hit record, events and news. Real prices and verdicts from
// Yahoo; images and sequence (wertpapieranalyse.txt) under build/testbilder.
@OptIn(ExperimentalTestApi::class)
class WertpapierAnalyseOberflaecheTest : RundgangBasis("wertpapieranalyse.txt") {

    private fun DesktopComposeUiTest.starte(): DesktopContainer {
        mainClock.autoAdvance = false
        val ordner = File(System.getProperty("tryfolio.daten") ?: "build/testdaten", "wertpapieranalyse-" + System.currentTimeMillis())
        Plattform.init(ordner)
        val c = DesktopContainer(ordner)
        I18n.lang = Lang.DE
        setContent { CompositionLocalProvider(LocalDensity provides Density(2f)) { DesktopApp(c) } }
        runBlocking { c.settings.update { it.copy(onboarded = true, guidePending = false, ok13107 = true, quellenZustimmung = zustimmungAlle(), quellenHinweisGesehen = true, ownerName = "Alex", language = Lang.DE, languageAuto = false) } }
        c.state.reset(10_000.0, announce = false)
        c.state.start()
        c.state.resume()
        assertTrue("Depot", warteText(S.investments, ms = 30_000))
        zeit(1500)
        return c
    }

    @Test
    fun analyse() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = starte()
        c.state.springeZu(WidgetZiel.instrument("AAPL"))
        assertTrue("Seite", warteText(S.buy, ms = 30_000))
        // Profile, annual financial statements, sector P/E and options come from the network
        zeit(15_000)
        rolleZu(S.bkTitel, anker = S.information)
        assertTrue("Bewertung und Kennzahlen", warteText(S.bkTitel, ms = 10_000))
        assertTrue("Bilanzampel", warteText(S.balance, teil = true, ms = 20_000))
        foto("p2-1-bewertung")
        notiere("Bewertungszeile: ${da("Bewertung (", teil = true)}, Wachstum: ${da(S.bkWachstum + " (", teil = true)}")

        // Valuation in the sheet
        // Since 0.81 the row titles carry the period: „Bewertung (letzte 12 Monate)“ (valuation, last 12 months)
        tippe("Bewertung (", teil = true)
        assertTrue("Blatt Bewertung", warteText(S.bkFairSelbst, ms = 10_000))
        foto("p2-1b-bewertung-blatt")
        escape()

        // All metrics in groups
        rolleZu(S.bwAlleKennzahlen, anker = S.bkTitel)
        tippe(S.bwAlleKennzahlen)
        assertTrue("Blatt mit allen Kennzahlen", warteText(S.bkGruppe("RENTABILITAET"), ms = 10_000))
        foto("p2-5-alle-kennzahlen")
        escape()

        rolleZu(S.bwFuerUndWider, anker = S.bkTitel)
        assertTrue("Chancen und Risiken", warteText(S.bwFuerUndWider, ms = 10_000))
        zeit(3000)
        foto("p2-2-chancen")

        // Analysts in the sheet: distribution, adjusted assessment, firms
        // Tap at the top of the card, the middle would be the price target (currency switch)
        onAllNodesWithText(S.analysts)[0].performTouchInput { click(Offset(120f, 40f)) }
        zeit(1000)
        assertTrue("Analysten geladen", warteText(S.anVerteilung, ms = 60_000))
        warteText(S.anBereinigt, ms = 60_000)
        foto("p2-3-analysten")
        rolleZu(S.anHaeuser, anker = S.anVerteilung)
        foto("p2-3b-analysten-haeuser")
        escape()

        rolleZu(S.news, anker = S.bwFuerUndWider)
        foto("p2-4-ereignisse-news")

        // How far it can fall
        rolleZu(S.rrTitel, anker = S.news)
        tippe(S.rrTitel)
        warteText(S.rrErholung, ms = 30_000)
        foto("p2-6-wie-tief")
    }
}
