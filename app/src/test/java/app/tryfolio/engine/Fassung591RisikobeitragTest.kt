package app.tryfolio.engine

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.exp
import kotlin.math.sqrt

// Version 5.91: risk contribution per position and proposal with equal risk share.
class Fassung591RisikobeitragTest {
    private val tag = 86_400_000L

    // Price series from log returns, one price per week (since 5.94 the risk contribution uses weeks), start 100.
    private fun seriesOf(renditen: List<Double>): List<Candle> {
        var p = 100.0
        val aus = arrayListOf(Candle(7 * tag, p, p, p, p))
        renditen.forEachIndexed { i, r -> p *= exp(r); aus += Candle((i + 2) * 7 * tag, p, p, p, p) }
        return aus
    }

    @Test fun twoUncorrelatedStocks() {
        // Patterns with mean 0 that cancel out over four days each: covariance exactly 0, volatility 1 % and 2 %
        val a = List(200) { if (it % 2 == 0) 0.01 else -0.01 }
        val b = List(200) { if (it % 4 < 2) 0.02 else -0.02 }
        val e = Risikobeitrag.calculate(listOf(5_000.0, 5_000.0), listOf(seriesOf(a), seriesOf(b)), 0L)
        assertNotNull(e)
        // Equal weights: variance contributions 0.5² · 1² to 0.5² · 2², so 20 % to 80 %
        assertEquals(0.5, e!!.gewichte[0], 1e-12)
        assertEquals(0.2, e.risiko[0], 1e-9)
        assertEquals(0.8, e.risiko[1], 1e-9)
        assertEquals(1.0, e.risiko.sum(), 1e-12)
        // Equal risk share: weights inverse to volatility, 2/3 to 1/3
        assertEquals(2.0 / 3.0, e.paritaet!![0], 1e-6)
        assertEquals(1.0 / 3.0, e.paritaet[1], 1e-6)
        // Portfolio volatility per year: root of (0.25 · 1 + 0.25 · 4) · weekly variance · 52
        val wochenVar = 0.0001 * 200 / 199
        assertEquals(sqrt(1.25 * wochenVar * 52), e.schwankung, 1e-9)
        assertEquals(1, Risikobeitrag.isNotable(e))
    }

    @Test fun sharesAndParityWithMatrix() {
        // Small share, large volatility: 10 % weight with 80 % volatility next to 90 % with 15 %
        val cov = arrayOf(doubleArrayOf(0.64, 0.0), doubleArrayOf(0.0, 0.0225))
        val w = doubleArrayOf(0.1, 0.9)
        val a = Risikobeitrag.sharesOf(w, cov)!!
        val v1 = 0.01 * 0.64
        val v2 = 0.81 * 0.0225
        assertEquals(v1 / (v1 + v2), a[0], 1e-12)
        // Correlated securities: contributions still add up to 1, parity gives equal shares
        val k = arrayOf(doubleArrayOf(0.04, 0.012, 0.0), doubleArrayOf(0.012, 0.09, 0.02), doubleArrayOf(0.0, 0.02, 0.16))
        val p = Risikobeitrag.riskParity(k)!!
        assertEquals(1.0, p.sum(), 1e-12)
        val rp = Risikobeitrag.sharesOf(p, k)!!
        rp.forEach { assertEquals(1.0 / 3.0, it, 1e-8) }
    }

    @Test fun tooLittleData() {
        val kurz = seriesOf(List(20) { 0.01 })
        assertNull(Risikobeitrag.calculate(listOf(1.0, 1.0), listOf(kurz, kurz), 0L))
        // Without volatility no parity
        assertNull(Risikobeitrag.riskParity(arrayOf(doubleArrayOf(0.0, 0.0), doubleArrayOf(0.0, 0.04))))
        // Only common days count: second series starts later
        val a = seriesOf(List(200) { if (it % 2 == 0) 0.01 else -0.01 })
        val b = a.drop(180)
        assertNull(Risikobeitrag.returnsOf(listOf(a, b), 0L))
    }
}
