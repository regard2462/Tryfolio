package app.tryfolio.engine

import app.tryfolio.ui.EigeneHistorie
import app.tryfolio.ui.historyFromPrices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// Draw from the own history (wealth building): monthly returns from a history, bootstrap with fixed seed, limit at
// 24 months. All figures invented.
class Fassung0112BootstrapTest {
    private val tag = PortfolioBacktest.TAG
    private fun ms(j: Int, m: Int, d: Int) = PortfolioBacktest.dayFrom(j, m, d) * tag

    @Test fun monthlyReturnsTakeLastPointPerMonth() {
        val index = listOf(
            ms(2024, 1, 10) to 90.0, ms(2024, 1, 31) to 100.0,
            ms(2024, 2, 5) to 120.0, ms(2024, 2, 29) to 110.0,
            ms(2024, 3, 15) to 80.0, ms(2024, 3, 28) to 99.0,
        )
        val r = PortfolioTools.monthlyReturns(index)
        assertEquals(2, r.size)
        assertEquals(0.10, r[0], 1e-12)
        assertEquals(-0.10, r[1], 1e-12)
        assertEquals(0, PortfolioTools.monthlyReturns(emptyList()).size)
        assertEquals(0, PortfolioTools.monthlyReturns(listOf(ms(2024, 1, 31) to 100.0)).size)
    }

    @Test fun equalReturnGivesExactPercentiles() {
        val r = DoubleArray(24) { 0.01 }
        val p = PortfolioTools.projectHistorical(1_000.0, 100.0, 2, r, seed = 5L)!!
        val g = 1.01
        val erwartet = 1_000.0 * g.pow(24) + 100.0 * (g.pow(24) - 1.0) / (g - 1.0)
        assertEquals(erwartet, p.p10[2], 1e-6)
        assertEquals(erwartet, p.p50[2], 1e-6)
        assertEquals(erwartet, p.p90[2], 1e-6)
        assertEquals(1_000.0, p.p50[0], 1e-9)
        assertEquals(1_000.0 + 2_400.0, p.invested[2], 1e-9)
    }

    // Independent recalculation with the same randomness: same draw, simple percentiles
    @Test fun fixedSeedGivesKnownPercentiles() {
        val r = DoubleArray(24) { (it - 10) * 0.004 }
        val p = PortfolioTools.projectHistorical(10_000.0, 0.0, 1, r, paths = 400, seed = 7L)!!
        val rng = PortfolioTools.Rng(7L)
        val ende = DoubleArray(400) {
            var v = 10_000.0
            repeat(12) { v *= 1.0 + r[((rng.nextLong() ushr 1) % 24L).toInt()] }
            v
        }.sortedArray()
        fun q(x: Double): Double {
            val pos = x * (ende.size - 1)
            val i = pos.toInt()
            return ende[i] + (ende[minOf(i + 1, ende.size - 1)] - ende[i]) * (pos - i)
        }
        assertEquals(q(0.10), p.p10[1], 1e-6)
        assertEquals(q(0.50), p.p50[1], 1e-6)
        assertEquals(q(0.90), p.p90[1], 1e-6)
        assertTrue(p.p10[1] <= p.p50[1] && p.p50[1] <= p.p90[1])
        val wieder = PortfolioTools.projectHistorical(10_000.0, 0.0, 1, r, paths = 400, seed = 7L)!!
        assertEquals(p.p50[1], wieder.p50[1], 0.0)
        val anders = PortfolioTools.projectHistorical(10_000.0, 0.0, 1, r, paths = 400, seed = 8L)!!
        assertTrue(anders.p10[1] != p.p10[1] || anders.p90[1] != p.p90[1])
    }

    @Test fun targetAndInflationAsInProject() {
        val r = DoubleArray(30) { 0.01 }
        val real = PortfolioTools.projectHistorical(1_000.0, 0.0, 1, r, inflationPct = 12.0, target = 1_100.0, seed = 3L)!!
        val nominal = 1_000.0 * 1.01.pow(12)
        val erwartet = nominal / 1.12
        assertEquals(erwartet, real.p50[1], 1e-6)
        assertEquals(0.0, real.targetProbability, 0.0)
        val ziel = PortfolioTools.projectHistorical(1_000.0, 0.0, 1, r, target = 1_100.0, seed = 3L)!!
        assertEquals(1.0, ziel.targetProbability, 0.0)
        assertNotNull(ziel.targetYears)
    }

    @Test fun noDrawBelow24Months() {
        assertNull(PortfolioTools.projectHistorical(1_000.0, 0.0, 5, DoubleArray(23) { 0.01 }))
        assertNotNull(PortfolioTools.projectHistorical(1_000.0, 0.0, 5, DoubleArray(24) { 0.01 }))
        // Invalid months do not count
        assertNull(PortfolioTools.projectHistorical(1_000.0, 0.0, 5, DoubleArray(24) { if (it < 2) -1.5 else 0.01 }))
    }

    // Daily prices over n months with a steady rise
    private fun pricesOf(ab: Int, monate: Int): List<Pair<Long, Double>> {
        val aus = ArrayList<Pair<Long, Double>>()
        var wert = 100.0
        for (k in 0 until monate) {
            val j = ab + (k / 12)
            val m = k % 12 + 1
            for (d in listOf(1, 10, 20, PortfolioBacktest.monthLength(j, m))) {
                aus += ms(j, m, d) to wert
                wert *= 1.002
            }
        }
        return aus
    }

    @Test fun historyFromPricesChecksLength() {
        val kurz = historyFromPrices(listOf(pricesOf(2022, 20)), listOf(100.0))
        assertTrue(kurz is EigeneHistorie.Kurz)
        val genug = historyFromPrices(listOf(pricesOf(2022, 30), pricesOf(2022, 28)), listOf(60.0, 40.0))
        assertTrue(genug is EigeneHistorie.Da)
        val da = genug as EigeneHistorie.Da
        assertTrue(da.monate >= 24)
        assertTrue(da.renditeProzent > 0.0)
        assertTrue(da.von < da.bis)
    }
}
