package app.tryfolio.market

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.86: additional searches next to Yahoo do not hold up the search (previously up to 24 s when Yahoo answered after one second)
class Fassung0112SucheFristTest {

    @Test fun readyHitsAppearAtOnce() = runBlocking {
        val z = async { listOf("MOEX:SBER") }
        z.await()
        assertEquals(listOf("MOEX:SBER"), SucheFrist.awaitSupplement(z, true, 900, externMs = 400, gnadeMs = 100))
    }

    @Test fun slowExtraSearchIsCancelledAfterGrace() = runBlocking {
        var abgebrochen = false
        val z = async { try { delay(5_000); listOf("MOEX:SBER") } finally { abgebrochen = true } }
        val t0 = System.currentTimeMillis()
        val r = SucheFrist.awaitSupplement(z, true, 100, externMs = 4_000, gnadeMs = 150)
        val dauer = System.currentTimeMillis() - t0
        assertTrue(r.isEmpty())
        assertTrue("Dauer $dauer", dauer < 1_000)
        z.join()
        assertTrue(abgebrochen)
    }

    @Test fun waitsUpToLimitWithoutYahooHits() = runBlocking {
        val z = async { delay(250); listOf("MOEX:GAZP") }
        // Yahoo without hits: the additional search has until externMs, the grace period does not apply
        assertEquals(listOf("MOEX:GAZP"), SucheFrist.awaitSupplement(z, false, 0, externMs = 2_000, gnadeMs = 50))
    }

    @Test fun onlyFinishedCountsAfterTheLimit() = runBlocking {
        val fertig = CompletableDeferred(listOf("MOEX:LKOH"))
        assertEquals(listOf("MOEX:LKOH"), SucheFrist.awaitSupplement(fertig, false, 5_000, externMs = 4_000))
        val offen = CompletableDeferred<List<String>>()
        assertTrue(SucheFrist.awaitSupplement(offen, false, 5_000, externMs = 4_000).isEmpty())
        assertTrue(offen.isCancelled)
    }
}
