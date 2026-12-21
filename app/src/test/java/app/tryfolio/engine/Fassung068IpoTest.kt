package app.tryfolio.engine

import app.tryfolio.market.IpoKalender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Computing parts of the IPOs (0.68): range, position, timeline, performance since issue, history since first listing.
class Fassung068IpoTest {

    private val tagMs = 86_400_000L

    @Test
    fun rangeReadsRangeAndSinglePrice() {
        assertEquals(14.0 to 16.0, IpoBewertung.spreadOf("14.00-16.00"))
        assertEquals(14.0 to 16.0, IpoBewertung.spreadOf("14.00–16.00"))
        assertEquals(14.0 to 16.0, IpoBewertung.spreadOf("$14.00 - $16.00"))
        assertEquals(16.0 to 16.0, IpoBewertung.spreadOf("16.00"))
        assertEquals(14.0 to 16.0, IpoBewertung.spreadOf("16.00-14.00"))
        assertNull(IpoBewertung.spreadOf("TBD"))
        assertNull(IpoBewertung.spreadOf(null))
    }

    @Test
    fun positionShareInRange() {
        assertEquals(0.5, IpoBewertung.situationOf(15.0, 14.0, 16.0)!!, 1e-9)
        assertEquals(0.0, IpoBewertung.situationOf(10.0, 14.0, 16.0)!!, 1e-9)
        assertEquals(1.0, IpoBewertung.situationOf(20.0, 14.0, 16.0)!!, 1e-9)
        assertNull(IpoBewertung.situationOf(null, 14.0, 16.0))
        assertNull(IpoBewertung.situationOf(15.0, 16.0, 16.0))
    }

    @Test
    fun timelineAllStatuses() {
        val heute = 20_000L
        val e = IpoBewertung.timelineOf(IpoKalender.Status.EINGEREICHT, heute - 3, heute)
        assertEquals(IpoBewertung.Zeitleiste(0, 0, false), e)
        val a = IpoBewertung.timelineOf(IpoKalender.Status.ANGEKUENDIGT, heute + 5, heute)
        assertEquals(IpoBewertung.Zeitleiste(0, 1, false), a)
        val p = IpoBewertung.timelineOf(IpoKalender.Status.PREIS, heute - 1, heute)
        assertEquals(IpoBewertung.Zeitleiste(2, 2, false), p)
        val z = IpoBewertung.timelineOf(IpoKalender.Status.ZURUECK, heute - 10, heute)
        assertEquals(IpoBewertung.Zeitleiste(1, 1, true), z)
        assertTrue(z.zurueck)
    }

    @Test
    fun timelineWithoutDayAndPriceInFuture() {
        val heute = 20_000L
        assertEquals(-1, IpoBewertung.timelineOf(IpoKalender.Status.EINGEREICHT, null, heute).datumBei)
        assertEquals(-1, IpoBewertung.timelineOf(IpoKalender.Status.ANGEKUENDIGT, null, heute).datumBei)
        val zukunft = IpoBewertung.timelineOf(IpoKalender.Status.PREIS, heute + 1, heute)
        assertEquals(IpoBewertung.Zeitleiste(1, 1, false), zukunft)
        val gleich = IpoBewertung.timelineOf(IpoKalender.Status.PREIS, heute, heute)
        assertEquals(2, gleich.erreicht)
        assertFalse(gleich.zurueck)
    }

    @Test
    fun sinceIssuePercent() {
        assertEquals(25.0, IpoBewertung.changeSinceIssue(20.0, 25.0)!!, 1e-9)
        assertEquals(-50.0, IpoBewertung.changeSinceIssue(20.0, 10.0)!!, 1e-9)
        assertNull(IpoBewertung.changeSinceIssue(null, 10.0))
        assertNull(IpoBewertung.changeSinceIssue(20.0, null))
        assertNull(IpoBewertung.changeSinceIssue(0.0, 10.0))
        assertNull(IpoBewertung.changeSinceIssue(20.0, 0.0))
        assertNull(IpoBewertung.changeSinceIssue(20.0, Double.NaN))
    }

    @Test
    fun historyFromFirstListing() {
        val punkte = listOf(
            (101L * tagMs + 5) to 12.0,
            (99L * tagMs) to 9.0,
            (100L * tagMs) to 10.0,
            (102L * tagMs) to Double.NaN,
            (103L * tagMs) to -1.0,
            (104L * tagMs) to 14.0,
        )
        assertEquals(listOf(10.0, 12.0, 14.0), IpoBewertung.historyFrom(punkte, 100L))
        assertTrue(IpoBewertung.historyFrom(punkte, null).isEmpty())
        val viele = (1..300).map { (it * tagMs) to it.toDouble() }
        val v = IpoBewertung.historyFrom(viele, 1L)
        assertEquals(250, v.size)
        assertEquals(300.0, v.last(), 0.0)
    }
}
