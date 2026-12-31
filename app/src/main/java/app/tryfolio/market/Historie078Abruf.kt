package app.tryfolio.market

import app.tryfolio.engine.FaktQuelle
import app.tryfolio.engine.Historie078
import app.tryfolio.engine.Historie078.Punkt
import app.tryfolio.engine.Rechnungslegung
import app.tryfolio.engine.Splits
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// Fetches (0.76), all with a cache in memory: annual and quarterly figures from Yahoo
// (ws/fundamentals-timeseries), XBRL series of the SEC (companyconcept, with contact identifier like the other SEC fetches),
// short sales of Nasdaq (only securities listed on Nasdaq), the SEC's fail-to-deliver files and the
// Reg SHO threshold list of Nasdaq Trader. Computing and reading are in engine/Historie078.kt.
object Historie078Abruf {

    private val api by lazy { MarketApi() }
    private val nasdaq by lazy { NasdaqAbruf({ api.buildRequest(it, NasdaqKalender.KOPF) }, sperre = AbrufAblage) }
    private val speicher = ConcurrentHashMap<String, Pair<Long, Any>>()
    private val secSperre = Mutex()
    private var kuerzelText: String? = null

    private fun freshOne(schluessel: String, haltbarMs: Long): Any? =
        speicher[schluessel]?.takeIf { System.currentTimeMillis() - it.first < haltbarMs }?.second

    private fun rememberIt(schluessel: String, wert: Any) { speicher[schluessel] = System.currentTimeMillis() to wert }

    private const val STUNDE = 3_600_000L

    // ------------------------------------------------------------ Yahoo

    // Reference dates with TTM values from Yahoo; null without an answer, empty without data.
    @Suppress("UNCHECKED_CAST")
    suspend fun basesFromYahoo(symbol: String): List<Historie078.Basis>? {
        (freshOne("yb|$symbol", 12 * STUNDE) as? List<Historie078.Basis>)?.let { return it }
        val text = api.annualStatements(symbol, Historie078.YAHOO_TYPEN) ?: return null
        val reihen = Historie078.yahooSeries(text)
        app.tryfolio.engine.YahooLuecken.reportIt(symbol, Historie078.dataGaps(reihen))
        val basen = Historie078.yahooBases(reihen)
        if (basen.isNotEmpty()) rememberIt("yb|$symbol", basen)
        return basen
    }

    // ------------------------------------------------------------ SEC XBRL

    // standard: accounting standard of the figures (US-GAAP or IFRS); quellen: per quantity the filing of the latest value; cik: identifier of the company
    // for the link to the filing.
    class SecReihen(
        val basen: List<Historie078.Basis>, val umsatz: List<Punkt>, val standard: Rechnungslegung.Standard,
        val quellen: Map<String, FaktQuelle>, val cik: String,
    )

    // [0.90] Securities for which the last fetch of the SEC series failed because of a network or server error (or a block) and the card therefore fell back to Yahoo;
    // the card names this in its source line. A fetch without an error (also without reports of the company) deletes the note.
    private val secAus = ConcurrentHashMap.newKeySet<String>()
    fun hasSecFailed(symbol: String): Boolean = symbol in secAus

    // Only for tests
    internal fun resetState() { secRuheBis = 0L; speicher.clear(); secAus.clear(); kuerzelText = null; secAnfrage = null; secRueckoffMs = 5_000L; secPauseMs = 2_000L }

    // After a block (403, 429) the app does not ask the SEC for ten minutes
    @Volatile private var secRuheBis = 0L
    private const val SEC_RUHE_MS = 10 * 60_000L

    // Pauses before the retry of the whole fetch (backoff); shortenable for tests
    internal var secRueckoffMs: Long = 5_000L
    // Pause before the second attempt per request; shortenable for tests
    internal var secPauseMs: Long = 2_000L
    // Replacement of the fetch for tests: address and header in, answer out
    internal var secAnfrage: (suspend (String, Map<String, String>) -> MarketApi.Antwort?)? = null

    // Series from the SEC's XBRL data for companies with reports in US dollars (US-GAAP or IFRS); null without a hit. kennung is the
    // app's identifier with contact (SecInsider.kennung), without it the SEC is not fetched.
    @Suppress("UNCHECKED_CAST")
    suspend fun secSeries(symbol: String, kennung: String, splits: List<Splits.Split>, waehrung: String = "USD"): SecReihen? {
        val schluessel = "sec|$symbol|$waehrung"
        (freshOne(schluessel, 24 * STUNDE) as? SecReihen)?.let { return it }
        return secSperre.withLock {
            (freshOne(schluessel, 24 * STUNDE) as? SecReihen)?.let { return@withLock it }
            if (System.currentTimeMillis() < secRuheBis) { secAus += symbol; return@withLock null }
            val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
            // [0.90] A network error (code 0) or server error (5xx) on earnings per share, the first concept, dropped the whole series, and the card took the
            // four years from Yahoo (Exxon: "seit 2023" instead of the SEC series since 2007): a second attempt after two seconds. 403 and 429 end the fetch as before,
            // 404 means that the concept does not exist for the company.
            var gestoert = false
            var gesperrt = false
            suspend fun text(url: String): String? {
                for (versuch in 0..1) {
                    delay(if (versuch == 0) 150L else secPauseMs)
                    val a = runCatching { secAnfrage?.invoke(url, kopf) ?: api.buildRequest(url, kopf) }.getOrNull()
                    if (a?.ok == true) return a.text
                    if (a != null && (a.code == 403 || a.code == 429)) { gesperrt = true; secRuheBis = System.currentTimeMillis() + SEC_RUHE_MS; return null }
                    if (a != null && a.code != 0 && a.code < 500) return null
                }
                gestoert = true
                return null
            }
            // [0.90] If the fetch failed because of a network or server error, a retry of the whole fetch follows after a pause (backoff) before the card falls back
            // to Yahoo. A block (403, 429) is never retried.
            var ergebnis: SecReihen? = null
            for (runde in 0..1) {
                gestoert = false
                if (runde > 0) delay(secRueckoffMs)
                ergebnis = fetchSecInsiders(symbol, splits, waehrung, ::text)
                if (!gestoert || gesperrt) break
            }
            if (ergebnis != null && !gestoert && !gesperrt) rememberIt(schluessel, ergebnis)
            if (gestoert || gesperrt) secAus += symbol else secAus -= symbol
            ergebnis
        }
    }

    // One pass: ticker list, identifier, then the concepts of the holding company and its predecessor
    private suspend fun fetchSecInsiders(symbol: String, splits: List<Splits.Split>, waehrung: String, text: suspend (String) -> String?): SecReihen? {
        val liste = kuerzelText ?: text(SecFormen.KUERZEL)?.also { kuerzelText = it } ?: return null
        val cik = SecFormen.cikFromTickers(liste, symbol) ?: return null
        // [0.90] The holding company first (the recent reports), then the predecessor (the history before): per period the value of the holding company applies (Historie078.factsFromCiks)
        val ciks = listOf(cik) + SecFormen.VORGAENGER[symbol.uppercase()].orEmpty().filter { it.trimStart('0') != cik.trimStart('0') }
        val e = Historie078.buildSecHistory({ ns, begriff, einheit ->
            Historie078.factsFromCiks(ciks.map { c -> text(Historie078.conceptUrl(c, ns, begriff))?.let { Historie078.parseFacts(it, einheit) }.orEmpty() })
        }, splits, waehrung) ?: return null
        return SecReihen(e.basen, e.umsatz, e.standard, e.quellen, cik)
    }

    // ------------------------------------------------------------ Wikidata: employees

    // Number of employees per year (Wikidata, CC0). Searched with the names in turn; the item must match the
    // symbol (MitarbeiterReihe). Empty if there is no series; null without an answer (not remembered).
    @Suppress("UNCHECKED_CAST")
    suspend fun employeeSeries(namen: List<String>, symbol: String): List<app.tryfolio.engine.MitarbeiterReihe.Punkt>? {
        (freshOne("ma|$symbol", 7 * 24 * STUNDE) as? List<app.tryfolio.engine.MitarbeiterReihe.Punkt>)?.let { return it }
        var gestoert = false
        var antwortete = false
        for (n in namen.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(2)) {
            val such = api.buildRequest(FirmaWikidata.searchUrl(n, "en") { java.net.URLEncoder.encode(it, "UTF-8") }, NasdaqKalender.KOPF)
            val ids = such.takeIf { it.ok }?.text?.let { FirmaWikidata.matchFor(it) }?.take(5)
            if (ids == null) { gestoert = true; continue }
            antwortete = true
            if (ids.isEmpty()) continue
            val e = api.buildRequest(FirmaWikidata.entitiesUrl(ids, "claims"), NasdaqKalender.KOPF)
            if (!e.ok) { gestoert = true; continue }
            val reihe = e?.text?.let { app.tryfolio.engine.MitarbeiterReihe.readFrom(it, ids, symbol) } ?: continue
            rememberIt("ma|$symbol", reihe)
            return reihe
        }
        // If a query failed, "no series" is not proven
        if (!antwortete || gestoert) return null
        rememberIt("ma|$symbol", emptyList<app.tryfolio.engine.MitarbeiterReihe.Punkt>())
        return emptyList()
    }

    // ------------------------------------------------------------ Nasdaq: short selling

    // Reports on short interest (twice a month, about one year); only for securities listed on Nasdaq,
    // otherwise empty. null on error or during the pause after errors.
    suspend fun shortSaleData(symbol: String): List<Historie078.Leer>? =
        nasdaq.fetchOrGet(Historie078.shortInterestUrl(symbol.replace('-', '.')), { _ -> 6 * STUNDE }, Historie078::readShortInterest)

    // ------------------------------------------------------------ SEC: fail-to-deliver

    // Fail-to-deliver of the last half-months (quantity per day) from the SEC's files; null if no file was readable.
    @Suppress("UNCHECKED_CAST")
    suspend fun failsToDeliver(symbol: String, kennung: String, heute: LocalDate, dateien: Int = 6): List<Historie078.Ftd>? {
        (freshOne("ftd|$symbol", 12 * STUNDE) as? List<Historie078.Ftd>)?.let { return it }
        (freshOne("ftdteil|$symbol", STUNDE / 2) as? List<Historie078.Ftd>)?.let { return it }
        val kuerzel = Historie078.ftdTickers(symbol)
        val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
        val aus = ArrayList<Historie078.Ftd>()
        var gelesen = 0
        // The files come with the newest first; only the newest may be missing (not published yet), otherwise the series would have a hole
        var luecke = false
        for ((nr, url) in Historie078.ftdUrls(heute, dateien).withIndex()) {
            delay(150)
            val zip = runCatching { api.fileOf(url, 8_000_000, kopf) }.getOrNull()
            if (zip == null) { if (nr > 0) luecke = true; continue }
            val text = runCatching {
                java.util.zip.ZipInputStream(zip.inputStream()).use { z ->
                    z.nextEntry ?: return@use null
                    z.readBytes().decodeToString()
                }
            }.getOrNull()
            if (text == null) { luecke = true; continue }
            gelesen++
            aus += Historie078.parseFtd(text, kuerzel)
        }
        if (gelesen == 0) return null
        val r = aus.sortedBy { it.tag }.distinctBy { it.tag }
        rememberIt(if (luecke) "ftdteil|$symbol" else "ftd|$symbol", r)
        return r
    }

    // ------------------------------------------------------------ Nasdaq Trader: Reg SHO

    // Threshold list of Nasdaq (threshold securities under Regulation SHO) of the latest available trading day.
    // Only Nasdaq securities are in it. null without a readable list.
    @Suppress("UNCHECKED_CAST")
    suspend fun regShoList(heute: LocalDate): Set<String>? {
        (freshOne("regsho", 6 * STUNDE) as? Set<String>)?.let { return it }
        for (tag in Historie078.regShoDays(heute, 4)) {
            val a = runCatching { api.buildRequest(Historie078.regShoUrl(tag), NasdaqKalender.KOPF) }.getOrNull() ?: continue
            val liste = a.takeIf { it.ok }?.text?.let { Historie078.parseRegSho(it) } ?: continue
            rememberIt("regsho", liste)
            return liste
        }
        return null
    }
}
