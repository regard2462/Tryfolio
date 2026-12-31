package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.StrategieLabor.Kosten
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

// Version 0.78: probability of overfitting, minimum track record length and SPA test in the strategy test, on small
// examples that can be checked.
class Fassung078UeberanpassungTest {

    // ------------------------------------------------------------ PBO

    private fun bw(r: DoubleArray, s: Int) = Ueberanpassung.blockValues(r, s)

    @Test fun pboTwoVariantsByHand() {
        // Variant a wins in the first section and loses in the second, b the other way round: every selection flips
        val a = doubleArrayOf(0.01, 0.02, 0.01, 0.02, -0.01, -0.02, -0.01, -0.02)
        val b = doubleArrayOf(0.0, 0.001, 0.0, 0.001, 0.01, 0.02, 0.01, 0.02)
        val p = Ueberanpassung.pbo(listOf(bw(a, 2), bw(b, 2)))!!
        assertEquals(2, p.kombinationen)
        assertEquals(2, p.varianten)
        assertEquals(1.0, p.wahrscheinlichkeit, 0.0)
        // Rank 1 of 2: w = 1/3, logit ln(1/2)
        for (l in p.logits) assertEquals(-ln(2.0), l, 1e-12)
        // One variant is better in both sections: no overfitting, rank 2 of 2, logit ln 2
        val gut = doubleArrayOf(0.01, 0.02, 0.01, 0.02, 0.01, 0.02, 0.01, 0.02)
        val schwach = doubleArrayOf(0.0, 0.001, 0.0, 0.001, 0.0, 0.001, 0.0, 0.001)
        val q = Ueberanpassung.pbo(listOf(schwach, gut).map { bw(it, 2) })!!
        assertEquals(0.0, q.wahrscheinlichkeit, 0.0)
        for (l in q.logits) assertEquals(ln(2.0), l, 1e-12)
    }

    @Test fun blockValuesAndCombinations() {
        val r = doubleArrayOf(0.01, 0.02, 0.01, 0.02, 0.03, 0.0, 0.03)
        val w = bw(r, 2)
        // Bounds at 7 / 2 = 3
        assertEquals(listOf(3, 4), w.anzahl.toList())
        assertEquals(0.04, w.summe[0], 1e-12)
        assertEquals(0.08, w.summe[1], 1e-12)
        assertEquals(0.0006, w.quadrate[0], 1e-12)
        // C(4, 2) = 6 combinations with four sections
        val x = DoubleArray(40) { (it % 5) * 0.001 }
        val y = DoubleArray(40) { (it % 3) * 0.001 }
        val z = DoubleArray(40) { (it % 7) * 0.001 - 0.002 }
        val p = Ueberanpassung.pbo(listOf(x, y, z).map { bw(it, 4) })!!
        assertEquals(6, p.kombinationen)
        assertEquals(6, p.logits.size)
        assertTrue(p.wahrscheinlichkeit in 0.0..1.0)
        assertEquals(p.logits.count { it <= 0.0 } / 6.0, p.wahrscheinlichkeit, 1e-12)
        // Odd number of sections, one variant or unequal sections: no result
        assertNull(Ueberanpassung.pbo(listOf(x, y).map { bw(it, 3) }))
        assertNull(Ueberanpassung.pbo(listOf(bw(x, 4))))
        assertNull(Ueberanpassung.pbo(listOf(bw(x, 4), bw(y, 2))))
    }

    @Test fun sectionCount() {
        assertEquals(12, Ueberanpassung.blockCount(1000))
        assertEquals(12, Ueberanpassung.blockCount(252))
        assertEquals(10, Ueberanpassung.blockCount(240))
        assertEquals(4, Ueberanpassung.blockCount(100))
        assertNull(Ueberanpassung.blockCount(80))
        assertEquals(Ueberanpassung.Stufe.GERING, Ueberanpassung.levelOf(0.1))
        assertEquals(Ueberanpassung.Stufe.ERHEBLICH, Ueberanpassung.levelOf(0.5))
        assertEquals(Ueberanpassung.Stufe.HOCH, Ueberanpassung.levelOf(0.51))
    }

    // ------------------------------------------------------------ Minimum track record length

    @Test fun minimumTrackLengthByFormula() {
        // Normally distributed, Sharpe 0.1 per day: 1 + (1 + 2/4 x 0.01) x (1.6449 / 0.1)^2 = 272.9
        val z = StrategieLabor.normInv(0.95)
        assertEquals(1.0 + 1.005 * (z / 0.1) * (z / 0.1), Ueberanpassung.minimumTrackLength(0.1, 0.0, 3.0)!!, 1e-9)
        assertEquals(272.91, Ueberanpassung.minimumTrackLength(0.1, 0.0, 3.0)!!, 0.01)
        // Against a threshold sr0
        assertEquals(1.0 + 1.005 * (z / 0.05) * (z / 0.05), Ueberanpassung.minimumTrackLength(0.1, 0.0, 3.0, sr0 = 0.05)!!, 1e-9)
        // Left skew and fat tails lengthen it
        assertTrue(Ueberanpassung.minimumTrackLength(0.1, -1.0, 3.0)!! > Ueberanpassung.minimumTrackLength(0.1, 0.0, 3.0)!!)
        assertTrue(Ueberanpassung.minimumTrackLength(0.1, 0.0, 10.0)!! > Ueberanpassung.minimumTrackLength(0.1, 0.0, 3.0)!!)
        assertNull(Ueberanpassung.minimumTrackLength(0.0, 0.0, 3.0))
        assertNull(Ueberanpassung.minimumTrackLength(-0.1, 0.0, 3.0))
    }

    @Test fun trackLengthOfAResult() {
        val r = List(504) { if (it % 2 == 0) 0.002 else 0.0 }
        val sharpe = StrategieLabor.sharpe(r)
        val e = StrategieLabor.Ergebnis(
            endwert = 10_000.0, renditeJahr = 0.1, maxRueckgang = 0.0, trades = 1, treffer = 1.0, imMarkt = 1.0,
            verlauf = emptyList(), renditen = r, sharpe = sharpe, jahre = 2.0,
        )
        val l = Ueberanpassung.durationOf(e)!!
        assertEquals(2.0, l.vorhandenJahre, 0.0)
        val n = Ueberanpassung.minimumTrackLength(sharpe, StrategieLabor.skewness(r), StrategieLabor.kurtosis(r))!!
        assertEquals(n / 252.0, l.noetigJahre!!, 1e-12)
        assertEquals(sharpe * sqrt(252.0), l.sharpeJahr, 1e-12)
        // Without return no track record length
        assertNull(Ueberanpassung.durationOf(e.copy(sharpe = -0.1))!!.noetigJahre)
        assertNull(Ueberanpassung.durationOf(e.copy(renditen = r.take(10))))
    }

    // ------------------------------------------------------------ SPA

    @Test fun samplesCoverEveryDay() {
        val z = Ueberanpassung.bootstrapDraws(5000, 50, 20, 3L)
        for (b in 0 until 50) {
            assertEquals(5000, z.laenge[b].sum())
            assertTrue(z.anfang[b].all { it in 0 until 5000 })
        }
        val mittel = z.laenge.flatMap { it.toList() }.average()
        assertTrue("mittel $mittel", mittel in 17.0..22.0)
        assertTrue(z.anfang[7].contentEquals(Ueberanpassung.bootstrapDraws(5000, 50, 20, 3L).anfang[7]))
        // Mean length 1: every day individually
        assertTrue(Ueberanpassung.bootstrapDraws(100, 3, 1, 3L).laenge.all { l -> l.all { it == 1 } })
    }

    @Test fun sampleMeansAsDrawnIndividually() {
        val rng = PortfolioTools.Rng(4L)
        val d = DoubleArray(300) { rng.gaussian() }
        val z = Ueberanpassung.bootstrapDraws(300, 20, 10, 5L)
        val zeile = Ueberanpassung.spaRow(d, z)
        assertEquals(d.average(), zeile.mittel, 1e-12)
        for (b in 0 until 20) assertEquals(Ueberanpassung.drawIndices(z, b).map { d[it] }.average(), zeile.ziehung[b], 1e-12)
        // Blocks wrap around past the end
        assertTrue((0 until 20).any { b -> Ueberanpassung.drawIndices(z, b).toList().zipWithNext().any { (x, y) -> x == 299 && y == 0 } })
    }

    @Test fun spaStatisticByFormula() {
        val rng = PortfolioTools.Rng(8L)
        val n = 500
        val z = Ueberanpassung.bootstrapDraws(n, 200, 20, 2L)
        val zeilen = List(3) { k -> Ueberanpassung.spaRow(DoubleArray(n) { 0.0005 * (k - 1) + 0.01 * rng.gaussian() }, z) }
        val s = Ueberanpassung.spaTest(zeilen, n)!!
        val wn = sqrt(n.toDouble())
        var t = 0.0
        for (x in zeilen) {
            val omega = sqrt(x.ziehung.sumOf { (wn * (it - x.mittel)) * (wn * (it - x.mittel)) } / x.ziehung.size)
            t = max(t, wn * x.mittel / omega)
        }
        assertEquals(t, s.statistik, 1e-9)
        assertEquals(3, s.varianten)
        assertEquals(200, s.ziehungen)
        assertTrue(s.p in 0.0..1.0)
        // Without variance no test
        assertNull(Ueberanpassung.spaTest(listOf(Ueberanpassung.spaRow(DoubleArray(n) { 0.001 }, z)), n))
    }

    @Test fun spaDetectsRealEdge() {
        val rng = PortfolioTools.Rng(6L)
        val n = 2000
        val z = Ueberanpassung.bootstrapDraws(n, 300, 20, 9L)
        // t-value of the good variant about 9, the others clearly worse than holding
        val gut = DoubleArray(n) { 0.002 + 0.01 * rng.gaussian() }
        val schlecht = List(10) { DoubleArray(n) { -0.001 + 0.01 * rng.gaussian() } }
        val s = Ueberanpassung.spaTest((schlecht + listOf(gut)).map { Ueberanpassung.spaRow(it, z) }, n)!!
        assertTrue("statistik ${s.statistik}", s.statistik > 5.0)
        assertTrue("p ${s.p}", s.p < 0.01)
        // All variants worse than holding: statistic zero, p = 1
        val t = Ueberanpassung.spaTest(schlecht.map { Ueberanpassung.spaRow(it, z) }, n)!!
        assertEquals(0.0, t.statistik, 0.0)
        assertEquals(1.0, t.p, 0.0)
    }

    // ------------------------------------------------------------ Strategy test

    private fun randomValue(seed: Long, n: Int): List<Candle> {
        val rng = PortfolioTools.Rng(seed)
        var c = 100.0
        return List(n) { i ->
            val o = c
            c *= exp(0.0003 + 0.012 * rng.gaussian())
            Candle((10_959L + (i / 5) * 7L + i % 5) * 86_400_000L, o, maxOf(o, c) * 1.003, minOf(o, c) * 0.997, c)
        }
    }

    @Test fun checkInTheStrategyTest() {
        val k = randomValue(1L, 1600)
        val p = Ueberanpassung.verify(k, 300, Kosten(10.0), StrategieLabor.Familie.DURCHSCHNITT)!!
        val varianten = StrategieLabor.ruleVariants(StrategieLabor.Familie.DURCHSCHNITT).size
        val pbo = p.pbo!!
        assertEquals(varianten, pbo.varianten)
        assertEquals(12, pbo.bloecke)
        assertEquals(924, pbo.kombinationen)
        val spa = p.spa!!
        assertEquals(varianten, spa.varianten)
        assertEquals(Ueberanpassung.ZIEHUNGEN, spa.ziehungen)
        // Repeatable
        val nochmal = Ueberanpassung.verify(k, 300, Kosten(10.0), StrategieLabor.Familie.DURCHSCHNITT)!!
        assertEquals(pbo.wahrscheinlichkeit, nochmal.pbo!!.wahrscheinlichkeit, 0.0)
        assertEquals(spa.p, nochmal.spa!!.p, 0.0)
        assertNull(Ueberanpassung.verify(k, k.size - 50, Kosten(10.0), StrategieLabor.Familie.DURCHSCHNITT))
    }

    @Test fun computeTimeOfAllVariants() {
        val k = randomValue(2L, 10_080)
        val t = System.nanoTime()
        assertNotNull(Ueberanpassung.verify(k, 0, Kosten(10.0), StrategieLabor.Familie.ALLE))
        val ms = (System.nanoTime() - t) / 1_000_000
        println("Ueberanpassung 10080 Tage, alle Varianten: $ms ms")
        assertTrue("$ms ms", ms < 60_000)
    }

    @Test fun textsOfTheChecks() {
        for (s in listOf(De, En)) for (k in listOf("pbo.zeile", "pbo.text", "spa.ja", "spa.nein", "spa.text", "mt.satz", "mt.text", "zp.spanne.r")) assertTrue(k, s.st(k).isNotBlank())
        for (st in Ueberanpassung.Stufe.entries) for (s in listOf(De, En)) assertTrue(s.st("pbo." + st.name).isNotBlank())
        assertEquals("Für diese Sharpe-Quote bräuchte es 14,2 Jahre Daten, vorhanden sind 10,0", De.st("mt.satz", listOf("14,2", "10,0")))
        assertEquals("Die beste von 580 Varianten ist nach dem Test nicht von Zufall zu unterscheiden (p = 0,43)", De.st("spa.nein", listOf("580", "= 0,43")))
    }
}
