package app.tryfolio.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runDesktopComposeUiTest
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

// Security page without a window (5.91, header since 5.92): six metrics with sheet, collapsed
// background whose cards are only created after expanding. Measures the length of the page up to the background
// for Apple and SAP. Real prices from Yahoo; images and sequence (wertpapierseite.txt) under build/testbilder.
@OptIn(ExperimentalTestApi::class)
class WertpapierseiteOberflaecheTest : RundgangBasis("wertpapierseite.txt") {

    private fun DesktopComposeUiTest.startOnce(): DesktopContainer {
        mainClock.autoAdvance = false
        val ordner = File(System.getProperty("tryfolio.daten") ?: "build/testdaten", "wertpapierseite-" + System.currentTimeMillis())
        Plattform.init(ordner)
        val c = DesktopContainer(ordner)
        I18n.lang = Lang.DE
        setContent { CompositionLocalProvider(LocalDensity provides Density(2f)) { DesktopApp(c) } }
        runBlocking { c.settings.update { it.copy(onboarded = true, guidePending = false, ok13107 = true, quellenZustimmung = consentToAll(), quellenHinweisGesehen = true, ownerName = "Alex", language = Lang.DE, languageAuto = false) } }
        c.state.reset(10_000.0, announce = false)
        c.state.start()
        c.state.resume()
        assertTrue("Depot", awaitText(S.investments, ms = 30_000))
        timeOf(1500)
        return c
    }

    // Scrolls the list with the anchor in steps of 200 pixels until ziel is fully in the image, and returns the distance to
    // the bottom edge of ziel in dp (density 2), without the header row; -1 if ziel does not appear.
    private fun DesktopComposeUiTest.pathUntil(ziel: String, anker: String): Float {
        val liste = runCatching {
            onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasText(anker)))
                .fetchSemanticsNodes().last().id
        }.getOrNull() ?: return -1f
        var gerollt = 0f
        repeat(150) {
            val b = onAllNodesWithText(ziel).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
            if (b != null && b.width > 0f && b.top >= 0f && b.bottom <= 1750f) return (gerollt + b.bottom) / 2f - 64f
            runCatching { onAllNodes(SemanticsMatcher("Liste") { it.id == liste })[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 200f) } }
            gerollt += 200f
            timeOf(200)
        }
        return -1f
    }

    private fun DesktopComposeUiTest.checkPage(c: DesktopContainer, symbol: String, bild: String) {
        c.state.jumpTo(WidgetZiel.instrumentLink(symbol))
        assertTrue("Seite $symbol", awaitText(S.buy, ms = 30_000))
        // Profile, news and metrics come from the network
        timeOf(12_000)
        takeShot("$bild-oben")
        // Since 5.92: savings plan floating next to buy, note as an icon in the header row
        assertTrue("Sparplan und Notiz", da(S.savingsPlan) && onAllNodesWithContentDescription(S.notizHinzufuegen).fetchSemanticsNodes().isNotEmpty())
        scrollToNode(S.bkTitel, anker = S.indButton)
        assertTrue("Kennzahlen", da(S.bkTitel) || awaitText(S.bkTitel, ms = 5_000))
        // All metrics in the sheet, with the ISIN to copy
        scrollToNode(S.bwAlleKennzahlen, anker = S.indButton)
        tapText(S.bwAlleKennzahlen)
        assertTrue("Blatt mit allen Kennzahlen", awaitText(S.kind, ms = 5_000))
        takeShot("$bild-alle-kennzahlen")
        escape()
        assertTrue("Blatt zu", sleepMillis(5_000) { !da(S.kind) })
        val strecke = pathUntil(S.bwHintergrund, anker = S.bkTitel)
        jotDown("Seitenlaenge $symbol bis Hintergrund: ${strecke.toInt()} dp (Bild 900 dp hoch)")
        assertTrue("Hintergrund erreicht", strecke > 0f)
        // Collapsed: no cards from the background
        assertTrue("Hintergrund eingeklappt", !da(S.bhTitel) && !da(S.copyWhoTitle) && !da(S.vdKarteTitel))
        takeShot("$bild-hintergrund-zu")
        tapText(S.bwHintergrund)
        timeOf(15_000)
        val gezeigt = listOf(S.opTitel, S.trendsTitel, S.copyWhoTitle, S.vdKarteTitel, S.grTitel, S.bhLeer, S.lpTitel, S.bhTitel, S.lwTitel)
            .filter { t -> sleepMillis(500) { da(t) } || run { scrollToNode(t, anker = S.bwHintergrund); da(t) } }
        jotDown("Hintergrund $symbol aufgeklappt, Karten: $gezeigt")
        takeShot("$bild-hintergrund-auf")
    }

    @Test
    fun securityPageScene() = runDesktopComposeUiTest(width = 840, height = 1800, testTimeout = 30.minutes) {
        val c = startOnce()
        checkPage(c, "AAPL", "30-apple")
        escape()
        timeOf(1500)
        checkPage(c, "SAP.DE", "31-sap")
    }
}
