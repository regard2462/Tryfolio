package app.tryfolio.engine

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class Fassung077TrendKernAnteileTest {
    @Test fun expandOnlyFromFourRows() {
        assertFalse(ListenKern.isWorthNetting(3))
        assertTrue(ListenKern.isWorthNetting(4))
    }

    @Test fun netAndDirection() {
        assertEquals(40.0, ListenKern.netPositions(100.0, 60.0))
        assertNull(ListenKern.netPositions(null, 60.0))
        assertEquals(1, ListenKern.directionOf(5.0))
        assertEquals(-1, ListenKern.directionOf(-5.0))
        assertEquals(0, ListenKern.directionOf(0.001))
        assertEquals(0, ListenKern.directionOf(null))
    }

    @Test fun sumOfShares() {
        assertEquals(22.0, ListenKern.totalOf(listOf(12.0, 6.0, 4.0, Double.NaN)), 1e-9)
        assertEquals(0.0, ListenKern.totalOf(emptyList()), 0.0)
    }

    @Test fun largestShare() {
        assertEquals(12.5, ListenKern.largestPhase(listOf(3.0, 12.5, 7.0)))
        assertNull(ListenKern.largestPhase(emptyList()))
    }

    @Test fun percentWithoutComparisonValue() {
        assertEquals(40.0, ListenKern.percentOf(140.0, 100.0)!!, 1e-9)
        assertNull(ListenKern.percentOf(10.0, 0.0))
        assertNull(ListenKern.percentOf(10.0, null))
    }

    @Test fun trendCoreTakesWeightiestSource() {
        val k = ListenKern.trend(
            listOf(
                ListenKern.TrendQuelle(0, 300.0, 5.0),
                ListenKern.TrendQuelle(0, 40.0, 900.0),
                ListenKern.TrendQuelle(1, null, 5000.0),
            ),
        )!!
        assertEquals(40.0, k.prozent!!, 1e-9)
        assertEquals(3, k.quellen)
    }

    @Test fun trendCoreWithoutChange() {
        val k = ListenKern.trend(listOf(ListenKern.TrendQuelle(0, null, 1.0)))!!
        assertNull(k.prozent)
        assertEquals(1, k.quellen)
        assertNull(ListenKern.trend(emptyList()))
    }
}
