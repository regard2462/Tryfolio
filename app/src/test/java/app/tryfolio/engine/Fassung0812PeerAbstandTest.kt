package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Peer-Band: der Satz "Aktie x % darueber" rechnet mit dem Vielfachen, das die Karte zeigt (Apple KCV 35,1 gegen Median 17,7: rund 98 %, nicht 158 %).
class Fassung0812PeerAbstandTest {

    @Test fun appleKcvGegenMedian() {
        val abstand = BranchenPeer.abstandProzent(BranchenPeer.eigenerWert(35.1, 45.7), 17.7)!!
        assertEquals(98.3, abstand, 0.1)
    }

    @Test fun ohneAngezeigtenWertGiltDieTabelle() {
        assertEquals(45.7, BranchenPeer.eigenerWert(null, 45.7)!!, 1e-9)
        assertEquals(45.7, BranchenPeer.eigenerWert(Double.NaN, 45.7)!!, 1e-9)
        assertEquals(45.7, BranchenPeer.eigenerWert(-3.0, 45.7)!!, 1e-9)
        assertNull(BranchenPeer.eigenerWert(null, null))
    }

    @Test fun abstandOhneBrauchbareWerte() {
        assertNull(BranchenPeer.abstandProzent(null, 17.7))
        assertNull(BranchenPeer.abstandProzent(35.1, 0.0))
        assertNull(BranchenPeer.abstandProzent(Double.POSITIVE_INFINITY, 17.7))
        assertEquals(0.0, BranchenPeer.abstandProzent(17.7, 17.7)!!, 1e-9)
    }
}
