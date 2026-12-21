package app.tryfolio.engine

import app.tryfolio.market.IpoKalender
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NasdaqAbruf
import app.tryfolio.market.NasdaqKalender
import app.tryfolio.market.rethrowCancellation
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// Fetch and pause of the Nasdaq calendars with controllable clock and counted network fetches
class Fassung595NasdaqAbrufTest {

    @Test
    fun cancellationDuringFetchSetsNoPause() = runBlocking {
        var zeit = 0L
        var abrufe = 0
        var stoeren = true
        val gestartet = CompletableDeferred<Unit>()
        val a = NasdaqAbruf(
            netz = { _ ->
                abrufe += 1
                if (stoeren) {
                    gestartet.complete(Unit)
                    awaitCancellation()
                }
                MarketApi.Antwort(200, "abc")
            },
            uhr = { zeit },
            abstandMs = 0,
        )
        val job = launch { a.fetchOrGet("adr", { _ -> 60_000L }, { listOf(it.length) }) }
        gestartet.await()
        job.cancel()
        job.join()
        // no failure, nothing stored
        assertFalse(a.isPaused())
        stoeren = false
        assertEquals(listOf(3), a.fetchOrGet("adr", { _ -> 60_000L }, { listOf(it.length) }))
        assertEquals(2, abrufe)
    }

    @Test
    fun cancellationIsForwarded() {
        try {
            rethrowCancellation { throw CancellationException("stopp") }
            fail("Abbruch wurde geschluckt")
        } catch (_: CancellationException) {
        }
        assertEquals("fehler", rethrowCancellation { throw RuntimeException("fehler") }.exceptionOrNull()?.message)
        assertEquals("ok", rethrowCancellation { "ok" }.getOrNull())
    }

    @Test
    fun pauseAfterFailure() = runBlocking {
        var zeit = 0L
        var abrufe = 0
        var antwort = MarketApi.Antwort(200, "abc")
        val a = NasdaqAbruf(netz = { _ -> abrufe += 1; antwort }, uhr = { zeit }, abstandMs = 0)
        val lesen: (String) -> List<Int>? = { listOf(it.length) }
        // Success is stored
        assertEquals(listOf(3), a.fetchOrGet("adr", { _ -> 60_000L }, lesen))
        assertEquals(1, abrufe)
        // 503: pause, afterwards no network fetch and the old state
        antwort = MarketApi.Antwort(503, null)
        zeit += 61_000L
        // the failure returns the old state
        assertEquals(listOf(3), a.fetchOrGet("adr", { _ -> 60_000L }, lesen))
        assertTrue(a.isPaused())
        assertEquals(listOf(3), a.fetchOrGet("adr", { _ -> 60_000L }, lesen))
        assertEquals(2, abrufe)
        // Pause doubled per failure, at most four hours
        var pause = 15L * 60_000L
        while (true) {
            zeit += pause - 1
            assertTrue(a.isPaused())
            zeit += 1
            assertFalse(a.isPaused())
            assertEquals(listOf(3), a.fetchOrGet("adr", { _ -> 60_000L }, lesen))
            if (pause == 4L * 3_600_000L) break
            pause = minOf(pause * 2, 4L * 3_600_000L)
        }
        assertEquals(7, abrufe)
    }

    @Test
    fun okWithoutDataBecomesEmptyList() = runBlocking {
        var zeit = 0L
        var abrufe = 0
        val a = NasdaqAbruf(netz = { _ -> abrufe += 1; MarketApi.Antwort(200, "{\"data\":null}") }, uhr = { zeit }, abstandMs = 0)
        assertEquals(emptyList<NasdaqKalender.Split>(), a.fetchOrGet("adr", { _ -> 60_000L }, NasdaqKalender::parseSplits))
        assertFalse(a.isPaused())
        // stored as success: no second fetch within the shelf life
        assertEquals(emptyList<NasdaqKalender.Split>(), a.fetchOrGet("adr", { _ -> 60_000L }, NasdaqKalender::parseSplits))
        assertEquals(1, abrufe)
    }

    @Test
    fun cacheRespectsShelfLife() = runBlocking {
        var zeit = 0L
        var abrufe = 0
        val a = NasdaqAbruf(netz = { _ -> abrufe += 1; MarketApi.Antwort(200, "abc") }, uhr = { zeit }, abstandMs = 0)
        val haltbar: (Long) -> Long = { _ -> 60_000L }
        assertEquals(listOf(3), a.fetchOrGet("adr", haltbar, { listOf(it.length) }))
        zeit += 30_000L
        // no fetch within the shelf life
        assertEquals(listOf(3), a.fetchOrGet("adr", haltbar, { listOf(it.length) }))
        assertEquals(1, abrufe)
        zeit += 31_000L
        // after expiry fetch again
        assertEquals(listOf(3), a.fetchOrGet("adr", haltbar, { listOf(it.length) }))
        assertEquals(2, abrufe)
    }

    @Test
    fun shelfLifePerFetchTime() {
        val tag = LocalDate.of(2026, 11, 3)
        val ny = ZoneId.of("America/New_York")
        val amTag = tag.atTime(10, 0).atZone(ny).toInstant().toEpochMilli()
        val amFolgetag = tag.plusDays(1).atTime(0, 30).atZone(ny).toInstant().toEpochMilli()
        assertEquals(6 * 3_600_000L, NasdaqKalender.cacheLifetimeMs(tag, amTag))
        assertEquals(24 * 3_600_000L, NasdaqKalender.cacheLifetimeMs(tag, amFolgetag))
    }

    @Test
    fun ipoMergeMatchesByTicker() {
        val nasdaq = listOf(
            IpoKalender.Angebot(
                deal = "foo holdings limited", symbol = "FOO", name = "Foo Holdings Limited", boerse = null,
                preis = null, aktien = null, volumen = null, tag = null, status = IpoKalender.Status.ANGEKUENDIGT,
            ),
        )
        val finnhub = listOf(
            IpoKalender.Angebot(
                deal = "foo holdings ltd", symbol = "FOO", name = "Foo Holdings Ltd", boerse = null,
                preis = null, aktien = null, volumen = null, tag = null, status = IpoKalender.Status.ANGEKUENDIGT,
            ),
        )
        val eins = NasdaqKalender.mergeIpos(nasdaq, finnhub)
        assertEquals(1, eins?.size)
        assertEquals("FOO", eins?.first()?.symbol)
        assertEquals("foo holdings limited", eins?.first()?.deal)
    }

    @Test
    fun parsesSplitsWithoutDuplicates() {
        val text = "{\"data\":{\"rows\":[" +
            "{\"symbol\":\"FOO\",\"name\":\"Foo Inc\",\"ratio\":\"8:1\",\"executionDate\":\"11/03/2026\"}," +
            "{\"symbol\":\"FOO\",\"name\":\"Foo Inc\",\"ratio\":\"8:1\",\"executionDate\":\"11/03/2026\"}," +
            "{\"symbol\":\"BAR\",\"name\":\"Bar Inc\",\"ratio\":\"2:1\",\"executionDate\":\"11/04/2026\"}" +
            "]}}"
        val l = NasdaqKalender.parseSplits(text)
        assertEquals(2, l?.size)
        assertEquals(setOf("FOO", "BAR"), l?.map { it.symbol }?.toSet())
    }

    @Test
    fun errorWithRcodeIsFailure() = runBlocking {
        val fehlerText = """{"data":null,"status":{"rCode":400}}"""
        val okText = """{"data":null,"status":{"rCode":200}}"""
        val ohneStatus = """{"data":null}"""
        // Error message of the API (HTTP 200, rCode 400) is a failure
        org.junit.Assert.assertNull(NasdaqKalender.parseSplits(fehlerText))
        org.junit.Assert.assertNull(NasdaqKalender.parseEarningsCalendar(fehlerText, LocalDate.of(2026, 11, 4)))
        org.junit.Assert.assertNull(NasdaqKalender.parseDividendEvents(fehlerText))
        // rCode 200 or missing status: response without data, so empty list
        assertEquals(0, NasdaqKalender.parseSplits(okText).orEmpty().size)
        assertEquals(0, NasdaqKalender.parseEarningsCalendar(okText, LocalDate.of(2026, 11, 4)).orEmpty().size)
        assertEquals(0, NasdaqKalender.parseDividendEvents(okText).orEmpty().size)
        assertEquals(0, NasdaqKalender.parseSplits(ohneStatus).orEmpty().size)
        assertEquals(0, NasdaqKalender.parseEarningsCalendar(ohneStatus, LocalDate.of(2026, 11, 4)).orEmpty().size)
        assertEquals(0, NasdaqKalender.parseDividendEvents(ohneStatus).orEmpty().size)
        // such a response also counts as failure in the fetch and sets the pause
        var zeit = 0L
        var abrufe = 0
        val a = NasdaqAbruf(
            netz = { _ ->
                abrufe += 1
                MarketApi.Antwort(200, fehlerText)
            },
            uhr = { zeit },
            abstandMs = 0,
        )
        org.junit.Assert.assertNull(a.fetchOrGet("adr", { _ -> 60_000L }, { NasdaqKalender.parseSplits(it) }))
        assertTrue(a.isPaused())
        // no further fetch during the pause
        org.junit.Assert.assertNull(a.fetchOrGet("adr", { _ -> 60_000L }, { NasdaqKalender.parseSplits(it) }))
        assertEquals(1, abrufe)
    }

    @Test
    fun cacheHitDoesNotWaitForRunningFetch() = runBlocking {
        var zeit = 0L
        val gestartet = CompletableDeferred<Unit>()
        val weiter = CompletableDeferred<Unit>()
        val a = NasdaqAbruf(
            netz = { adresse ->
                if (adresse == "b") {
                    gestartet.complete(Unit)
                    weiter.await()
                }
                MarketApi.Antwort(200, if (adresse == "b") "bbbb" else "aa")
            },
            uhr = { zeit },
            abstandMs = 0,
        )
        // Fetch address a and thereby store it
        assertEquals(listOf(2), a.fetchOrGet("a", { _ -> 60_000L }, { listOf(it.length) }))
        val job = launch { a.fetchOrGet("b", { _ -> 60_000L }, { listOf(it.length) }) }
        gestartet.await()
        // stored match comes back immediately although b is still hanging in the network
        kotlinx.coroutines.withTimeout(1000) {
            assertEquals(listOf(2), a.fetchOrGet("a", { _ -> 60_000L }, { listOf(it.length) }))
        }
        weiter.complete(Unit)
        job.join()
        assertEquals(listOf(4), a.fetchOrGet("b", { _ -> 60_000L }, { listOf(it.length) }))
    }
}
