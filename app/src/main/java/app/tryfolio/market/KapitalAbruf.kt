package app.tryfolio.market

import app.tryfolio.engine.Kapitalverwendung
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

// [0.83] Fetch of the companyfacts of a US company (one file, about 4 to 5 MB) for capital allocation and debt maturities.
// Runs like the other company modules via FirmaSec (identifier with contact, at most five fetches per second, no fetches during
// a block after 403 or 429). Results stay in memory for twelve hours, also "no data" (404 or nothing usable);
// network errors and blocks are not remembered.
object KapitalAbruf {
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, Kapitalverwendung.Ergebnis?>>()
    private const val GUELTIG_MS = 12 * 3_600_000L
    private const val MAX_BYTES = 16_000_000

    // [0.88] Memory only, no fetch (null if nothing or expired data is remembered)
    fun remembered(cik: String, jetzt: Long = System.currentTimeMillis()): Kapitalverwendung.Ergebnis? =
        speicher[cik]?.takeIf { jetzt - it.first < GUELTIG_MS }?.second

    fun addressFrom(cik: String): String = SecRueckfall.companyFactsUrl(cik.trim().toLongOrNull() ?: 0L)

    suspend fun loadFrom(cik: String, kennung: String, jetzt: Long = System.currentTimeMillis()): Kapitalverwendung.Ergebnis? = sperre.withLock {
        speicher[cik]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return@withLock it.second }
        // [0.90] One file per company for all readers (FirmaFakten): extract instead of the whole companyfacts
        val f = FirmaFakten.fetchOrGet(cik, jetzt) { FirmaSec.buildRequest(addressFrom(cik), kennung, max = MAX_BYTES) }
        if (f.fehler) return@withLock null
        // [0912] Authorized versus issued shares from the same companyfacts (no second fetch)
        if (f.text != null) runCatching { VerwaesserungAbruf.dilutionFromFacts(cik, f.text, jetzt) }
        val erg = f.text?.let { Kapitalverwendung.parseWithDefaults(it)?.let { g -> Kapitalverwendung.calculateIt(g, cik) } }
        speicher[cik] = jetzt to erg
        erg
    }
}
