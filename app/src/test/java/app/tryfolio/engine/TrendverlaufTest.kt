package app.tryfolio.engine

import app.tryfolio.engine.Trendverlauf.Archiv
import app.tryfolio.engine.Trendverlauf.Messung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// History of Reddit mentions: record days, add up week to year, assign tickers.
class TrendverlaufTest {

    private val q = "all-stocks"

    @Test
    fun previousDayComesAlongAndTodayCountsLargestNumber() {
        var a = Trendverlauf.enterInto(Archiv(), q, 100, listOf(Messung("GME", "GameStop", 50, 30)))
        assertEquals(mapOf(99L to mapOf("GME" to 30), 100L to mapOf("GME" to 50)), a.tage[q])
        // Later on the same day: fewer mentions change nothing, more replace; the previous day stays
        a = Trendverlauf.enterInto(a, q, 100, listOf(Messung("GME", "GameStop", 40, 99)))
        assertEquals(50, a.tage[q]!![100]!!["GME"])
        assertEquals(30, a.tage[q]!![99]!!["GME"])
        a = Trendverlauf.enterInto(a, q, 100, listOf(Messung("GME", "GameStop", 70, null)))
        assertEquals(70, a.tage[q]!![100]!!["GME"])
        assertEquals("GameStop", a.namen["GME"])
        assertEquals(100 * 86_400_000L, a.abgerufen[q])
    }

    @Test
    fun cryptoWithoutSuffixAndOldDaysAreDropped() {
        var a = Trendverlauf.enterInto(Archiv(), "all-crypto", 1, listOf(Messung("BTC.X", "Bitcoin", 5, null)))
        assertEquals(mapOf("BTC" to 5), a.tage["all-crypto"]!![1])
        a = Trendverlauf.enterInto(a, "all-crypto", 1 + Trendverlauf.AUFBEWAHREN_TAGE.toLong(), listOf(Messung("ETH.X", "Ethereum", 3, null)))
        assertFalse(a.tage["all-crypto"]!!.containsKey(1))
        // Names without entry are dropped too
        assertNull(a.namen["BTC"])
        assertEquals("Ethereum", a.namen["ETH"])
    }

    @Test
    fun totalsRankingSeriesPeak() {
        var a = Archiv()
        for (t in 1L..10L) a = Trendverlauf.enterInto(a, q, t, listOf(Messung("AAA", "A", t.toInt(), null), Messung("BBB", "B", if (t == 4L) 100 else 1, null)))
        assertEquals(mapOf("AAA" to 8 + 9 + 10, "BBB" to 3), Trendverlauf.callPutTotals(a, q, 3, 10))
        assertEquals(listOf("BBB" to 109, "AAA" to 55), Trendverlauf.rankingOf(a, q, 30, 10))
        assertEquals(listOf(0, 0, 1, 2, 3), Trendverlauf.seriesOf(a, q, "AAA", 5, 3))
        assertEquals(4L to 100, Trendverlauf.topOf(a, q, "BBB", 30, 10))
        assertNull(Trendverlauf.topOf(a, q, "CCC", 30, 10))
        assertEquals(1L, Trendverlauf.seit(a, q))
        assertNull(Trendverlauf.seit(a, "wallstreetbets"))
    }

    @Test
    fun bundlingKeepsLatestBlockRight() {
        assertEquals(listOf(3, 7 * 2), Trendverlauf.bundle(List(10) { if (it < 3) 1 else 2 }, 7))
        assertEquals(List(52) { 7 }, Trendverlauf.bundle(List(364) { 1 }, 7))
        assertEquals(listOf(1, 2), Trendverlauf.bundle(listOf(1, 2), 1))
    }

    @Test
    fun appTickers() {
        val namen = mapOf("SAP" to "SAP SE", "RHM" to "Rheinmetall")
        assertEquals("AAPL", Trendverlauf.tickerForName("AAPL", "Apple", namen))
        assertEquals("BTC", Trendverlauf.tickerForName("BTC-EUR", "Bitcoin", namen))
        assertEquals("SAP", Trendverlauf.tickerForName("SAP.DE", "SAP", namen))
        // Same ticker, different company
        assertNull(Trendverlauf.tickerForName("RHM.DE", "Siemens Healthineers", namen))
        assertNull(Trendverlauf.tickerForName("ALV.DE", "Allianz", namen))
        // Indices, currencies and share classes not
        assertNull(Trendverlauf.tickerForName("^GDAXI", "DAX", namen))
        assertNull(Trendverlauf.tickerForName("EURUSD=X", "EUR/USD", namen))
        assertNull(Trendverlauf.tickerForName("BRK-B", "Berkshire Hathaway", namen))
        assertTrue(Trendverlauf.normal(" btc.x ") == "BTC")
    }
}
