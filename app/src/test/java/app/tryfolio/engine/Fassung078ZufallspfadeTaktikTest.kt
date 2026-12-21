package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.StrategieLabor.Art
import app.tryfolio.engine.StrategieLabor.Kosten
import app.tryfolio.engine.StrategieLabor.Regel
import app.tryfolio.engine.Zufallspfade.Verfahren
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

// Version 0.78: random paths and start windows with signal security and alternative security (tactics).
class Fassung078ZufallspfadeTaktikTest {

    private val tagMs = 86_400_000L

    // i-th weekday from Monday, 3 January 2000
    private fun timeOf(i: Int): Long = (10_959L + (i / 5) * 7L + i % 5) * tagMs

    private fun seriesOf(seed: Long, n: Int, drift: Double, vola: Double): List<Candle> {
        val rng = PortfolioTools.Rng(seed)
        var c = 100.0
        val aus = ArrayList<Candle>()
        aus += Candle(timeOf(0), c, c * 1.01, c * 0.99, c)
        for (i in 1..n) {
            val o = c * (1.0 + 0.001 * ((i % 7) - 3))
            c *= exp(drift + vola * rng.gaussian())
            aus += Candle(timeOf(i), o, max(o, c) * 1.004, min(o, c) * 0.996, c)
        }
        return aus
    }

    private val sma = Regel(Art.SMA, 50)
    private val ohneKosten = Kosten(0.0, 0.0)

    // The previous path construction (before the split into draw and path), as a comparison for bit-identical results.
    private fun legacyPath(b: Zufallspfade.Bausteine, verfahren: Verfahren, rng: PortfolioTools.Rng, block: Int): List<Candle> {
        val m = b.tage
        val aus = ArrayList<Candle>(b.bis)
        for (i in 0 until b.start) aus.add(b.kerzen[i])
        var vor = b.kerzen[b.start - 1].close
        val wechsel = 1.0 / max(block, 1)
        var quelle = 0
        var gedreht = verfahren == Verfahren.UMKEHR && rng.nextDouble() < 0.5
        for (j in 0 until m) {
            when (verfahren) {
                Verfahren.EINFACH -> quelle = (rng.nextDouble() * m).toInt().coerceIn(0, m - 1)
                Verfahren.BLOCK -> quelle = if (j == 0 || rng.nextDouble() < wechsel) (rng.nextDouble() * m).toInt().coerceIn(0, m - 1) else (quelle + 1) % m
                Verfahren.UMKEHR -> {
                    quelle = j
                    if (j > 0 && rng.nextDouble() < wechsel) gedreht = !gedreht
                }
            }
            val c: Double
            val o: Double
            val h: Double
            val l: Double
            if (gedreht) {
                c = 1.0 / b.schluss[quelle]; o = 1.0 / b.eroeffnung[quelle]; h = 1.0 / b.tief[quelle]; l = 1.0 / b.hoch[quelle]
            } else {
                c = b.schluss[quelle]; o = b.eroeffnung[quelle]; h = b.hoch[quelle]; l = b.tief[quelle]
            }
            val echt = b.kerzen[b.start + j]
            aus.add(Candle(echt.t, vor * o, vor * h, vor * l, vor * c, echt.volume))
            vor *= c
        }
        return aus
    }

    private fun isSameAs(a: Zufallspfade.Ergebnis, b: Zufallspfade.Ergebnis) {
        assertEquals(a.regelRendite, b.regelRendite, 0.0)
        assertEquals(a.haltenRueckgang, b.haltenRueckgang, 0.0)
        assertEquals(a.verfahren.size, b.verfahren.size)
        a.verfahren.zip(b.verfahren).forEach { (x, y) ->
            assertArrayEquals(x.rendite, y.rendite, 0.0)
            assertArrayEquals(x.rueckgang, y.rueckgang, 0.0)
            assertEquals(x.mindestens, y.mindestens, 0.0)
            assertEquals(x.schlaegtRendite, y.schlaegtRendite, 0.0)
        }
    }

    // (a) Without tactics bit-identical to the previous method
    @Test fun bitIdenticalWithoutTactic() {
        val k = seriesOf(1L, 900, 0.0003, 0.012)
        val b = Zufallspfade.Bausteine(k, 300, k.size)
        for (v in Verfahren.entries) {
            val a = Zufallspfade.pathFor(b, v, PortfolioTools.Rng(11L), 20)
            val c = legacyPath(b, v, PortfolioTools.Rng(11L), 20)
            assertEquals(c, a)
        }
        // Draw and path consume the random stream like the old construction: two paths in a row stay equal
        for (v in Verfahren.entries) {
            val r1 = PortfolioTools.Rng(5L)
            val r2 = PortfolioTools.Rng(5L)
            val a1 = Zufallspfade.pathFor(b, v, r1, 20)
            val a2 = Zufallspfade.pathFor(b, v, r1, 20)
            assertEquals(legacyPath(b, v, r2, 20), a1)
            assertEquals(legacyPath(b, v, r2, 20), a2)
        }
        // A tactic without signal and alternative is none
        val ohne = Zufallspfade.calculateIt(k, 300, ohneKosten, sma, pfade = 30)
        val leer = Zufallspfade.calculateIt(k, 300, ohneKosten, sma, pfade = 30, taktik = Taktik.Reihen(k, null, null))
        assertNotNull(ohne)
        isSameAs(ohne!!, leer!!)
    }

    // (b) With a signal security all series draw the same days
    @Test fun signalStockUsesSameIndices() {
        val handel = seriesOf(2L, 900, 0.0003, 0.012)
        val signal = seriesOf(3L, 900, 0.0002, 0.015)
        val ausweich = seriesOf(4L, 900, 0.0001, 0.003)
        val t = Taktik.seriesList(handel, signal, ausweich)
        val n = t.handel.size
        val start = 300
        val bh = Zufallspfade.Bausteine(t.handel, start, n)
        val bs = Zufallspfade.Bausteine(t.signal!!, start, n)
        val ba = Zufallspfade.Bausteine(t.ausweich!!, start, n)
        for (v in Verfahren.entries) {
            val z = Zufallspfade.drawPathStep(bh.tage, v, PortfolioTools.Rng(9L), 20)
            val ph = Zufallspfade.pathFor(bh, z)
            val ps = Zufallspfade.pathFor(bs, z)
            val pa = Zufallspfade.pathFor(ba, z)
            assertEquals(n, ps.size)
            assertEquals(n, pa.size)
            for (j in 0 until bh.tage) {
                val i = start + j
                val q = z.quelle[j]
                val sg = z.gedreht[j]
                // Every day of the three paths comes from the same building block and is flipped the same way
                fun factorOf(p: List<Candle>) = p[i].close / p[i - 1].close
                val fh = if (sg) 1.0 / bh.schluss[q] else bh.schluss[q]
                val fs = if (sg) 1.0 / bs.schluss[q] else bs.schluss[q]
                val fa = if (sg) 1.0 / ba.schluss[q] else ba.schluss[q]
                assertEquals(fh, factorOf(ph), 1e-9)
                assertEquals(fs, factorOf(ps), 1e-9)
                assertEquals(fa, factorOf(pa), 1e-9)
            }
            // The times remain the real ones
            assertEquals(t.handel.map { it.t }, ps.map { it.t })
        }
        // Full calculation: if the signal is the traded security itself, the same comes out as without tactics
        val k = t.handel
        val ohne = Zufallspfade.calculateIt(k, start, ohneKosten, sma, pfade = 30)
        val selbst = Zufallspfade.calculateIt(k, start, ohneKosten, sma, pfade = 30, taktik = Taktik.Reihen(k, k, null))
        isSameAs(ohne!!, selbst!!)
        // A different signal changes the result
        val mitSignal = Zufallspfade.calculateIt(k, start, ohneKosten, sma, pfade = 30, taktik = t)
        assertNotNull(mitSignal)
        assertTrue(mitSignal!!.verfahren.zip(ohne.verfahren).any { (x, y) -> !x.rendite.contentEquals(y.rendite) })
    }

    // (c) Start window with tactics computes like the main calculation
    @Test fun startWindowWithTacticLikeMainCalculation() {
        val handel = seriesOf(6L, 3300, 0.0004, 0.011)
        val signal = seriesOf(7L, 3300, 0.0002, 0.014)
        val ausweich = seriesOf(8L, 3300, 0.0001, 0.002)
        val t = Taktik.seriesList(handel, signal, ausweich)
        val k = t.handel
        val n = k.size
        val d = t.daten(n)
        val ziel = StrategieLabor.targetOf(d, sma)
        // Expected return per start after the same layout, computed with the main calculation
        val monate = SparplanRegel.monthsOf(k)
        val ms = (10 * 365.25 * 86_400_000.0).toLong()
        val erwartet = ArrayList<Double>()
        var ende = 0
        for (von in StrategieLabor.EINSCHWINGEN until n) {
            if (monate[von] == monate[von - 1]) continue
            val bisZeit = k[von].t + ms
            if (bisZeit > k.last().t) break
            while (ende < n && k[ende].t < bisZeit) ende++
            val bis = min(ende + 1, n)
            erwartet += StrategieLabor.simulate(d, ziel, von, bis, ohneKosten, leicht = true)?.renditeJahr ?: continue
        }
        assertTrue(erwartet.size >= Startfenster.MIN_FENSTER)
        val liste = Startfenster.calculateIt(k, ohneKosten, sma, dauern = listOf(10), taktik = t)
        val z = liste.single()
        assertEquals(erwartet.size, z.fenster)
        val s = Startfenster.spreadOf(erwartet)
        assertEquals(s.min, z.regelRendite.min, 1e-12)
        assertEquals(s.median, z.regelRendite.median, 1e-12)
        assertEquals(s.max, z.regelRendite.max, 1e-12)
        // Without tactics something else comes out, so the tactics take effect
        val ohne = Startfenster.calculateIt(k, ohneKosten, sma, dauern = listOf(10)).single()
        assertTrue(abs(ohne.regelRendite.median - z.regelRendite.median) > 1e-9)
        // Savings plan with tactics computes (the alternative security counts as cash) and yields windows
        val sp = Startfenster.calculateIt(k, ohneKosten, sma, sparplan = true, dauern = listOf(10), taktik = t)
        assertEquals(1, sp.size)
        assertTrue(sp.single().regelRendite.median.isFinite())
    }

    // Savings plan (main view): signal from the signal security
    @Test fun savingsPlanWithSignalStock() {
        val handel = seriesOf(12L, 1500, 0.0004, 0.011)
        val signal = seriesOf(13L, 1500, 0.0002, 0.014)
        val ausweich = seriesOf(14L, 1500, 0.0001, 0.002)
        val t = Taktik.seriesList(handel, signal, ausweich)
        val k = t.handel
        val ohne = SparplanRegel.compareWith(k, 250, ohneKosten, sma)
        val selbst = SparplanRegel.compareWith(k, 250, ohneKosten, sma, taktik = Taktik.Reihen(k, k, null))
        assertNotNull(ohne)
        assertNotNull(selbst)
        assertEquals(ohne!!.first.endwert, selbst!!.first.endwert, 0.0)
        assertEquals(ohne.first.kaeufe, selbst.first.kaeufe)
        assertEquals(ohne.second.endwert, selbst.second.endwert, 0.0)
        val mit = SparplanRegel.compareWith(k, 250, ohneKosten, sma, taktik = t)
        assertNotNull(mit)
        assertTrue(abs(mit!!.first.endwert - ohne.first.endwert) > 1e-6)
        // Stubborn saving has no signal and stays the same
        assertEquals(ohne.second.endwert, mit.second.endwert, 0.0)
    }
}
