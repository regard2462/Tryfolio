package app.tryfolio.market

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Day chart (0.77): gaps at the secondary listing are filled by the prices of the other German trading venues.
class Fassung077PlaetzeTest {
    private fun k(minute: Int, kurs: Double) = Candle(minute * 60_000L, kurs, kurs, kurs, kurs)

    @Test
    fun siblingsOnGermanVenues() {
        assertEquals(listOf("MS51.DE", "MS51.SG", "MS51.MU", "MS51.DU", "MS51.HM", "MS51.HA", "MS51.BE"), Zweitnotiz.siblingListings("MS51.F"))
        assertTrue(Zweitnotiz.siblingListings("SMCI").isEmpty())
        assertTrue(Zweitnotiz.siblingListings(".F").isEmpty())
    }

    @Test
    fun venuesFillTheGap() {
        // Frankfurt: two trades in two hours; Stuttgart dense in between
        val frankfurt = listOf(k(486, 25.80), k(592, 26.38))
        val stuttgart = listOf(k(482, 25.80), k(510, 25.84), k(520, 26.00), k(544, 26.10), k(554, 26.38), k(592, 26.40))
        val r = Zweitnotiz.uniteCandles(frankfurt, listOf(stuttgart))
        // Not averaged: the dense venue (Stuttgart) leads alone, Frankfurt fills no gap (none larger than 30 minutes)
        assertEquals(stuttgart.map { it.close }, r.map { it.close })
        assertTrue(r.zipWithNext().all { (a, b) -> a.t < b.t })
        assertTrue(r.zipWithNext().all { (a, b) -> b.t - a.t <= 38 * 60_000L })
    }

    @Test
    fun otherVenueFillsOnlyLargeGaps() {
        // Main venue with a hole of 60 minutes: the venue with the most prices in it fills it, with matching level
        val haupt = listOf(k(0, 100.0), k(4, 100.1), k(8, 100.0), k(12, 100.2), k(80, 100.5), k(84, 100.4), k(88, 100.6))
        val andere = listOf(k(30, 100.3), k(40, 100.4), k(50, 100.5), k(60, 100.4))
        val r = Zweitnotiz.uniteCandles(haupt, listOf(andere))
        assertEquals(11, r.size)
        assertEquals(haupt.size + andere.size, r.size)
        // With a level off from the edge of the gap it stays open
        val daneben = andere.map { k((it.t / 60_000L).toInt(), it.close * 1.03) }
        assertEquals(haupt.size, Zweitnotiz.uniteCandles(haupt, listOf(daneben)).size)
    }

    @Test
    fun otherStockStaysOut() {
        val haupt = listOf(k(486, 25.80), k(592, 26.38))
        val fremd = listOf(k(500, 5.10), k(520, 5.12))
        assertEquals(haupt.map { it.close }, Zweitnotiz.uniteCandles(haupt, listOf(fremd, emptyList())).map { it.close })
        // Without prices at the main venue the venue with the most prices counts
        val a = listOf(k(500, 10.0), k(510, 10.1), k(520, 10.2))
        assertEquals(3, Zweitnotiz.uniteCandles(emptyList(), listOf(a, fremd)).size)
    }
}
