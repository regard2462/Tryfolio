package app.tryfolio.market

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

// Fetches from FRED and ALFRED: the terms forbid storing and caching. Simultaneous requests with
// the same key (several parts of a view build up at the same time) share one fetch; after it ends
// nothing remains, the next request fetches again.
object FredAbruf {
    private val laufend = HashMap<String, CompletableDeferred<Any?>>()

    @Suppress("UNCHECKED_CAST")
    suspend fun <T> geteilt(schluessel: String, laden: suspend () -> T): T {
        while (true) {
            val (d, selbst) = synchronized(laufend) {
                laufend[schluessel]?.let { it to false } ?: (CompletableDeferred<Any?>().also { laufend[schluessel] = it } to true)
            }
            if (selbst) {
                try {
                    val e = laden()
                    d.complete(e)
                    return e
                } catch (t: Throwable) {
                    d.completeExceptionally(t)
                    throw t
                } finally {
                    synchronized(laufend) { if (laufend[schluessel] === d) laufend.remove(schluessel) }
                }
            }
            val r = runCatching { d.await() }
            if (r.isSuccess) return r.getOrThrow() as T
            val f = r.exceptionOrNull()
            // If the first fetch was aborted, this one tries itself; every other error applies here too
            if (f is CancellationException && currentCoroutineContext().isActive) continue
            throw f!!
        }
    }

    // Number of shared fetches currently running (for tests: after the end it is zero)
    internal fun runningCount(): Int = synchronized(laufend) { laufend.size }
}
