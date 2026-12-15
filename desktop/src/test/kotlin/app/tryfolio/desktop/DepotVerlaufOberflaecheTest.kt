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

// Depotverlauf ohne Fenster: Testdepot mit SAP und Apple (vor einem Jahr),
// NVIDIA-Aktien und einem Turbo Long auf NVIDIA, der zum Teil wieder verkauft ist. Kurse echt von Yahoo; Bilder und Ablauf
// (depotverlauf.txt) unter build/testbilder.
@OptIn(ExperimentalTestApi::class)
class DepotVerlaufOberflaecheTest : RundgangBasis("depotverlauf.txt") {
    // Die oberste senkrechte Liste um dy Pixel weiterrollen.
    private fun androidx.compose.ui.test.DesktopComposeUiTest.seiteRollen(dy: Float) {
        // Die Liste des Depotverlaufs: im obersten Blatt, also die letzte rollbare Liste
        val listen = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        val n = listen.fetchSemanticsNodes().size
        if (n > 0) listen[n - 1].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dy) }
        zeit(1200)
    }

    @Test
    fun depotverlauf() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = starteMitDepot("depotverlauf")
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
        notiere("Testdepot: ${c.state.account.value.positions.joinToString { it.key + ":" + it.qty }}")
        // Der Depotverlauf steht unter Analytics bei den Werkzeugen, mit Beschreibung wie die anderen Werkzeuge
        // Analytics ist eine Kachel unter den Positionen.
        // Mit Derivaten im Depot liegt in der Startseite eine weitere senkrechte Liste; gerollt wird die hoechste
        val start = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasText(S.investments)))
            .fetchSemanticsNodes().maxByOrNull { it.size.height }!!.id
        // Die Startseite setzt sich beim Laden der Kurse neu zusammen (Graph wird hoeher); erst rollen, wenn die Kachel
        // auch nach einer Pause noch ueber der Handeln-Leiste (ab y 1640) steht.
        fun kachelFrei() = onAllNodesWithText(S.analytics).fetchSemanticsNodes().any { n -> n.boundsInRoot.let { it.width > 0f && it.top >= 0f && it.bottom <= 1600f } }
        for (i in 0 until 25) {
            if (kachelFrei()) { zeit(1500); if (kachelFrei()) break }
            onAllNodes(SemanticsMatcher("Startseite") { it.id == start })[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 400f) }
            zeit(300)
        }
        kachelZeigen(S.analytics)
        tippe(S.analytics)
        assertTrue("Analytics", warteText(S.toolsTitle, ms = 10_000))
        tippe(S.toolsTitle)
        zeit(1500)
        assertTrue("Depotverlauf in den Werkzeugen", sichtbar(S.pvTitle) && sichtbar(S.dvSubtitle))
        // Die Werkzeuge stehen seit 0.82 als Buendel; die Zeile des Depot-Checks traegt den Buendeltitel
        assertTrue("Buendel der Werkzeuge", sichtbar(S.dp("wb.DEPOTCHECK")))
        foto("23a-analytics-werkzeuge")
        // Der Depotverlauf oeffnet als Blatt ueber Analytics wie die anderen Werkzeuge
        tippe(S.pvTitle)
        // Die Bewegungen stehen weiter unten in der Liste und werden erst beim Hinrollen aufgebaut; oben stehen die Kennzahlen
        val bewegungen = warte(240_000) { da(S.pvMoreStats) }
        assertTrue("Kennzahlen des Depotverlaufs", bewegungen)
        zeit(4000)
        foto("23b-depotverlauf")
        // Ziehen durch den Graphen: Veraenderung des Tages und die Werte dahinter statt der Markentexte
        val legende = onAllNodesWithText("Wertpapiere im Depot").fetchSemanticsNodes().map { it.boundsInRoot }
            .filter { it.top > 300f && it.width > 0f }.minByOrNull { it.top }
        assertTrue("Legende unter dem Graphen", legende != null)
        val y = legende!!.top - 230f
        // Das Blatt liegt in einem eigenen Fenster ueber dem Hauptfenster: die oberste Wurzel
        val oben = onAllNodes(isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }
        oben.performMouseInput {
            moveTo(Offset(620f, y))
            press()
            repeat(10) { moveBy(Offset(-12f, 0f)); advanceEventTime(16) }
        }
        zeit(800)
        foto("23b2-depotverlauf-ziehen")
        oben.performMouseInput { release() }
        zeit(800)
        rolleZu(S.dvRises, S.pvTitle)
        foto("23c-depotverlauf-bewegungen")
        // Den groessten Anstieg aufklappen: alle Werte mit ihrem Anteil
        val ersteUrsache = onAllNodes(hasText(S.dvBy(""), substring = true)).fetchSemanticsNodes().firstOrNull()
        if (ersteUrsache != null) onAllNodes(hasText(S.dvBy(""), substring = true))[0].performClick()
        zeit(1200)
        foto("23d-depotverlauf-aufgeklappt")
        seiteRollen(1200f)
        foto("23e-depotverlauf-beitraege")
        seiteRollen(1400f)
        foto("23f-depotverlauf-geschaefte")
        notiere("fertig")
        c.beenden()
    }
}
