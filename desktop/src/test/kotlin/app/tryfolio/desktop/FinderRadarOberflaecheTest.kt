package app.tryfolio.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.tryfolio.AktienfinderSpeicher
import app.tryfolio.RadarSpeicher
import app.tryfolio.engine.Aktienfinder
import app.tryfolio.i18n.S
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

// Stock finder and radar without a window with real data: classify the DAX, expand a stock, run through the radar.
// Images and sequence (finder.txt) under build/testbilder; the sequence records coverage and the first hits.
@OptIn(ExperimentalTestApi::class)
class FinderRadarOberflaecheTest : RundgangBasis("finder.txt") {
    @Test
    fun finderAndRadar() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = launchWithPortfolio("finder")
        scrollToNode(S.afTitel)
        scrollToTop(S.afTitel)
        assertTrue("Kachel Aktienfinder", awaitText(S.afTitel, ms = 10_000))
        tapText(S.afTitel)
        timeOf(1500)
        closeBar("DAX", S.dfUniverseName("ALLE"))
        tapText("DAX")
        // If an earlier test in the same run has already loaded the DAX, the tab shows the list without a start button
        if (sleepMillis(5_000) { da(S.afStart) }) tapText(S.afStart)
        assertTrue("Finder geladen", sleepMillis(180_000) { !da(S.afLaedt) && AktienfinderSpeicher.universum == "DAX" && AktienfinderSpeicher.daten.isNotEmpty() })
        sleepMillis(180_000) { !da(S.afDetailsLaedt) }
        timeOf(1500)
        val daten = AktienfinderSpeicher.daten
        jotDown("Daten: ${daten.size}, KGV ${daten.count { it.kgv != null }}, Note ${daten.count { it.note != null }}, Jahr ${daten.count { it.jahr != null }}, " +
            "Insider ${daten.count { it.insider != null }}, Leer ${daten.count { it.leer != null }}, Details ${daten.count { it.mitDetails }}, Bilanz ${daten.count { it.bilanz != null }}")
        val e = Aktienfinder.assess(daten).sortedByDescending { it.gesamt }
        e.take(8).forEach { r -> jotDown("  ${r.symbol} ${"%.0f".format(r.gesamt)} ${r.einordnung} ${r.bereiche.entries.joinToString { "${it.key}=${it.value?.let { v -> "%.0f".format(v) }}" }} | ${r.gruende.joinToString { it.kennzahl.name }}") }
        takeShot("p6-aktienfinder")
        e.firstOrNull()?.let { tapText(it.daten.name); takeShot("p6-aktienfinder-offen") }

        // The details expand in the list; Escape would leave the stock finder here
        tapText(S.afAnsichtRadar)
        assertTrue("Radar fertig", sleepMillis(300_000) { !da(S.radLaedt) && RadarSpeicher.stand != null })
        timeOf(1500)
        val st = RadarSpeicher.stand!!
        jotDown("Radar: ${st.treffer.size} Werte, Quellen ${st.quellen}")
        st.treffer.take(10).forEach { t -> jotDown("  ${t.symbol} ${"%.0f".format(t.punkte)} ${t.signale.joinToString { "${it.art}(${"%.2f".format(it.staerke)})" }}") }
        // The view in the finder only shows stocks of the chosen universe
        val imUniversum = e.map { it.symbol }.toSet()
        st.treffer.firstOrNull { it.symbol in imUniversum }?.let { t -> tapText("(${t.symbol})", teil = true) }
        takeShot("p6-radar")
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
