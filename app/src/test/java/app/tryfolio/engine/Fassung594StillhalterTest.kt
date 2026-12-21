package app.tryfolio.engine

import app.tryfolio.engine.Optionsanalyse.Kontrakt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.94: option writer calculator for covered calls and puts.
class Fassung594StillhalterTest {

    private val jetzt = 1_800_000_000L
    private fun dayOf(t: Int) = jetzt + t * 86_400L
    private fun k(call: Boolean, strike: Double, verfall: Long, geld: Double, iv: Double = 0.3) =
        Kontrakt(call, strike, verfall, geld, geld, geld + 0.1, 10, 100, iv)

    @Test fun expiryAndYield() {
        val l = listOf(
            k(true, 105.0, dayOf(7), 1.0), k(true, 105.0, dayOf(35), 2.0), k(true, 110.0, dayOf(35), 1.0), k(true, 120.0, dayOf(35), 0.2),
            k(true, 95.0, dayOf(35), 6.0), k(false, 95.0, dayOf(35), 1.9), k(false, 80.0, dayOf(35), 0.1),
        )
        val s = Optionsanalyse.optionWritersCard(100.0, l, jetzt)!!
        assertEquals(dayOf(35), s.verfall)
        assertEquals(35, s.tage)
        // Only out of the money and at most 15 % away
        assertEquals(listOf(105.0, 110.0), s.calls.map { it.strike })
        assertEquals(listOf(95.0), s.puts.map { it.strike })
        val c = s.calls.first()
        assertEquals(0.02, c.rendite, 1e-12)
        assertEquals(0.02 * 365 / 35, c.jahr, 1e-12)
        assertEquals(0.07, c.ausgeuebt!!, 1e-12)
        assertEquals(98.0, c.schwelle, 1e-12)
        val p = s.puts.single()
        assertEquals(1.9 / 95, p.rendite, 1e-12)
        assertEquals(93.1, p.schwelle, 1e-12)
        // Further out of the money: smaller exercise probability
        assertTrue(s.calls[0].wahrscheinlich!! > s.calls[1].wahrscheinlich!!)
        assertTrue(c.wahrscheinlich!! in 0.2..0.5)
    }

    @Test fun withoutUsableData() {
        assertNull(Optionsanalyse.optionWritersCard(100.0, listOf(k(true, 105.0, dayOf(5), 1.0)), jetzt))
        val s = Optionsanalyse.optionWritersCard(100.0, listOf(k(true, 105.0, dayOf(20), 1.0, iv = 0.0)), jetzt)
        assertNotNull(s)
        assertNull(s!!.calls.single().wahrscheinlich)
    }
}
