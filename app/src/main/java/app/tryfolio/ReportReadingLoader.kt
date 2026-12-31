package app.tryfolio

import app.tryfolio.engine.ReportReading
import app.tryfolio.market.AchtKAbruf
import app.tryfolio.market.AuftragsbestandAbruf
import app.tryfolio.market.JahresberichtAbruf
import app.tryfolio.market.RisikoVergleich
import app.tryfolio.market.SecBericht
import app.tryfolio.market.SecInsider
import app.tryfolio.market.VerguetungAbruf
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

// Reads the filings for the section on product, management, contracts and risks. Every part has its own fetcher with its own store (shared with the cards further
// down), so nothing is read twice. One after the other, small answers first, because the SEC limits the requests.

// NO_CONTACT: no contact address for the SEC, NO_REPORT: the company does not file with the SEC
enum class ReportState { LOADING, DONE, NO_CONTACT, NO_REPORT, FAILED }

// report: filing date of the latest annual report, address: its original at the SEC, both "" if unknown. incomplete: at least one source did not answer
class ReportAnswer(val state: ReportState, val sources: ReportReading.Sources = ReportReading.Sources(), val report: String = "", val incomplete: Boolean = false, val address: String = "")

suspend fun AppState.reportReading(symbol: String, name: String, usStock: Boolean, onPart: (ReportAnswer) -> Unit): ReportAnswer = withContext(Dispatchers.IO) {
    val start = ReportReading.Sources()
    val agent = SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return@withContext ReportAnswer(ReportState.NO_CONTACT, start)
    var incomplete = false
    suspend fun <T> part(block: suspend () -> T): T? = try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { incomplete = true; null }
    fun file(n: String) = runCatching { SichereDatei(File(store.ordner, n)) }.getOrNull()
    // A US ticker leads to the company directly. Others are found by name: many foreign companies file a report with the SEC (form 20-F) under another ticker.
    // Only the company's own name counts, a quote from the parent's report would be attributed to the wrong company.
    val list = part { secTickers() } ?: return@withContext ReportAnswer(ReportState.FAILED, start)
    val cik = (if (usStock) part { ipoCik(symbol) } else null) ?: SecBericht.cikFromList(list, symbol, name) ?: return@withContext ReportAnswer(ReportState.NO_REPORT, start)
    val today = LocalDate.now(ZoneOffset.UTC)

    val pay = part { VerguetungAbruf.loadFrom(cik, agent) }
    val backlog = part { AuftragsbestandAbruf.loadFrom(cik, agent) }
    val filings = part { AchtKAbruf.loadFrom(symbol, agent, cik, today, file("achtk_gelesen.json")) }
    if (filings == null) incomplete = true
    val company = part { companyReport(symbol, name) }
    if (company?.status == SecBericht.Status.FEHLER) incomplete = true
    val text = part { textOfCompany(symbol) }
    fun sources(f: JahresberichtAbruf.Ergebnis?, r: RisikoVergleich.Ergebnis?) =
        ReportReading.Sources(text, company?.bericht, pay, backlog, f?.befund, r, filings?.warnzeichen.orEmpty(), cik)
    onPart(ReportAnswer(ReportState.LOADING, sources(null, null), text?.eingang.orEmpty()))

    // The two that read whole reports come last
    val findings = part { JahresberichtAbruf.loadFrom(cik, agent, today.year, datei = file("jahresbericht_befund.json")) }
    if (findings == null) incomplete = true
    val risks = part { riskComparison(symbol, cik) }
    if (risks?.art == RisikoVergleich.Status.FEHLER) incomplete = true
    ReportAnswer(ReportState.DONE, sources(findings, risks), maxOf(text?.eingang.orEmpty(), findings?.eingang.orEmpty()), incomplete, findings?.adresse.orEmpty())
}
