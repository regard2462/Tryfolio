package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Scale of the move on earnings: position of band and marker, compression.
class Fassung077ZahlenBewegungSkalaTest {
    @Test fun near_marker_stays_linear() {
        val s = BewegungsSkala.scaleFor(2.0, 3.0)
        assertFalse(s.gestaucht)
        assertEquals(3.0 * 1.15, s.halb, 1e-9)
        assertEquals(2.0 / s.halb, s.situationOf(2.0), 1e-9)
        assertEquals(3.0 / s.halb, s.situationOf(3.0), 1e-9)
    }

    @Test fun far_marker_compresses_band_stays_readable() {
        val s = BewegungsSkala.scaleFor(1.5, -12.6)
        assertTrue(s.gestaucht)
        assertEquals(BewegungsSkala.MIN_BAND, s.situationOf(1.5), 1e-9)
        assertEquals(-BewegungsSkala.MIN_BAND, s.situationOf(-1.5), 1e-9)
        // Marker lies clearly outside the band and still within the axis
        val m = s.situationOf(-12.6)
        assertTrue(m < -BewegungsSkala.MIN_BAND && m > -1.0)
    }

    @Test fun position_is_monotonic_and_mirrored() {
        val s = BewegungsSkala.scaleFor(1.5, 40.0)
        var vor = 0.0
        for (w in listOf(0.5, 1.5, 3.0, 10.0, 30.0, 46.0, 80.0)) {
            val l = s.situationOf(w)
            assertTrue(l >= vor)
            assertTrue(l <= 1.0)
            assertEquals(-l, s.situationOf(-w), 1e-12)
            vor = l
        }
        assertEquals(0.0, s.situationOf(0.0), 1e-12)
        assertEquals(1.0, s.situationOf(s.halb), 1e-9)
    }

    @Test fun without_marker_band_shows_wide() {
        val s = BewegungsSkala.scaleFor(1.5, null)
        assertFalse(s.gestaucht)
        assertEquals(0.8, s.bandAnteil, 1e-9)
    }

    @Test fun marker_inside_band_does_not_compress() {
        val s = BewegungsSkala.scaleFor(4.0, 1.0)
        assertFalse(s.gestaucht)
        assertTrue(s.situationOf(1.0) < s.situationOf(4.0))
    }

    @Test fun deviation_from_expected_earnings() {
        assertEquals(-29.629, BewegungsSkala.deviationFromEstimate(1.90, 2.70)!!, 1e-2)
        assertEquals(-50.0, BewegungsSkala.deviationFromEstimate(-1.5, -1.0)!!, 1e-9)
        assertNull(BewegungsSkala.deviationFromEstimate(1.0, 0.0))
    }
}
