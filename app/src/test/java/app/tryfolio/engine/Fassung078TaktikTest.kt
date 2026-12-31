package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.TaktikTexte
import app.tryfolio.market.Catalog
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

// Version 0.78: signal on another security, alternative security instead of cash and momentum rotation across several securities.
class Fassung078TaktikTest {

    private val ms = 86_400_000L
    private val ohneKosten = StrategieLabor.Kosten(0.0, 0.0)
    private val mitKosten = StrategieLabor.Kosten(20.0, 1.0)

    private fun workdays(n: Int, start: LocalDate = LocalDate.of(2018, 1, 1)): List<LocalDate> {
        val aus = ArrayList<LocalDate>()
        var d = start
        while (aus.size < n) {
            if (d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY) aus += d
            d = d.plusDays(1)
        }
        return aus
    }

    // Candles on weekdays from closing prices; open = close of the previous day.
    private fun candlesFor(schluss: List<Double>, tage: List<LocalDate> = workdays(schluss.size)): List<Candle> = schluss.mapIndexed { i, c ->
        val o = if (i == 0) c else schluss[i - 1]
        Candle(tage[i].toEpochDay() * ms, o, maxOf(o, c), minOf(o, c), c)
    }

    private fun growthOf(n: Int, jeTag: Double, start: Double = 100.0) = candlesFor((0 until n).map { start * (1.0 + jeTag).pow(it) })

    private fun randomValue(seed: Int, n: Int = 1600, drift: Double = 0.0003): List<Candle> {
        val r = Random(seed)
        var c = 100.0
        return candlesFor((0 until n).map { c *= 1.0 + drift + (r.nextDouble() - 0.5) * 0.03; c })
    }

    private fun nearestValue(erwartet: Double, ist: Double) = assertEquals(erwartet, ist, erwartet * 1e-9)

    // Common trading days

    @Test fun sharedTradingDays() {
        val tage = workdays(40)
        val a = candlesFor((0 until 40).map { 100.0 + it }, tage)
        // b is missing every fifth day and lies later in the day
        val b = a.filterIndexed { i, _ -> i % 5 != 0 }.map { it.copy(t = it.t + 6 * 3_600_000L, close = it.close * 2) }
        val g = Taktik.sharedPart(listOf(a, b))
        assertEquals(2, g.size)
        assertEquals(32, g[0].size)
        assertEquals(32, g[1].size)
        for (i in g[0].indices) {
            assertEquals(g[0][i].t.floorDiv(ms), g[1][i].t.floorDiv(ms))
            nearestValue(g[0][i].close * 2, g[1][i].close)
            if (i > 0) assertTrue(g[0][i].t > g[0][i - 1].t)
        }
        assertTrue(Taktik.sharedPart(emptyList()).isEmpty())
        val r = Taktik.seriesList(a, null, b)
        assertNull(r.signal)
        assertEquals(32, r.handel.size)
        assertEquals(32, r.ausweich!!.size)
        // A shorter period cuts all series alike
        val d = r.daten(20)
        assertEquals(20, d.kerzen.size)
        assertEquals(20, d.ausweich!!.kerzen.size)
    }

    // Without a signal security and alternative security the test stays as it was

    @Test fun unchangedWithoutChoice() {
        val k = randomValue(3)
        val alt = StrategieLabor.verify(k, 300, mitKosten)
        val neu = StrategieLabor.verify(Taktik.seriesList(k, null, null).daten(), 300, mitKosten)
        assertEquals(StrategieLabor.REGELN.size, alt.size)
        for (i in alt.indices) {
            assertEquals(alt[i].gesamt.endwert, neu[i].gesamt.endwert, 0.0)
            assertEquals(alt[i].pruef.endwert, neu[i].pruef.endwert, 0.0)
            assertEquals(alt[i].gesamt.trades, neu[i].gesamt.trades)
        }
    }

    // Alternative security

    @Test fun fallbackAssetInsteadOfCash() {
        val n = 60
        val handel = growthOf(n, 0.01)
        val aus = growthOf(n, 0.005, 50.0)
        val d = StrategieLabor.Daten(handel, ausweich = StrategieLabor.Daten(aus))
        // Signal always off: from the first open the money is in the alternative security
        val nie = StrategieLabor.simulate(d, BooleanArray(n), 1, n, ohneKosten)!!
        nearestValue(StrategieLabor.START / aus[1].open * aus[n - 1].close, nie.endwert)
        assertEquals(0, nie.trades)
        assertEquals(0.0, nie.imMarkt, 0.0)
        // Signal on after the close of days 10 to 19: buy at the open of day 11, sell at the open of day 21
        val z = BooleanArray(n) { it in 10..19 }
        val e = StrategieLabor.simulate(d, z, 1, n, ohneKosten)!!
        nearestValue(StrategieLabor.START / aus[1].open * aus[11].open / handel[11].open * handel[21].open / aus[21].open * aus[n - 1].close, e.endwert)
        assertEquals(1, e.trades)
        assertEquals(1, e.geschaefte.size)
        assertEquals(10, e.geschaefte[0].tage)
        nearestValue(handel[21].open / handel[11].open, e.geschaefte[0].ergebnis + 1.0)
        assertEquals(10.0 / (n - 1), e.imMarkt, 1e-12)
        // Without an alternative security it is cash on the same days
        val bar = StrategieLabor.simulate(StrategieLabor.Daten(handel), z, 1, n, ohneKosten)!!
        nearestValue(StrategieLabor.START / handel[11].open * handel[21].open, bar.endwert)
    }

    @Test fun fallbackAssetCostsSpreadAndFee() {
        val n = 60
        val handel = growthOf(n, 0.01)
        val aus = growthOf(n, 0.005, 50.0)
        val d = StrategieLabor.Daten(handel, ausweich = StrategieLabor.Daten(aus))
        val z = BooleanArray(n) { it in 10..19 }
        val e = StrategieLabor.simulate(d, z, 1, n, mitKosten)!!
        val bps = mitKosten.spreadBps
        val park = (StrategieLabor.START - 1.0) / Pricing.ask(aus[1].open, bps)
        val frei = park * Pricing.bid(aus[11].open, bps) - 1.0
        val stueck = (frei - 1.0) / Pricing.ask(handel[11].open, bps)
        val erloes = stueck * Pricing.bid(handel[21].open, bps) - 1.0
        val park2 = (erloes - 1.0) / Pricing.ask(aus[21].open, bps)
        nearestValue(park2 * aus[n - 1].close, e.endwert)
        nearestValue(erloes / frei, e.geschaefte[0].ergebnis + 1.0)
        assertTrue(e.endwert < StrategieLabor.simulate(d, z, 1, n, ohneKosten)!!.endwert)
    }

    @Test fun afterStopFallbackAssetOnlyNextDay() {
        val n = 20
        val tage = workdays(n)
        val handel = (0 until n).map { i ->
            when {
                i < 5 -> Candle(tage[i].toEpochDay() * ms, 100.0, 100.0, 100.0, 100.0)
                i == 5 -> Candle(tage[i].toEpochDay() * ms, 100.0, 100.0, 90.0, 92.0)
                else -> Candle(tage[i].toEpochDay() * ms, 92.0, 92.0, 92.0, 92.0)
            }
        }
        val aus = growthOf(n, 0.01)
        val d = StrategieLabor.Daten(handel, ausweich = StrategieLabor.Daten(aus))
        val e = StrategieLabor.simulate(d, BooleanArray(n) { true }, 1, n, ohneKosten, ausstieg = StrategieLabor.Ausstieg(StrategieLabor.AusstiegArt.STOPP, 5))!!
        // Buy at 100, stop at 95 during day 5, alternative security at the open of day 6
        nearestValue(StrategieLabor.START / 100.0 * 95.0 / aus[6].open * aus[n - 1].close, e.endwert)
        assertEquals(1, e.trades)
    }

    // Signal on another security

    @Test fun signalFromTheOtherStock() {
        val n = 400
        val handel = candlesFor(List(n) { 100.0 })
        val signal = candlesFor((0 until n).map { 100.0 + 30.0 * sin(it * 2 * PI / 120) })
        val r = Taktik.seriesList(handel, signal, null)
        val d = r.daten()
        val regel = StrategieLabor.Regel(StrategieLabor.Art.SMA, 20)
        val z = StrategieLabor.targetOf(d, regel)
        assertArrayEquals(StrategieLabor.targetOf(StrategieLabor.Daten(signal), regel), z)
        // The traded security itself would never give a signal (price never above the average)
        assertTrue(StrategieLabor.targetOf(StrategieLabor.Daten(handel), regel).none { it })
        assertTrue(z.any { it } && z.any { !it })
        val b = StrategieLabor.verify(d, 30, ohneKosten, listOf(StrategieLabor.Regel(StrategieLabor.Art.HALTEN), regel))
        assertEquals(2, b.size)
        // The flat security is traded: without costs the capital stays, with costs it falls per trade
        nearestValue(StrategieLabor.START, b[1].gesamt.endwert)
        assertTrue(b[1].gesamt.trades >= 3)
        assertTrue(b[1].gesamt.imMarkt > 0.2 && b[1].gesamt.imMarkt < 0.8)
        val teuer = StrategieLabor.verify(d, 30, mitKosten, listOf(regel)).first().gesamt
        assertTrue(teuer.endwert < StrategieLabor.START)
        // Buy and hold always holds the traded security
        assertEquals(1.0, b[0].gesamt.imMarkt, 0.0)
    }

    @Test fun validationsIncludeTactic() {
        val handel = randomValue(5)
        val signal = randomValue(6)
        val aus = randomValue(7, drift = 0.0001)
        val t = Taktik.seriesList(handel, signal, aus)
        val ohne = StrategieLabor.verify(handel, 300, mitKosten)
        val mit = StrategieLabor.verify(t.daten(), 300, mitKosten)
        assertEquals(ohne.size, mit.size)
        // Buy and hold stays the same, the rules change
        assertEquals(ohne[0].gesamt.endwert, mit[0].gesamt.endwert, 1e-9)
        assertTrue(ohne.indices.any { it > 0 && ohne[it].gesamt.endwert != mit[it].gesamt.endwert })
        // Training and test period, metrics and significance as without tactics
        val sma = mit[1]
        assertEquals(StrategieLabor.trainingSplitIndex(300, handel.size), handel.indexOfFirst { it.t == sma.pruef.verlauf.first().first })
        assertNotNull(StrategieLabor.metricsFor(sma.gesamt.geschaefte))
        assertNotNull(StrategieLabor.statementOf(sma.gesamt))
        // Random test, lottery and walk-forward run on the same data
        val l = StrategieLabor.runLottery(t.daten(), 300, mitKosten, StrategieLabor.Familie.DURCHSCHNITT)!!
        assertEquals(50, l.anzahl)
        val d = t.daten()
        assertNotNull(StrategieLabor.randomComparison(d, StrategieLabor.targetOf(d, StrategieLabor.REGELN[1]), 300, handel.size, mitKosten, laeufe = 50))
        assertNotNull(StrategieLabor.walkForward(t.daten(), 0, mitKosten, StrategieLabor.Familie.DURCHSCHNITT, lernJahre = 2))
    }

    // Rotation

    private fun threeStocks(n: Int = 700) = Rotation.daten(listOf(growthOf(n, 0.001), growthOf(n, 0.0005), growthOf(n, 0.0)), null)

    @Test fun rankingAndWeights() {
        val d = threeStocks()
        val w = Rotation.Wahl(monate = 3, halten = 1)
        assertTrue(d.monatsenden.size > 20)
        assertTrue(Rotation.rankingOf(d, 2, 3).isEmpty())
        assertNull(Rotation.weightsOf(d, 2, w))
        val rang = Rotation.rankingOf(d, 3, 3)
        assertEquals(listOf(0, 1, 2), rang.map { it.wert })
        nearestValue(d.werte[0].schluss[d.monatsenden[3]] / d.werte[0].schluss[d.monatsenden[0]], rang[0].rendite + 1.0)
        assertArrayEquals(doubleArrayOf(1.0, 0.0, 0.0), Rotation.weightsOf(d, 3, w), 1e-12)
        assertArrayEquals(doubleArrayOf(0.5, 0.5, 0.0), Rotation.weightsOf(d, 3, w.copy(halten = 2)), 1e-12)
        // More slots than securities: all equal
        assertArrayEquals(doubleArrayOf(1.0 / 3, 1.0 / 3, 1.0 / 3), Rotation.weightsOf(d, 3, w.copy(halten = 9)), 1e-12)
        // Absolute momentum without an alternative security: only securities with a return above zero, the rest is cash
        assertArrayEquals(doubleArrayOf(1.0 / 3, 1.0 / 3, 0.0), Rotation.weightsOf(d, 3, w.copy(halten = 3, absolut = true)), 1e-12)
        assertEquals(d.monatsenden[3] + 1, Rotation.firstDayOfMonthIndex(d, w))
        assertEquals(d.monatsenden[12] + 1, Rotation.firstDayOfMonthIndex(d, w.copy(monate = 12)))
    }

    @Test fun absoluteMomentumAgainstFallbackAsset() {
        val n = 700
        val d = Rotation.daten(listOf(growthOf(n, 0.001), growthOf(n, 0.0002), growthOf(n, -0.0005)), growthOf(n, 0.0005))
        assertEquals(3, d.werte.size)
        assertEquals(4, d.alle.size)
        // Only the first security is above the alternative security; the free slot goes into the alternative security
        assertArrayEquals(doubleArrayOf(0.5, 0.0, 0.0, 0.5), Rotation.weightsOf(d, 6, Rotation.Wahl(6, 2, absolut = true)), 1e-12)
        // Without the threshold the best two remain
        assertArrayEquals(doubleArrayOf(0.5, 0.5, 0.0, 0.0), Rotation.weightsOf(d, 6, Rotation.Wahl(6, 2)), 1e-12)
        val fallend = Rotation.daten(listOf(growthOf(n, -0.001), growthOf(n, -0.0002)), growthOf(n, 0.0001))
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 1.0), Rotation.weightsOf(fallend, 6, Rotation.Wahl(6, 1, absolut = true)), 1e-12)
        val b = Rotation.verify(fallend, 0, ohneKosten, Rotation.Wahl(6, 1, absolut = true))!!
        // Never a security of the universe in the portfolio: no trade, the money grows with the alternative security
        assertEquals(0, b.gesamt.trades)
        assertEquals(0.0, b.gesamt.imMarkt, 0.0)
        val aus = fallend.ausweich!!
        nearestValue(StrategieLabor.START / aus.openingPrice(b.von) * aus.schluss[n - 1], b.gesamt.endwert)
        assertEquals(Handelsstil.POSITION, Handelsstil.computeRotation(b.gesamt))
    }

    @Test fun inverseToVolatility() {
        val n = 400
        val ruhig = candlesFor((0 until n).map { 100.0 * 1.001.pow(it) * (1.0 + 0.002 * sin(it * 1.7)) })
        val wild = candlesFor((0 until n).map { 100.0 * 1.001.pow(it) * (1.0 + 0.02 * sin(it * 1.7)) })
        val d = Rotation.daten(listOf(ruhig, wild), null)
        val j = d.monatsenden.size - 2
        val g = Rotation.weightsOf(d, j, Rotation.Wahl(3, 2, Rotation.Gewichtung.SCHWANKUNG))!!
        assertEquals(1.0, g.sum(), 1e-12)
        assertTrue(g[0] > 0.8)
        val sr = Rotation.fluctuationOf(d.werte[0], d.monatsenden[j])!!
        val sw = Rotation.fluctuationOf(d.werte[1], d.monatsenden[j])!!
        nearestValue((1 / sr) / (1 / sr + 1 / sw), g[0])
        // At the start the days for the volatility are missing: equal weighting
        assertNull(Rotation.fluctuationOf(d.werte[0], Rotation.SCHWANKUNG_TAGE - 1))
    }

    @Test fun rotationHoldsTheStrongest() {
        val d = threeStocks()
        val n = d.n
        val w = Rotation.Wahl(monate = 3, halten = 1)
        val b = Rotation.verify(d, 0, ohneKosten, w)!!
        assertEquals(Rotation.firstDayOfMonthIndex(d, w), b.von)
        assertEquals(StrategieLabor.trainingSplitIndex(b.von, n), b.grenze)
        val a = d.werte[0]
        nearestValue(StrategieLabor.START / a.openingPrice(b.von) * a.schluss[n - 1], b.gesamt.endwert)
        assertEquals(1, b.gesamt.trades)
        assertEquals(1, b.gesamt.geschaefte.size)
        assertTrue(b.gesamt.geschaefte[0].offen)
        assertEquals(n - 1 - b.von, b.gesamt.geschaefte[0].tage)
        assertEquals(1.0, b.gesamt.imMarkt, 0.0)
        assertEquals(Handelsstil.BUY_AND_HOLD, Handelsstil.computeRotation(b.gesamt))
        // Buy and hold: all securities in equal parts on the first day
        val mittel = d.werte.map { it.schluss[n - 1] / it.openingPrice(b.von) }.average()
        nearestValue(StrategieLabor.START * mittel, b.haltenGesamt.endwert)
        assertEquals(3, b.haltenGesamt.trades)
        assertTrue(b.gesamt.endwert > b.haltenGesamt.endwert)
        // Training and test period each with fresh capital
        nearestValue(StrategieLabor.START / a.openingPrice(b.grenze) * a.schluss[n - 1], b.pruef.endwert)
        nearestValue(StrategieLabor.START / a.openingPrice(b.von) * a.schluss[b.grenze - 1], b.lern.endwert)
        assertEquals(d.werte[0].kerzen[b.grenze].t, b.pruef.verlauf.first().first)
        assertArrayEquals(doubleArrayOf(1.0, 0.0, 0.0), b.heute, 1e-12)
        assertEquals(0, b.rang.first().wert)
        // With costs less
        assertTrue(Rotation.verify(d, 0, mitKosten, w)!!.gesamt.endwert < b.gesamt.endwert)
        // A later start counts
        assertEquals(500, Rotation.verify(d, 500, ohneKosten, w)!!.von)
        assertNull(Rotation.verify(d, n - 50, ohneKosten, w))
        assertNull(Rotation.verify(Rotation.daten(listOf(growthOf(700, 0.001)), null), 0, ohneKosten, w))
    }

    // Two securities that alternate at the top
    private fun changeOver(n: Int = 1500): Rotation.Daten {
        val a = candlesFor((0 until n).map { 100.0 * 1.0003.pow(it) * (1.0 + 0.25 * sin(it * 2 * PI / 250)) })
        val b = candlesFor((0 until n).map { 100.0 * 1.0003.pow(it) * (1.0 - 0.25 * sin(it * 2 * PI / 250)) })
        return Rotation.daten(listOf(a, b), null)
    }

    @Test fun rotationSwitchesAndFillsTheMetrics() {
        val d = changeOver()
        val w = Rotation.Wahl(monate = 3, halten = 1)
        val b = Rotation.verify(d, 0, mitKosten, w)!!
        val e = b.gesamt
        assertTrue(e.trades >= 8)
        assertEquals(e.trades, e.geschaefte.size)
        // Held at least until the next month end
        assertTrue(e.geschaefte.all { it.tage >= 15 })
        assertTrue(e.geschaefte.zipWithNext().all { (x, y) -> x.ausstieg <= y.ausstieg })
        assertTrue(e.imMarkt > 0.99)
        assertEquals(e.treffer!!, e.geschaefte.count { it.ergebnis > 0 }.toDouble() / e.trades, 1e-12)
        val k = StrategieLabor.metricsFor(e.geschaefte)!!
        assertEquals(Handelsstil.styleByHoldingPeriod(k.haltedauer), Handelsstil.computeRotation(e))
        assertEquals(Handelsstil.POSITION, Handelsstil.computeRotation(e))
        assertTrue(Handelsstil.computeRotation(e).testbar)
        assertEquals(StrategieLabor.statementOf(e.trades, e.jahre), StrategieLabor.statementOf(e))
        assertEquals(e.verlauf.size, e.renditen.size)
        assertEquals(StrategieLabor.sharpe(e.renditen), e.sharpe, 0.0)
        assertTrue(e.maxRueckgang > 0 && e.maxRueckgang < 1)
        // The portfolio value is on every day the sum of cash and holdings: no jump beyond the daily move of the securities
        assertTrue(e.renditen.all { it > -0.1 && it < 0.1 })
        assertEquals(2, b.haltenGesamt.trades)
    }

    @Test fun rotationKnowsNoLaterPrices() {
        val n = 900
        val a = randomValue(11, n)
        val b = randomValue(12, n)
        val c = randomValue(13, n)
        val schnitt = 600
        fun differently(k: List<Candle>) = k.mapIndexed { i, x -> if (i <= schnitt) x else x.copy(open = x.open * 3, high = x.high * 3, low = x.low * 3, close = x.close * 3) }
        val w = Rotation.Wahl(6, 2, Rotation.Gewichtung.SCHWANKUNG, absolut = true)
        val d1 = Rotation.daten(listOf(a, b, c), null)
        val d2 = Rotation.daten(listOf(differently(a), b, differently(c)), null)
        val z1 = Rotation.dependencyTargets(d1, w)
        val z2 = Rotation.dependencyTargets(d2, w)
        var entscheidungen = 0
        for (i in 0..schnitt) {
            if (z1[i] == null) assertNull(z2[i]) else { assertArrayEquals(z1[i], z2[i], 0.0); entscheidungen++ }
        }
        assertTrue(entscheidungen > 10)
        // Decisions fall only on the last trading day of a month, trading happens the day after
        for (i in 0 until n) if (z1[i] != null) assertTrue(d1.werte[0].isMonthEnd(i))
        val von = Rotation.firstDayOfMonthIndex(d1, w)
        val e1 = Rotation.simulate(d1, z1, von, schnitt + 1, mitKosten)!!
        val e2 = Rotation.simulate(d2, z2, von, schnitt + 1, mitKosten)!!
        assertEquals(e1.endwert, e2.endwert, 0.0)
        assertTrue(z1.filterNotNull().all { it.sum() <= 1.0 + 1e-9 && it.all { g -> g >= 0.0 } })
        assertNull(Rotation.simulate(d1, z1, 5, 300, mitKosten))
    }

    @Test fun lookbacksInSamePeriodAndIndex() {
        val d = changeOver()
        val w = Rotation.Wahl(monate = 3, halten = 1)
        val liste = Rotation.lookbackReports(d, 0, mitKosten, w)
        assertEquals(Rotation.MONATE, liste.map { it.first })
        assertEquals(1, liste.map { it.second.von }.distinct().size)
        assertEquals(Rotation.firstDayOfMonthIndex(d, w.copy(monate = 12)), liste.first().second.von)
        assertEquals(1, liste.map { it.second.haltenGesamt.endwert }.distinct().size)
        // Benchmark index: buy and hold over the same period
        val zeit = d.werte[0].kerzen
        val index = randomValue(21, 1500)
        val von = liste.first().second.von
        val e = Rotation.index(index, zeit[von].t, zeit.last().t, ohneKosten)!!
        nearestValue(StrategieLabor.START / index[von].open * index.last().close, e.endwert)
        assertNull(Rotation.index(index, zeit.last().t + 10 * ms, zeit.last().t + 20 * ms, ohneKosten))
    }

    // Suggestions from the catalogue

    @Test fun suggestionsFromTheCatalog() {
        fun etf(s: String, n: String, i: String, r: String) = Catalog.Etf(s = s, n = n, i = i, r = r)
        val etfs = listOf(
            etf("WELT", "World", "SEKTORUEBERGREIFEND", "GLOBAL"), etf("USA1", "USA", "SEKTORUEBERGREIFEND", "NORDAMERIKA"),
            etf("USA2", "USA 2", "SEKTORUEBERGREIFEND", "NORDAMERIKA"), etf("EUR1", "Europe", "SEKTORUEBERGREIFEND", "EUROPA"),
            etf("EM1", "EM", "SEKTORUEBERGREIFEND", "SCHWELLENLAENDER"), etf("JP1", "Japan", "SEKTORUEBERGREIFEND", "ASIEN_PAZIFIK"),
            etf("SILB", "Physical Silver", "ROHSTOFFE", "GLOBAL"), etf("GOLD", "Physical Gold", "ROHSTOFFE", "GLOBAL"),
            etf("UST", "Treasury", "STAATSANLEIHEN", "NORDAMERIKA"), etf("BUND", "Euro Government", "STAATSANLEIHEN", "EUROPA"),
            etf("CORP", "Corporate", "UNTERNEHMENSANLEIHEN", "EUROPA"), etf("GELD", "Overnight", "GELDMARKT", "EUROPA"),
        )
        assertEquals(listOf("GELD", "BUND", "UST", "CORP", "GOLD"), Taktik.fallbackSuggestions(etfs))
        assertEquals(listOf("USA1", "EUR1", "EM1", "JP1", "BUND", "GOLD"), Taktik.rotationSelection(etfs))
        assertTrue(Taktik.fallbackSuggestions(emptyList()).isEmpty())
        // The bundled catalogue fills both lists
        val datei = listOf("src/main/assets/katalog.json", "../app/src/main/assets/katalog.json").map { java.io.File(it) }.first { it.exists() }
        val echt = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString<Catalog.Data>(datei.readText(Charsets.UTF_8)).etfs
        assertEquals(5, Taktik.fallbackSuggestions(echt).size)
        assertEquals(6, Taktik.rotationSelection(echt).size)
        val auswahl = Taktik.rotationSelection(etfs)
        assertEquals(listOf("A", "B", "C"), Taktik.defaultSelection(listOf("A", "B"), listOf("B", "C"), auswahl))
        assertEquals(auswahl, Taktik.defaultSelection(listOf("A"), emptyList(), auswahl))
        assertEquals(Rotation.MAX_WERTE, Taktik.defaultSelection((1..30).map { "S$it" }, emptyList(), auswahl).size)
    }

    // Texts

    @Test fun textsInBothLanguages() {
        assertEquals(TaktikTexte.keyOf(true), TaktikTexte.keyOf(false))
        for (deutsch in listOf(true, false)) for (k in TaktikTexte.keyOf(deutsch)) {
            val t = TaktikTexte.text(deutsch, k, emptyList())
            assertTrue(k, t.isNotBlank())
            // No dashes, no questions
            assertFalse(k, t.contains('–') || t.contains('—') || t.contains('?'))
        }
        assertEquals("3 Monate  beste 2  gleich gewichtet", TaktikTexte.text(true, "rot.regel.kurz", listOf("3 Monate", "2", "gleich gewichtet")))
        assertTrue(TaktikTexte.text(true, "rot.methode", listOf("0,10 %")).contains("hypothetisch"))
        assertTrue(TaktikTexte.text(false, "rot.methode", listOf("0.10%")).contains("hypothetical"))
        for (g in Rotation.Gewichtung.entries) assertTrue(TaktikTexte.text(true, "rot." + g.name, emptyList()).isNotBlank())
        for (s in listOf(De, En)) {
            assertTrue(s.ptTitle("ROTATION") != "ROTATION")
            assertTrue(s.ptSubtitle("ROTATION").isNotBlank())
            assertFalse(s.ptSubtitle("ROTATION").contains('?'))
        }
    }
}
