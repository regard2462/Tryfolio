package app.tryfolio.desktop

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.tryfolio.data.WidgetZiel
import app.tryfolio.i18n.S
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

// Upper part of the security page without a window (5.92): bell and note in the header row, chart without chips below it,
// price range as a row, position with holding period, all ten indicators with hit record, leveraged products as a card and
// the extended chart with introduction. Real prices from Yahoo; images and sequence (wertpapierkopf.txt) under
// build/testbilder.
@OptIn(ExperimentalTestApi::class)
class WertpapierKopfOberflaecheTest : RundgangBasis("wertpapierkopf.txt") {

    // Scrolls the list with the anchor on by px pixels.
    private fun DesktopComposeUiTest.roleOf(px: Float, anker: String) {
        val liste = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasText(anker)))
            .fetchSemanticsNodes().last().id
        onAllNodes(SemanticsMatcher("Liste") { it.id == liste })[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, px) }
        timeOf(800)
    }

    @Test
    fun securityHeader() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = launchWithPortfolio("wertpapierkopf")
        c.state.setStockNote("AAPL", "Gekauft wegen der Dienste, nicht wegen der Geräte.")
        c.state.jumpTo(WidgetZiel.instrumentLink("AAPL"))
        assertTrue("Seite", awaitText(S.sell, ms = 30_000))
        timeOf(12_000)
        // Header row: note filled, bell empty; no more chips below the chart
        assertTrue("Notiz-Symbol", onAllNodesWithContentDescription(S.notiz).fetchSemanticsNodes().isNotEmpty())
        assertTrue("Glocke", onAllNodesWithContentDescription(S.bwPreisalarm).fetchSemanticsNodes().isNotEmpty())
        assertTrue("keine Chips", !da(S.bwPreisalarm))
        assertTrue("Haltedauer", da(S.p1SeitKauf))
        assertTrue("Sparplan bei der Position", da(S.savingsPlan))
        jotDown("Kursspanne als Zeile: " + da("In 30 Tagen", teil = true))
        takeShot("40-kopf-position")

        // All ten indicators: switch on three, wait for the record (since 0.76 the signals box pushes the chart down)
        roleOf(600f, S.indButton)
        tapText("1J")
        timeOf(4000)
        tapText(S.indButton)
        tapText(S.indName("sma200"))
        tapText(S.indName("rsi"))
        tapText(S.indName("macd"))
        // Since 0.84 the hit record only appears after tapping the indicator's row (below the chips, so the last match)
        assertTrue("Zeile RSI", sleepMillis(40_000) { onAllNodesWithText(S.indName("rsi")).fetchSemanticsNodes().size > 1 })
        onAllNodesWithText(S.indName("rsi")).let { it[it.fetchSemanticsNodes().size - 1].performClick() }
        timeOf(600)
        assertTrue("Bilanz", sleepMillis(40_000) { da("Aussagekraft hier", teil = true) || da(S.p1BilanzWenig) })
        timeOf(1500)
        takeShot("41-indikatoren-chart")
        roleOf(700f, S.indButton)
        takeShot("41-indikatoren-bilanz")

        // Description: arrow at the end of the shortened text instead of at the heading
        scrollToNode(S.information, anker = S.indButton)
        takeShot("44-informationen")

        // Derivatives: Long/Short bars, without option data the pills as fallback
        scrollToNode(S.derivatives, anker = S.indButton)
        assertTrue("Derivate", da(S.long))
        jotDown("Emittent sichtbar: " + da(S.issuer))
        takeShot("42-hebelprodukte")
    }

    @Test
    fun expandedChart() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = launchWithPortfolio("profichart")
        c.state.jumpTo(WidgetZiel.instrumentLink("AAPL"))
        assertTrue("Seite", awaitText(S.sell, ms = 30_000))
        timeOf(6000)
        roleOf(600f, S.indButton)
        tapText(S.chartProfi)
        assertTrue("Erweiterter Chart", awaitText(S.pcDarstellung, ms = 20_000))
        timeOf(8000)
        assertTrue("Gruppen", da(S.pcEinblenden) && da(S.pcZeichnen))
        takeShot("43-erweiterter-chart")
    }
}
