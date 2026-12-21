package app.tryfolio

import app.tryfolio.market.MarketApi
import app.tryfolio.market.Primaerquellen
import app.tryfolio.market.SecInsider
import app.tryfolio.market.Symbols
import app.tryfolio.ui.knownCik
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

// [0.86] Connection of the keyword search in the SEC filings (primary sources) to network and settings. The SEC gets the identifier
// with the contact address under Zugaenge, at most one fetch per second (ten are permitted). After 403 or 429 there is
// no further fetch for ten minutes.
private val primaerNetz by lazy { MarketApi() }
private val primaerTakt = Mutex()
private var primaerLetzter = 0L
private var primaerGesperrtBis = 0L
private var primaerGesperrtCode = 429
private const val SPERRE_MS = 10 * 60_000L

// 403 shows the SEC's notice, 429 the notice about the limited fetches
private fun blockedResult(code: Int) =
    if (code == 403) Primaerquellen.Ergebnis(Primaerquellen.Status.GESPERRT, 403) else Primaerquellen.Ergebnis(Primaerquellen.Status.ZU_VIELE, code)

private fun sec403Pause(): Boolean = app.tryfolio.market.Quellen.gesundheit.value["sec"]
    ?.let { it.inFolge > 0 && it.art == app.tryfolio.engine.Quellenbuendel.Fehler.GESPERRT && it.code == 403 } == true

// CIK of the company: from remembered filings, from the stored annual report, otherwise from the SEC's symbol list (only US stocks
// without a dot in the symbol, only with a contact address). null without a CIK, then the row is dropped.
suspend fun AppState.primaryCik(symbol: String): String? = withContext(Dispatchers.IO) {
    if (Symbols.typeOf(symbol) != app.tryfolio.data.AssetType.STOCK) return@withContext null
    val bekannt = knownCik(symbol) ?: runCatching { firmenberichte.filingSourceText(symbol)?.first }.getOrNull()
    Primaerquellen.cik10(bekannt)?.let { return@withContext it }
    if (symbol.contains('.') || symbol.startsWith("^")) return@withContext null
    Primaerquellen.cik10(runCatching { ipoCik(symbol) }.getOrNull())
}

// Full-text search of the company for a keyword in the last years. Without a contact address no fetch.
suspend fun AppState.secFullTextSearch(cik: String, suchwort: String, heute: LocalDate = LocalDate.now()): Primaerquellen.Ergebnis = withContext(Dispatchers.IO) {
    val kennung = SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return@withContext Primaerquellen.Ergebnis(Primaerquellen.Status.OHNE_KONTAKT)
    val url = Primaerquellen.searchUrl(cik, suchwort, heute.minusYears(Primaerquellen.ZEITRAUM_JAHRE.toLong()).toString(), heute.toString()) { java.net.URLEncoder.encode(it, "UTF-8") }
        ?: return@withContext Primaerquellen.Ergebnis(Primaerquellen.Status.FEHLER)
    primaerTakt.withLock {
        val jetzt = System.currentTimeMillis()
        if (jetzt < primaerGesperrtBis) return@withLock blockedResult(primaerGesperrtCode)
        val warten = primaerLetzter + 1_000L - jetzt
        if (warten > 0) delay(warten)
        val a = runCatching { primaerNetz.buildRequest(url, mapOf("User-Agent" to kennung, "Accept" to "application/json"), max = 2_000_000) }.getOrNull()
        primaerLetzter = System.currentTimeMillis()
        when {
            // Without a response because of the source's pause after a 403 (Quellen): the same notice as for 403
            a == null || a.code == 0 -> if (sec403Pause()) blockedResult(403) else Primaerquellen.Ergebnis(Primaerquellen.Status.FEHLER)
            a.code == 403 || a.code == 429 -> { primaerGesperrtBis = primaerLetzter + SPERRE_MS; primaerGesperrtCode = a.code; blockedResult(a.code) }
            a.ok -> Primaerquellen.Ergebnis(Primaerquellen.Status.OK, a.code, Primaerquellen.matchFor(a.text.orEmpty(), cik) ?: Primaerquellen.Seite(emptyList(), 0))
            else -> Primaerquellen.Ergebnis(Primaerquellen.Status.FEHLER, a.code)
        }
    }
}
