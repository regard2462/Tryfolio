package app.tryfolio.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.tryfolio.ReportState
import app.tryfolio.data.WidgetZiel
import app.tryfolio.engine.ReportReading
import app.tryfolio.i18n.ReportReadingTexts
import app.tryfolio.i18n.S
import app.tryfolio.reportReading
import app.tryfolio.ui.findingText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.time.Duration.Companion.minutes

// Product, management, contracts and risks with real filings: what is found per company goes into reportreading.txt, the section of the first one is opened on
// the page, ticked and drawn. Images under build/testbilder.
@OptIn(ExperimentalTestApi::class)
class ReportReadingOberflaecheTest : RundgangBasis("reportreading.txt") {

    @Test
    fun readsTheFilings() = runDesktopComposeUiTest(width = 840, height = 2000, testTimeout = 20.minutes) {
        val c = launchWithPortfolio("reportreading")
        for (symbol in listOf("NVDA", "AAPL", "INTC", "BA")) {
            val answer = runBlocking { c.state.reportReading(symbol, symbol, true) {} }
            jotDown("$symbol: ${answer.state}, Bericht ${answer.report}, unvollständig ${answer.incomplete}")
            ReportReading.findings(answer.sources, LocalDate.now()).forEach { jotDown("$symbol ${it.topic} ${it.weight} ${findingText(it)} " + it.quotes.joinToString(" | ")) }
            assertEquals(symbol, ReportState.DONE, answer.state)
            assertTrue(symbol, ReportReading.findings(answer.sources, LocalDate.now()).map { it.topic }.isNotEmpty())
        }
        c.state.jumpTo(WidgetZiel.instrumentLink("NVDA"))
        assertTrue("Seite", awaitText(S.buy, ms = 40_000))
        timeOf(10_000)
        scrollToNode(ReportReadingTexts.t("title"), anker = S.indButton)
        tapText(ReportReadingTexts.t("title"))
        assertTrue("gelesen", awaitText(ReportReadingTexts.t("t.RISKS"), ms = 60_000))
        assertTrue("fertig", sleepMillis(60_000) { !da(ReportReadingTexts.t("loading")) })
        scrollToNode(ReportReadingTexts.t("check"), anker = S.indButton)
        tapText(ReportReadingTexts.t("check"))
        assertTrue("Haken", sleepMillis(10_000) { c.state.account.value.ownChecks["NVDA"]?.size == 1 })
        jotDown("NVDA Insider: " + runBlocking { c.state.storedProfile("NVDA") }?.wert?.mehr?.insider)
        takeShot("96-bericht-nvda")
        c.endIt()
    }
}
