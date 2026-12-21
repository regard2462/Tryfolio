package app.tryfolio.market

import app.tryfolio.market.IndexStand.Wert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// [Globus Boersen 0.73] Age check and merging of the sources
class IndexStandTest {
    private val mo = LocalDate.of(2026, 11, 9) // Monday
    private fun w(land: String, quelle: String, tage: Long, p: Double = 1.0) = Wert(land, quelle, p, 100.0, mo.minusDays(tage), 0L)

    @Test(timeout = 20_000)
    fun tradingDaysCountOnlyWeekdays() {
        // Friday to Monday: one trading day
        assertEquals(1, IndexStand.tradingDaysSince(LocalDate.of(2026, 11, 6), mo))
        assertEquals(0, IndexStand.tradingDaysSince(mo, mo))
        // Monday to Monday one week later: five
        assertEquals(5, IndexStand.tradingDaysSince(mo, mo.plusDays(7)))
    }

    @Test(timeout = 20_000)
    fun fourTradingDaysAreStillFresh() {
        val freitag = LocalDate.of(2026, 11, 13)
        assertTrue(IndexStand.freshOne(Wert("DE", "yahoo", 1.0, null, mo, 0L), freitag))
        assertFalse(IndexStand.freshOne(Wert("DE", "yahoo", 1.0, null, mo.minusDays(1), 0L), freitag))
    }

    @Test(timeout = 20_000)
    fun georgiaLikeFrozenSeriesTurnsGrey() {
        val alt = Wert("GE", "direkt:gse", 0.0, 292.92, LocalDate.of(2026, 7, 23), 0L)
        assertFalse(IndexStand.freshOne(alt, mo))
        assertTrue(IndexStand.freshPercentChanges(mapOf("GE" to alt), mo).isEmpty())
        // the old state stays for the country sheet
        assertEquals(alt, IndexStand.mergeEntries(mapOf("GE" to mapOf(alt.quelle to alt)), mo)["GE"])
    }

    @Test(timeout = 20_000)
    fun yahooBeforeDirectBeforeSelf() {
        val m = mapOf("yahoo" to w("X", "yahoo", 0), "direkt:a" to w("X", "direkt:a", 0, 2.0), "selbst:b" to w("X", "selbst:b", 0, 3.0))
        assertEquals("yahoo", IndexStand.bestOnes(m.values, mo)!!.quelle)
        assertEquals("direkt:a", IndexStand.bestOnes(m.values.filter { it.quelle != "yahoo" }, mo)!!.quelle)
    }

    @Test(timeout = 20_000)
    fun firstEntryAppliesWithTwoDirectSources() {
        // bgdx comes before wien-rs, even if the Vienna exchange was fetched more recently
        val m = listOf(w("RS", "direkt:wien-rs", 0, 0.5).copy(abruf = 99L), w("RS", "direkt:bgdx", 0, -0.07))
        assertEquals("direkt:bgdx", IndexStand.bestOnes(m, mo)!!.quelle)
    }

    @Test(timeout = 20_000)
    fun freshDirectValueBeatsOldYahooValue() {
        val m = listOf(w("X", "yahoo", 10, 5.0), w("X", "direkt:a", 0, 2.0))
        assertEquals(2.0, IndexStand.bestOnes(m, mo)!!.prozent, 1e-9)
    }

    @Test(timeout = 20_000)
    fun realIndexBeatsCountryEtf() {
        val m = listOf(w("TN", "yahoo-etf", 0, 5.0), w("TN", "selbst:ilboursa", 0, 2.0))
        assertEquals("selbst:ilboursa", IndexStand.bestOnes(m, mo)!!.quelle)
        // if the self-fetch is old, the ETF applies
        assertEquals("yahoo-etf", IndexStand.bestOnes(listOf(w("TN", "yahoo-etf", 0), w("TN", "selbst:ilboursa", 9)), mo)!!.quelle)
    }

    @Test(timeout = 20_000)
    fun latestValueAppliesWithoutFreshOne() {
        val m = listOf(w("X", "yahoo", 12), w("X", "direkt:a", 9))
        assertEquals("direkt:a", IndexStand.bestOnes(m, mo)!!.quelle)
        assertNull(IndexStand.bestOnes(emptyList(), mo))
    }

    @Test(timeout = 20_000)
    fun cacheRoundTrip() {
        val alle = mapOf("DE" to mapOf("yahoo" to Wert("DE", "yahoo", -0.5, 26000.0, mo, 123L)), "LK" to mapOf("direkt:cse-lk" to Wert("LK", "direkt:cse-lk", 1.37, null, mo, 456L)))
        val zurueck = IndexStand.readFrom(IndexStand.writeOut(alle))
        assertEquals(alle, zurueck)
        assertTrue(IndexStand.readFrom("kaputt;;\n;;;;;").isEmpty())
    }

    @Test(timeout = 20_000)
    fun countriesWithoutExchangeList() {
        assertEquals(38, IndexStand.OHNE_BOERSE.size)
        assertTrue("LI" in IndexStand.OHNE_BOERSE)
        assertFalse("NG" in IndexStand.OHNE_BOERSE)
    }
}
