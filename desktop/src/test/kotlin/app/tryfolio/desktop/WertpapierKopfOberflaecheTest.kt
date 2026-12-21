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
    private fun DesktopComposeUiTest.rolle(px: Float, anker: String) {
        val liste = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasText(anker)))
            .fetchSemanticsNodes().last().id
        onAllNodes(SemanticsMatcher("Liste") { it.id == liste })[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, px) }
        zeit(800)
    }

    @Test
    fun wertpapierKopf() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = starteMitDepot("wertpapierkopf")
        c.state.notizSetzen("AAPL", "Gekauft wegen der Dienste, nicht wegen der Geräte.")
        c.state.springeZu(WidgetZiel.instrument("AAPL"))
        assertTrue("Seite", warteText(S.sell, ms = 30_000))
        zeit(12_000)
        // Header row: note filled, bell empty; no more chips below the chart
        assertTrue("Notiz-Symbol", onAllNodesWithContentDescription(S.notiz).fetchSemanticsNodes().isNotEmpty())
        assertTrue("Glocke", onAllNodesWithContentDescription(S.bwPreisalarm).fetchSemanticsNodes().isNotEmpty())
        assertTrue("keine Chips", !da(S.bwPreisalarm))
        assertTrue("Haltedauer", da(S.p1SeitKauf))
        assertTrue("Sparplan bei der Position", da(S.savingsPlan))
        notiere("Kursspanne als Zeile: " + da("In 30 Tagen", teil = true))
        foto("40-kopf-position")

        // All ten indicators: switch on three, wait for the record (since 0.76 the signals box pushes the chart down)
        rolle(600f, S.indButton)
        tippe("1J")
        zeit(4000)
        tippe(S.indButton)
        tippe(S.indName("sma200"))
        tippe(S.indName("rsi"))
        tippe(S.indName("macd"))
        // Since 0.84 the hit record only appears after tapping the indicator's row (below the chips, so the last match)
        assertTrue("Zeile RSI", warte(40_000) { onAllNodesWithText(S.indName("rsi")).fetchSemanticsNodes().size > 1 })
        onAllNodesWithText(S.indName("rsi")).let { it[it.fetchSemanticsNodes().size - 1].performClick() }
        zeit(600)
        assertTrue("Bilanz", warte(40_000) { da("Aussagekraft hier", teil = true) || da(S.p1BilanzWenig) })
        zeit(1500)
        foto("41-indikatoren-chart")
        rolle(700f, S.indButton)
        foto("41-indikatoren-bilanz")

        // Description: arrow at the end of the shortened text instead of at the heading
        rolleZu(S.information, anker = S.indButton)
        foto("44-informationen")

        // Derivatives: Long/Short bars, without option data the pills as fallback
        rolleZu(S.derivatives, anker = S.indButton)
        assertTrue("Derivate", da(S.long))
        notiere("Emittent sichtbar: " + da(S.issuer))
        foto("42-hebelprodukte")
    }

    @Test
    fun erweiterterChart() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = starteMitDepot("profichart")
        c.state.springeZu(WidgetZiel.instrument("AAPL"))
        assertTrue("Seite", warteText(S.sell, ms = 30_000))
        zeit(6000)
        rolle(600f, S.indButton)
        tippe(S.chartProfi)
        assertTrue("Erweiterter Chart", warteText(S.pcDarstellung, ms = 20_000))
        zeit(8000)
        assertTrue("Gruppen", da(S.pcEinblenden) && da(S.pcZeichnen))
        foto("43-erweiterter-chart")
    }
}
