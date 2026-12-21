package app.tryfolio.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.tryfolio.AktienfinderSpeicher
import app.tryfolio.FinderBilanzSpeicher
import app.tryfolio.i18n.S
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

// Stock finder with balance sheet quality without a window and with real data: classify the DAX, wait for balance sheet data
// in the background, filter „nur solide Bilanz“ (solid balance sheets only) and expand a stock. The sequence (finderbilanz.txt) records the duration of the
// run and how many stocks get a balance sheet; images under build/testbilder.
@OptIn(ExperimentalTestApi::class)
class FinderBilanzOberflaecheTest : RundgangBasis("finderbilanz.txt") {

    private fun stateOf() = FinderBilanzSpeicher.stateOf(AktienfinderSpeicher.daten)

    @Test
    fun finderWithBalanceSheet() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = launchWithPortfolio("finderbilanz")
        scrollToNode(S.afTitel)
        scrollToTop(S.afTitel)
        assertTrue("Kachel Aktienfinder", awaitText(S.afTitel, ms = 10_000))
        tapText(S.afTitel)
        timeOf(1500)
        closeBar("DAX", S.dfUniverseName("ALLE"))
        tapText("DAX")
        val t0 = System.currentTimeMillis()
        // If an earlier test in the same run has already loaded the DAX, the tab shows the list without a start button
        if (sleepMillis(5_000) { da(S.afStart) }) tapText(S.afStart)
        assertTrue("Finder geladen", sleepMillis(180_000) { !da(S.afLaedt) && AktienfinderSpeicher.universum == "DAX" && AktienfinderSpeicher.daten.isNotEmpty() })
        jotDown("DAX Kennzahlen nach ${(System.currentTimeMillis() - t0) / 1000} s")
        // While the balance sheet data arrives
        sleepMillis(60_000) { da(S.afBalanceProgress(0, 0).substringBefore(' '), teil = true) && stateOf().first > 3 }
        takeShot("p10-finder-bilanz-laedt")
        assertTrue("DAX Bilanz fertig", sleepMillis(600_000) { stateOf().let { it.second > 0 && it.first == it.second } && !da(S.afDetailsLaedt) })
        timeOf(2500)
        val dax = System.currentTimeMillis() - t0
        val daten = AktienfinderSpeicher.daten
        jotDown("DAX fertig nach ${dax / 1000} s: ${daten.size} Werte, Stand ${stateOf()}, F-Score ${daten.count { it.fScore != null }}, Zone ${daten.count { it.zone != null }}, " +
            "Ampel gruen ${daten.count { it.bilanz?.name == "GRUEN" }}, gelb ${daten.count { it.bilanz?.name == "GELB" }}, rot ${daten.count { it.bilanz?.name == "ROT" }}")
        val erste = app.tryfolio.engine.Aktienfinder.assess(daten).sortedByDescending { it.gesamt }
        erste.take(6).forEach { r -> jotDown("  ${r.symbol} ${"%.0f".format(r.gesamt)} Q=${r.bereiche[app.tryfolio.engine.Aktienfinder.Bereich.QUALITAET]?.let { "%.0f".format(it) }} F=${r.daten.fScore?.let { "%.1f".format(it) }} Z=${r.daten.zone} ${r.daten.bilanz} Datenlage ${"%.0f".format(r.abdeckung * 100)} %") }
        // Expand: balance sheet row with traffic light and sentence
        val oben = erste.firstOrNull { it.daten.bilanz != null }
        if (oben != null) {
            tapText(S.afNurSolide)
            timeOf(1000)
            takeShot("p10-finder-solide")
            tapText(S.afNurSolide)
            timeOf(1000)
            tapText(oben.daten.name)
            timeOf(800)
            takeShot("p10-finder-bilanz-offen")
        }

        jotDown("fertig")
        c.endIt()
    }

    // Push the list with the text on by 700 points so that the tile is not under the floating buttons.
    private fun androidx.compose.ui.test.DesktopComposeUiTest.scrollToTop(text: String) {
        runCatching {
            val id = onAllNodes(
                androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange) and
                    androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText(text)),
            ).fetchSemanticsNodes().last().id
            onAllNodes(androidx.compose.ui.test.SemanticsMatcher("Liste") { it.id == id })[0]
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, 700f) }
        }
        timeOf(800)
    }
}
