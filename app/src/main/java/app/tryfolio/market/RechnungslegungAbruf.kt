package app.tryfolio.market

import app.tryfolio.engine.Historie078
import app.tryfolio.engine.Rechnungslegung
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

// [0.86] A company's accounting standards at the SEC: two small fetches (companyconcept of total assets, first us-gaap, then ifrs-full)
// instead of the whole companyfacts file. A response means the namespace occurs for the company; 404 means it is missing. Runs via
// FirmaSec (identifier with contact, at most five fetches per second, no fetches during a block after 403 or 429). Results
// stay in memory for one day, including "unknown" (both 404); network errors and blocks are not remembered.
object RechnungslegungAbruf {
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, Rechnungslegung.Standard>>()
    private const val GUELTIG_MS = 24 * 3_600_000L
    private const val MAX_BYTES = 2_000_000

    suspend fun standardSelection(cik: String, kennung: String, jetzt: Long = System.currentTimeMillis()): Rechnungslegung.Standard? = sperre.withLock {
        speicher[cik]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return@withLock it.second }
        // null: no response (error, block); false: 404; true: present
        suspend fun da(namensraum: String): Boolean? {
            val a = try {
                FirmaSec.buildRequest(Historie078.conceptUrl(cik, namensraum, "Assets"), kennung, max = MAX_BYTES)
            } catch (e: FirmaSec.Gesperrt) {
                return null
            }
            return when {
                a.ok -> true
                a.code == 404 -> false
                else -> null
            }
        }
        val us = da(Rechnungslegung.NAMENSRAUM_US) ?: return@withLock null
        val ifrs = if (us) false else da(Rechnungslegung.NAMENSRAUM_IFRS) ?: return@withLock null
        val st = Rechnungslegung.standardFromProbes(us, ifrs)
        speicher[cik] = jetzt to st
        st
    }
}
