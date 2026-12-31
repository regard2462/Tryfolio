package app.tryfolio.market

import app.tryfolio.engine.QuellenAbweichung
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

// [0.88] The SEC figures from the companyfacts of a US company for the deviation marker (engine/QuellenAbweichung.kt). Runs like the other
// company building blocks via FirmaSec (app identifier with the entered contact address, at most five fetches per second, no
// fetches during a block after 403 or 429). The result stays in memory for twelve hours; network errors and blocks are not remembered.
internal object SecAbweichungAbruf {
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, List<QuellenAbweichung.SecWert>>>()
    private const val GUELTIG_MS = 12 * 3_600_000L
    private const val MAX_BYTES = 16_000_000

    suspend fun loadFrom(cik: String, kennung: String, jetzt: Long = System.currentTimeMillis()): List<QuellenAbweichung.SecWert>? = sperre.withLock {
        speicher[cik]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return@withLock it.second }
        // [0.90] One file per company for all readers (FirmaFakten): extract instead of the whole companyfacts
        val f = FirmaFakten.fetchOrGet(cik, jetzt) { FirmaSec.buildRequest(KapitalAbruf.addressFrom(cik), kennung, max = MAX_BYTES) }
        if (f.fehler) return@withLock null
        val liste = f.text?.let { t -> withContext(Dispatchers.Default) { QuellenAbweichung.parseSecValues(t) } } ?: emptyList()
        speicher[cik] = jetzt to liste
        liste
    }
}
