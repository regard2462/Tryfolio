package app.tryfolio.market

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withTimeoutOrNull

// Additional searches besides Yahoo (e.g. the Moscow Exchange): they only supplement, the search does not wait for them. Altogether at most
// EXTERN_MS after the start. If Yahoo already has hits, the additional searches then get only GNADE_MS, so that the list appears right away.
internal object SucheFrist {
    const val EXTERN_MS = 4_000L
    const val GNADE_MS = 1_500L

    // vergangenMs: time since the start of the search; hauptDa: Yahoo has delivered hits. Returns what is there by then; the additional search
    // is cancelled afterwards (the fetch ends with it).
    suspend fun <T> awaitSupplement(zusatz: Deferred<List<T>>, hauptDa: Boolean, vergangenMs: Long, externMs: Long = EXTERN_MS, gnadeMs: Long = GNADE_MS): List<T> {
        val rest = if (hauptDa) minOf(gnadeMs, externMs - vergangenMs) else externMs - vergangenMs
        val r = if (rest <= 0) (if (zusatz.isCompleted) zusatz.await() else null) else withTimeoutOrNull(rest) { zusatz.await() }
        if (!zusatz.isCompleted) zusatz.cancel()
        return r.orEmpty()
    }
}
