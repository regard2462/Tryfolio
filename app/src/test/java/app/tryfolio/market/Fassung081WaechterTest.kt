package app.tryfolio.market

import app.tryfolio.engine.Runde10c
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// The connection guard counts operators, not individual host names: if only Yahoo fails, the fallback sources get through.
class Fassung081WaechterTest {
    private fun hostOperator(url: String): String = Runde10c.hostOperator(url.toHttpUrl().host)

    private val yahoo = listOf(
        "https://query1.finance.yahoo.com/v7/finance/quote", "https://query2.finance.yahoo.com/v8/finance/chart/X",
        "https://finance.yahoo.com/", "https://fc.yahoo.com/",
    )
    private val rueckfall = listOf(
        "https://api.kraken.com/0/public/Ticker", "https://data-api.binance.vision/api/v3/ticker/24hr",
        "https://api.frankfurter.dev/v1/latest", "https://finnhub.io/api/v1/quote",
    )

    @Test fun yahooHostsCountAsOneOperator() {
        assertEquals(1, yahoo.map { hostOperator(it) }.distinct().size)
        assertEquals(4, rueckfall.map { hostOperator(it) }.distinct().size)
    }

    @Test fun yahooOnlyOutageDoesNotTripWatchdog() {
        val w = Runde10c.Waechter()
        for (i in 0 until 12) w.recordFailure(1_000L + i, hostOperator(yahoo[i % yahoo.size]))
        assertFalse(w.withoutNetwork(2_000L))
        // the fallback sources run without block and without waiting time
        for (u in rueckfall) assertFalse(w.shouldBlock(2_000L))
    }

    @Test fun yahooAndFallbackOutageDoesNotTrip() {
        val w = Runde10c.Waechter()
        for (u in yahoo) w.recordFailure(1_000L, hostOperator(u))
        w.recordFailure(1_100L, hostOperator(rueckfall[0]))
        assertFalse(w.withoutNetwork(1_200L))
    }

    @Test fun threeOperatorOutageTripsAndOneResponseLifts() {
        val w = Runde10c.Waechter()
        w.recordFailure(1_000L, hostOperator(yahoo[0]))
        w.recordFailure(1_001L, hostOperator(rueckfall[0]))
        w.recordFailure(1_002L, hostOperator(rueckfall[1]))
        assertTrue(w.withoutNetwork(1_100L))
        w.answerFor(1_200L)
        assertFalse(w.withoutNetwork(1_300L))
    }

    @Test fun priorityMarkBypassesGate() {
        val schleuse = HostSchleuse(neben = 1)
        val ergebnis = kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withContext(AbrufVorrangMarke) { schleuse.withHostPriority("api.kraken.com") { 7 } }
        }
        assertEquals(7, ergebnis)
        assertEquals(0, schleuse.topOf("api.kraken.com"))
    }
}
