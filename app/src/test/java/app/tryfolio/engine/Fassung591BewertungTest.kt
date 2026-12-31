package app.tryfolio.engine

import app.tryfolio.engine.Kennzahlvergleich.Richtung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// Version 5.91: reverse DCF and metric comparison.
class Fassung591BewertungTest {

    @Test fun reverseDcfBisection() {
        // P/E 30, 8 % return, target P/E 15: closed form (30 · 1.08^10 / 15)^(1/10) - 1
        val e = ReverseDcf.growthOf(30.0, 8.0, 15.0)!!
        val geschlossen = ((30.0 * 1.08.pow(10) / 15.0).pow(0.1) - 1.0) * 100.0
        assertEquals(geschlossen, e.wachstum, 1e-9)
        assertFalse(e.ausserhalb)
        // Back-check with the fair value: at this growth the fair value is exactly the price
        val f = Analysis.fairValue(eps = 2.0, price = 60.0, growth = e.wachstum, years = 10, exitPe = 15.0, required = 8.0)!!
        assertEquals(60.0, f.fair, 1e-6)
        // P/E equals target P/E: growth equals expected return
        assertEquals(8.0, ReverseDcf.growthOf(15.0, 8.0, 15.0)!!.wachstum, 1e-9)
        // A higher expected return demands more growth
        assertTrue(ReverseDcf.growthOf(30.0, 12.0, 15.0)!!.wachstum > e.wachstum)
    }

    @Test fun reverseDcfEdgeCases() {
        // Negative or missing earnings: do not show
        assertNull(ReverseDcf.growthOf(-12.0, 8.0, 15.0))
        assertNull(ReverseDcf.growthOf(0.0, 8.0, 15.0))
        assertNull(ReverseDcf.growthOf(Double.NaN, 8.0, 15.0))
        assertNull(ReverseDcf.growthOf(20.0, 8.0, 0.0))
        // Extremely high P/E: solution at the edge
        val hoch = ReverseDcf.growthOf(1e9, 8.0, 15.0)!!
        assertTrue(hoch.ausserhalb)
        assertEquals(ReverseDcf.MAX_WACHSTUM, hoch.wachstum, 1e-9)
        val tief = ReverseDcf.growthOf(1e-9, 8.0, 15.0)!!
        assertTrue(tief.ausserhalb)
    }

    @Test fun soFarAndIndustry() {
        assertEquals(10.0, ReverseDcf.pastGrowth(listOf(100.0, 110.0, 121.0))!!, 1e-9)
        assertNull(ReverseDcf.pastGrowth(listOf(-5.0, 10.0)))
        assertNull(ReverseDcf.pastGrowth(listOf(10.0)))
        assertEquals(20.0, ReverseDcf.sectorPe(listOf(10.0, 15.0, 20.0, 25.0, 30.0, 500.0, -3.0))!!, 1e-12)
        assertNull(ReverseDcf.sectorPe(listOf(10.0, 15.0, 20.0)))
    }

    @Test fun bestPerRow() {
        // Valuation: smaller is better, negative P/Es do not count
        assertEquals(1, Kennzahlvergleich.bestOf(listOf(25.0, 12.0, -4.0, null), Richtung.NIEDRIG))
        // Margin: larger is better, negative values count too
        assertEquals(0, Kennzahlvergleich.bestOf(listOf(-1.0, -5.0), Richtung.HOCH))
        // Tie or only one value: highlight nothing
        assertNull(Kennzahlvergleich.bestOf(listOf(10.0, 10.0), Richtung.NIEDRIG))
        assertNull(Kennzahlvergleich.bestOf(listOf(10.0, null), Richtung.NIEDRIG))
        assertEquals(25.0, Kennzahlvergleich.distanceToTarget(100.0, 125.0)!!, 1e-12)
        assertNull(Kennzahlvergleich.distanceToTarget(0.0, 125.0))
        assertNull(Kennzahlvergleich.positiveOrNull(0.0))
    }
}
