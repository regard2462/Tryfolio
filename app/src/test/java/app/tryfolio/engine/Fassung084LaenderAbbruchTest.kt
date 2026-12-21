package app.tryfolio.engine

import app.tryfolio.engine.Laender083.Gruppe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// B9 finding 1: the structure rows of the country page (market cap, share trading, trade openness ...) never appeared. Cause proven on the
// device: if the section economic structure scrolls into view and out again, the fetch is cancelled (LaunchedEffect ends). The
// cancellation was counted as a failure and blocked the series for one hour (weltbankFehlerAm), every new build returned "kein Stand" (no status).
// The debt group was far up in the sheet and was never cancelled.
class Fassung084LaenderAbbruchTest {
    private val jetzt = 1_795_000_000_000L

    // shortened real response of the World Bank API for NE.TRD.GNFS.ZS (fetch of 24.11.2026, mrnev=1)
    private fun answerFor(): String =
        checkNotNull(javaClass.getResourceAsStream("/laender083/NE.TRD.GNFS.ZS.json")) { "Fixture fehlt" }.readBytes().toString(Charsets.UTF_8)

    @Test
    fun cancellationDoesNotBlockTheQueue() = runBlocking {
        val fehlerAm = HashMap<String, Long>()
        val gestartet = CompletableDeferred<Unit>()
        val job: Job = launchFetch(fehlerAm, gestartet) { CompletableDeferred<String?>().await() }
        gestartet.await()
        job.cancelAndJoin()
        assertTrue("ein Abbruch ist kein Fehlschlag: $fehlerAm", fehlerAm.isEmpty())
        // the next build of the section fetches again and gets rows
        val r = Weltbank.freshOne("NE.TRD.GNFS.ZS", jetzt, fehlerAm, holen = { answerFor() }, lesen = { Weltbank.readFrom("NE.TRD.GNFS.ZS", it, jetzt) })
        assertNotNull(r)
        val z = Laender083.linesFor(Gruppe.STRUKTUR, "USA", mapOf("NE.TRD.GNFS.ZS" to r), 2026)
        assertEquals(1, z.size)
        assertEquals(Laender083.Kennzahl.HANDELSOFFENHEIT, z.single().kennzahl)
    }

    @Test
    fun cancellationIsPropagated() = runBlocking {
        val fehlerAm = HashMap<String, Long>()
        try {
            Weltbank.freshOne("X", jetzt, fehlerAm, holen = { throw CancellationException("weg") }, lesen = { null })
            fail("Abbruch muss nach oben gehen")
        } catch (e: CancellationException) {
            assertTrue(fehlerAm.isEmpty())
        }
    }

    @Test
    fun noResponseOrUnreadableCountsAsFailure() = runBlocking {
        val fehlerAm = HashMap<String, Long>()
        assertNull(Weltbank.freshOne("A", jetzt, fehlerAm, holen = { null }, lesen = { Weltbank.readFrom("A", it, jetzt) }))
        assertNull(Weltbank.freshOne("B", jetzt, fehlerAm, holen = { throw java.io.IOException("netz") }, lesen = { null }))
        assertNull(Weltbank.freshOne("C", jetzt, fehlerAm, holen = { "kein json" }, lesen = { Weltbank.readFrom("C", it, jetzt) }))
        assertEquals(setOf("A", "B", "C"), fehlerAm.keys)
        assertTrue(fehlerAm.values.all { it == jetzt })
    }

    private fun kotlinx.coroutines.CoroutineScope.launchFetch(
        fehlerAm: MutableMap<String, Long>, gestartet: CompletableDeferred<Unit>, holen: suspend () -> String?,
    ): Job = async {
        Weltbank.freshOne("NE.TRD.GNFS.ZS", jetzt, fehlerAm, holen = { gestartet.complete(Unit); holen() }, lesen = { Weltbank.readFrom("NE.TRD.GNFS.ZS", it, jetzt) })
        yield()
    }
}
