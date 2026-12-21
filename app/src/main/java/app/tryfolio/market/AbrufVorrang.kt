package app.tryfolio.market

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.coroutineContext

// [0.81] Priority for price and chart of the opened page. When a security page is opened, price, chart and about
// a dozen side fetches (metrics, news, volatility, dividends) start at the same time. OkHttp allows only five concurrent requests per host,
// the rest wait in the queue, without priority. Whoever runs with this element in the context bypasses the gate; all other
// fetches to the same host occupy at most NEBEN slots. This way slots always stay free for price and chart. The number of
// fetches and the pauses per source do not change.
class AbrufVorrang : AbstractCoroutineContextElement(AbrufVorrang) {
    companion object Key : CoroutineContext.Key<AbrufVorrang>
}

// Shared marker: withContext(AbrufVorrangMarke) { ... }
val AbrufVorrangMarke: CoroutineContext = AbrufVorrang()

// Side fetches limited per host, fetches with priority run freely. Pure Kotlin class (no OkHttp, so that the iOS version uses it too).
internal class HostSchleuse(private val neben: Int = NEBEN) {
    private val tore = ConcurrentHashMap<String, Semaphore>()

    // Highest number of concurrent side fetches per host since the start (for the test)
    private val laeuft = ConcurrentHashMap<String, Int>()
    private val spitzen = ConcurrentHashMap<String, Int>()

    fun topOf(host: String): Int = spitzen[host] ?: 0

    suspend fun <T> withHostPriority(host: String, abruf: suspend () -> T): T {
        if (coroutineContext[AbrufVorrang] != null) return abruf()
        val tor = tore.computeIfAbsent(host) { Semaphore(neben) }
        return tor.withPermit {
            val n = laeuft.merge(host, 1) { a, b -> a + b } ?: 1
            spitzen.merge(host, n) { a, b -> maxOf(a, b) }
            try { abruf() } finally { laeuft.merge(host, -1) { a, b -> a + b } }
        }
    }

    companion object {
        // OkHttp has five slots per host; two stay reserved for price and chart
        const val NEBEN = 3
    }
}

// One fetch per key: whoever requests the same fetch while it is running gets its result (for example volatility and
// historical volatility, which both fetch the same annual series). The fetch keeps running in the repository's scope even if one
// waiter cancels; it keeps the priority of the first requester.
internal class GeteilteAbrufe<K : Any, V>(private val bereich: CoroutineScope) {
    private val laufend = ConcurrentHashMap<K, Deferred<V>>()

    private val zaehler = java.util.concurrent.atomic.AtomicInteger()

    // Number of fetches actually started (for the test)
    val gestartet: Int get() = zaehler.get()

    suspend fun fetchOrGet(schluessel: K, abruf: suspend () -> V): V {
        val kontext = if (coroutineContext[AbrufVorrang] != null) AbrufVorrangMarke else EmptyCoroutineContext
        var neu = false
        val d = laufend.computeIfAbsent(schluessel) {
            neu = true
            bereich.async(kontext, start = CoroutineStart.LAZY) { abruf() }
        }
        if (neu) {
            zaehler.incrementAndGet()
            d.invokeOnCompletion { laufend.remove(schluessel, d) }
            d.start()
        }
        return d.await()
    }
}
