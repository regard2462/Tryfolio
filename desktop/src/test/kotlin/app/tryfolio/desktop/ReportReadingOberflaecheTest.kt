package app.tryfolio.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.tryfolio.ReportState
import app.tryfolio.data.WidgetZiel
import app.tryfolio.engine.ReportReading
import app.tryfolio.i18n.ReportReadingTexts
import app.tryfolio.i18n.S
import app.tryfolio.reportReading
import app.tryfolio.ui.alertText
import app.tryfolio.ui.factRow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.time.Duration.Companion.minutes

// Product, management, contracts and risks with real filings: what is found per company goes into reportreading.txt, the section of the first one is opened on
// the page, and drawn. Images under build/testbilder.
@OptIn(ExperimentalTestApi::class)
class ReportReadingOberflaecheTest : RundgangBasis("reportreading.txt") {

    @Test
    fun readsTheFilings() = runDesktopComposeUiTest(width = 840, height = 2000, testTimeout = 20.minutes) {
        val c = launchWithPortfolio("reportreading")
        val companies = listOf("NVDA" to "NVIDIA Corporation", "INTC" to "Intel Corporation", "BA" to "The Boeing Company", "SAP.DE" to "SAP SE", "ASML.AS" to "ASML Holding N.V.", "SHEL.L" to "Shell plc", "SIE.DE" to "Siemens Aktiengesellschaft")
        for ((symbol, name) in companies) {
            val answer = runBlocking { c.state.reportReading(symbol, name, '.' !in symbol) {} }
            jotDown("$symbol: ${answer.state}, Bericht ${answer.report}, unvollständig ${answer.incomplete}, ${answer.address}")
            val sections = ReportReading.sections(answer.sources, ReportReading.Profile(), LocalDate.now())
            for (s in sections) {
                s.facts.forEach { jotDown("$symbol ${s.topic} " + if (it.alert) "! " + alertText(it) else factRow(it).let { r -> "${r.title} / ${r.hint} / ${r.value} / ${r.change}" }) }
                s.quotes.forEach { jotDown("$symbol ${s.topic} > ${it.text}") }
            }
            // Siemens left the SEC in 2014; all others file an annual report there
            assertEquals(symbol, if (symbol == "SIE.DE") ReportState.NO_REPORT else ReportState.DONE, answer.state)
            if (symbol != "SIE.DE") assertTrue(symbol, sections.single { it.topic == ReportReading.Topic.RISKS }.quotes.isNotEmpty())
        }
        for (symbol in listOf("NVDA", "SAP.DE")) {
            c.state.jumpTo(WidgetZiel.instrumentLink(symbol))
            assertTrue("Seite", awaitText(S.buy, ms = 40_000))
            timeOf(10_000)
            scrollToNode(ReportReadingTexts.t("title"), anker = S.indButton)
            tapText(ReportReadingTexts.t("title"))
            assertTrue("gelesen", awaitText(ReportReadingTexts.t("t.PRODUCT"), ms = 60_000))
            assertTrue("fertig", sleepMillis(60_000) { !da(ReportReadingTexts.t("loading")) })
            scrollToNode(ReportReadingTexts.t("t.RISKS"), anker = S.indButton)
            takeShot("96-bericht-" + symbol.lowercase())
        }
        c.endIt()
    }
}
