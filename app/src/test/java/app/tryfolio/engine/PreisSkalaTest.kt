package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Price axis of the price chart (0.86): Max logarithmic from about 10 years, otherwise linear.
class PreisSkalaTest {

    private val jahr = 365L * 86_400_000L

    private fun reihe(jahre: Int, preis: (Int) -> Double = { 1.0 + it }): List<Candle> {
        val n = jahre * 52
        return (0..n).map { i ->
            val p = preis(i)
            Candle(i * 7L * 86_400_000L, p, p, p, p)
        }
    }

    @Test
    fun maxMitVierzigJahrenIstLogarithmisch() {
        assertTrue(PreisSkala.logAktiv(Range.MAX, reihe(40)))
        assertTrue(PreisSkala.logAktiv(Range.MAX, reihe(10)))
    }

    @Test
    fun unterZehnJahrenBleibtLinear() {
        assertFalse(PreisSkala.logAktiv(Range.MAX, reihe(8)))
        assertFalse(PreisSkala.logAktiv(Range.MAX, reihe(5)))
    }

    @Test
    fun andereZeitraeumeBleibenLinear() {
        for (r in Range.values()) if (r != Range.MAX) assertFalse(r.name, PreisSkala.logAktiv(r, reihe(40)))
    }

    @Test
    fun kurseNullOderNegativSchaltenLogAus() {
        val mitNull = reihe(40) { if (it == 100) 0.0 else 5.0 }
        assertFalse(PreisSkala.logAktiv(Range.MAX, mitNull))
        val negativ = reihe(40) { if (it == 7) -1.0 else 5.0 }
        assertFalse(PreisSkala.logAktiv(Range.MAX, negativ))
    }

    @Test
    fun gleicheProzentGleicherAbstand() {
        val s = PreisSkala.von(true, listOf(1.0, 200.0))
        val d1 = PreisSkala.anteil(s, 2.0, 1.0, 200.0) - PreisSkala.anteil(s, 1.0, 1.0, 200.0)
        val d2 = PreisSkala.anteil(s, 200.0, 1.0, 200.0) - PreisSkala.anteil(s, 100.0, 1.0, 200.0)
        assertEquals(d1, d2, 1e-9)
        assertEquals(0.0, PreisSkala.anteil(s, 1.0, 1.0, 200.0), 1e-9)
        assertEquals(1.0, PreisSkala.anteil(s, 200.0, 1.0, 200.0), 1e-9)
    }

    @Test
    fun linearHatUngleicheAbstaende() {
        val s = PreisSkala.von(false, listOf(1.0, 200.0))
        val d1 = PreisSkala.anteil(s, 2.0, 1.0, 200.0) - PreisSkala.anteil(s, 1.0, 1.0, 200.0)
        val d2 = PreisSkala.anteil(s, 200.0, 1.0, 200.0) - PreisSkala.anteil(s, 100.0, 1.0, 200.0)
        assertNotEquals(d1, d2, 1e-6)
        assertEquals(0.5, PreisSkala.anteil(s, 100.5, 1.0, 200.0), 1e-9)
    }

    @Test
    fun kurseUnterNullWerdenAbgefangen() {
        val s = PreisSkala.von(true, listOf(2.0, 50.0))
        assertTrue(s.wert(0.0).isFinite())
        assertTrue(s.wert(-3.0).isFinite())
        assertTrue(s.wert(0.0) < s.wert(2.0))
        val ohnePositive = PreisSkala.von(true, listOf(0.0, -1.0))
        assertFalse(ohnePositive.log)
    }
}
