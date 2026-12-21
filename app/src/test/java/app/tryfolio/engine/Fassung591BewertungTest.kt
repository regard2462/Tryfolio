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

    @Test fun reverseDcfBisektion() {
        // P/E 30, 8 % return, target P/E 15: closed form (30 · 1.08^10 / 15)^(1/10) - 1
        val e = ReverseDcf.wachstum(30.0, 8.0, 15.0)!!
        val geschlossen = ((30.0 * 1.08.pow(10) / 15.0).pow(0.1) - 1.0) * 100.0
        assertEquals(geschlossen, e.wachstum, 1e-9)
        assertFalse(e.ausserhalb)
        // Back-check with the fair value: at this growth the fair value is exactly the price
        val f = Analysis.fairValue(eps = 2.0, price = 60.0, growth = e.wachstum, years = 10, exitPe = 15.0, required = 8.0)!!
        assertEquals(60.0, f.fair, 1e-6)
        // P/E equals target P/E: growth equals expected return
        assertEquals(8.0, ReverseDcf.wachstum(15.0, 8.0, 15.0)!!.wachstum, 1e-9)
        // A higher expected return demands more growth
        assertTrue(ReverseDcf.wachstum(30.0, 12.0, 15.0)!!.wachstum > e.wachstum)
    }

    @Test fun reverseDcfGrenzfaelle() {
        // Negative or missing earnings: do not show
        assertNull(ReverseDcf.wachstum(-12.0, 8.0, 15.0))
        assertNull(ReverseDcf.wachstum(0.0, 8.0, 15.0))
        assertNull(ReverseDcf.wachstum(Double.NaN, 8.0, 15.0))
        assertNull(ReverseDcf.wachstum(20.0, 8.0, 0.0))
        // Extremely high P/E: solution at the edge
        val hoch = ReverseDcf.wachstum(1e9, 8.0, 15.0)!!
        assertTrue(hoch.ausserhalb)
        assertEquals(ReverseDcf.MAX_WACHSTUM, hoch.wachstum, 1e-9)
        val tief = ReverseDcf.wachstum(1e-9, 8.0, 15.0)!!
        assertTrue(tief.ausserhalb)
    }

    @Test fun bisherUndBranche() {
        assertEquals(10.0, ReverseDcf.bisher(listOf(100.0, 110.0, 121.0))!!, 1e-9)
        assertNull(ReverseDcf.bisher(listOf(-5.0, 10.0)))
        assertNull(ReverseDcf.bisher(listOf(10.0)))
        assertEquals(20.0, ReverseDcf.branchenKgv(listOf(10.0, 15.0, 20.0, 25.0, 30.0, 500.0, -3.0))!!, 1e-12)
        assertNull(ReverseDcf.branchenKgv(listOf(10.0, 15.0, 20.0)))
    }

    @Test fun besterJeZeile() {
        // Valuation: smaller is better, negative P/Es do not count
        assertEquals(1, Kennzahlvergleich.bester(listOf(25.0, 12.0, -4.0, null), Richtung.NIEDRIG))
        // Margin: larger is better, negative values count too
        assertEquals(0, Kennzahlvergleich.bester(listOf(-1.0, -5.0), Richtung.HOCH))
        // Tie or only one value: highlight nothing
        assertNull(Kennzahlvergleich.bester(listOf(10.0, 10.0), Richtung.NIEDRIG))
        assertNull(Kennzahlvergleich.bester(listOf(10.0, null), Richtung.NIEDRIG))
        assertEquals(25.0, Kennzahlvergleich.abstandKursziel(100.0, 125.0)!!, 1e-12)
        assertNull(Kennzahlvergleich.abstandKursziel(0.0, 125.0))
        assertNull(Kennzahlvergleich.oderNull(0.0))
    }
}
