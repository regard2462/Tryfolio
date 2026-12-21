package app.tryfolio.market

import app.tryfolio.engine.FaktenFilter
import app.tryfolio.engine.Kapitalverwendung
import app.tryfolio.engine.QuellenAbweichung
import app.tryfolio.engine.VerwaesserungText
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

// [0.90] A company's companyfacts (3 to 8 MB) are fetched only once per company and kept only as an excerpt (FaktenFilter): capital allocation,
// authorized shares, deviation marker and SEC fallback previously each read them with their own fetch and their own tree, the tree of the whole file needs
// a multiple of the text. Now there is one fetch, one pass without a tree and an excerpt of a few hundred KB that all readers read like the
// whole file. The excerpt stays in memory for twelve hours (at most HOECHSTENS companies), also "no data" (404); errors and blocks
// are not remembered.
object FirmaFakten {
    private const val GUELTIG_MS = 12 * 3_600_000L
    private const val HOECHSTENS = 6

    // Excerpt of the file; text is null with 404 or an unreadable file (final), fehler on a network error or block (again later)
    class Auszug(val text: String?, val fehler: Boolean = false)

    val BEGRIFFE: Set<String> by lazy { Kapitalverwendung.BEGRIFFE + VerwaesserungText.BEGRIFFE + QuellenAbweichung.BEGRIFFE + SecRueckfall.BEGRIFFE }

    private val speicher = ConcurrentHashMap<String, Pair<Long, String?>>()
    private val sperren = ConcurrentHashMap<String, Mutex>()

    private fun keyOf(cik: String) = cik.trim().trimStart('0')

    // Memory only (null: nothing or something expired remembered)
    fun remembered(cik: String, jetzt: Long = System.currentTimeMillis()): Auszug? =
        speicher[keyOf(cik)]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { Auszug(it.second) }

    // lade: one fetch of the file (the SEC's answer); null on a network error. Throws the block if the SEC has refused (then an excerpt with fehler).
    suspend fun fetchOrGet(cik: String, jetzt: Long = System.currentTimeMillis(), lade: suspend () -> MarketApi.Antwort?): Auszug {
        val k = keyOf(cik)
        return sperren.getOrPut(k) { Mutex() }.withLock {
            remembered(cik, jetzt)?.let { return@withLock it }
            val a = try {
                lade()
            } catch (e: FirmaSec.Gesperrt) {
                null
            } ?: return@withLock Auszug(null, fehler = true)
            when {
                a.ok -> {
                    val auszug = FaktenFilter.filterItems(a.text.orEmpty(), BEGRIFFE)
                    rememberIt(k, jetzt, auszug)
                    Auszug(auszug)
                }
                a.code == 404 -> { rememberIt(k, jetzt, null); Auszug(null) }
                else -> Auszug(null, fehler = true)
            }
        }
    }

    private fun rememberIt(k: String, jetzt: Long, auszug: String?) {
        speicher[k] = jetzt to auszug
        if (speicher.size > HOECHSTENS) speicher.entries.minByOrNull { it.value.first }?.let { speicher.remove(it.key) }
    }

    // Only for tests
    internal fun resetState() { speicher.clear() }
}
