package app.tryfolio.engine

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Sectors (0.77): the expanded history „Aus 1.000 € waeren …“ (from 1,000 € would be) ends on the same value as the row's percentage.
class Fassung077BranchenBezugTest {
    private val tag = 86_400_000L
    private fun kerze(t: Long, c: Double) = Candle(t, c, c, c, c, 0.0)

    @Test
    fun verlaufEndetWieDieProzentzahl() {
        // Daily closes: seven days ago 100, today 100.71
        val taeglich = listOf(kerze(0, 99.0), kerze(1 * tag, 100.0), kerze(2 * tag, 101.2), kerze(6 * tag, 100.9), kerze(8 * tag, 100.71))
        val prozent = Branchentrends.veraenderung(taeglich, 7)!!
        assertEquals(0.71, prozent, 1e-9)
        // Intraday only starts on the second day above the reference price and ends on the latest price
        val intraday = listOf(kerze(1 * tag + 1, 101.2), kerze(4 * tag, 100.4), kerze(8 * tag, 100.71))
        val bezug = Branchentrends.bezugsVerhaeltnis(taeglich, 7)!! * intraday.last().close
        val verlauf = Verlaufsdarstellung.verlauf(intraday, Verlaufsdarstellung.beginn(intraday, 7), bezug)
        assertEquals(1000 * (1 + prozent / 100), verlauf.last().second, 1e-6)
    }

    @Test
    fun einTagNimmtDenVortagesschluss() {
        val taeglich = listOf(kerze(0, 50.0), kerze(tag, 51.0))
        assertEquals(Verlaufsdarstellung.vortagesschluss(taeglich, 102.0)!!, Branchentrends.bezugsVerhaeltnis(taeglich, 1)!! * 102.0, 1e-9)
    }

    @Test
    fun ohneKurseKeinBezug() {
        assertNull(Branchentrends.bezugsVerhaeltnis(emptyList(), 7))
    }
}
