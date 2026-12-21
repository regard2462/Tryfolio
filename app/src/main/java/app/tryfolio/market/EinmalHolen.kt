package app.tryfolio.market

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// [0.81] One fetch for all waiting callers (for instance cookie and crumb from Yahoo). Whoever waits gets the result of the attempt that
// was just running; if it failed, not every waiting caller tries the same again in turn (with a hanging server that would be
// number of waiting callers times the timeout). If the fetching call is cancelled, the lock is free and the next one fetches itself. A call that
// comes after a failed attempt tries anew.
internal class EinmalHolen<T : Any>(private val holen: suspend () -> T?) {
    private val sperre = Mutex()
    @Volatile var wert: T? = null
        private set
    // Counts completed attempts (with or without a result), not cancelled ones
    @Volatile private var versuche = 0

    suspend fun getOrFetch(): T? {
        wert?.let { return it }
        val vorher = versuche
        return sperre.withLock {
            wert?.let { return@withLock it }
            // An attempt completed while this call was waiting and brought nothing: share the result
            if (versuche != vorher) return@withLock null
            val neu = holen()
            wert = neu
            versuche++
            neu
        }
    }

    // Forget the value, but only if it is still the one that did not work; one fetched anew in the meantime stays.
    fun discardStore(gesehen: T?) {
        if (wert == gesehen) wert = null
    }
}
