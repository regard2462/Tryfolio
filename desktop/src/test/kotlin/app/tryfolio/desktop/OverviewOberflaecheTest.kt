package app.tryfolio.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.tryfolio.data.WidgetZiel
import app.tryfolio.i18n.OverviewTexts
import app.tryfolio.i18n.S
import app.tryfolio.marketAround
import app.tryfolio.ui.marketRows
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

// Overall picture on the security page with real data: NVIDIA (market can be measured), SAP (companies in other currencies), Apple (hardly comparable companies).
// Images and sequence (overview.txt) under build/testbilder.
@OptIn(ExperimentalTestApi::class)
class OverviewOberflaecheTest : RundgangBasis("overview.txt") {

    @Test
    fun overallPicture() = runDesktopComposeUiTest(width = 840, height = 2000, testTimeout = 20.minutes) {
        val c = launchWithPortfolio("overview")
        for (symbol in listOf("NVDA", "SAP.DE", "AAPL")) {
            c.state.jumpTo(WidgetZiel.instrumentLink(symbol))
            assertTrue("Seite", awaitText(S.buy, ms = 40_000))
            timeOf(15_000)
            val industry = runBlocking { c.state.storedProfile(symbol) }?.wert?.industry.orEmpty()
            val around = runBlocking { c.state.marketAround(symbol, symbol, industry) }
            jotDown("$symbol, $industry: " + marketRows(around) { v, w -> "%.1f Mrd. %s".format(v / 1e9, w) }.joinToString { r -> r.label + " " + r.value })
            scrollToNode(OverviewTexts.t("title"), anker = S.indButton)
            assertTrue("Gesamtbild $symbol", da(OverviewTexts.t("title")))
            assertTrue("Marktumfeld $symbol", awaitText(OverviewTexts.t("market"), ms = 20_000))
            assertTrue("Markt geladen $symbol", sleepMillis(60_000) { !da(OverviewTexts.t("m.loading")) })
            takeShot("95-gesamtbild-" + symbol.lowercase())
        }
        c.endIt()
    }
}
