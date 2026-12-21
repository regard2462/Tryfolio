package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.MarketApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// 0.73: computing core of the strategy test with series recalculated by hand, significance and return series.
class Fassung073StrategieTest {

    private val tag = 86_400_000L
    private val beginn = 1_500_000_000_000L

    // Candles from closing prices; open = previous day's close, on the first day the close.
    private fun candlesFor(schluss: List<Double>, abstandTage: Int = 1): List<Candle> = schluss.mapIndexed { i, c ->
        val o = if (i == 0) c else schluss[i - 1]
        Candle(beginn + i * abstandTage * tag, o, maxOf(o, c) * 1.001, minOf(o, c) * 0.999, c)
    }

    private val ohneKosten = StrategieLabor.Kosten(0.0, 0.0)

    private fun simulateRule(k: List<Candle>, ziel: BooleanArray, kosten: StrategieLabor.Kosten = ohneKosten, von: Int = 0, bis: Int = k.size) =
        StrategieLabor.simulate(StrategieLabor.Daten(k), ziel, von, bis, kosten)

    // Five days: signal after day 1 (buy) and after day 3 (sell), trade each at the open of the following day.
    private val handKurse = listOf(100.0, 110.0, 99.0, 108.9, 108.9)
    private val handZiel = booleanArrayOf(false, true, true, false, false)

    @Test fun handCalculationWithoutCosts() {
        val e = simulateRule(candlesFor(handKurse), handZiel)!!
        // Buy at the open of day 2 (110), sale at the open of day 4 (108.9): 10000 / 110 * 108.9
        assertEquals(9_900.0, e.endwert, 1e-9)
        assertEquals(1, e.trades)
        assertEquals(0.0, e.treffer!!, 0.0)
        // Days 2 and 3 in the market, of five
        assertEquals(0.4, e.imMarkt, 1e-12)
        // Values 10000, 10000, 9000, 9900, 9900: largest drawdown 10 %
        assertEquals(0.1, e.maxRueckgang, 1e-12)
        assertEquals(listOf(10_000.0, 10_000.0, 9_000.0, 9_900.0, 9_900.0), e.verlauf.map { it.second })
    }

    @Test fun handCalculationWithFee() {
        // 10 per order: bought with 9990, sold 9990 / 110 * 108.9 = 9890.1, of which 10 fee
        val e = simulateRule(candlesFor(handKurse), handZiel, StrategieLabor.Kosten(0.0, 10.0))!!
        assertEquals(9_880.1, e.endwert, 1e-9)
    }

    @Test fun handCalculationWithSpread() {
        // 200 basis points spread: buy at 110 times 1.01, sale at 108.9 times 0.99
        val e = simulateRule(candlesFor(handKurse), handZiel, StrategieLabor.Kosten(200.0, 0.0))!!
        assertEquals(10_000.0 / (110.0 * 1.01) * 108.9 * 0.99, e.endwert, 1e-9)
    }

    @Test fun closeSignalIsTradedNextDayAtEarliest() {
        // Signal after day 1; on day 1 itself nothing is bought yet
        val e = simulateRule(candlesFor(handKurse), handZiel)!!
        assertEquals(10_000.0, e.verlauf[1].second, 1e-9)
        // If the price jumps from day 1 to day 2, the open of day 2 applies to the buy, not the close of day 1
        val k = candlesFor(listOf(100.0, 100.0, 100.0, 100.0)).toMutableList()
        k[2] = k[2].copy(open = 150.0, close = 150.0)
        k[3] = k[3].copy(open = 150.0, close = 150.0)
        val e2 = simulateRule(k, booleanArrayOf(false, true, true, true))!!
        // bought at 150 (open of day 2), not at 100: no profit
        assertEquals(10_000.0, e2.endwert, 1e-9)
    }

    @Test fun fallingSeries() {
        val schluss = (0 until 60).map { 100.0 * 0.99.pow(it) }
        val k = candlesFor(schluss)
        val e = simulateRule(k, BooleanArray(60) { true })!!
        // Holding from day 0 at the open 100
        assertEquals(StrategieLabor.START * schluss.last() / 100.0, e.endwert, 1e-6)
        assertEquals(1.0 - 0.99.pow(59), e.maxRueckgang, 1e-9)
        assertTrue(e.renditeJahr == null || e.renditeJahr!! < 0)
        assertEquals(0.0, e.treffer!!, 0.0)
    }

    @Test fun risingSeries() {
        val schluss = (0 until 400).map { 100.0 * 1.001.pow(it) }
        val e = simulateRule(candlesFor(schluss), BooleanArray(400) { true })!!
        assertEquals(StrategieLabor.START * schluss.last() / 100.0, e.endwert, 1e-6)
        assertEquals(0.0, e.maxRueckgang, 1e-12)
        assertEquals(1.0, e.imMarkt, 1e-12)
        assertTrue(e.sharpe > 0)
        assertEquals(1.0, e.treffer!!, 0.0)
    }

    @Test fun sidewaysSeriesCostsOnlyFee() {
        val k = candlesFor(List(100) { 100.0 })
        val e = simulateRule(k, BooleanArray(100) { true }, StrategieLabor.Kosten(0.0, 1.0))!!
        // one order, 9999 in the market at the close
        assertEquals(9_999.0, e.endwert, 1e-9)
        val ohne = simulateRule(k, BooleanArray(100) { true })!!
        assertEquals(StrategieLabor.START, ohne.endwert, 1e-9)
        assertEquals(0.0, ohne.sharpe, 0.0)
        assertEquals(0.0, ohne.maxRueckgang, 0.0)
    }

    @Test fun jumpSeries() {
        val schluss = List(60) { 100.0 } + List(60) { 200.0 }
        val k = candlesFor(schluss)
        val halten = simulateRule(k, BooleanArray(120) { true })!!
        assertEquals(20_000.0, halten.endwert, 1e-9)
        // A rule that only gets in after the jump (signal on day 70) misses it and gains nothing
        val spaet = simulateRule(k, BooleanArray(120) { it >= 70 })!!
        assertEquals(10_000.0, spaet.endwert, 1e-9)
        // A rule that gets out before the jump (signal day 59) has nothing from the jump
        val raus = simulateRule(k, BooleanArray(120) { it < 59 })!!
        assertEquals(10_000.0, raus.endwert, 1e-9)
    }

    @Test fun veryShortSeries() {
        val k = candlesFor(listOf(100.0, 101.0, 102.0))
        assertNull(simulateRule(k, BooleanArray(3) { true }, von = 0, bis = 1))
        assertNotNull(simulateRule(k, BooleanArray(3) { true }, von = 0, bis = 2))
        assertNull(simulateRule(k, BooleanArray(3) { true }, von = -1, bis = 3))
        assertNull(simulateRule(k, BooleanArray(3) { true }, von = 0, bis = 4))
        // below a quarter year no annual return
        assertNull(simulateRule(k, BooleanArray(3) { true })!!.renditeJahr)
        assertTrue(StrategieLabor.verify(candlesFor(List(15) { 100.0 }), 0, ohneKosten).isEmpty())
    }

    @Test fun seriesWithGaps() {
        // 25 candles 30 days apart: 720 days, i.e. almost two years, not 24 trading days
        val schluss = List(25) { if (it < 12) 100.0 else 200.0 }
        val k = candlesFor(schluss, abstandTage = 30)
        val e = simulateRule(k, BooleanArray(25) { true })!!
        val jahre = 24 * 30 * 86_400_000.0 / (365.25 * 86_400_000.0)
        assertEquals(jahre, e.jahre, 1e-9)
        assertEquals(2.0.pow(1.0 / jahre) - 1.0, e.renditeJahr!!, 1e-9)
    }

    @Test fun lightCalculationEqualsFull() {
        val schluss = (0 until 300).map { 100.0 + 15.0 * kotlin.math.sin(it / 7.0) + it * 0.05 }
        val k = candlesFor(schluss)
        val d = StrategieLabor.Daten(k)
        val z = StrategieLabor.targetOf(d, StrategieLabor.Regel(StrategieLabor.Art.SMA, 20))
        val voll = StrategieLabor.simulate(d, z, 0, 300, StrategieLabor.Kosten(20.0))!!
        val leicht = StrategieLabor.simulate(d, z, 0, 300, StrategieLabor.Kosten(20.0), leicht = true)!!
        assertEquals(voll.endwert, leicht.endwert, 0.0)
        assertEquals(voll.maxRueckgang, leicht.maxRueckgang, 0.0)
        assertEquals(voll.sharpe, leicht.sharpe, 0.0)
        // the running calculation matches the formula over the list
        assertEquals(StrategieLabor.sharpe(voll.renditen), voll.sharpe, 1e-12)
    }

    // Significance

    @Test fun findingLevels() {
        assertEquals(StrategieLabor.Aussage.ZU_WENIG, StrategieLabor.statementOf(9, 10.0))
        assertEquals(StrategieLabor.Aussage.ZU_WENIG, StrategieLabor.statementOf(50, 1.9))
        assertEquals(StrategieLabor.Aussage.BEGRENZT, StrategieLabor.statementOf(10, 2.0))
        assertEquals(StrategieLabor.Aussage.BEGRENZT, StrategieLabor.statementOf(29, 20.0))
        assertEquals(StrategieLabor.Aussage.BEGRENZT, StrategieLabor.statementOf(30, 4.9))
        assertEquals(StrategieLabor.Aussage.BRAUCHBAR, StrategieLabor.statementOf(30, 5.0))
        assertEquals(StrategieLabor.Aussage.BRAUCHBAR, StrategieLabor.statementOf(200, 30.0))
    }

    @Test fun findingOfResult() {
        val k = candlesFor(handKurse)
        val e = simulateRule(k, handZiel)!!
        // one transaction in four days
        assertEquals(StrategieLabor.Aussage.ZU_WENIG, StrategieLabor.statementOf(e))
    }

    // Return series

    private fun eventOf(tagIndex: Int, betrag: Double) = MarketApi.DividendEvent(beginn + tagIndex * tag, betrag)

    @Test fun seriesStaysSameWithoutDividends() {
        val k = candlesFor(List(50) { 100.0 + it })
        assertTrue(StrategieLabor.totalReturnCandles(k, emptyList()) === k)
        val e = StrategieLabor.totalReturnCandles(k, listOf(eventOf(-5, 2.0)))
        assertEquals(k.map { it.close }, e.map { it.close })
    }

    @Test fun dividendIsReinvestedAndOnlyHoldingGetsIt() {
        val k = candlesFor(List(40) { 100.0 })
        val tr = StrategieLabor.totalReturnCandles(k, listOf(eventOf(10, 5.0)))
        // from the ex-date on 5 % more, before unchanged
        assertEquals(100.0, tr[9].close, 1e-12)
        assertEquals(105.0, tr[10].close, 1e-12)
        assertEquals(105.0, tr.last().close, 1e-12)
        assertEquals(105.0, tr[10].open, 1e-12)
        val halten = simulateRule(tr, BooleanArray(40) { true })!!
        assertEquals(10_500.0, halten.endwert, 1e-9)
        // A rule that is out of the market over the ex-date does not get it
        val draussen = simulateRule(tr, BooleanArray(40) { it < 4 || it > 15 })!!
        assertEquals(10_000.0 * 105.0 / 105.0, draussen.endwert, 1e-9)
        assertTrue(halten.endwert > draussen.endwert)
    }

    @Test fun severalDividendsCompound() {
        val k = candlesFor(List(40) { 100.0 })
        val tr = StrategieLabor.totalReturnCandles(k, listOf(eventOf(10, 5.0), eventOf(20, 5.0)))
        assertEquals(105.0, tr[15].close, 1e-12)
        assertEquals(100.0 * 1.05 * 1.05, tr[25].close, 1e-9)
    }

    @Test fun implausibleDistributionsDoNotCount() {
        val k = candlesFor(List(40) { 100.0 })
        // 80 at a price of 100 is a unit error and is discarded, 3 stays
        val tr = StrategieLabor.totalReturnCandles(k, listOf(eventOf(10, 80.0), eventOf(20, 3.0)))
        assertEquals(100.0, tr[15].close, 1e-12)
        assertEquals(103.0, tr[25].close, 1e-12)
        // Zero, negative and not finite
        val leer = StrategieLabor.totalReturnCandles(k, listOf(eventOf(10, 0.0), eventOf(11, -1.0), eventOf(12, Double.NaN)))
        assertEquals(100.0, leer.last().close, 1e-12)
    }

    @Test fun distributionAfterSeriesEndStaysOut() {
        val k = candlesFor(List(40) { 100.0 })
        val tr = StrategieLabor.totalReturnCandles(k, listOf(eventOf(100, 3.0)))
        assertEquals(100.0, tr.last().close, 1e-12)
    }

    // Parameter landscape

    private fun randomSeries(seed: Int, n: Int = 2000): List<Candle> {
        val r = kotlin.random.Random(seed)
        var p = 100.0
        return candlesFor((0 until n).map {
            val u = r.nextDouble().coerceAtLeast(1e-12)
            val v = r.nextDouble()
            p *= 1.0 + 0.012 * kotlin.math.sqrt(-2 * kotlin.math.ln(u)) * kotlin.math.cos(2 * Math.PI * v)
            p
        })
    }

    @Test fun cellCountAndBestMatch() {
        for (fam in listOf(StrategieLabor.Familie.DURCHSCHNITT, StrategieLabor.Familie.KREUZ, StrategieLabor.Familie.RSI)) {
            val l = StrategieLabor.runLottery(randomSeries(5), 0, StrategieLabor.Kosten(20.0), fam)!!
            assertEquals(fam.name, l.anzahl, l.zellen.size)
            assertEquals(StrategieLabor.ruleVariants(fam).toSet(), l.zellen.map { it.regel }.toSet())
            val z = l.zellen.first { it.regel == l.beste }
            assertEquals(l.besteLern.renditeJahr!!, z.lernJahr!!, 1e-12)
            assertEquals(l.bestePruef.renditeJahr!!, z.pruefJahr!!, 1e-12)
            // The chosen variant has the highest Sharpe ratio in the learning period, so also the best return
            // among the cells only if both coincide; at least it must be in the set
            assertTrue(l.zellen.all { it.lernJahr != null })
        }
    }

    @Test fun cellsRecomputeTestPeriod() {
        val k = randomSeries(6)
        val kosten = StrategieLabor.Kosten(20.0)
        val l = StrategieLabor.runLottery(k, 0, kosten, StrategieLabor.Familie.DURCHSCHNITT)!!
        val d = StrategieLabor.Daten(k)
        val s = StrategieLabor.trainingSplitIndex(0, k.size)
        for (z in l.zellen.take(5)) {
            val ziel = StrategieLabor.targetOf(d, z.regel)
            assertEquals(StrategieLabor.simulate(d, ziel, 0, s, kosten)!!.renditeJahr!!, z.lernJahr!!, 1e-12)
            assertEquals(StrategieLabor.simulate(d, ziel, s, k.size, kosten)!!.renditeJahr!!, z.pruefJahr!!, 1e-12)
        }
        assertEquals(l.haltenLern.renditeJahr, StrategieLabor.simulate(d, BooleanArray(k.size) { true }, 0, s, kosten)!!.renditeJahr)
    }

    @Test fun neighborsInCrossGrid() {
        val zellen = StrategieLabor.ruleVariants(StrategieLabor.Familie.KREUZ).map { StrategieLabor.Zelle(it, 0.0, 0.0) }
        fun crossings(a: Int, b: Int) = StrategieLabor.Regel(StrategieLabor.Art.KREUZ, a, b)
        assertEquals(8, StrategieLabor.neighborsOf(zellen, crossings(50, 100)).size)
        // Top left corner of the grid: only (5,30), (10,20), (10,30)
        val ecke = StrategieLabor.neighborsOf(zellen, crossings(5, 20)).map { it.regel }.toSet()
        assertEquals(setOf(crossings(5, 30), crossings(10, 20), crossings(10, 30)), ecke)
        // Edge: a = 5, b in the middle
        assertEquals(5, StrategieLabor.neighborsOf(zellen, crossings(5, 100)).size)
        // The variant itself is never its own neighbor
        assertTrue(StrategieLabor.neighborsOf(zellen, crossings(50, 100)).none { it.regel == crossings(50, 100) })
    }

    @Test fun neighborsForAverageAndRsi() {
        val sma = StrategieLabor.ruleVariants(StrategieLabor.Familie.DURCHSCHNITT).map { StrategieLabor.Zelle(it, 0.0, 0.0) }
        fun s(a: Int) = StrategieLabor.Regel(StrategieLabor.Art.SMA, a)
        assertEquals(setOf(s(45), s(55)), StrategieLabor.neighborsOf(sma, s(50)).map { it.regel }.toSet())
        assertEquals(setOf(s(10)), StrategieLabor.neighborsOf(sma, s(5)).map { it.regel }.toSet())
        assertEquals(setOf(s(245)), StrategieLabor.neighborsOf(sma, s(250)).map { it.regel }.toSet())
        val rsi = StrategieLabor.ruleVariants(StrategieLabor.Familie.RSI).map { StrategieLabor.Zelle(it, 0.0, 0.0) }
        fun r(n: Int, a: Int, b: Int) = StrategieLabor.Regel(StrategieLabor.Art.RSI, a, b, n)
        val innen = StrategieLabor.neighborsOf(rsi, r(14, 25, 75))
        assertEquals(8, innen.size)
        // same length n, never a different one
        assertTrue(innen.all { it.regel.n == 14 })
        assertEquals(3, StrategieLabor.neighborsOf(rsi, r(7, 10, 60)).size)
        // a rule without a grid has no neighbors
        assertTrue(StrategieLabor.neighborsOf(sma, StrategieLabor.Regel(StrategieLabor.Art.MACD)).isEmpty())
    }

    private fun resultWithSharpe(rendite: Double?) = StrategieLabor.Ergebnis(
        endwert = 1.0, renditeJahr = rendite, maxRueckgang = 0.0, trades = 0, treffer = null, imMarkt = 0.0,
        verlauf = emptyList(), renditen = emptyList(), sharpe = 0.0, jahre = 1.0,
    )

    @Test fun neighborLeadHandCalculation() {
        fun s(a: Int) = StrategieLabor.Regel(StrategieLabor.Art.SMA, a)
        val zellen = listOf(
            StrategieLabor.Zelle(s(45), 0.10, 0.02),
            StrategieLabor.Zelle(s(50), 0.20, 0.01),
            StrategieLabor.Zelle(s(55), 0.14, null),
        )
        val l = StrategieLabor.Lotterie(
            3, s(50), resultWithSharpe(0.2), resultWithSharpe(0.01), resultWithSharpe(0.08), resultWithSharpe(0.03), 0.5, 0.0, zellen,
        )
        val (lern, pruef) = StrategieLabor.neighborLead(l)
        // Learning: ((0.10 - 0.08) + (0.14 - 0.08)) / 2, testing: only 45 has a value, 0.02 - 0.03
        assertEquals(0.04, lern!!, 1e-12)
        assertEquals(-0.01, pruef!!, 1e-12)
        // without a holding return no statement
        val ohne = StrategieLabor.Lotterie(3, s(50), resultWithSharpe(0.2), resultWithSharpe(0.01), resultWithSharpe(null), resultWithSharpe(null), 0.5, 0.0, zellen)
        assertNull(StrategieLabor.neighborLead(ohne).first)
        assertNull(StrategieLabor.neighborLead(ohne).second)
    }

    // Random comparison

    private fun seriesWithSwitches(n: Int = 2000, seed: Int = 11): List<Candle> {
        val r = kotlin.random.Random(seed)
        var p = 100.0
        return candlesFor((0 until n).map { i ->
            val drift = if ((i / 120) % 2 == 0) 0.005 else -0.005
            val u = r.nextDouble().coerceAtLeast(1e-12)
            val v = r.nextDouble()
            p *= 1.0 + drift + 0.006 * kotlin.math.sqrt(-2 * kotlin.math.ln(u)) * kotlin.math.cos(2 * Math.PI * v)
            p
        })
    }

    private fun changeOver(ziel: BooleanArray, von: Int, bis: Int): Int {
        var n = 0
        for (i in von + 1 until bis) if (ziel[i] != ziel[i - 1]) n++
        return n
    }

    @Test fun zeroShiftYieldsRuleItself() {
        val ziel = BooleanArray(1000) { (it / 37) % 2 == 0 }
        val puffer = BooleanArray(1000)
        StrategieLabor.shiftSignals(ziel, puffer, 100, 900, 0)
        for (i in 100 until 900) assertEquals("Tag $i", ziel[i - 1], puffer[i - 1])
    }

    @Test fun shiftPreservesTimeInMarketAndTrades() {
        val r = kotlin.random.Random(4)
        val ziel = BooleanArray(1000) { (it / 53) % 2 == 0 || r.nextInt(40) == 0 }
        val puffer = BooleanArray(1000)
        val start = 100
        val bis = 900
        val imMarkt = (start - 1 until bis - 1).count { ziel[it] }
        val wechsel = changeOver(ziel, start - 1, bis - 1)
        for (v in listOf(1, 80, 399, 400, 799)) {
            StrategieLabor.shiftSignals(ziel, puffer, start, bis, v)
            assertEquals("Marktzeit bei $v", imMarkt, (start - 1 until bis - 1).count { puffer[it] })
            // At the cut at most one switch can be added or dropped
            assertTrue("Wechsel bei $v", kotlin.math.abs(changeOver(puffer, start - 1, bis - 1) - wechsel) <= 1)
        }
        // a shift by v moves the pattern by exactly v days
        StrategieLabor.shiftSignals(ziel, puffer, start, bis, 10)
        assertEquals(ziel[start - 1 + 10], puffer[start - 1])
        assertEquals(ziel[start - 1], puffer[bis - 1 - 10])
    }

    @Test fun randomComparisonIsRepeatableWithFixedSeed() {
        val k = seriesWithSwitches()
        val d = StrategieLabor.Daten(k)
        val z = StrategieLabor.targetOf(d, StrategieLabor.Regel(StrategieLabor.Art.SMA, 20))
        val kosten = StrategieLabor.Kosten(20.0)
        val a = StrategieLabor.randomComparison(d, z, 0, k.size, kosten, laeufe = 200, seed = 5L)!!
        val b = StrategieLabor.randomComparison(d, z, 0, k.size, kosten, laeufe = 200, seed = 5L)!!
        assertTrue(a.verteilung.contentEquals(b.verteilung))
        assertEquals(a.anteilBesser, b.anteilBesser, 0.0)
        val c = StrategieLabor.randomComparison(d, z, 0, k.size, kosten, laeufe = 200, seed = 6L)!!
        assertTrue(!a.verteilung.contentEquals(c.verteilung))
        // sorted ascending, number of runs is correct
        assertEquals(200, a.laeufe)
        assertEquals(200, a.verteilung.size)
        for (i in 1 until a.verteilung.size) assertTrue(a.verteilung[i] >= a.verteilung[i - 1])
    }

    @Test fun ruleBeatsRandomOnTrendChange() {
        val k = seriesWithSwitches()
        val d = StrategieLabor.Daten(k)
        val z = StrategieLabor.targetOf(d, StrategieLabor.Regel(StrategieLabor.Art.SMA, 20))
        val v = StrategieLabor.randomComparison(d, z, 0, k.size, StrategieLabor.Kosten(20.0), laeufe = 300)!!
        // The pattern fits the prices, shifted it loses the relation
        assertTrue("Anteil ${v.anteilBesser}", v.anteilBesser < 0.25)
        assertTrue(v.verteilung[v.verteilung.size / 2] < v.regelJahr)
        assertTrue(v.imMarkt > 0.2 && v.imMarkt < 0.9)
        assertTrue(v.trades > 5)
        assertNotNull(v.haltenJahr)
    }

    @Test fun randomComparisonOnConstantSeries() {
        val k = candlesFor(List(1200) { 100.0 })
        val d = StrategieLabor.Daten(k)
        val z = BooleanArray(1200) { (it / 50) % 2 == 0 }
        val v = StrategieLabor.randomComparison(d, z, 0, k.size, ohneKosten, laeufe = 100)!!
        // Everything stays at zero: no pattern is better
        assertEquals(0.0, v.regelJahr, 0.0)
        assertEquals(1.0, v.anteilBesser, 0.0)
    }

    @Test fun randomComparisonTooShortOrOutside() {
        val k = seriesWithSwitches(n = 800)
        val d = StrategieLabor.Daten(k)
        val z = BooleanArray(k.size) { true }
        assertNull(StrategieLabor.randomComparison(d, z, 400, k.size, ohneKosten))
        assertNull(StrategieLabor.randomComparison(d, z, 0, k.size + 1, ohneKosten))
        assertNotNull(StrategieLabor.randomComparison(d, z, 0, k.size, ohneKosten, laeufe = 20))
    }

    @Test fun randomComparisonStartZeroCountsAsOne() {
        val k = seriesWithSwitches()
        val d = StrategieLabor.Daten(k)
        val z = StrategieLabor.targetOf(d, StrategieLabor.Regel(StrategieLabor.Art.SMA, 20))
        val a = StrategieLabor.randomComparison(d, z, 0, k.size, ohneKosten, laeufe = 50)!!
        val b = StrategieLabor.randomComparison(d, z, 1, k.size, ohneKosten, laeufe = 50)!!
        assertEquals(a.regelJahr, b.regelJahr, 0.0)
        assertTrue(a.verteilung.contentEquals(b.verteilung))
    }

    @Test fun randomComparisonCancels() {
        val k = seriesWithSwitches()
        val d = StrategieLabor.Daten(k)
        val z = StrategieLabor.targetOf(d, StrategieLabor.Regel(StrategieLabor.Art.SMA, 20))
        var aufrufe = 0
        try {
            StrategieLabor.randomComparison(d, z, 0, k.size, ohneKosten, laeufe = 100) {
                aufrufe++
                if (aufrufe == 3) throw kotlinx.coroutines.CancellationException("Testabbruch")
            }
            org.junit.Assert.fail("haette abbrechen muessen")
        } catch (_: kotlinx.coroutines.CancellationException) {
            assertEquals(3, aufrufe)
        }
    }

    // Walk-forward

    // About 14 years of calendar days (365 candles per year) with changing trends and noise.
    private fun longSeries(n: Int = 5200, seed: Int = 21): List<Candle> {
        val r = kotlin.random.Random(seed)
        var p = 100.0
        return candlesFor((0 until n).map { i ->
            val drift = if ((i / 150) % 2 == 0) 0.003 else -0.0025
            val u = r.nextDouble().coerceAtLeast(1e-12)
            val v = r.nextDouble()
            p *= 1.0 + drift + 0.008 * kotlin.math.sqrt(-2 * kotlin.math.ln(u)) * kotlin.math.cos(2 * Math.PI * v)
            p
        })
    }

    private val wfKosten = StrategieLabor.Kosten(20.0)

    @Test fun walkForwardWindowsAndBounds() {
        val k = longSeries()
        val wf = StrategieLabor.walkForward(k, 0, wfKosten, StrategieLabor.Familie.DURCHSCHNITT)!!
        val t0 = k[StrategieLabor.EINSCHWINGEN].t
        val jahrMs = 365.25 * 86_400_000.0
        // 5200 days: first test year after 250 + 5 years, then 8 full years and a remainder of a good 200 days
        assertEquals(StrategieLabor.indexFrom(k, t0 + (5 * jahrMs).toLong()), wf.fenster.first().pruefVon)
        assertEquals(k.size, wf.fenster.last().pruefBis)
        for (i in 1 until wf.fenster.size) assertEquals(wf.fenster[i - 1].pruefBis, wf.fenster[i].pruefVon)
        // Learning window rolling: five years each, each one year later
        for ((i, f) in wf.fenster.withIndex()) {
            assertEquals(StrategieLabor.indexFrom(k, t0 + (i * jahrMs).toLong()), f.lernVon)
            assertTrue(f.pruefVon > f.lernVon)
            val lernTage = (k[f.pruefVon].t - k[f.lernVon].t) / 86_400_000.0
            assertEquals(5 * 365.25, lernTage, 2.0)
        }
        // full test years are one year long, only the last is shorter (at least 126 days)
        for (f in wf.fenster.dropLast(1)) assertEquals(365.25, (k[f.pruefBis].t - k[f.pruefVon].t) / 86_400_000.0, 2.0)
        assertTrue(wf.fenster.last().pruefBis - wf.fenster.last().pruefVon >= 126)
        assertEquals(StrategieLabor.ruleVariants(StrategieLabor.Familie.DURCHSCHNITT).size, wf.varianten)
    }

    @Test fun walkForwardChoosesOnlyFromTrainingWindow() {
        val a = longSeries()
        val ref = StrategieLabor.walkForward(a, 0, wfKosten, StrategieLabor.Familie.KREUZ)!!
        assertTrue(ref.fenster.size >= 4)
        val s = ref.fenster[2].pruefVon
        // Completely different prices from the third test year on: choice and learning result of windows 0 to 2 stay the same
        val b = a.take(s) + a.drop(s).map { it.copy(open = it.open * 3, high = it.high * 3, low = it.low * 3, close = it.close * 3) }
        val neu = StrategieLabor.walkForward(b, 0, wfKosten, StrategieLabor.Familie.KREUZ)!!
        for (i in 0..2) {
            assertEquals("Wahl $i", ref.fenster[i].regel, neu.fenster[i].regel)
            assertEquals("Lernen $i", ref.fenster[i].lern.endwert, neu.fenster[i].lern.endwert, 0.0)
        }
        // Also the continuous calculation up to window 2 is unchanged
        val zr = ref.zusammen.verlauf
        val zn = neu.zusammen.verlauf
        val bis = ref.fenster[2].pruefVon - ref.fenster[0].pruefVon
        for (i in 0 until bis) assertEquals(zr[i].second, zn[i].second, 0.0)
    }

    @Test fun walkForwardChoiceIsBestSharpeOfTrainingWindow() {
        val k = longSeries()
        val wf = StrategieLabor.walkForward(k, 0, wfKosten, StrategieLabor.Familie.DURCHSCHNITT)!!
        val d = StrategieLabor.Daten(k)
        val regeln = StrategieLabor.ruleVariants(StrategieLabor.Familie.DURCHSCHNITT)
        for (f in wf.fenster.take(3)) {
            val sharpes = regeln.map { StrategieLabor.simulate(d, StrategieLabor.targetOf(d, it), f.lernVon, f.pruefVon, wfKosten, leicht = true)!!.sharpe }
            assertEquals(sharpes.max(), sharpes[regeln.indexOf(f.regel)], 0.0)
            assertEquals(sharpes.max(), f.lern.sharpe, 0.0)
        }
    }

    @Test fun walkForwardStitchedCurveIsContinuous() {
        val k = longSeries()
        val wf = StrategieLabor.walkForward(k, 0, wfKosten, StrategieLabor.Familie.RSI)!!
        val erster = wf.fenster.first().pruefVon
        val letzter = wf.fenster.last().pruefBis
        assertEquals(letzter - erster, wf.zusammen.verlauf.size)
        assertEquals(letzter - erster, wf.halten.verlauf.size)
        assertEquals(k[erster].t, wf.zusammen.verlauf.first().first)
        for (i in 1 until wf.zusammen.verlauf.size) assertTrue(wf.zusammen.verlauf[i].first > wf.zusammen.verlauf[i - 1].first)
        // Recalculation: the positions of the chosen rules strung together, one calculation
        val d = StrategieLabor.Daten(k)
        val z = BooleanArray(k.size)
        for (f in wf.fenster) {
            val ziel = StrategieLabor.targetOf(d, f.regel)
            for (i in f.pruefVon - 1 until f.pruefBis - 1) z[i] = ziel[i]
        }
        val nach = StrategieLabor.simulate(d, z, erster, letzter, wfKosten)!!
        assertEquals(nach.endwert, wf.zusammen.endwert, 1e-9)
        assertEquals(nach.trades, wf.zusammen.trades)
        // Buy and hold in the same period
        val halten = StrategieLabor.simulate(d, BooleanArray(k.size) { true }, erster, letzter, wfKosten)!!
        assertEquals(halten.endwert, wf.halten.endwert, 1e-9)
        // The years per window have fresh capital, besserJahre counts end value against holding
        assertEquals(wf.fenster.count { it.pruef.endwert > it.halten.endwert }, wf.besserJahre)
    }

    @Test fun walkForwardNearHoldingInRisingSeries() {
        val k = candlesFor((0 until 5200).map { 100.0 * 1.0006.pow(it) })
        val wf = StrategieLabor.walkForward(k, 0, ohneKosten, StrategieLabor.Familie.DURCHSCHNITT)!!
        val verhaeltnis = wf.zusammen.endwert / wf.halten.endwert
        assertTrue("Verhaeltnis $verhaeltnis", verhaeltnis in 0.97..1.03)
    }

    @Test fun anchoredWalkForwardLearnsFromStart() {
        val k = longSeries()
        val wf = StrategieLabor.walkForward(k, 0, wfKosten, StrategieLabor.Familie.DURCHSCHNITT, verankert = true)!!
        for (f in wf.fenster) assertEquals(StrategieLabor.EINSCHWINGEN, f.lernVon)
        // The learning window grows
        assertTrue(wf.fenster.last().pruefVon - wf.fenster.last().lernVon > wf.fenster.first().pruefVon - wf.fenster.first().lernVon)
    }

    @Test fun walkForwardTooFewCandles() {
        assertNull(StrategieLabor.walkForward(longSeries(n = 1500), 0, wfKosten, StrategieLabor.Familie.DURCHSCHNITT))
        // one full learning window, but no test year with 126 days left
        val knapp = longSeries(n = StrategieLabor.EINSCHWINGEN + (5 * 365.25).toInt() + 100)
        assertNull(StrategieLabor.walkForward(knapp, 0, wfKosten, StrategieLabor.Familie.DURCHSCHNITT))
        assertNull(StrategieLabor.walkForward(longSeries(), -1, wfKosten, StrategieLabor.Familie.DURCHSCHNITT))
    }

    @Test fun walkForwardWithGapsFollowsTime() {
        // Every third candle is missing: the windows stay one calendar year long
        val voll = longSeries(n = 6000)
        val k = voll.filterIndexed { i, _ -> i % 3 != 2 }
        val wf = StrategieLabor.walkForward(k, 0, wfKosten, StrategieLabor.Familie.DURCHSCHNITT)!!
        for (f in wf.fenster.dropLast(1)) {
            assertEquals(365.25, (k[f.pruefBis].t - k[f.pruefVon].t) / 86_400_000.0, 4.0)
        }
        assertTrue(wf.fenster.size >= 5)
    }

    @Test fun walkForwardProgressAndCancel() {
        val k = longSeries()
        val stand = ArrayList<Float>()
        StrategieLabor.walkForward(k, 0, wfKosten, StrategieLabor.Familie.DURCHSCHNITT, fortschritt = { stand += it })
        assertEquals(1f, stand.last(), 0f)
        for (i in 1 until stand.size) assertTrue(stand[i] >= stand[i - 1])
        var aufrufe = 0
        try {
            StrategieLabor.walkForward(k, 0, wfKosten, StrategieLabor.Familie.DURCHSCHNITT) {
                aufrufe++
                if (aufrufe == 70) throw kotlinx.coroutines.CancellationException("Testabbruch")
            }
            org.junit.Assert.fail("haette abbrechen muessen")
        } catch (_: kotlinx.coroutines.CancellationException) {
            assertEquals(70, aufrufe)
        }
    }

    @Test fun monthAndYearFromTimestamp() {
        assertEquals(1 to 1970, StrategieLabor.monthAndYear(0L))
        assertEquals(7 to 2017, StrategieLabor.monthAndYear(1_500_000_000_000L))
        assertEquals(2 to 2000, StrategieLabor.monthAndYear(951_782_400_000L))
        assertEquals(12 to 1969, StrategieLabor.monthAndYear(-86_400_000L))
        assertEquals(12 to 2020, StrategieLabor.monthAndYear(1_609_372_800_000L))
        assertEquals(1 to 2021, StrategieLabor.monthAndYear(1_609_459_200_000L))
        assertEquals(3 to 2024, StrategieLabor.monthAndYear(1_709_251_200_000L))
    }

    @Test fun walkForwardAllVariantsOverThirtyYears() {
        // 30 years (about 11000 calendar days), 587 variants: duration as an indication of the computing effort
        val k = longSeries(n = 11_000, seed = 5)
        val von = System.nanoTime()
        val wf = StrategieLabor.walkForward(k, 0, wfKosten, StrategieLabor.Familie.ALLE)!!
        val ms = (System.nanoTime() - von) / 1_000_000
        println("Walk-Forward Alle, 30 Jahre, " + wf.fenster.size + " Fenster: " + ms + " ms")
        assertEquals(587, wf.varianten)
        assertTrue(wf.fenster.size >= 24)
        assertTrue(wf.zusammen.endwert > 0)
    }
}
