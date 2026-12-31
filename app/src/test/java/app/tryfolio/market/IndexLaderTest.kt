package app.tryfolio.market

import app.tryfolio.market.IndexStand.Wert
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// [Globus Boersen 0.73] Loading: retry individually, time limit, limited concurrency, cache without false freshness
class IndexLaderTest {
    private val heute = LocalDate.of(2026, 11, 9)
    // Clock without real time: every call advances ten milliseconds, so the loader's pauses run without waiting
    private fun clockText(start: Long = 1_000_000L): () -> Long { val z = java.util.concurrent.atomic.AtomicLong(start); return { z.addAndGet(10L) } }

    private fun quelle(id: String, land: String, zeitMs: Long = 2_000L, p: Double = 0.5) =
        BoersenDirekt.Quelle(id, listOf(land), id, "https://x.test/$id", zeitMs = zeitMs, parse = { BoersenDirekt.Stand(p, 100.0, heute) })

    private fun loaderFor(
        scope: CoroutineScope, quellen: List<BoersenDirekt.Quelle>, datei: StringBuilder = StringBuilder(), jetzt: () -> Long = clockText(),
        holen: suspend (BoersenDirekt.Quelle) -> String?,
    ) = IndexLader(scope, { heute }, jetzt, { datei.toString().ifEmpty { null } }, { datei.setLength(0); datei.append(it) }, holen, quellen, ersteMs = 5L, gueltigMs = 1_800_000L)

    @Test(timeout = 20_000)
    fun failedSourceIsRetriedAlone() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val versuche = ConcurrentHashMap<String, AtomicInteger>()
        val l = loaderFor(scope, listOf(quelle("a", "AA"), quelle("b", "BB"))) { q ->
            val n = versuche.getOrPut(q.id) { AtomicInteger() }.incrementAndGet()
            if (q.id == "b" && n < 3) null else "ok"
        }
        l.triggerRefresh()
        l.pendingJob()!!.join()
        assertEquals(1, versuche["a"]!!.get())
        assertEquals(3, versuche["b"]!!.get())
        assertEquals(setOf("AA", "BB"), l.staende.value.keys)
        assertEquals(0, l.errorCountOf("b"))
        scope.coroutineContext[Job]!!.cancel()
    }

    @Test(timeout = 20_000)
    fun dead_exchangeDoesNotHoldUpOthers() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val l = loaderFor(scope, listOf(quelle("tot", "RU", zeitMs = 50L), quelle("lebt", "UA"))) { q ->
            if (q.id == "tot") { delay(60_000L); "ok" } else "ok"
        }
        l.triggerRefresh()
        // the live exchange is there before the dead one has reached its time limit
        var n = 0
        while ("UA" !in l.staende.value && n++ < 200) delay(5)
        assertNotNull(l.staende.value["UA"])
        assertNull(l.staende.value["RU"])
        scope.coroutineContext[Job]!!.cancel()
    }

    @Test(timeout = 20_000)
    fun atMostFourConcurrentFetches() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val aktiv = AtomicInteger(); val maximal = AtomicInteger()
        val l = loaderFor(scope, (1..10).map { quelle("q$it", "L$it") }) {
            val a = aktiv.incrementAndGet()
            maximal.updateAndGet { m -> maxOf(m, a) }
            delay(30)
            aktiv.decrementAndGet()
            "ok"
        }
        l.triggerRefresh()
        l.pendingJob()!!.join()
        assertEquals(10, l.staende.value.size)
        assertTrue("gleichzeitig: ${maximal.get()}", maximal.get() in 2..4)
        scope.coroutineContext[Job]!!.cancel()
    }

    @Test(timeout = 20_000)
    fun fileStateWithoutRussiaIsNotFresh() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        // stored: only Ukraine, fetched two hours ago; Russia is missing
        val vor2h = 1_000_000L - 2 * 3_600_000L
        val datei = StringBuilder(IndexStand.writeOut(mapOf("UA" to mapOf("direkt:pfts" to Wert("UA", "direkt:pfts", 0.1, 400.0, heute, vor2h)))))
        val geholt = ConcurrentHashMap.newKeySet<String>()
        val l = loaderFor(scope, listOf(quelle("moex", "RU"), quelle("pfts", "UA")), datei) { q -> geholt += q.id; "ok" }
        l.triggerRefresh()
        l.pendingJob()!!.join()
        assertTrue("moex" in geholt && "pfts" in geholt)
        assertNotNull(l.staende.value["RU"])
        scope.coroutineContext[Job]!!.cancel()
    }

    @Test(timeout = 20_000)
    fun recentFetchRestsUntilNextDue() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val datei = StringBuilder(IndexStand.writeOut(mapOf("UA" to mapOf("direkt:pfts" to Wert("UA", "direkt:pfts", 0.1, 400.0, heute, 1_000_000L - 60_000L)))))
        val geholt = ConcurrentHashMap.newKeySet<String>()
        val l = loaderFor(scope, listOf(quelle("pfts", "UA")), datei) { q -> geholt += q.id; "ok" }
        l.triggerRefresh()
        l.pendingJob()!!.join()
        assertTrue(geholt.isEmpty())
        assertEquals(0.1, l.staende.value["UA"]!!.prozent, 1e-9)
        scope.coroutineContext[Job]!!.cancel()
    }

    @Test(timeout = 20_000)
    fun yahooAndDirectValuesAreMerged() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val datei = StringBuilder()
        val l = loaderFor(scope, listOf(quelle("brvm", "SN", p = 0.22)), datei) { "ok" }
        l.enterInto(listOf(Wert("DE", "yahoo", 1.5, 26000.0, heute, 1L), Wert("SN", "yahoo-etf", 9.0, null, heute, 1L)))
        l.triggerRefresh()
        l.pendingJob()!!.join()
        val s = l.staende.value
        assertEquals(1.5, s["DE"]!!.prozent, 1e-9)
        // the real index takes precedence over the ETF
        assertEquals(0.22, s["SN"]!!.prozent, 1e-9)
        assertEquals(setOf("DE", "SN"), l.percentagesOf().keys)
        // the cache holds both states of SN with time and date
        assertEquals(3, IndexStand.readFrom(datei.toString()).values.sumOf { it.size })
        scope.coroutineContext[Job]!!.cancel()
    }

    @Test(timeout = 20_000)
    fun repeatedSilenceReportsTheCountry() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val l = loaderFor(scope, listOf(quelle("still", "RU"), quelle("lebt", "UA"))) { q -> if (q.id == "still") null else "ok" }
        assertTrue(l.stumm.value.isEmpty())
        l.triggerRefresh()
        l.pendingJob()!!.join()
        assertEquals(setOf("RU"), l.stumm.value)
        assertNull(l.staende.value["RU"])
        scope.coroutineContext[Job]!!.cancel()
    }

    @Test(timeout = 20_000)
    fun nonsenseValuesAreDiscarded() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val l = loaderFor(scope, listOf(quelle("x", "XX", p = 64.7))) { "ok" }
        l.triggerRefresh()
        // five failed attempts, then rest until the next trigger
        l.pendingJob()!!.join()
        assertTrue(l.staende.value.isEmpty())
        assertEquals(IndexLader.MAX_FEHLER, l.errorCountOf("x"))
        scope.coroutineContext[Job]!!.cancel()
    }
}
