package app.tryfolio.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// [0.88 wave 3] Fetch of the ESEF financial statements (computation part and readers in EsefRueckfall.kt). Per security at most three fetches from filings.xbrl.org
// (list, file) and one from GLEIF, at least two seconds between two fetches from filings.xbrl.org. The identifier is the app identifier with project link
// (Browserkennung.esefUserAgent), as the service's documentation requests; nothing personal is sent along. With 403 or 429 the block of the AbrufAblage (q:esef) applies: until it ends the app makes no more calls.
class EsefAbruf(private val api: MarketApi, private val uhr: () -> Long = System::currentTimeMillis) {
    private val sperre = Mutex()
    private var letzter = 0L
    private class Gelesen(val stand: EsefRueckfall.Stand?)
    private val gescheitert = HashMap<String, Long>()

    private suspend fun pause() {
        val warte = letzter + EsefRueckfall.PAUSE_MS - uhr()
        if (warte > 0) delay(warte)
        letzter = uhr()
    }

    private suspend fun text(adresse: String, kopf: Map<String, String> = emptyMap()): String? {
        if (AbrufAblage.isBlocked(EsefRueckfall.SPERRE)) return null
        pause()
        val a = runCatching { api.buildRequest(adresse, kopf, max = 300_000) }.getOrElse { if (it is CancellationException) throw it else return null }
        if (a.code == 403 || a.code == 429) { AbrufAblage.rejectionOf(EsefRueckfall.SPERRE, a.code, a.kopf["retry-after"]); return null }
        return a.takeIf { it.ok }?.text
    }

    // Metrics of the latest financial statement for an ISIN; Stand.leer if there is nothing at GLEIF or filings.xbrl.org; null on a block or
    // network error (then nothing is remembered, the next call tries again)
    suspend fun loadFrom(isin: String): EsefRueckfall.Stand? = sperre.withLock {
        val jetzt = uhr()
        gescheitert[isin]?.let { if (jetzt - it < 6 * 3_600_000L) return@withLock null }
        val lei = runCatching { api.buildRequest(Gleif.leiSearchUrl(isin), mapOf("Accept" to "application/vnd.api+json"), max = 500_000) }
            .getOrElse { if (it is CancellationException) throw it else return@withLock null }
            .takeIf { it.ok }?.text?.let { Gleif.parseLeiRecord(it)?.lei } ?: return@withLock null
        var liste = emptyList<EsefRueckfall.Filing>()
        var geantwortet = false
        for (v in 0..1) {
            val t = text(EsefRueckfall.filingsUrl(lei, v)) ?: if (AbrufAblage.isBlocked(EsefRueckfall.SPERRE)) return@withLock null else continue
            geantwortet = true
            liste = EsefRueckfall.filings(t)
            if (liste.isNotEmpty()) break
        }
        // No answer (network, error code): remember nothing. Answer without a statement: remember empty.
        if (!geantwortet) { gescheitert[isin] = jetzt; return@withLock null }
        if (liste.isEmpty()) return@withLock EsefRueckfall.emptyOne(jetzt)
        if (AbrufAblage.isBlocked(EsefRueckfall.SPERRE)) return@withLock null
        pause()
        // The file itself: null means error or refusal (remember nothing, do not try again for six hours), a Gelesen without
        // Stand means: read, but without usable metrics (remember empty)
        val gelesen = runCatching {
            api.streamOf(liste.first().jsonUrl) { ein -> Gelesen(EsefRueckfall.metricsFor(java.io.InputStreamReader(ein, Charsets.UTF_8), jetzt)) }
        }.getOrElse { if (it is CancellationException) throw it else return@withLock null }
        if (gelesen == null) { gescheitert[isin] = jetzt; return@withLock null }
        gelesen.stand ?: EsefRueckfall.emptyOne(jetzt)
    }
}
