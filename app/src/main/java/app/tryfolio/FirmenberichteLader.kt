package app.tryfolio

import app.tryfolio.market.BerichtText
import app.tryfolio.market.FirmenAbruf
import app.tryfolio.market.FirmenSpeicher
import app.tryfolio.market.Firmenberichte
import app.tryfolio.market.Gleif
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecBericht
import app.tryfolio.market.SecInsider
import app.tryfolio.market.Xbrl
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

// [0.74] Connection of the company details from annual reports (SEC) and the parent company (GLEIF) to network, settings and
// storage of the app. The SEC gets the identifier with the contact address under Zugaenge, GLEIF none.

private class NetzAbruf(private val api: MarketApi, private val kennung: () -> String?) : FirmenAbruf {
    override suspend fun sec(url: String): String? {
        val k = kennung() ?: return null
        return runCatching { api.buildRequest(url, mapOf("User-Agent" to k, "Accept" to "application/json")).takeIf { it.ok }?.text }.getOrNull()
    }

    override suspend fun secStream(url: String, lesen: (InputStream) -> Xbrl.Gelesen): Xbrl.Gelesen? {
        val k = kennung() ?: return null
        return runCatching { api.streamOf(url, mapOf("User-Agent" to k, "Accept" to "application/xml, text/xml, */*"), lesen) }.getOrNull()
    }

    // Annual report (HTML): the HTTP path requests gzip and unpacks itself; the fetch stops as soon as Risk Factors begins
    override suspend fun secSection(url: String): String? {
        val k = kennung() ?: return null
        return runCatching { api.streamOf(url, mapOf("User-Agent" to k, "Accept" to "text/html, */*")) { SecBericht.readTextSection(it) } }.getOrNull()
    }

    // Annual report (HTML) up to beyond the start of the risk factors: stream as with the commodity section, but read further
    override suspend fun secReportText(url: String): String? {
        val k = kennung() ?: return null
        return runCatching { api.streamOf(url, mapOf("User-Agent" to k, "Accept" to "text/html, */*")) { BerichtText.readReportStream(it) } }.getOrNull()
    }

    override suspend fun fetchGleif(url: String): String? =
        runCatching { api.buildRequest(url, mapOf("Accept" to "application/vnd.api+json")).takeIf { it.ok }?.text }.getOrNull()
}

private class DateiSpeicher(private val ordner: File) : FirmenSpeicher {
    override fun readFrom(name: String): String? = runCatching { SichereDatei(File(ordner, name)).readFrom().toString(Charsets.UTF_8) }.getOrNull()

    override fun writeOut(name: String, text: String) {
        SichereDatei(File(ordner, name)).writeOut(text.toByteArray(Charsets.UTF_8))
    }
}

internal fun AppState.newCompanyReports(): Firmenberichte = Firmenberichte(
    NetzAbruf(MarketApi()) { SecInsider.identifierOf(settingsFlow.value.secKontakt) },
    DateiSpeicher(store.ordner),
    { System.currentTimeMillis() },
)

// Management outlook from the latest quarterly filing (null without a statement or without a contact address)
suspend fun AppState.companyOutlook(symbol: String): app.tryfolio.market.Ausblick.Fund? = withContext(Dispatchers.IO) {
    val mitSec = SecInsider.identifierOf(settingsFlow.value.secKontakt) != null
    runCatching { firmenberichte.outlookCard(symbol, mitSec) }.getOrNull()
}

// [0.82] Transcript of the earnings call: first the loaded transcript package, plus the prepared remarks from the exhibit to the 8-K;
// if their transcript is newer, it applies (Transkripte.waehlen). null without a find, without a contact address or on error
suspend fun AppState.companyTranscript(symbol: String): app.tryfolio.market.Transkripte.Protokoll? = withContext(Dispatchers.IO) {
    app.tryfolio.market.TranskripteHf.signIn()
    val vorrang = app.tryfolio.market.Transkripte.weitereQuellen.map { q -> runCatching { q.readFrom(symbol) }.getOrNull() }
    val sec = run {
        val mitSec = SecInsider.identifierOf(settingsFlow.value.secKontakt) != null
        runCatching { firmenberichte.earningsTranscript(symbol, mitSec) }.getOrNull()
    }
    app.tryfolio.market.Transkripte.pickFrom(vorrang, sec)
}

// Texts from the latest 10-K (null without a contact address, without a 10-K or on error)
suspend fun AppState.textOfCompany(symbol: String): app.tryfolio.market.BerichtText.Firmentext? = withContext(Dispatchers.IO) {
    val mitSec = SecInsider.identifierOf(settingsFlow.value.secKontakt) != null
    runCatching { firmenberichte.companyText(symbol, mitSec) }.getOrNull()
}

// Details of the latest annual report; fetched only if the stored state is older than one week
suspend fun AppState.companyReport(symbol: String, name: String): Firmenberichte.Ergebnis = withContext(Dispatchers.IO) {
    val mitSec = SecInsider.identifierOf(settingsFlow.value.secKontakt) != null
    runCatching { firmenberichte.loadFrom(symbol, name, mitSec, isinFor(symbol)) }.getOrDefault(Firmenberichte.Ergebnis(SecBericht.Status.FEHLER))
}

// Parent company of the security according to GLEIF, only if it differs from the security itself; fetched at most once a month
suspend fun AppState.parentCompany(symbol: String): Gleif.Mutter? = withContext(Dispatchers.IO) {
    val isin = isinFor(symbol)
    if (isin.length != 12) null else runCatching { firmenberichte.parentOf(symbol, isin) }.getOrNull()
}

// [0.82] Revenue share among the largest listed companies of the industry (approximation, not a market share): industry page and
// annual revenues from Yahoo, at most ten fetches per security, once per week, remembered until restart. A network error is
// not remembered; without three comparable companies the result is null (that is remembered).
private val umsatzAnteilStand = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, app.tryfolio.market.UmsatzAnteil.Ergebnis?>>()

suspend fun AppState.industryRevenueShare(symbol: String, name: String, branche: String): app.tryfolio.market.UmsatzAnteil.Ergebnis? = withContext(Dispatchers.IO) {
    if (branche.isBlank()) return@withContext null
    val t = System.currentTimeMillis()
    umsatzAnteilStand[symbol]?.takeIf { t - it.first < 7L * 24 * 3600 * 1000 }?.let { return@withContext it.second }
    var netzFehler = false
    val erg = runCatching {
        suspend fun revenueOf(s: String, n: String): app.tryfolio.market.UmsatzAnteil.Firma? {
            val text = market.annualStatements(market.dataSymbol(s), listOf("annualTotalRevenue", "annualOperatingRevenue")) ?: return null
            return app.tryfolio.market.UmsatzAnteil.revenueOf(text, s, n)
        }
        val blatt = market.sectorRawJson(app.tryfolio.market.YahooBranche.keyOf(branche), true)?.let { app.tryfolio.market.YahooBranche.readFrom(it) }
            ?: run { netzFehler = true; return@runCatching null }
        val selbst = revenueOf(symbol, name) ?: run { netzFehler = true; return@runCatching null }
        val andere = ArrayList<app.tryfolio.market.UmsatzAnteil.Firma>()
        for (e in app.tryfolio.market.UmsatzAnteil.candidatesFor(blatt, symbol)) {
            if (andere.size >= app.tryfolio.market.UmsatzAnteil.MAX_ANDERE) break
            kotlinx.coroutines.delay(300L)
            revenueOf(e.symbol, e.name)?.takeIf { it.waehrung == selbst.waehrung }?.let { andere += it }
        }
        app.tryfolio.market.UmsatzAnteil.calculate(selbst, andere)
    }.onFailure { netzFehler = true }.getOrNull()
    if (!netzFehler) umsatzAnteilStand[symbol] = t to erg
    erg
}
