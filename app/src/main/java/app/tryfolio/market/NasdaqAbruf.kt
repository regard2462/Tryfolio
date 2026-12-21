package app.tryfolio.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Like runCatching, but passes on a cancellation by the caller so that it is not counted as an error
inline fun <T> rethrowCancellation(block: () -> T): Result<T> =
    runCatching(block).onFailure { if (it is CancellationException) throw it }

// Fetches from Nasdaq: cache per address as an immutable map, fresh hits are
// read without a lock and return without waiting. Pause after failures for all addresses
// (15 minutes, doubled for each further failure, at most four hours) and minimum interval between
// fetches. Cancellation by the caller is passed on, does not count as a failure and sets no pause.
class NasdaqAbruf(
    private val netz: suspend (String) -> MarketApi.Antwort,
    private val uhr: () -> Long = { System.currentTimeMillis() },
    private val abstandMs: Long = 250L,
    // Storage of the pause on the device (AbrufAblage): it also applies after an app restart. null: memory only.
    private val sperre: app.tryfolio.engine.Abrufgedaechtnis.Dienst? = null,
    // If set: a hit without data (404, empty or unreadable response) pauses only this long and does not count as an error.
    // Otherwise a single empty day (previous week) blocked all further weeks for 15 minutes to four hours.
    private val leerPauseMs: Long? = null,
) {
    @Volatile private var speicher: Map<String, Pair<Long, Any>> = emptyMap()
    private val lock = Mutex()
    @Volatile private var pauseBis = 0L
    private var fehler = 0
    private var letzterAbruf = 0L

    init { NasdaqAbrufe.alle.add(this) }

    // Network back: only the short pause after a missing connection is dropped; pauses after refusals remain
    fun onNetworkRestored() { if (fehler == 0) pauseBis = 0L }

    // true as long as no request goes out after errors
    fun isPaused(): Boolean = uhr() < pauseBis || lockedUntil() > uhr()

    // Own pause and that of the source (Retry-After after 429, remembered by the sources' interceptor)
    private fun lockedUntil(): Long = sperre?.let { maxOf(it.blockedUntil(SPERRE), it.blockedUntil(SPERRE_QUELLE)) } ?: 0L

    suspend fun <T : Any> fetchOrGet(adresse: String, haltbar: (abgerufenMs: Long) -> Long, lesen: (String) -> T?): T? {
        // return a fresh response directly, without waiting for running fetches
        @Suppress("UNCHECKED_CAST")
        speicher[adresse]?.takeIf { uhr() - it.first < haltbar(it.first) }?.let { return it.second as T }
        return lock.withLock {
            // another call may have stored something in the meantime
            @Suppress("UNCHECKED_CAST")
            val frisch = speicher[adresse]?.takeIf { uhr() - it.first < haltbar(it.first) }?.second as T?
            if (frisch != null) return@withLock frisch
            @Suppress("UNCHECKED_CAST")
            val alter = speicher[adresse]?.second as T?
            // during the pause no new fetch, only the old state (even if expired) or null
            if (isPaused()) return@withLock alter
            if (abstandMs > 0) {
                val warten = abstandMs - (uhr() - letzterAbruf)
                if (warten > 0) delay(warten)
            }
            val abgerufen = uhr()
            letzterAbruf = abgerufen
            val antwort = try {
                netz(adresse)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                MarketApi.Antwort(0, null)
            }
            val gelesen = if (antwort.ok) antwort.text?.let(lesen) else null
            if (gelesen != null) {
                fehler = 0
                sperre?.markSuccess(SPERRE)
                speicher = speicher + (adresse to (abgerufen to gelesen))
                return@withLock gelesen
            }
            // No connection is not an error of the source: short pause, not counted and not remembered across a restart.
            // Otherwise quarterly figures stayed empty for 15 minutes to hours after the outage.
            if (antwort.code == 0) { pauseBis = uhr() + NETZ_PAUSE_MS; return@withLock alter }
            fehler += 1
            val eigene = (15L shl (fehler - 1).coerceAtMost(4)) * 60_000L
            pauseBis = uhr() + eigene
            // A refusal (no connection, 429, 403, 5xx, error page instead of data) stays remembered across a restart, the old
            // state remains visible. A hit without data (404, empty response) pauses only in this session.
            val abgelehnt = antwort.code == 0 || app.tryfolio.engine.Abrufgedaechtnis.isRejected(antwort.code) ||
                app.tryfolio.engine.Abrufgedaechtnis.isHtmlInsteadOfData(antwort.text)
            if (!abgelehnt && leerPauseMs != null) { fehler = 0; pauseBis = uhr() + leerPauseMs; return@withLock alter }
            if (abgelehnt) sperre?.let { pauseBis = maxOf(pauseBis, it.rejectionOf(SPERRE, antwort.code, antwort.kopf["retry-after"], eigene)) }
            alter
        }
    }

    private companion object {
        const val NETZ_PAUSE_MS = 10_000L
        const val SPERRE = "nasdaq"
        const val SPERRE_QUELLE = "q:nasdaq"
    }
}

// All Nasdaq fetchers (calendar, Greeks, review, insider, option chains ...): the "network back" notification reaches all of them
internal object NasdaqAbrufe {
    val alle = java.util.concurrent.CopyOnWriteArrayList<NasdaqAbruf>()
    fun onNetworkRestored() { for (a in alle) runCatching { a.onNetworkRestored() } }
}
