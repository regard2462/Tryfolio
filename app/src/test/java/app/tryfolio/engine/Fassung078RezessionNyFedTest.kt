package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

// Recession probability of the New York Fed: today's value, history as seen, track record „ueber X % lag sie vor
// N von M Rezessionen, Fehlalarme K“ (above X % before N of M recessions, false alarms K), state on the device.
class Fassung078RezessionNyFedTest {

    private fun asset(name: String) = listOf("src/main/assets/$name", "../app/src/main/assets/$name").map { File(it) }.first { it.exists() }
    private fun m(j: Int, mo: Int) = RezessionNyFed.monthOf(j, mo)

    // Small series from 2000-01: p per month, recessions 2003-01..2003-06 and 2006-01..2006-03, NBER known until 2008-06
    private fun seriesOf(): RezessionNyFed.Reihe {
        val von = m(2000, 1)
        val p = MutableList<Double?>(m(2009, 6) - von + 1) { 10.0 }
        for (i in 0 until 12) p[i] = null
        fun setValueOf(a: Int, b: Int, w: Double) { for (k in a..b) p[k - von] = w }
        // seen before 2003-01 (months 2002-01..2002-12 show p[2003-01..2003-12]): 2003-03 to 2003-05 above 30
        setValueOf(m(2003, 3), m(2003, 5), 45.0)
        // before 2006-01: at most 25 (no hit)
        setValueOf(m(2006, 4), m(2006, 8), 25.0)
        // False alarm: seen 2004-03..2004-04 (p[2005-03..2005-04]), no recession until 2005-04 + 12
        setValueOf(m(2005, 3), m(2005, 4), 35.0)
        // Open: seen 2008-01 (p[2009-01]); NBER only reaches 2008-06
        setValueOf(m(2009, 1), m(2009, 1), 50.0)
        return RezessionNyFed.Reihe(von, p, listOf(m(2003, 1) to m(2003, 6), m(2006, 1) to m(2006, 3)), m(2008, 6), m(2008, 6))
    }

    @Test fun hitRecordExample() {
        val b = RezessionNyFed.balanceOf(seriesOf(), 30.0)
        assertNotNull(b)
        b!!
        assertEquals(1, b.treffer)
        assertEquals(2, b.von)
        assertEquals(1, b.fehlalarme)
        assertEquals(1, b.offen)
        assertEquals(2003, b.abJahr)
        // With threshold 20: 2006 is hit too (25 % seen in 2005-04..2005-08); the 2004 phase is more than RUHE months
        // before it and remains a false alarm
        val c = RezessionNyFed.balanceOf(seriesOf(), 20.0)!!
        assertEquals(2, c.treffer)
        assertEquals(1, c.fehlalarme)
        assertEquals(1, c.offen)
    }

    @Test fun currentAndHistoryAsSeen() {
        val r = seriesOf()
        assertEquals(m(2009, 6) to 10.0, RezessionNyFed.currentOne(r))
        val g = RezessionNyFed.seenMarkers(r)
        // first value seen: in January 2000 the value for January 2001
        assertEquals(RezessionNyFed.ms(m(2000, 1)), g.first().first)
        assertEquals(10.0, g.first().second, 1e-9)
        // in March 2002 one saw 45 % for March 2003
        assertEquals(45.0, g.first { it.first == RezessionNyFed.ms(m(2002, 3)) }.second, 1e-9)
        assertEquals(RezessionNyFed.ms(m(2008, 6)), g.last().first)
        assertEquals(0, RezessionNyFed.levelOf(12.4))
        assertEquals(0, RezessionNyFed.levelOf(30.0))
        assertEquals(1, RezessionNyFed.levelOf(30.1))
        assertEquals(2, RezessionNyFed.levelOf(40.0))
    }

    @Test fun bundledFileRecord() {
        // Computed from the file of 10/2026 (changes with new data): above 30 % before 8 of 9 recessions since
        // 1960 (not before 1960), false alarms 1966, 1966/67 and 2022 to 2025
        val r = RezessionNyFed.readFrom(asset(RezessionNyFed.DATEI).readText())!!
        val b = RezessionNyFed.balanceOf(r)!!
        assertEquals(30.0, b.schwelle, 0.0)
        assertEquals(8, b.treffer)
        assertEquals(9, b.von)
        assertEquals(3, b.fehlalarme)
        assertEquals(0, b.offen)
        assertEquals(1960, b.abJahr)
        // Today: value for October 2027
        assertEquals(m(2027, 10) to 12.4, RezessionNyFed.currentOne(r))
    }

    @Test fun stateOnTheDevice() {
        val r = seriesOf()
        val zurueck = RezessionNyFed.readFrom(RezessionNyFed.writeOut(r))
        assertNotNull(zurueck)
        zurueck!!
        assertEquals(r.von, zurueck.von)
        assertEquals(r.p, zurueck.p)
        assertEquals(r.nber, zurueck.nber)
        assertEquals(r.bisNber, zurueck.bisNber)
        assertEquals(r.stand, zurueck.stand)
        assertNull(RezessionNyFed.readFrom("kaputt"))
    }
}
