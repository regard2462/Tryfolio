package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// peer band: the sentence "stock x % above" computes with the multiple the card shows (Apple P/CF 35.1 against median 17.7: about 98 %, not 158 %).
class Fassung0812PeerAbstandTest {

    @Test fun applePriceToCashFlowAgainstMedian() {
        val abstand = BranchenPeer.distancePercent(BranchenPeer.ownValue(35.1, 45.7), 17.7)!!
        assertEquals(98.3, abstand, 0.1)
    }

    @Test fun tableAppliesWithoutDisplayedValue() {
        assertEquals(45.7, BranchenPeer.ownValue(null, 45.7)!!, 1e-9)
        assertEquals(45.7, BranchenPeer.ownValue(Double.NaN, 45.7)!!, 1e-9)
        assertEquals(45.7, BranchenPeer.ownValue(-3.0, 45.7)!!, 1e-9)
        assertNull(BranchenPeer.ownValue(null, null))
    }

    @Test fun gapWithoutUsableValues() {
        assertNull(BranchenPeer.distancePercent(null, 17.7))
        assertNull(BranchenPeer.distancePercent(35.1, 0.0))
        assertNull(BranchenPeer.distancePercent(Double.POSITIVE_INFINITY, 17.7))
        assertEquals(0.0, BranchenPeer.distancePercent(17.7, 17.7)!!, 1e-9)
    }
}
