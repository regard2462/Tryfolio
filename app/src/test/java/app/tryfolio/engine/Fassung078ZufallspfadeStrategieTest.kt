package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.StrategieLabor.Art
import app.tryfolio.engine.StrategieLabor.Kosten
import app.tryfolio.engine.StrategieLabor.Regel
import app.tryfolio.engine.Zufallspfade.Verfahren
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.ZufallTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

// Version 0.78: random paths, many start times and savings plan variant in the strategy test.
class Fassung078ZufallspfadeStrategieTest {

    private val tagMs = 86_400_000L

    // i-th weekday from Monday, 3 January 2000
    private fun timeOf(i: Int): Long = (10_959L + (i / 5) * 7L + i % 5) * tagMs

    // Candles from daily factors; open, high and low depend on the day, so that every day stays recognisable.
    private fun candlesFor(faktoren: List<Double>, start: Double = 100.0): List<Candle> {
        var c = start
        val aus = ArrayList<Candle>()
        aus += Candle(timeOf(0), c, c * 1.01, c * 0.99, c)
        faktoren.forEachIndexed { i, f ->
            val o = c * (1.0 + 0.001 * ((i % 7) - 3))
            c *= f
            aus += Candle(timeOf(i + 1), o, maxOf(o, c) * 1.004, minOf(o, c) * 0.996, c)
        }
        return aus
    }

    private fun randomValue(seed: Long, n: Int, drift: Double = 0.0003, vola: Double = 0.012): List<Candle> {
        val rng = PortfolioTools.Rng(seed)
        return candlesFor(List(n) { exp(drift + vola * rng.gaussian()) })
    }

    // Trend in long sections: alternating 150 days up and 60 days down, with little noise
    private fun trend(n: Int): List<Candle> {
        val rng = PortfolioTools.Rng(5L)
        return candlesFor(List(n) { exp((if (it % 210 < 150) 0.0030 else -0.0045) + 0.004 * rng.gaussian()) })
    }

    private fun priceFactorsFixture(k: List<Candle>, von: Int): List<Double> = (von until k.size).map { k[it].close / k[it - 1].close }

    // Rounded, so that the recomputed factors of a path equal the real ones
    private fun rounded(l: List<Double>) = l.map { Math.round(it * 1e10) }

    private val sma = Regel(Art.SMA, 50)
    private val ohneKosten = Kosten(0.0, 0.0)

    // ------------------------------------------------------------ Paths

    @Test fun pathsAreReproducibleAndKeepTheStart() {
        val k = randomValue(1L, 900)
        val b = Zufallspfade.Bausteine(k, 300, k.size)
        for (v in Verfahren.entries) {
            val a = Zufallspfade.pathFor(b, v, PortfolioTools.Rng(3L), 20)
            val c = Zufallspfade.pathFor(b, v, PortfolioTools.Rng(3L), 20)
            val anders = Zufallspfade.pathFor(b, v, PortfolioTools.Rng(4L), 20)
            assertEquals(v.name, a, c)
            assertFalse(v.name, a == anders)
            assertEquals(k.size, a.size)
            assertEquals(k.subList(0, 300), a.subList(0, 300))
            assertEquals(k.map { it.t }, a.map { it.t })
            for (x in a) {
                assertTrue(x.close > 0 && x.open > 0)
                assertTrue(x.high >= maxOf(x.open, x.close) - 1e-9)
                assertTrue(x.low <= minOf(x.open, x.close) + 1e-9)
            }
        }
    }

    @Test fun simpleSamplingTakesWholeDays() {
        val k = randomValue(2L, 700)
        val b = Zufallspfade.Bausteine(k, 1, k.size)
        val p = Zufallspfade.pathFor(b, Verfahren.EINFACH, PortfolioTools.Rng(9L))
        // Every day of the path is a real day with all four prices in relation to the previous day
        val echte = (1 until k.size).map { i -> k[i - 1].close.let { v -> listOf(k[i].close / v, k[i].open / v, k[i].high / v, k[i].low / v) } }
        for (i in 1 until p.size) {
            val v = p[i - 1].close
            val tag = listOf(p[i].close / v, p[i].open / v, p[i].high / v, p[i].low / v)
            assertTrue(echte.any { e -> e.indices.all { abs(e[it] - tag[it]) < 1e-9 } })
        }
        // With replacement: not every day occurs, the order is a different one
        assertTrue(rounded(priceFactorsFixture(p, 1)).toSet().size < rounded(priceFactorsFixture(k, 1)).toSet().size)
        assertFalse(rounded(priceFactorsFixture(p, 1)) == rounded(priceFactorsFixture(k, 1)))
    }

    @Test fun blockSamplingKeepsNeighborsTogether() {
        val k = randomValue(3L, 2000)
        val b = Zufallspfade.Bausteine(k, 1, k.size)
        val echt = rounded(priceFactorsFixture(k, 1))
        val folge = HashSet<Pair<Long, Long>>()
        for (i in 1 until echt.size) folge += echt[i - 1] to echt[i]
        fun neighborsOf(p: List<Candle>): Double {
            val f = rounded(priceFactorsFixture(p, 1))
            return (1 until f.size).count { (f[it - 1] to f[it]) in folge }.toDouble() / (f.size - 1)
        }
        val kurz = neighborsOf(Zufallspfade.pathFor(b, Verfahren.BLOCK, PortfolioTools.Rng(1L), 10))
        val lang = neighborsOf(Zufallspfade.pathFor(b, Verfahren.BLOCK, PortfolioTools.Rng(1L), 120))
        val einzeln = neighborsOf(Zufallspfade.pathFor(b, Verfahren.EINFACH, PortfolioTools.Rng(1L)))
        // Mean block length 10: about 90 % of the days follow their real previous day, at 120 about 99 %
        assertTrue("kurz $kurz", kurz in 0.85..0.95)
        assertTrue("lang $lang", lang > 0.97)
        assertTrue("einzeln $einzeln", einzeln < 0.05)
    }

    @Test fun trendReversalKeepsSizeAndSequence() {
        val k = randomValue(4L, 1500, drift = 0.001)
        val b = Zufallspfade.Bausteine(k, 1, k.size)
        val p = Zufallspfade.pathFor(b, Verfahren.UMKEHR, PortfolioTools.Rng(2L))
        val echt = priceFactorsFixture(k, 1)
        val neu = priceFactorsFixture(p, 1)
        var gedreht = 0
        var wechsel = 0
        var vorher = false
        for (i in echt.indices) {
            // The absolute value of the daily log return stays, only the sign can flip
            assertEquals(abs(ln(echt[i])), abs(ln(neu[i])), 1e-9)
            val d = abs(ln(echt[i])) > 1e-9 && abs(ln(neu[i]) + ln(echt[i])) < 1e-9
            if (d) gedreht++
            if (i > 0 && d != vorher) wechsel++
            vorher = d
        }
        assertTrue(gedreht in 150..1350)
        // Sections of 60 days on average: far fewer changes than days
        assertTrue("wechsel $wechsel", wechsel in 5..80)
        // Flipped day: high and low swap and still enclose open and close
        val i = (1 until p.size).first { abs(ln(neu[it - 1]) + ln(echt[it - 1])) < 1e-9 && abs(ln(echt[it - 1])) > 1e-9 }
        assertEquals(k[i - 1].close / k[i].low, p[i].high / p[i - 1].close, 1e-9)
        assertEquals(k[i - 1].close / k[i].high, p[i].low / p[i - 1].close, 1e-9)
    }

    // ------------------------------------------------------------ Evaluation

    @Test fun evaluationCountsShares() {
        val k = randomValue(6L, 1600)
        val e = Zufallspfade.calculateIt(k, 300, Kosten(10.0), sma, pfade = 120)!!
        val d = StrategieLabor.Daten(k)
        val echt = StrategieLabor.simulate(d, StrategieLabor.targetOf(d, sma), 300, k.size, Kosten(10.0))!!
        assertEquals(echt.renditeJahr!!, e.regelRendite, 1e-12)
        assertEquals(echt.maxRueckgang, e.regelRueckgang, 1e-12)
        assertEquals(Verfahren.entries, e.verfahren.map { it.verfahren })
        for (v in e.verfahren) {
            assertEquals(120, v.pfade)
            assertEquals(120, v.rendite.size)
            assertTrue(v.rendite.toList() == v.rendite.sorted() && v.rueckgang.toList() == v.rueckgang.sorted())
            assertEquals(v.rendite.count { it >= e.regelRendite - 1e-12 } / 120.0, v.mindestens, 1e-12)
            assertEquals(v.rueckgang.count { it <= e.regelRueckgang + 1e-12 } / 120.0, v.hoechstens, 1e-12)
            assertEquals(1.0, v.mindestens + v.lageRendite, 1e-12)
            assertEquals(1.0, v.hoechstens + v.lageRueckgang, 1e-12)
            assertTrue(v.beides <= minOf(v.mindestens, v.hoechstens) + 1e-12)
            assertTrue(v.beides >= v.mindestens + v.hoechstens - 1.0 - 1e-12)
            assertTrue(v.schlaegtRendite in 0.0..1.0 && v.schlaegtRueckgang in 0.0..1.0)
        }
        // Repeatable, and periods that are too short yield nothing
        val nochmal = Zufallspfade.calculateIt(k, 300, Kosten(10.0), sma, pfade = 120)!!
        assertEquals(e.verfahren.map { it.rendite.toList() }, nochmal.verfahren.map { it.rendite.toList() })
        assertNull(Zufallspfade.calculateIt(k, k.size - 100, Kosten(10.0), sma, pfade = 10))
    }

    @Test fun buyAndHoldNeverBeatsItself() {
        val k = randomValue(7L, 900)
        val e = Zufallspfade.calculateIt(k, 1, Kosten(10.0), Regel(Art.HALTEN), pfade = 40)!!
        for (v in e.verfahren) {
            assertEquals(0.0, v.schlaegtRendite, 0.0)
            assertEquals(0.0, v.schlaegtRueckgang, 0.0)
        }
        // Trend reversal keeps the size of the moves, the return scatters around the real one
        assertTrue(e.verfahren[2].rendite.first() < e.regelRendite)
    }

    @Test fun trendRuleLosesWithoutTimeOrder() {
        // Long trends: the average beats holding in the real history. Individually drawn days have no
        // trend any more, there the rule is rarely ahead after costs; in long blocks it remains.
        val k = trend(2400)
        val e = Zufallspfade.calculateIt(k, 260, Kosten(10.0), sma, pfade = 200)!!
        assertTrue(e.regelRendite > e.haltenRendite)
        val einfach = e.verfahren[0]
        val block = e.verfahren[1]
        assertTrue("einfach ${einfach.schlaegtRendite}", einfach.schlaegtRendite < 0.3)
        assertTrue("block ${block.schlaegtRendite} einfach ${einfach.schlaegtRendite}", block.schlaegtRendite > einfach.schlaegtRendite + 0.2)
        val kern = Zufallspfade.coreReturn(e)
        assertTrue(kern.echtVorn)
        assertTrue(Verfahren.EINFACH in kern.faellt)
        assertEquals(Verfahren.entries.toSet(), (kern.haelt + kern.faellt).toSet())
    }

    @Test fun headlinePerFactor() {
        fun a(v: Verfahren, r: Double, d: Double) = Zufallspfade.Auswertung(v, 10, DoubleArray(10), DoubleArray(10), 0.0, 0.0, 0.0, 0.0, 0.0, r, d)
        val e = Zufallspfade.Ergebnis(0.08, 0.20, 0.06, 0.45, listOf(a(Verfahren.EINFACH, 0.5, 0.9), a(Verfahren.BLOCK, 0.7, 0.95), a(Verfahren.UMKEHR, 0.49, 0.8)))
        val r = Zufallspfade.coreReturn(e)
        assertTrue(r.echtVorn)
        assertEquals(listOf(Verfahren.EINFACH, Verfahren.BLOCK), r.haelt)
        assertEquals(listOf(Verfahren.UMKEHR), r.faellt)
        val d = Zufallspfade.coreDrawdown(e)
        assertTrue(d.echtVorn)
        assertTrue(d.faellt.isEmpty())
        val schwach = Zufallspfade.Ergebnis(0.04, 0.50, 0.06, 0.45, e.verfahren)
        assertFalse(Zufallspfade.coreReturn(schwach).echtVorn)
        assertFalse(Zufallspfade.coreDrawdown(schwach).echtVorn)
    }

    @Test fun quantileAndPathCount() {
        val s = doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0)
        assertEquals(1.0, Zufallspfade.quantileOfSorted(s, 0.0), 1e-12)
        assertEquals(3.0, Zufallspfade.quantileOfSorted(s, 0.5), 1e-12)
        assertEquals(4.5, Zufallspfade.quantileOfSorted(s, 0.875), 1e-12)
        assertEquals(5.0, Zufallspfade.quantileOfSorted(s, 1.0), 1e-12)
        assertEquals(1000, Zufallspfade.pathCount(252))
        assertEquals(240, Zufallspfade.pathCount(2500))
        assertEquals(200, Zufallspfade.pathCount(12_000))
    }

    @Test fun computeTimeStaysSmall() {
        // Rough measurement for the number of paths: ten and forty years of daily prices, all three methods
        for (n in listOf(2520, 10_080)) {
            val k = randomValue(8L, n)
            val t = System.nanoTime()
            assertNotNull(Zufallspfade.calculateIt(k, 1, Kosten(10.0), Regel(Art.KREUZ, 50, 200)))
            val ms = (System.nanoTime() - t) / 1_000_000
            println("Zufallspfade $n Tage, ${Zufallspfade.pathCount(n)} Pfade je Verfahren: $ms ms")
            assertTrue("$ms ms", ms < 20_000)
        }
    }

    // ------------------------------------------------------------ Start times

    @Test fun startWindowPerMonth() {
        // About 12 years with steady growth
        val f = 1.0004
        val k = candlesFor(List(3130) { f })
        val liste = Startfenster.calculateIt(k, ohneKosten, sma)
        // 20 years do not fit, 10 years only with starts from the first year after the warm-up
        assertEquals(listOf(3, 5, 10), liste.map { it.jahre })
        val d3 = liste[0]
        val monate = SparplanRegel.monthsOf(k)
        val starts = (250 until k.size).filter { monate[it] != monate[it - 1] && k[it].t + (3 * 365.25 * tagMs).toLong() <= k.last().t }
        assertEquals(starts.size, d3.fenster)
        assertTrue(liste[2].fenster in 12..13)
        // Holding grows equally in every window: 260.9 trading days per year
        val jahr = f.pow(5 * 365.25 / 7) - 1.0
        assertEquals(jahr, d3.haltenRendite.median, 0.002)
        assertEquals(d3.haltenRendite.min, d3.haltenRendite.max, 0.004)
        assertEquals(0.0, d3.haltenRueckgang.max, 0.005)
        // The price is always above the average: the rule is invested from the first day and never ahead
        assertEquals(0, d3.vorn)
        assertEquals(d3.haltenRendite.median, d3.regelRendite.median, 1e-9)
        // Buy and hold against itself
        assertEquals(0, Startfenster.calculateIt(k, ohneKosten, Regel(Art.HALTEN))[0].vorn)
        // Series too short: no holding period
        assertTrue(Startfenster.calculateIt(k.take(700), ohneKosten, sma).isEmpty())
    }

    @Test fun startWindowCountsLead() {
        val k = trend(3200)
        val liste = Startfenster.calculateIt(k, Kosten(10.0), sma)
        val d = liste.first { it.jahre == 3 }
        assertTrue(d.fenster >= 12)
        // Long trends with deep setbacks: the rule is mostly ahead and falls less far
        assertTrue("vorn ${d.vorn} von ${d.fenster}", d.vorn > d.fenster / 2)
        assertTrue(d.regelRueckgang.median < d.haltenRueckgang.median)
        assertTrue(d.regelRendite.min <= d.regelRendite.q1 && d.regelRendite.q1 <= d.regelRendite.median)
        assertTrue(d.regelRendite.median <= d.regelRendite.q3 && d.regelRendite.q3 <= d.regelRendite.max)
        // With a savings plan: same windows, return money-weighted
        val sp = Startfenster.calculateIt(k, Kosten(10.0), sma, sparplan = true).first { it.jahre == 3 }
        assertEquals(d.fenster, sp.fenster)
        assertTrue(sp.haltenRendite.median.isFinite() && sp.regelRendite.median.isFinite())
    }

    // ------------------------------------------------------------ Savings plan

    @Test fun rigidSavingBuysEveryInstallment() {
        val f = 1.0003
        val k = candlesFor(List(1300) { f })
        val d = StrategieLabor.Daten(k)
        val immer = BooleanArray(k.size) { true }
        val e = SparplanRegel.simulate(d, immer, 0, k.size, ohneKosten, rate = 100.0)!!
        val monate = SparplanRegel.monthsOf(k)
        val kauftage = k.indices.filter { it == 0 || monate[it] != monate[it - 1] }
        assertEquals(kauftage.size, e.kaeufe)
        assertEquals(0, e.verkaeufe)
        assertEquals(100.0 * kauftage.size, e.eingezahlt, 1e-9)
        assertEquals(kauftage.sumOf { 100.0 / k[it].open } * k.last().close, e.endwert, 1e-6)
        assertEquals(1.0, e.imMarkt, 1e-12)
        assertEquals(k.size, e.verlauf.size)
        assertEquals(e.eingezahlt, e.einzahlungen.last(), 1e-9)
        // Steady growth: the internal rate of return is the annual return of the price, without drawdown
        assertEquals(f.pow(5 * 365.25 / 7) - 1.0, e.zins!!, 0.003)
        assertEquals(0.0, e.maxRueckgang, 0.005)
        // With a fee less remains
        val mit = SparplanRegel.simulate(d, immer, 0, k.size, Kosten(0.0, 1.0), rate = 100.0)!!
        assertEquals(kauftage.sumOf { 99.0 / k[it].open } * k.last().close, mit.endwert, 1e-6)
    }

    @Test fun signalOffCollectsCash() {
        // Price stays at 100. Signal off until day 99, on from day 100, off again from day 200
        val k = candlesFor(List(300) { 1.0 }).map { it.copy(open = 100.0, high = 100.0, low = 100.0) }
        val d = StrategieLabor.Daten(k)
        val ziel = BooleanArray(k.size) { it in 100..199 }
        val monate = SparplanRegel.monthsOf(k)
        fun installments(bis: Int) = (0..bis).count { it == 0 || monate[it] != monate[it - 1] }
        val e = SparplanRegel.simulate(d, ziel, 0, k.size, Kosten(0.0, 1.0), rate = 100.0)!!
        // First purchase on day 101 with all instalments accumulated by then in one order
        val bisEinstieg = installments(101)
        val imSignal = installments(200) - bisEinstieg
        assertEquals(1 + imSignal, e.kaeufe)
        assertEquals(1, e.verkaeufe)
        // 1 euro per order, otherwise nothing is lost
        assertEquals(e.eingezahlt - e.kaeufe - e.verkaeufe, e.endwert, 1e-6)
        assertEquals(100.0 * installments(k.size - 1), e.eingezahlt, 1e-9)
        assertEquals(100.0 / k.size, e.imMarkt, 1e-12)
        // Until the entry everything is held as cash
        assertEquals(100.0 * installments(100), e.verlauf[100], 1e-9)
        // Deposits are not a gain: the adjusted performance falls only by the fees
        assertTrue(e.maxRueckgang < 0.02)
        // Light calculation: same numbers without history
        val leicht = SparplanRegel.simulate(d, ziel, 0, k.size, Kosten(0.0, 1.0), rate = 100.0, leicht = true)!!
        assertEquals(e.endwert, leicht.endwert, 1e-9)
        assertTrue(leicht.verlauf.isEmpty())
    }

    @Test fun savingsPlanAgainstRigidSaving() {
        val k = trend(2400)
        val (r, s) = SparplanRegel.compareWith(k, 260, Kosten(10.0), sma)!!
        assertEquals(s.eingezahlt, r.eingezahlt, 1e-9)
        assertTrue(r.verkaeufe > 0 && r.imMarkt < 1.0)
        assertEquals(0, s.verkaeufe)
        assertTrue(r.maxRueckgang < s.maxRueckgang)
        assertNotNull(r.zins)
        // Buy and hold as a rule is stubborn saving
        val (h, s2) = SparplanRegel.compareWith(k, 260, Kosten(10.0), Regel(Art.HALTEN))!!
        assertEquals(s2.endwert, h.endwert, 1e-9)
        assertNull(SparplanRegel.compareWith(k, k.size - 5, Kosten(10.0), sma))
    }

    // ------------------------------------------------------------ Texts

    @Test fun textsInBothLanguages() {
        assertEquals(ZufallTexte.keyOf(true), ZufallTexte.keyOf(false))
        for (k in ZufallTexte.keyOf(true)) for (s in listOf(De, En)) {
            val t = s.st(k, listOf("1", "2"))
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains("—") || t.contains("–") || t.contains("…") || t.contains("{"))
        }
        for (v in Verfahren.entries) for (s in listOf(De, En)) {
            assertTrue(s.st("zp." + v.name).isNotBlank())
            assertTrue(s.st("zp.ohne." + v.name).isNotBlank())
        }
        assertEquals("Regel lag in 7 von 12 Startzeitpunkten vorn", De.st("sf.kern", listOf("7", "12")))
        assertEquals("Der Renditevorsprung verschwindet ohne Trend", De.st("zp.r.teils", listOf(De.st("zp.ohne.UMKEHR"))))
        // The old keys and unknown ones stay as before
        assertEquals("Stopp bei 2× Tagesspanne", De.st("atr.stopp", listOf("2")))
        assertEquals("", De.st("gibt.es.nicht"))
    }
}
