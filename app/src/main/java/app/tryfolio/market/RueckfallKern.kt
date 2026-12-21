package app.tryfolio.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Common core of the price sources with the person's key (Tiingo, Twelve Data), following the pattern of MassiveQuelle:
// silent without a key, key only as a header, quota via the Abrufkontingent (if it is used up,
// the source does not answer instead of waiting), responses six hours in memory. 401 means key
// rejected, 429 pause, 400/403/404 the provider does not know the security. abruf: address and headers, response with status.
abstract class RueckfallKern<D : Any>(
    private val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort,
    private val schluessel: () -> String,
    private val kontingent: () -> Abrufkontingent?,
    protected val uhr: () -> Long,
    private val gruppe: String,
) {
    companion object {
        const val TAG = 86_400_000L
        const val HALTEN_MS = 6 * 3_600_000L
        const val NETZ_PAUSE_MS = 5 * 60_000L
        const val LIMIT_PAUSE_MS = 60_000L
    }

    protected class Eintrag<T>(val zeit: Long, val wert: T)

    // Response of a fetch: text on success; fest = the provider has answered, but without data for this request
    protected class Ergebnis(val text: String?, val fest: Boolean)

    protected val sperre = Mutex()
    private val reihen = HashMap<String, Eintrag<D>>()
    private val eigenes by lazy { Abrufkontingent(null, uhr) }
    private var gemerktFuer = ""
    private var abgelehnt = ""
    private var pauseBis = 0L
    // Pause after a line error, separate from the pause after 429: if the system reports the network back, only this one is dropped
    @Volatile private var netzPauseBis = 0L

    fun clearNetworkPause() { netzPauseBis = 0L }

    // Last message for the page Zugaenge: NewsRepository.SCHLUESSEL, NewsRepository.LIMIT or null
    @Volatile var meldung: String? = null
        protected set

    // Headers with the key
    protected abstract fun headerOf(schluessel: String): Map<String, String>

    // Status of the response; providers that report errors in a response with status 200 override this
    protected open fun status(a: MarketApi.Antwort): Int = a.code

    // When the key changes: clear the subclass's further caches
    protected open fun discardStore() {}

    // Only valid under the lock. A different or removed key discards everything remembered.
    protected fun currentKey(): String? {
        val s = schluessel().trim()
        if (s != gemerktFuer) {
            reihen.clear(); discardStore(); gemerktFuer = s; pauseBis = 0L; netzPauseBis = 0L; meldung = null
        }
        return s.takeIf { it.isNotEmpty() && it != abgelehnt }
    }

    // Applies only under the lock. reserve: this many fetches must still be free in the quota (additional fetches leave
    // room for the prices). A minimum interval of the group (Abrufkontingent.warten) is waited out.
    protected suspend fun fetchOrGet(adresse: String, s: String, reserve: Long = 1): Ergebnis {
        val jetzt = uhr()
        if (jetzt < pauseBis || jetzt < netzPauseBis) return Ergebnis(null, false)
        val k = kontingent() ?: eigenes
        val w = k.waitTimeFor(gruppe)
        if (w in 1..5_000L) kotlinx.coroutines.delay(w)
        if (!k.allowed(gruppe, reserve)) return Ergebnis(null, false)
        k.bookEntry(gruppe)
        val a = try { abruf(adresse, headerOf(s)) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        val c = if (a == null) 0 else status(a)
        return when {
            a == null || c == 0 -> { netzPauseBis = jetzt + NETZ_PAUSE_MS; Ergebnis(null, false) }
            c == 401 -> { abgelehnt = s; meldung = NewsRepository.SCHLUESSEL; Ergebnis(null, false) }
            c == 429 -> { pauseBis = jetzt + LIMIT_PAUSE_MS; meldung = NewsRepository.LIMIT; Ergebnis(null, false) }
            c == 400 || c == 403 || c == 404 -> { meldung = null; Ergebnis(null, true) }
            c in 200..299 && a.text != null -> { meldung = null; Ergebnis(a.text, false) }
            else -> { netzPauseBis = jetzt + NETZ_PAUSE_MS; Ergebnis(null, false) }
        }
    }

    // A fetch under the lock with a valid key; null without a key
    protected suspend fun <T> keyedSources(block: suspend (String) -> T?): T? = sperre.withLock {
        val s = currentKey() ?: return@withLock null
        block(s)
    }

    // The data for a symbol of the source: from memory as long as it is fresh, otherwise loaded. null without
    // key, without quota or without response.
    protected suspend fun daten(ticker: String, laden: suspend (String) -> D?): D? = sperre.withLock {
        val s = currentKey() ?: return@withLock null
        val jetzt = uhr()
        reihen[ticker]?.takeIf { jetzt - it.zeit < HALTEN_MS }?.let { return@withLock it.wert }
        laden(s)?.also { reihen[ticker] = Eintrag(jetzt, it) }
    }
}
