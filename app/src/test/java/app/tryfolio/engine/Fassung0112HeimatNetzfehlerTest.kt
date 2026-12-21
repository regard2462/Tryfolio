package app.tryfolio.engine

import app.tryfolio.data.Range
import app.tryfolio.market.AbrufAblage
import app.tryfolio.market.MarketApi
import app.tryfolio.market.MarketRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

// Day chart: if the home venue is missing because of a network error, the thin history of the secondary venues applies only provisionally. The app asks the
// home venue again after a short time (three times at most), not on HTTP 429. Invented network, short waiting time in the test.
class Fassung0112HeimatNetzfehlerTest {
    private val aufgeraeumt = mutableListOf<() -> Unit>()
    private var alteWartezeit = 0L

    @Before fun previousQuarter() {
        Quellenwahl.setConsents(Quellenwahl.consentSources().map { it.schluessel }.toSet())
        alteWartezeit = MarketRepository.vorlaeufigMs
        MarketRepository.vorlaeufigMs = 400L
    }

    @After fun returnAfter() {
        MarketRepository.vorlaeufigMs = alteWartezeit
        aufgeraeumt.forEach { runCatching { it() } }
        aufgeraeumt.clear()
        AbrufAblage.resetState()
    }

    // Home venue ZQB: the first fehler fetches fail (art "netz" or "429"), then it answers with ten prices; the secondary listing ZQB.F
    // always delivers three prices.
    private class Netz(@Volatile var fehler: Int, val art: String) : Interceptor {
        val heimatAbrufe = AtomicInteger()
        // Fetches of the secondary listing in the day chart: one per build of the series
        val aufbauten = AtomicInteger()
        // true: Xetra (ZQD.DE) has no data (404)
        @Volatile var xetraLeer = false
        val urls = CopyOnWriteArrayList<String>()
        override fun intercept(chain: Interceptor.Chain): Response {
            val r = chain.request()
            val pfad = r.url.encodedPath
            urls += r.url.toString()
            val jetzt = System.currentTimeMillis() / 1000L
            fun ok(text: String) = Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(text.toResponseBody("application/json".toMediaType())).build()
            fun chart(symbol: String, n: Int): String {
                // Prices five seconds apart: with two minutes they fell into the previous day shortly after midnight
                val ts = (0 until n).map { jetzt - (n - it) * 5L }
                val z = ts.indices.joinToString(",") { (100 + it).toString() }
                return """{"chart":{"result":[{"meta":{"symbol":"$symbol","currency":"EUR","regularMarketPrice":100.0,"previousClose":99.0,"chartPreviousClose":99.0,"regularMarketTime":$jetzt,"gmtoffset":0,"exchangeName":"X"},""" +
                    """"timestamp":[${ts.joinToString(",")}],"indicators":{"quote":[{"open":[$z],"high":[$z],"low":[$z],"close":[$z],"volume":[${ts.indices.joinToString(",") { "10" }}]}]}}]}}"""
            }
            return when {
                pfad.contains("getcrumb") -> ok("abcdefgh")
                pfad.contains("/v7/finance/quote") -> {
                    val liste = (r.url.queryParameter("symbols") ?: "").split(",").filter { it.isNotBlank() }.joinToString(",") {
                        """{"symbol":"$it","shortName":"$it","currency":"EUR","exchange":"X","marketState":"REGULAR","quoteType":"${if (it.endsWith("=X")) "CURRENCY" else "EQUITY"}","regularMarketPrice":100.0,"regularMarketPreviousClose":99.0,"regularMarketTime":$jetzt}"""
                    }
                    ok("""{"quoteResponse":{"result":[$liste]}}""")
                }
                pfad.endsWith("/chart/ZQB") && r.url.queryParameter("interval") == "2m" -> {
                    heimatAbrufe.incrementAndGet()
                    if (fehler > 0) {
                        fehler--
                        if (art == "netz") throw UnknownHostException("simuliert")
                        Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(429).message("Too Many").header("Retry-After", "1")
                            .body("".toResponseBody("text/plain".toMediaType())).build()
                    } else ok(chart("ZQB", 10))
                }
                pfad.endsWith("/chart/ZQB.F") && r.url.queryParameter("interval") == "2m" -> { aufbauten.incrementAndGet(); ok(chart("ZQB.F", 3)) }
                pfad.endsWith("/chart/ZQD.DE") && r.url.queryParameter("interval") != "1d" -> {
                    if (xetraLeer) Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(404).message("Not Found").body("".toResponseBody("text/plain".toMediaType())).build()
                    else ok(chart("ZQD.DE", 10))
                }
                pfad.contains("/chart/") -> ok(chart(pfad.substringAfterLast('/'), 3))
                else -> ok("<html></html>")
            }
        }
    }

    private fun homeVenueTestRepository(netz: Netz): MarketRepository {
        val datei = File.createTempFile("zweit", ".json").also { it.writeText("""{"ZQB":{"z":"ZQB.F","t":${System.currentTimeMillis()}}}""") }
        val job = Job()
        aufgeraeumt += { job.cancel(); datei.delete() }
        return MarketRepository(MarketApi(netz), CoroutineScope(job + Dispatchers.Default), datei, null)
    }

    private fun waitForCondition(sekunden: Long = 10, bedingung: () -> Boolean): Boolean = runBlocking {
        withTimeoutOrNull(sekunden * 1000) { while (!bedingung()) kotlinx.coroutines.delay(50); true } ?: false
    }

    @Test fun homeVenueNetworkErrorIsRetried() {
        val netz = Netz(fehler = 1000, art = "netz")
        val rep = homeVenueTestRepository(netz)
        val erst = runBlocking { rep.series("ZQB", Range.D1) }
        // Provisional: only the prices of the secondary venues
        assertEquals(3, erst.candles.size)
        val davor = rep.serieNeu.value.first
        // The network is back: the next attempt gets the home venue, the repository reports the value
        netz.fehler = 0
        assertTrue("Heimatplatz wurde nicht nachgeholt", waitForCondition { rep.serieNeu.value.first > davor })
        assertEquals("ZQB", rep.serieNeu.value.second)
        val danach = runBlocking { rep.series("ZQB", Range.D1) }
        assertTrue(danach.candles.size >= 10)
    }

    @Test fun retryingIsLimited() {
        val netz = Netz(fehler = 0, art = "netz")
        val rep = homeVenueTestRepository(netz)
        runBlocking { withTimeoutOrNull(20_000) { rep.refreshOne("ZQB") } }
        netz.fehler = 1000
        runBlocking { rep.series("ZQB", Range.D1) }
        // At most three attempts per security and session after the first build, then the fetches rest
        waitForCondition(6) { netz.aufbauten.get() > 4 }
        Thread.sleep(2500)
        assertEquals("erster Aufbau und drei Versuche", 4, netz.aufbauten.get())
        assertEquals(0, rep.serieNeu.value.first)
    }

    @Test fun http429IsNotRetried() {
        val netz = Netz(fehler = 0, art = "429")
        val rep = homeVenueTestRepository(netz)
        runBlocking { withTimeoutOrNull(20_000) { rep.refreshOne("ZQB") } }
        netz.fehler = 1000
        runBlocking { rep.series("ZQB", Range.D1) }
        Thread.sleep(2500)
        assertEquals(1, netz.heimatAbrufe.get())
        assertTrue(netz.aufbauten.get() <= 1)
        assertEquals(0, rep.serieNeu.value.first)
    }

    // A Xetra security with a Frankfurt alias: the day chart takes Xetra as home venue (dense), Frankfurt (thin) only to supplement
    @Test fun xetraStockWithFrankfurtAliasUsesXetraAsHome() {
        val netz = Netz(fehler = 0, art = "netz")
        val rep = homeVenueTestRepository(netz)
        rep.track(listOf("ZQD.DE"))
        runBlocking { withTimeoutOrNull(20_000) { rep.refresh() } }
        val serie = runBlocking { rep.series("ZQD.DE", Range.D1) }
        assertTrue("Xetra wurde nicht abgerufen", netz.urls.any { it.contains("/chart/ZQD.DE?") && it.contains("interval=2m") })
        assertTrue("zu wenige Kurse: ${serie.candles.size}", serie.candles.size >= 10)
    }

    // 1W (and every period except 1T): Xetra is the main venue, Frankfurt is only asked when Xetra is empty, never additionally
    @Test fun weeklyHistoryUsesXetraWithoutFrankfurtFetch() {
        val netz = Netz(fehler = 0, art = "netz")
        val rep = homeVenueTestRepository(netz)
        rep.track(listOf("ZQD.DE"))
        runBlocking { withTimeoutOrNull(20_000) { rep.refresh() } }
        netz.urls.clear()
        val serie = runBlocking { rep.series("ZQD.DE", Range.W1) }
        assertTrue("zu wenige Kurse: ${serie.candles.size}", serie.candles.size >= 10)
        assertTrue("Frankfurt wurde zusaetzlich abgerufen", netz.urls.none { it.contains("/chart/ZQD.F?") && it.contains("interval=15m") })
    }

    @Test fun frankfurtOnlyAsFallbackWhenXetraIsEmpty() {
        val netz = Netz(fehler = 0, art = "netz")
        val rep = homeVenueTestRepository(netz)
        rep.track(listOf("ZQD.DE"))
        runBlocking { withTimeoutOrNull(20_000) { rep.refresh() } }
        netz.xetraLeer = true
        netz.urls.clear()
        val serie = runBlocking { rep.series("ZQD.DE", Range.W1) }
        assertEquals(3, serie.candles.size)
        assertTrue(netz.urls.any { it.contains("/chart/ZQD.F?") && it.contains("interval=15m") })
    }
}
