package app.tryfolio.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.engine.Trading
import app.tryfolio.i18n.S
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

// Portfolio history without a window: test portfolio with SAP and Apple (a year ago),
// NVIDIA shares and a Turbo Long on NVIDIA that has been partly sold again. Real prices from Yahoo; images and sequence
// (depotverlauf.txt) under build/testbilder.
@OptIn(ExperimentalTestApi::class)
class DepotVerlaufOberflaecheTest : RundgangBasis("depotverlauf.txt") {
    // Scroll the topmost vertical list on by dy pixels.
    private fun androidx.compose.ui.test.DesktopComposeUiTest.scrollPage(dy: Float) {
        // The list of the portfolio history: in the topmost sheet, so the last scrollable list
        val listen = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        val n = listen.fetchSemanticsNodes().size
        if (n > 0) listen[n - 1].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dy) }
        timeOf(1200)
    }

    @Test
    fun portfolioHistoryDefault() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = launchWithPortfolio("depotverlauf")
        val tag = 86_400_000L
        val jetzt = System.currentTimeMillis()
        val turbo = Derivative("ko-nvda-test", "NVDA", "NVIDIA", DerivativeKind.KO_LONG, strike = 120.0, barrier = 120.0, ratio = 10.0,
            ccy = "USD", createdAt = jetzt - 90 * tag)
        c.store.update { a0 ->
            var a = a0
            a = Trading.buy(a, turbo.id, "Turbo Long NVIDIA", "NVDA", 300.0, 5.0, turbo, now = jetzt - 90 * tag).account
            a = Trading.buy(a, "NVDA", "NVIDIA", "NVDA", 10.0, 150.0, now = jetzt - 60 * tag).account
            a = Trading.sell(a, turbo.id, 100.0, 6.0, now = jetzt - 20 * tag).account
            a
        }
        jotDown("Testdepot: ${c.state.account.value.positions.joinToString { it.key + ":" + it.qty }}")
        // The portfolio history is under Analytics with the tools, with a description like the other tools
        // Analytics is a tile below the positions.
        // With derivatives in the portfolio there is another vertical list in the start page; the tallest one is scrolled
        val start = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasText(S.investments)))
            .fetchSemanticsNodes().maxByOrNull { it.size.height }!!.id
        // The start page recomposes while the prices load (graph gets taller); only stop scrolling when the tile
        // is still above the trade bar (from y 1640) even after a pause.
        fun tileUncovered() = onAllNodesWithText(S.analytics).fetchSemanticsNodes().any { n -> n.boundsInRoot.let { it.width > 0f && it.top >= 0f && it.bottom <= 1600f } }
        for (i in 0 until 25) {
            if (tileUncovered()) { timeOf(1500); if (tileUncovered()) break }
            onAllNodes(SemanticsMatcher("Startseite") { it.id == start })[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 400f) }
            timeOf(300)
        }
        showTile(S.analytics)
        tapText(S.analytics)
        assertTrue("Analytics", awaitText(S.toolsTitle, ms = 10_000))
        tapText(S.toolsTitle)
        timeOf(1500)
        assertTrue("Depotverlauf in den Werkzeugen", isShown(S.pvTitle) && isShown(S.dvSubtitle))
        // The tools have been a bundle since 0.82; the row of the portfolio check carries the bundle title
        assertTrue("Buendel der Werkzeuge", isShown(S.dp("wb.DEPOTCHECK")))
        takeShot("23a-analytics-werkzeuge")
        // The portfolio history opens as a sheet over Analytics like the other tools
        tapText(S.pvTitle)
        // The movements are further down in the list and are only built when scrolled to; the metrics are at the top
        val bewegungen = sleepMillis(240_000) { da(S.pvMoreStats) }
        assertTrue("Kennzahlen des Depotverlaufs", bewegungen)
        timeOf(4000)
        takeShot("23b-depotverlauf")
        // Drag through the graph: change of the day and the values behind it instead of the marker texts
        val legende = onAllNodesWithText("Wertpapiere im Depot").fetchSemanticsNodes().map { it.boundsInRoot }
            .filter { it.top > 300f && it.width > 0f }.minByOrNull { it.top }
        assertTrue("Legende unter dem Graphen", legende != null)
        val y = legende!!.top - 230f
        // The sheet is in a window of its own above the main window: the topmost root
        val oben = onAllNodes(isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }
        oben.performMouseInput {
            moveTo(Offset(620f, y))
            press()
            repeat(10) { moveBy(Offset(-12f, 0f)); advanceEventTime(16) }
        }
        timeOf(800)
        takeShot("23b2-depotverlauf-ziehen")
        oben.performMouseInput { release() }
        timeOf(800)
        scrollToNode(S.dvRises, S.pvTitle)
        takeShot("23c-depotverlauf-bewegungen")
        // Expand the largest rise: all stocks with their share
        val ersteUrsache = onAllNodes(hasText(S.dvBy(""), substring = true)).fetchSemanticsNodes().firstOrNull()
        if (ersteUrsache != null) onAllNodes(hasText(S.dvBy(""), substring = true))[0].performClick()
        timeOf(1200)
        takeShot("23d-depotverlauf-aufgeklappt")
        scrollPage(1200f)
        takeShot("23e-depotverlauf-beitraege")
        scrollPage(1400f)
        takeShot("23f-depotverlauf-geschaefte")
        jotDown("fertig")
        c.endIt()
    }
}
