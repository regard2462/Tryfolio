package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle
import app.tryfolio.market.Strategien
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

// total return (price with reinvested dividends) for all tools with a return over time: the shared function
// Gesamtrendite.reihe and per tool the calculation building on it, against the same calculation on the pure price.
// The series has an ex-date every 90 days with 1 % of the previous day's price (about 4 % a year); the price drops 1 % there.
class Fassung085GesamtrenditeToolsTest {
    private val tag = 86_400_000L
    private val start = 18_000L * tag + 12 * 3_600_000L

    // series without dividends: steady rise with fluctuation
    private fun basisOf(n: Int, versatz: Double = 0.0): List<Candle> = List(n) { i ->
        val k = 100.0 * exp(0.0003 * i + 0.02 * sin(i / 9.0 + versatz) + 0.01 * sin(i / 3.1))
        Candle(start + i * tag, k, k, k, k)
    }

    // price of the payer: like basis, but 1 % lower after every ex-date; plus the dividends (ex-date in ms, amount per share)
    private class Zahler(val kurs: List<Candle>, val dividenden: List<Pair<Long, Double>>)

    private fun payer(n: Int): Zahler {
        val b = basisOf(n)
        val kurs = ArrayList<Candle>()
        val div = ArrayList<Pair<Long, Double>>()
        var abschlag = 1.0
        for (i in 0 until n) {
            if (i > 0 && i % 90 == 45) {
                abschlag *= 0.99
                div += (start + i * tag) to 0.01 * kurs[i - 1].close
            }
            val k = b[i].close * abschlag
            kurs += Candle(b[i].t, k, k, k, k)
        }
        return Zahler(kurs, div)
    }

    private fun overallOf(z: Zahler) = Gesamtrendite.seriesOf(z.kurs, z.dividenden)
    private fun pairsOf(k: List<Candle>) = k.map { it.t to it.close }
    private fun annualizedReturn(k: List<Candle>): Double {
        val jahre = (k.last().t - k.first().t) / (365.25 * tag)
        return (k.last().close / k.first().close).pow(1.0 / jahre) - 1.0
    }

    // ---- shared function

    @Test
    fun leverageSimulatorAndSharedFunctionAgree() {
        val z = payer(400)
        assertEquals(Gesamtrendite.seriesOf(z.kurs, z.dividenden), HebelSimulator.totalReturnSeries(z.kurs, z.dividenden))
        assertEquals(Gesamtrendite.seriesOf(z.kurs, emptyList()), HebelSimulator.totalReturnSeries(z.kurs, emptyList()))
    }

    @Test
    fun pricesUnchangedWithoutDividends() {
        val k = basisOf(300)
        assertEquals(k, Gesamtrendite.seriesOf(k, emptyList()))
        // unsorted prices and prices without value are dropped, otherwise the series stays as it is
        val mit = Gesamtrendite.seriesOf(k.reversed() + Candle(start + 900 * tag, 0.0, 0.0, 0.0, 0.0), emptyList())
        assertEquals(k, mit)
    }

    @Test
    fun aPayerIsLiftedAbovePriceReturn() {
        val z = payer(2300)
        val g = overallOf(z)
        assertEquals(z.kurs.size, g.size)
        // the index follows the price until the first ex-date and lies above it afterwards
        assertEquals(z.kurs[10].close, g[10].close, 1e-9)
        assertTrue(g.last().close > z.kurs.last().close * 1.2)
        val mehr = annualizedReturn(g) - annualizedReturn(z.kurs)
        assertTrue("Unterschied pro Jahr $mehr", mehr in 0.03..0.05)
        // reinvested: the total return series is that without markdowns (basis) except for rounding
        val b = basisOf(2300)
        assertEquals(b.last().close / b.first().close, g.last().close / g.first().close, 0.02 * (b.last().close / b.first().close))
    }

    @Test
    fun sourceErrorsAndForeignStocksDoNotCount() {
        val z = payer(300)
        val zuGross = z.dividenden + ((start + 100 * tag) to 80.0)
        assertEquals(overallOf(z), Gesamtrendite.seriesOf(z.kurs, zuGross))
    }

    @Test
    fun onlyStocksAndEtfsNeedDividends() {
        assertTrue(Gesamtrendite.paysDividends(AssetType.STOCK))
        assertTrue(Gesamtrendite.paysDividends(AssetType.ETF))
        listOf(AssetType.CRYPTO, AssetType.INDEX, AssetType.COMMODITY, AssetType.CURRENCY, AssetType.BOND).forEach {
            assertTrue("$it", !Gesamtrendite.paysDividends(it))
        }
    }

    // ---- per tool

    @Test
    fun efficientFrontierIncludesDividends() {
        val z = payer(1500)
        val anderes = listOf(basisOf(1500, 1.0), basisOf(1500, 2.0))
        val werte = listOf(1.0, 1.0, 1.0)
        val ohne = Effizienzgrenze.calculate(werte, listOf(z.kurs) + anderes, start)!!
        val mit = Effizienzgrenze.calculate(werte, listOf(overallOf(z)) + anderes, start)!!
        assertTrue(mit.einzeln[0].rendite > ohne.einzeln[0].rendite + 0.03)
        assertTrue(mit.depot.rendite > ohne.depot.rendite)
        // the values without dividends stay the same
        assertEquals(ohne.einzeln[1].rendite, mit.einzeln[1].rendite, 1e-12)
    }

    @Test
    fun riskContributionAndDiversificationIncludeDividends() {
        val z = payer(1500)
        val ohne = Risikobeitrag.returnsOf(listOf(z.kurs, basisOf(1500, 1.0)), start)!!
        val mit = Risikobeitrag.returnsOf(listOf(overallOf(z), basisOf(1500, 1.0)), start)!!
        // weekly returns of the payer higher on average (about 4 % a year), those of the other stock the same
        assertTrue((mit[0].average() - ohne[0].average()) * 52 in 0.03..0.05)
        assertEquals(ohne[1].average(), mit[1].average(), 1e-15)
        assertNotNull(Risikobeitrag.calculate(listOf(1.0, 1.0), listOf(overallOf(z), basisOf(1500, 1.0)), start))
        // return-risk scatter plot
        val rrOhne = RisikoDiagramme.returnAndRisk(pairsOf(z.kurs), start)!!
        val rrMit = RisikoDiagramme.returnAndRisk(pairsOf(overallOf(z)), start)!!
        assertTrue(rrMit.rendite - rrOhne.rendite in 0.03..0.05)
    }

    @Test
    fun correlationAndBetaFollowTotalReturn() {
        val z = payer(1500)
        val markt = basisOf(1500)
        // without the markdowns on the ex-date the payer moves like the market: the co-movement rises
        val ohne = PortfolioTools.correlation(z.kurs, markt, start)!!
        val mit = PortfolioTools.correlation(overallOf(z), markt, start)!!
        assertTrue("$mit gegen $ohne", mit > ohne)
        assertEquals(1.0, PortfolioTools.beta(overallOf(z), markt, start)!!, 0.02)
    }

    @Test
    fun factorsUseMonthlyReturnsWithDividends() {
        val z = payer(1500)
        val jetzt = z.kurs.last().t + 40 * tag
        val ohne = Faktorzerlegung.monthlyReturns(pairsOf(z.kurs), null, jetzt)
        val mit = Faktorzerlegung.monthlyReturns(pairsOf(overallOf(z)), null, jetzt)
        assertEquals(ohne.keys, mit.keys)
        val summeOhne = ohne.values.sumOf { Math.log(1 + it) }
        val summeMit = mit.values.sumOf { Math.log(1 + it) }
        assertTrue(summeMit > summeOhne + 0.1)
    }

    @Test
    fun crashTestWindowContainsDividends() {
        val z = payer(400)
        val von = z.kurs[100].t
        val bis = z.kurs[300].t
        val kurs = PortfolioTools.windowReturn(z.kurs, von, bis)!!
        val gesamt = PortfolioTools.windowReturn(overallOf(z), von, bis)!!
        // two ex-dates in the window (day 135 and 225 and 315 lie at 45, 135, 225, 315): 135 and 225
        assertTrue("$gesamt gegen $kurs", gesamt - kurs in 0.015..0.03)
    }

    @Test
    fun riskAndDrawdownsIncludeDividends() {
        val z = payer(1500)
        // return and risk of a stock (stock metrics), five years
        val ohne = Aktienkennzahlen.calculate(z.kurs)!!
        val mit = Aktienkennzahlen.calculate(overallOf(z))!!
        assertTrue(mit.rendite1!! > ohne.rendite1!! + 0.03)
        assertTrue(mit.maxRueckgang >= ohne.maxRueckgang)
        // card return and risk (Analysis.risk) and metrics comparison (Risikokennzahlen)
        val r0 = Analysis.risk(z.kurs, start)!!
        val r1 = Analysis.risk(overallOf(z), start)!!
        assertTrue(r1.maxDrawdown >= r0.maxDrawdown)
        val k0 = Risikokennzahlen.computeFrom(z.kurs.map { it.close })!!
        val k1 = Risikokennzahlen.computeFrom(overallOf(z).map { it.close })!!
        assertTrue(k1.maxRueckgang >= k0.maxRueckgang)
    }

    @Test
    fun modelPortfoliosIncludeDistributions() {
        val z = payer(2300)
        val jetzt = z.kurs.last().t
        val anteile = listOf("A" to 1.0)
        val ohne = Strategien.metricsFor(mapOf("A" to z.kurs), anteile, jetzt)!!
        val mit = Strategien.metricsFor(mapOf("A" to overallOf(z)), anteile, jetzt)!!
        assertTrue(mit.renditePa - ohne.renditePa in 0.03..0.05)
        // an ETF without distribution stays the same
        val b = basisOf(2300)
        assertEquals(
            Strategien.metricsFor(mapOf("A" to b), anteile, jetzt)!!.renditePa,
            Strategien.metricsFor(mapOf("A" to Gesamtrendite.seriesOf(b, emptyList())), anteile, jetzt)!!.renditePa, 1e-12,
        )
    }

    @Test
    fun pricesUsedWithoutDividendData() {
        val k = basisOf(500)
        val g = Gesamtrendite.seriesOf(k, emptyList())
        assertEquals(k, g)
        assertNotNull(Aktienkennzahlen.calculate(g))
        assertEquals(emptyList<Candle>(), Gesamtrendite.seriesOf(emptyList(), listOf(start to 1.0)))
    }
}
