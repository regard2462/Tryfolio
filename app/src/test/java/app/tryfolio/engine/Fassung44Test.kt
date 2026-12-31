package app.tryfolio.engine

import app.tryfolio.market.TruthNews
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Stochastics, options analysis and the marking of the Trump posts.
class Fassung44Test {

    @Test
    fun stochasticAtHighAndLow() {
        // Rises steadily: close at the high of the range, %K at 100
        val schluss = (0 until 40).map { 100.0 + it }
        val s = Indikatoren.stochastics(schluss.map { it + 0.0 }, schluss.map { it - 5 }, schluss)
        assertNull(s.k[12])
        assertEquals(100.0, s.k.last()!!, 1e-9)
        assertEquals(100.0, s.d.last()!!, 1e-9)
        // Falls steadily: close at the low, %K at 0, interpretation oversold
        val fallend = (0 until 60).map { 200.0 - it }
        val f = Indikatoren.stochastics(fallend.map { it + 5 }, fallend, fallend)
        assertEquals(0.0, f.k.last()!!, 1e-9)
        val d = Indikatoren.interpretIndicators(fallend.indices.map { 20_000L + it }, fallend, fallend.map { it + 5 }, fallend)
        val st = d.firstOrNull { it.art == "stoch" }
        assertNotNull(st)
        assertEquals("ueberverkauft", st!!.lage)
    }

    @Test
    fun optionsAnalysis() {
        val jetzt = 1_800_000_000L
        val verfall = jetzt + 10 * 86_400
        fun k(call: Boolean, strike: Double, preis: Double, umsatz: Long, offen: Long, letzter: Double = preis) =
            Optionsanalyse.Kontrakt(call, strike, verfall, letzter, preis - 0.05, preis + 0.05, umsatz, offen, 0.3)
        val kette = listOf(
            k(true, 90.0, 10.5, 100, 1000), k(true, 100.0, 3.0, 300, 2000), k(true, 110.0, 0.5, 50, 4000),
            k(false, 90.0, 0.4, 80, 3000), k(false, 100.0, 2.8, 150, 1500), k(false, 110.0, 10.2, 20, 500),
            // large new call, bought at the ask
            Optionsanalyse.Kontrakt(true, 105.0, verfall, 1.55, 1.45, 1.55, 6000, 300, 0.32),
        )
        val e = Optionsanalyse.evaluate(100.0, kette, jetzt)
        assertEquals(250.0 / 6450.0, e.pcrUmsatz!!, 1e-9)
        assertEquals(5.8, e.bewegung!!, 1e-9)
        assertEquals(verfall, e.bewegungVerfall)
        // Since 5.94 only an expiry with 20 to 45 days remaining carries the 30-day IV
        assertNull(e.iv30)
        val spaeter = jetzt + 30 * 86_400
        val mit30 = Optionsanalyse.evaluate(100.0, kette + listOf(
            Optionsanalyse.Kontrakt(true, 100.0, spaeter, 4.0, 3.9, 4.1, 10, 100, 0.3),
            Optionsanalyse.Kontrakt(false, 100.0, spaeter, 3.8, 3.7, 3.9, 10, 100, 0.3),
        ), jetzt)
        assertEquals(0.3, mit30.iv30!!, 1e-9)
        assertNotNull(e.maxPain)
        val a = e.auffaellig.single()
        assertEquals(105.0, a.kontrakt.strike, 1e-9)
        assertEquals(Optionsanalyse.Seite.KAUF, a.seite)
        // Max pain: many open calls at 90 and puts at 110 pull toward the middle
        val schmerz = listOf(k(true, 90.0, 1.0, 0, 1000), k(true, 100.0, 1.0, 0, 10), k(false, 100.0, 1.0, 0, 10), k(false, 110.0, 1.0, 0, 1000))
        assertEquals(100.0, Optionsanalyse.maxPain(schmerz)!!, 1e-9)
    }

    @Test
    fun trumpOnlyImportantMarked() {
        assertTrue(TruthNews.topicsOf("We will put tariffs of 50% on all steel coming from China.", emptyList()).isNotEmpty())
        assertTrue(TruthNews.topicsOf("Happy Birthday to a great American patriot!", emptyList()).isEmpty())
    }
}
