package app.tryfolio.market

import app.tryfolio.engine.NportBestand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Fetch of the complete holdings list of a US fund from the SEC (computation part in engine/NportBestand.kt): fund list, feed of the
// series, filing, plus the search by name. All fetches go through the app's client: for sec.gov it sets the
// app's SEC identifier with the entered contact address (without address no fetch) and remembers refusals after 403 and 429
// (AbrufAblage). Three to eight fetches per fund, at most five per second; results stay
// in memory.
class NportAbruf(private val api: MarketApi, private val uhr: () -> Long = System::currentTimeMillis) {
    companion object {
        const val TAG_MS = 86_400_000L
        // The fund list is about 1.2 MB, a filing of large funds up to several MB
        private const val MAX_LISTE = 6_000_000
        private const val MAX_MELDUNG = 24_000_000
        private const val MAX_FEED = 1_000_000
        private const val MAX_SUCHE = 2_000_000
    }

    private val sperre = Mutex()
    private var serien: Pair<Long, Map<String, NportBestand.Serie>>? = null
    private val bestaende = HashMap<String, Pair<Long, NportBestand.Ergebnis?>>()

    private suspend fun sec(adresse: String, max: Int): String? {
        if (AbrufAblage.isBlocked("q:sec")) return null
        delay(200)
        return runCatching { api.buildRequest(adresse, mapOf("Accept" to "application/xml, application/json, text/xml;q=0.9, */*;q=0.5"), max = max) }
            .getOrElse { if (it is CancellationException) throw it else null }?.takeIf { it.ok }?.text
    }

    // Filing from the main document of a submission (cik, number with hyphens)
    private suspend fun documentOf(cik: String, nummer: String): NportBestand.Ergebnis? =
        sec(NportBestand.secDocumentUrl(cik, nummer), MAX_MELDUNG)?.let(NportBestand::readFrom)

    // Fund by name: the SEC's full-text search finds the filings of the series even where the fund list does not carry the symbol
    // (series of small providers in a shared trust). The latest filing counts only if the name of the series matches the name
    // of the fund; at most three documents are checked, two searches (full name, then without ETF at the end).
    private suspend fun holdingsByName(name: String): NportBestand.Ergebnis? {
        for (suche in NportBestand.searchNames(name)) {
            val treffer = sec(NportBestand.fullTextSearchUrl(suche), MAX_SUCHE)?.let(NportBestand::searchMatches).orEmpty()
            if (treffer.isEmpty()) continue
            for (f in treffer.take(3)) {
                val e = documentOf(f.cik, f.nummer) ?: continue
                if (NportBestand.isSeriesNameMatch(name, e.fonds)) return e
            }
            return null
        }
        return null
    }

    // Complete holdings for a symbol; null for a symbol without US fund, without filing or without response. First the SEC's
    // fund list (symbol to series, feed of the series); if the symbol is missing there or the filing is, the search by the fund's name. A
    // failure is remembered for 30 minutes, a success for one day.
    // Everything, including reading the responses (fund list with 1.2 MB, filing with several MB), runs on Default: the query
    // came from the UI, and the responses were parsed on the main thread.
    suspend fun holdingOf(symbol: String, name: String = ""): NportBestand.Ergebnis? = withContext(Dispatchers.Default) { sperre.withLock {
        val jetzt = uhr()
        val schluessel = symbol + "|" + name
        bestaende[schluessel]?.takeIf { jetzt - it.first < if (it.second == null) 1_800_000L else TAG_MS }?.let { return@withLock it.second }
        if (!NportBestand.usTicker(symbol)) { bestaende[schluessel] = jetzt to null; return@withLock null }
        val liste = serien?.takeIf { jetzt - it.first < TAG_MS }?.second
            ?: sec(NportBestand.LISTE_ADRESSE, MAX_LISTE)?.let(NportBestand::fundSeries)?.takeIf { it.isNotEmpty() }?.also { serien = jetzt to it }
        val serie = liste?.let { NportBestand.seriesForSymbol(it, symbol) }
        var ergebnis = serie?.let { s ->
            sec(NportBestand.feedUrl(s.serieId), MAX_FEED)?.let(NportBestand::latestNportFiling)?.let { m -> documentOf(s.cik, m.nummer) }
        }
        if (ergebnis == null && name.isNotBlank() && !AbrufAblage.isBlocked("q:sec")) ergebnis = holdingsByName(name)
        bestaende[schluessel] = jetzt to ergebnis
        ergebnis
    } }
}
