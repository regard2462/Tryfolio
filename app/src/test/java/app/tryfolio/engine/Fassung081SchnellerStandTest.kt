package app.tryfolio.engine

import app.tryfolio.data.Range
import app.tryfolio.i18n.SchnellerStandTexte
import app.tryfolio.market.AbrufAblage
import app.tryfolio.market.AbrufVorrangMarke
import app.tryfolio.market.GeteilteAbrufe
import app.tryfolio.market.HostSchleuse
import app.tryfolio.market.MarketApi
import app.tryfolio.market.MarketRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// reopening a security page: price and chart have priority over the secondary fetches, run concurrently instead of one after another and fetch
// nothing twice. The network is invented (interceptor at the end of the chain, without connection); the source rules of the app (pauses,
// disabling) run before it unchanged. The order is checked via gates and counters, not via time thresholds.
class Fassung081SchnellerStandTest {

    // invented network: responses by address, log of the fetches, hooks to hold individual fetches
    private class FakeNetz(private val verzoegerungMs: Long = 0L) : Interceptor {
        class Eintrag(val art: String, val url: String, val start: Long, @Volatile var ende: Long = 0L)

        val protokoll = CopyOnWriteArrayList<Eintrag>()
        val gleichzeitig = AtomicInteger()
        @Volatile var spitze = 0
        // securities without an entry in the batch query (single fetch via the chart endpoint)
        val ohneSammel: MutableSet<String> = ConcurrentHashMap.newKeySet()
        // fetches with „events=div“ (secondary fetches of the page) stay hanging until the gate opens
        @Volatile var nebenTor: CountDownLatch? = null
        val nebenImFlug = AtomicInteger()
        // hook before the response, for example a gate that waits for a second fetch
        @Volatile var haken: (String) -> Unit = {}
        val t0 = System.nanoTime()

        fun numberFrom(art: String) = protokoll.count { it.art == art }

        override fun intercept(chain: Interceptor.Chain): Response {
            val r = chain.request()
            val url = r.url
            val pfad = url.encodedPath
            val s = url.toString()
            val art = when {
                pfad.contains("getcrumb") -> "crumb"
                pfad.contains("/v7/finance/quote") -> "kurs"
                s.contains("events=div") -> "neben"
                pfad.contains("/v8/finance/chart/") -> "chart:" + pfad.substringAfterLast('/') + (url.queryParameter("range")?.let { "|$it" } ?: "")
                else -> "sonst"
            }
            val e = Eintrag(art, s, System.nanoTime() - t0)
            protokoll += e
            val n = gleichzeitig.incrementAndGet()
            if (n > spitze) spitze = n
            try {
                if (art == "neben") {
                    nebenImFlug.incrementAndGet()
                    try { nebenTor?.await(30, TimeUnit.SECONDS) } finally { nebenImFlug.decrementAndGet() }
                }
                haken(s)
                if (verzoegerungMs > 0) Thread.sleep(verzoegerungMs)
                val text = when {
                    art == "crumb" -> "abcdefgh"
                    art == "kurs" -> widgetPriceText((url.queryParameter("symbols") ?: "").split(",").filter { it.isNotBlank() && it !in ohneSammel })
                    art == "neben" -> chartStub(pfad.substringAfterLast('/'))
                    art.startsWith("chart:") -> chartStub(pfad.substringAfterLast('/'))
                    else -> "<html></html>"
                }
                return answerFor(r, text)
            } finally {
                e.ende = System.nanoTime() - t0
                gleichzeitig.decrementAndGet()
            }
        }

        private fun answerFor(r: okhttp3.Request, text: String): Response =
            Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(text.toResponseBody("application/json".toMediaType())).build()

        private fun widgetPriceText(symbole: List<String>): String {
            val jetzt = System.currentTimeMillis() / 1000L
            val liste = symbole.joinToString(",") {
                """{"symbol":"$it","shortName":"$it","currency":"EUR","exchange":"X","marketState":"REGULAR","quoteType":"${if (it.endsWith("=X")) "CURRENCY" else "EQUITY"}","regularMarketPrice":100.0,"regularMarketPreviousClose":99.0,"regularMarketTime":$jetzt}"""
            }
            return """{"quoteResponse":{"result":[$liste]}}"""
        }

        private fun chartStub(symbol: String): String {
            val jetzt = System.currentTimeMillis() / 1000L
            val ts = (0 until 5).map { jetzt - (5 - it) * 60L }
            val zahlen = ts.indices.joinToString(",") { (100 + it).toString() }
            return """{"chart":{"result":[{"meta":{"symbol":"$symbol","currency":"EUR","regularMarketPrice":100.0,"previousClose":99.0,"chartPreviousClose":99.0,"regularMarketTime":$jetzt,"gmtoffset":0,"exchangeName":"X"},""" +
                """"timestamp":[${ts.joinToString(",")}],"indicators":{"quote":[{"open":[$zahlen],"high":[$zahlen],"low":[$zahlen],"close":[$zahlen],"volume":[${ts.indices.joinToString(",") { "10" }}]}]}}]}}"""
        }
    }

    private val aufgeraeumt = mutableListOf<() -> Unit>()

    // sources requiring consent are consented here, otherwise no fetch reaches the fake network
    @Before fun previousQuarter() { Quellenwahl.setConsents(Quellenwahl.consentSources().map { it.schluessel }.toSet()) }

    @After fun returnAfter() {
        aufgeraeumt.forEach { runCatching { it() } }
        aufgeraeumt.clear()
        AbrufAblage.resetState()
    }

    private fun homeVenueTestRepository(netz: FakeNetz, zweitDatei: File? = null): Pair<MarketRepository, MarketApi> {
        val api = MarketApi(netz)
        val job = Job()
        aufgeraeumt += { job.cancel() }
        return MarketRepository(api, CoroutineScope(job + Dispatchers.Default), zweitDatei, null) to api
    }

    private fun <T> sleepMillis(sekunden: Long = 20, block: suspend CoroutineScope.() -> T): T? = runBlocking { withTimeoutOrNull(sekunden * 1000) { block() } }

    // ---------------------------------------------------------------- priority

    // twelve secondary fetches are already running and hanging: price and chart still get through, because of the five slots per host never more
    // than three are occupied by secondary fetches.
    @Test fun priceAndChartArriveBeforeHangingSideFetches() {
        val netz = FakeNetz().apply { nebenTor = CountDownLatch(1) }
        val (rep, api) = homeVenueTestRepository(netz)
        aufgeraeumt += { netz.nebenTor?.countDown() }
        runBlocking {
            val neben = (1..12).map { i -> async(Dispatchers.Default) { api.dividends("N$i") } }
            // wait until the lock gate is full
            val t0 = System.currentTimeMillis()
            while (netz.nebenImFlug.get() < HostSchleuse.NEBEN && System.currentTimeMillis() - t0 < 5_000) Thread.sleep(5)
            assertEquals(HostSchleuse.NEBEN, netz.nebenImFlug.get())
            val ergebnis = withTimeoutOrNull(15_000) {
                withContext(AbrufVorrangMarke) {
                    val k = async { rep.refreshOne("AAA") }
                    val c = async { rep.series("AAA", Range.D1) }
                    k.await() to c.await()
                }
            }
            assertNotNull("Kurs und Chart blieben hinter den Nebenabrufen stehen", ergebnis)
            assertNotNull(ergebnis!!.first)
            assertTrue(ergebnis.second.candles.isNotEmpty())
            // the secondary fetches still hang, never more than three at once
            assertEquals(HostSchleuse.NEBEN, netz.nebenImFlug.get())
            assertTrue(api.schleuse.topOf("query1.finance.yahoo.com") <= HostSchleuse.NEBEN)
            netz.nebenTor!!.countDown()
            neben.awaitAll()
        }
    }

    // previous state as a model: without the gate, five hanging secondary fetches occupy all OkHttp slots, the price waits in the queue.
    @Test fun withoutGatePriceQueuesBehindSideFetches() {
        val netz = FakeNetz().apply { nebenTor = CountDownLatch(1) }
        val (rep, api) = homeVenueTestRepository(netz)
        api.schleuse = HostSchleuse(1000)
        aufgeraeumt += { netz.nebenTor?.countDown() }
        runBlocking {
            val neben = (1..12).map { i -> async(Dispatchers.Default) { api.dividends("N$i") } }
            val t0 = System.currentTimeMillis()
            while (netz.nebenImFlug.get() < 5 && System.currentTimeMillis() - t0 < 5_000) Thread.sleep(5)
            assertEquals("OkHttp erlaubt fuenf Abrufe je Host", 5, netz.nebenImFlug.get())
            val ohneAntwort = withTimeoutOrNull(700) { withContext(AbrufVorrangMarke) { rep.refreshOne("AAA") } }
            assertNull("Ohne Schleuse haette der Kurs durchkommen sollen: Modell stimmt nicht", ohneAntwort)
            netz.nebenTor!!.countDown()
            assertNotNull(withTimeoutOrNull(15_000) { rep.refreshOne("AAA") })
            neben.awaitAll()
        }
    }

    @Test fun sideFetchesPerHostStayLimited() {
        val schleuse = HostSchleuse()
        val jetzt = AtomicInteger()
        val spitze = AtomicInteger()
        runBlocking {
            (1..20).map {
                async(Dispatchers.IO) {
                    schleuse.withHostPriority("h") {
                        val n = jetzt.incrementAndGet()
                        spitze.updateAndGet { s -> maxOf(s, n) }
                        Thread.sleep(5)
                        jetzt.decrementAndGet()
                    }
                }
            }.awaitAll()
            // with priority all twenty run freely
            val frei = AtomicInteger()
            val tor = CountDownLatch(20)
            (1..20).map { async(Dispatchers.IO + AbrufVorrangMarke) { schleuse.withHostPriority("h") { frei.incrementAndGet(); tor.countDown(); tor.await(5, TimeUnit.SECONDS) } } }.awaitAll()
            assertEquals(20, frei.get())
        }
        assertTrue(spitze.get() <= HostSchleuse.NEBEN)
        assertEquals(HostSchleuse.NEBEN, spitze.get())
    }

    // ---------------------------------------------------------------- concurrently instead of one after another

    @Test fun secondListingAndMainSeriesRunConcurrently() {
        val zeit = System.currentTimeMillis()
        val datei = File.createTempFile("zweit", ".json").also { it.writeText("""{"ZQA":{"z":"ZQA.F","t":$zeit}}""") }
        aufgeraeumt += { datei.delete() }
        val netz = FakeNetz()
        val zweitGestartet = CountDownLatch(1)
        val gleichzeitigErkannt = java.util.concurrent.atomic.AtomicBoolean(false)
        netz.haken = { s ->
            val pfad = s.substringBefore('?')
            if (s.contains("range=1d") && pfad.endsWith("/ZQA.F")) zweitGestartet.countDown()
            // the main series (day chart) answers only when the second listing is already under way; one after another that would lead nowhere
            if (s.contains("range=1d") && pfad.endsWith("/ZQA")) gleichzeitigErkannt.set(zweitGestartet.await(5, TimeUnit.SECONDS))
        }
        val (rep, _) = homeVenueTestRepository(netz, datei)
        val serie = sleepMillis { withContext(AbrufVorrangMarke) { rep.series("ZQA", Range.D1) } }
        assertNotNull(serie)
        assertTrue("Zweitnotiz wurde erst nach der Hauptreihe abgerufen", gleichzeitigErkannt.get())
        assertTrue(serie!!.candles.isNotEmpty())
    }

    @Test fun missingBatchValuesRunConcurrentlyButAtMostThree() {
        val netz = FakeNetz(verzoegerungMs = 30)
        val (_, api) = homeVenueTestRepository(netz)
        netz.ohneSammel.addAll(listOf("M1", "M2", "M3", "M4", "M5", "M6"))
        val zugleich = AtomicInteger()
        val spitze = AtomicInteger()
        netz.haken = { s ->
            if (s.contains("range=5d")) {
                val n = zugleich.incrementAndGet()
                spitze.updateAndGet { x -> maxOf(x, n) }
                Thread.sleep(40)
                zugleich.decrementAndGet()
            }
        }
        val res = sleepMillis { api.quotes(listOf("AAA", "M1", "M2", "M3", "M4", "M5", "M6")) }
        assertNotNull(res)
        assertEquals(7, res!!.size)
        assertTrue("Einzelabrufe liefen nacheinander", spitze.get() >= 2)
        assertTrue("Mehr als drei Einzelabrufe zugleich", spitze.get() <= 3)
    }

    // ---------------------------------------------------------------- nothing twice

    @Test fun priceOnReopenWithinSecondsOnlyOnce() {
        val netz = FakeNetz()
        val (rep, _) = homeVenueTestRepository(netz)
        val erster = sleepMillis { rep.refreshOne("AAA", 5_000L) }
        assertNotNull(erster)
        val sammelNach1 = netz.protokoll.count { it.art == "kurs" && it.url.contains("AAA") }
        val zweiter = sleepMillis { rep.refreshOne("AAA", 5_000L) }
        assertNotNull(zweiter)
        assertEquals("Wiederoeffnen holte den Kurs noch einmal", sammelNach1, netz.protokoll.count { it.art == "kurs" && it.url.contains("AAA") })
        // without age limit (order, price file) it is always fetched anew
        assertNotNull(sleepMillis { rep.refreshOne("AAA") })
        assertEquals(sammelNach1 + 1, netz.protokoll.count { it.art == "kurs" && it.url.contains("AAA") })
    }

    @Test fun concurrentPriceFetchesOfSameStockShareOne() {
        val netz = FakeNetz(verzoegerungMs = 50)
        val (rep, _) = homeVenueTestRepository(netz)
        sleepMillis { rep.refreshOne("WARM") }
        val vorher = netz.protokoll.count { it.art == "kurs" && it.url.contains("BBB") }
        sleepMillis { (1..5).map { async(Dispatchers.Default) { rep.refreshOne("BBB") } }.awaitAll() }
        assertEquals(vorher + 1, netz.protokoll.count { it.art == "kurs" && it.url.contains("BBB") })
    }

    @Test fun yearSeriesForVolatilityFetchedOnlyOnce() {
        val netz = FakeNetz(verzoegerungMs = 50)
        val (rep, _) = homeVenueTestRepository(netz)
        sleepMillis { rep.refreshOne("CCC") }
        val vorher = netz.numberFrom("chart:CCC|1y")
        sleepMillis { (1..2).map { async(Dispatchers.Default) { rep.candles("CCC", Range.Y1) } }.awaitAll() }
        assertEquals(vorher + 1, netz.numberFrom("chart:CCC|1y"))
    }

    @Test fun sharedFetchContinuesWhenAWaiterCancels() {
        runBlocking {
            val g = GeteilteAbrufe<String, Int>(CoroutineScope(Job() + Dispatchers.Default))
            val tor = CountDownLatch(1)
            val a = async(Dispatchers.Default) { g.fetchOrGet("k") { tor.await(5, TimeUnit.SECONDS); 7 } }
            // only once the fetch of a is running does b start; otherwise under load b can come first and start its own fetch (8)
            while (g.gestartet < 1) Thread.sleep(5)
            val b = async(Dispatchers.Default) { g.fetchOrGet("k") { 8 } }
            Thread.sleep(50)
            a.cancel()
            tor.countDown()
            assertEquals(7, b.await())
            assertEquals(1, g.gestartet)
            // after the end a new fetch applies again
            assertEquals(9, g.fetchOrGet("k") { 9 })
            assertEquals(2, g.gestartet)
        }
    }

    // ---------------------------------------------------------------- pauses per source stay

    // if the source answers with 429, it stays silent: the next fetch does not reach the network, not even with priority.
    @Test fun pauseAfterBlockAppliesEvenWithPriority() {
        val netz = FakeNetz()
        val gesperrt = java.util.concurrent.atomic.AtomicBoolean(true)
        val api = MarketApi(Interceptor { chain ->
            if (gesperrt.getAndSet(false)) Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(429).message("Too Many").header("Retry-After", "600")
                .body("".toResponseBody("text/plain".toMediaType())).build()
            else netz.intercept(chain)
        })
        runBlocking {
            withContext(AbrufVorrangMarke) { api.dividends("P1") }
            withContext(AbrufVorrangMarke) { api.dividends("P2") }
            withContext(AbrufVorrangMarke) { api.chartQuote("P3") }
            assertTrue("Nach 429 ging ein weiterer Abruf an dieselbe Quelle", netz.protokoll.none { it.url.contains("yahoo.com") })
        }
    }

    // ---------------------------------------------------------------- timeline as a model (output only)

    // model with 120 ms per response, twelve secondary fetches and day layer with second listing. Writes the sequence to the output of the test run.
    @Test fun flowInTheModel() {
        val zeit = System.currentTimeMillis()
        val datei = File.createTempFile("zweit", ".json").also { it.writeText("""{"ZQB":{"z":"ZQB.F","t":$zeit}}""") }
        aufgeraeumt += { datei.delete() }
        val netz = FakeNetz(verzoegerungMs = 120)
        val (rep, api) = homeVenueTestRepository(netz, datei)
        val ms = { (System.nanoTime() - netz.t0) / 1_000_000 }
        runBlocking {
            sleepMillis { rep.refreshOne("WARM") }
            val start = ms()
            val neben = (1..12).map { async(Dispatchers.Default) { api.dividends("N$it") } }
            Thread.sleep(40)
            var kursZeit = 0L
            var chartZeit = 0L
            val k = async(Dispatchers.Default) { withContext(AbrufVorrangMarke) { rep.refreshOne("ZQB", 0L) }; kursZeit = ms() - start }
            val c = async(Dispatchers.Default) { withContext(AbrufVorrangMarke) { rep.series("ZQB", Range.D1) }; chartZeit = ms() - start }
            k.await(); c.await()
            val nebenFertig = neben.awaitAll().let { ms() - start }
            println("MODELL Kurs frisch nach $kursZeit ms, Chart frisch nach $chartZeit ms, alle Nebenabrufe nach $nebenFertig ms (120 ms je Antwort)")
        }
    }

    // ---------------------------------------------------------------- Texts

    @Test fun textsInBothLanguages() {
        assertEquals(SchnellerStandTexte.keyOf(true), SchnellerStandTexte.keyOf(false))
        for (de in listOf(true, false)) for (k in SchnellerStandTexte.keyOf(de)) {
            val t = SchnellerStandTexte.text(de, k)
            assertTrue(t.isNotBlank())
            assertFalse("Gedankenstrich im Text", t.contains('—') || t.contains('–'))
        }
    }
}
