package app.tryfolio.market

import app.tryfolio.engine.Ersatzquellen
import app.tryfolio.engine.Fruehindikatoren
import app.tryfolio.engine.KongressBestand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap

// Fetches of the fallback sources (since 5.92, computation part in engine/Ersatzquellen.kt): CAPE from shillerdata.com, margin
// debt and monthly series from FRED, supply chain index of the New York Fed, mentions on Hacker News and Mastodon
// and newer Senate reports via an open mirror. All fetches run with an ordinary Chrome identifier,
// without anything about the person. Whatever does not answer keeps the last state.
class Ersatzabrufe(private val api: MarketApi) {

    companion object {
        // Identifier of all fetches of the app (since 0.69 the Chrome identifier as with Yahoo), nothing about the person.
        val KENNUNG: String get() = MarketApi.BROWSER_UA
    }

    private val kopf = mapOf("User-Agent" to KENNUNG)

    private class Speicher<T>(val dauer: Long) {
        val sperre = Mutex()
        @Volatile var stand: Pair<Long, T>? = null
    }

    // Monthly data: one to three days are enough.
    private val cape = Speicher<Ersatzquellen.Cape?>(3 * 86_400_000L)
    // FRED series (margin, freight, rail, semiconductors) do not stay in storage: FRED's terms forbid it.
    // Only the New York Fed's GSCPI is kept for twelve hours.
    private val gscpi = Speicher<Ersatzquellen.Signal?>(12 * 3_600_000L)
    private val netz = ConcurrentHashMap<String, Pair<Long, Netz?>>()
    private val netzSperre = Mutex()

    // Take the stored state as long as it is fresh; otherwise load. An empty result keeps the last state.
    private suspend fun <T> fetchOrGet(s: Speicher<T>, neu: Boolean, leer: (T) -> Boolean, laden: suspend () -> T): T? = s.sperre.withLock {
        val now = System.currentTimeMillis()
        s.stand?.takeIf { !neu && now - it.first < s.dauer }?.let { return@withLock it.second }
        val wert = runCatching { laden() }.getOrNull()
        if (wert != null && !leer(wert)) { s.stand = now to wert; wert } else s.stand?.second ?: wert
    }

    private fun heute() = LocalDate.now(ZoneOffset.UTC)

    private suspend fun fredAnnualSeries(reihe: String, von: LocalDate): List<Pair<Long, Double>> =
        FredAbruf.geteilt(Ersatzquellen.fredUrl(reihe, von)) {
            api.buildRequest(Ersatzquellen.fredUrl(reihe, von), kopf + ("Accept" to "text/csv")).takeIf { it.ok }?.text
                ?.let(Fruehindikatoren::parseFredSeries).orEmpty()
        }

    // Shiller P/E: first the page, then the linked file (a good 1.5 MB).
    suspend fun cape(neu: Boolean = false): Ersatzquellen.Cape? = fetchOrGet(cape, neu, { it == null }) {
        val seite = api.buildRequest(Ersatzquellen.SHILLER_SEITE, kopf + ("Accept" to "text/html"), max = 2_000_000).takeIf { it.ok }?.text ?: return@fetchOrGet null
        val link = Ersatzquellen.shillerLink(seite) ?: Quellen.failUnexpected("uswirtschaft", "shiller link")
        val bytes = api.fileOf(link, 8_000_000, kopf) ?: return@fetchOrGet null
        withContext(Dispatchers.Default) { Ersatzquellen.parseCape(bytes) } ?: Quellen.failUnexpected("uswirtschaft", "shiller xls")
    }

    // Margin debt since 1997 (quarters, a good 100 rows): the latest growth and the history with the highs of 2000 and 2021.
    suspend fun margin(neu: Boolean = false): Ersatzquellen.Margin? =
        runCatching { Ersatzquellen.margin(fredAnnualSeries(Ersatzquellen.MARGIN_REIHE, LocalDate.of(1997, 1, 1))) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()

    // Supply chains, freight, rail and semiconductors, all at the same time.
    suspend fun signalsOf(neu: Boolean = false): Map<String, Ersatzquellen.Signal> =
        coroutineScope {
            val fredTeile = Ersatzquellen.FRED_SIGNALE.map { (k, reihe) ->
                async { runCatching { Ersatzquellen.yearComparison(k, fredAnnualSeries(reihe, heute().minusYears(3))) }.getOrNull() }
            }
            val gscpiTeil = async {
                fetchOrGet(gscpi, neu, { it == null }) {
                    runCatching {
                        val bytes = api.fileOf(Ersatzquellen.GSCPI_DATEI, 4_000_000, kopf) ?: return@runCatching null
                        val reihe = withContext(Dispatchers.Default) { Ersatzquellen.parseGscpi(bytes, heute()) }
                        if (reihe.isEmpty()) Quellen.failUnexpected("uswirtschaft", "gscpi")
                        Ersatzquellen.supplyChainSignal(reihe)
                    }.getOrNull()
                }
            }
            (fredTeile.awaitAll() + gscpiTeil.await()).filterNotNull().associateBy { it.schluessel }
        }

    // Mentions of a company: Hacker News (seven days and the four weeks before) and the hashtag on
    // mastodon.social (seven days). Stored for six hours per name.
    data class Netz(val begriff: String, val hn: Ersatzquellen.HackerNews?, val hashtag: String?, val mastodon: List<Ersatzquellen.TagNutzung>)

    suspend fun networkOf(name: String): Netz? {
        val begriff = Ersatzquellen.searchName(name).takeIf { it.length >= 3 } ?: return null
        val now = System.currentTimeMillis()
        netz[begriff]?.takeIf { now - it.first < 6 * 3_600_000L }?.let { return it.second }
        return netzSperre.withLock {
            netz[begriff]?.takeIf { now - it.first < 6 * 3_600_000L }?.let { return@withLock it.second }
            val sek = now / 1000
            val tag = Ersatzquellen.hashtag(name)
            val aus = coroutineScope {
                val woche = async { api.buildRequest(Ersatzquellen.hackerNewsUrl(begriff, sek - 7 * 86_400L), kopf).takeIf { it.ok }?.text?.let(Ersatzquellen::hackerNewsHits) }
                val fuenf = async { api.buildRequest(Ersatzquellen.hackerNewsUrl(begriff, sek - 35 * 86_400L), kopf).takeIf { it.ok }?.text?.let(Ersatzquellen::hackerNewsHits) }
                val masto = async { tag?.let { t -> api.buildRequest(Ersatzquellen.mastodonUrl(t), kopf).takeIf { it.ok }?.text?.let(Ersatzquellen::mastodonHistory) }.orEmpty() }
                val w = woche.await()
                val f = fuenf.await()
                Netz(begriff, if (w != null && f != null) Ersatzquellen.hackerNews(w, f) else null, tag, masto.await())
            }
            val leer = aus.hn == null && aus.mastodon.isEmpty()
            if (!leer) netz[begriff] = now to aus
            aus.takeUnless { leer }
        }
    }


}
