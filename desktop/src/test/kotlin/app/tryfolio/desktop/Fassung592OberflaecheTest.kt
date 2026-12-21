package app.tryfolio.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.tryfolio.i18n.S
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

// Version 5.92 without a window: government with pictures and the President's wealth, page of a member of parliament with
// party, committees and PDFs, ranking with tabs, filter of the insider list and conspicuous bets of successful
// Polymarket traders. Real data from the network; images and sequence (fassung592.txt) under build/testbilder.
@OptIn(ExperimentalTestApi::class)
class Fassung592OberflaecheTest : RundgangBasis("fassung592.txt") {

    // Tile directly or behind „Mehr“ (more).
    private fun androidx.compose.ui.test.DesktopComposeUiTest.tileFor(titel: String) {
        val direkt = da(titel)
        val kachel = if (direkt) titel else S.more
        scrollToNode(kachel, S.investments)
        showTile(kachel)
        if (!direkt) { tapText(S.more); assertTrue(titel, awaitText(titel, ms = 5_000)) }
        tapText(titel)
        timeOf(2000)
    }

    @Test
    fun copyTradingAndBets() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = launchWithPortfolio("fassung592")
        tileFor(S.copyTitle)
        assertTrue("Copytrading", awaitText(S.copyLatestTrades, ms = 60_000))

        // Government: President with wealth, further members with picture
        tapText(S.copyGovernment)
        sleepMillis(90_000) { da("Scott Bessent") }
        timeOf(5000)
        jotDown("Vermoegen in der Liste: " + da(S.rgWealth("").trim(), teil = true))
        takeShot("p5-1-regierung")
        scrollToNode("Scott Bessent", S.copyGovernment)
        timeOf(3000)
        takeShot("p5-1b-regierung-unten")

        // Members of parliament: party, state, committees, filings as PDF
        tapText(S.copyCongress)
        timeOf(1500)
        onAllNodes(hasSetTextAction())[0].performTextInput("Gottheimer")
        timeOf(1500)
        if (sleepMillis(30_000) { da("Josh Gottheimer") }) {
            tapText("Josh Gottheimer")
            sleepMillis(60_000) { da(S.copyMostTraded) }
            timeOf(4000)
            jotDown("Partei und Ausschuesse: " + da(S.ausschuesse) + " " + da("Demokraten", teil = true))
            takeShot("p5-2-gottheimer")
            scrollToNode(S.copyAllTrades, "Josh Gottheimer")
            timeOf(1500)
            jotDown("PDF-Link: " + da(S.pdfKurz))
            takeShot("p5-2b-gottheimer-meldungen")
            escape()
        }
        onAllNodes(hasSetTextAction())[0].performTextClearance()
        timeOf(1000)

        // Ranking: tabs, saved state
        scrollToNode(S.rgTitel, S.copyLatestTrades)
        tapText(S.rgTitel)
        val fertig = sleepMillis(600_000) { da(" Pkt.", teil = true) }
        jotDown("Rangliste gerechnet: $fertig")
        timeOf(3000)
        takeShot("p5-3-rangliste")
        tapText(S.rgOrder("VERMOEGEN"))
        timeOf(2500)
        takeShot("p5-3b-rangliste-vermoegen")
        escape()

        // Insider: filter sheet
        tapText(S.copyExecutives)
        if (sleepMillis(60_000) { da(S.filterTitle) }) {
            tapText(S.filterTitle)
            timeOf(1500)
            takeShot("p5-4-insider-filter")
            escape()
        }
        escape()

        // Prediction markets: conspicuous bets of successful traders
        tileFor(S.pmTitle)
        tapText(S.pmGross)
        timeOf(1500)
        tapText(S.pmProfis)
        val profis = sleepMillis(240_000) { !da(S.pmProfisLaedt) }
        jotDown("Profis geladen: $profis, keine: " + da(S.pmProfisKeine))
        timeOf(4000)
        takeShot("p5-5-profis")
        tapText(S.pmGrossGroesste)
        sleepMillis(60_000) { !da(S.pmLoading) }
        timeOf(3000)
        takeShot("p5-5b-grosse-wetten")
        jotDown("fertig")
        c.endIt()
    }
}
