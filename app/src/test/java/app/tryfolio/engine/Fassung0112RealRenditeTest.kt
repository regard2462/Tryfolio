package app.tryfolio.engine

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// Total return real: inflation adjustment with consumer prices, largest drawdown and rolling 10-year return.
// All values invented.
class Fassung0112RealRenditeTest {
    private val tag = PortfolioBacktest.TAG
    private fun ms(j: Int, m: Int, d: Int) = PortfolioBacktest.dayFrom(j, m, d) * tag
    private fun k(t: Long, v: Double) = Candle(t, v, v, v, v)

    // Middle of the month in ms, as Kaufkraft.Index assumes it for a monthly value
    private fun middleOf(j: Int, m: Int) = ms(j, m, 1) + PortfolioBacktest.monthLength(j, m) * tag / 2

    // Monthly index from 2010-01, every month with the fixed rate proz per year
    private fun pricesFor(proz: Double, monate: Int): Kaufkraft.Index {
        val f = (1.0 + proz / 100.0).pow(1.0 / 12.0)
        var w = 100.0
        val l = (0 until monate).map { i -> Kaufkraft.Monat("%04d-%02d".format(2010 + i / 12, i % 12 + 1), w).also { w *= f } }
        return Kaufkraft.Index(l)
    }

    // Weekly points from 2010-01-01 with a fixed rate proz per year
    private fun seriesOf(proz: Double, wochen: Int): List<Candle> {
        val f = (1.0 + proz / 100.0).pow(7.0 / 365.25)
        var w = 100.0
        val start = ms(2010, 1, 1)
        return (0 until wochen).map { i -> k(start + i * 7 * tag, w).also { w *= f } }
    }

    @Test fun realSeriesDividesByPriceDevelopment() {
        val nominal = listOf(k(middleOf(2012, 1), 100.0), k(middleOf(2013, 1), 150.0), k(middleOf(2014, 1), 200.0))
        val cpi = Kaufkraft.Index(
            listOf(Kaufkraft.Monat("2012-01", 100.0), Kaufkraft.Monat("2013-01", 110.0), Kaufkraft.Monat("2014-01", 125.0)),
        )
        val r = Gesamtrendite.realValue(nominal, cpi)!!
        assertEquals(100.0, r[0].close, 1e-9)
        assertEquals(150.0 / 1.10, r[1].close, 1e-9)
        assertEquals(160.0, r[2].close, 1e-9)
        // High, low and open coincide with the close
        assertEquals(r[2].close, r[2].high, 0.0)
    }

    @Test fun beforePriceIndexIsDroppedAndTooFewIsNull() {
        val cpi = Kaufkraft.Index(listOf(Kaufkraft.Monat("2013-01", 100.0), Kaufkraft.Monat("2014-01", 104.0)))
        val nominal = listOf(k(ms(2012, 6, 1), 100.0), k(ms(2013, 6, 1), 120.0), k(ms(2014, 6, 1), 130.0))
        assertEquals(2, Gesamtrendite.realValue(nominal, cpi)!!.size)
        assertNull(Gesamtrendite.realValue(nominal.take(1), cpi))
        assertNull(Gesamtrendite.realValue(listOf(k(ms(2011, 1, 1), 1.0), k(ms(2011, 2, 1), 2.0)), cpi))
    }

    @Test fun rollingTenYearReturnAndDrawdown() {
        // 15 years with 5 % per year, towards the end a crash of 40 % and recovery
        val r = seriesOf(5.0, 800).toMutableList()
        for (i in 700 until 730) r[i] = k(r[i].t, r[i].close * 0.6)
        val n = Gesamtrendite.returnKeyFigures(r)
        assertNotNull(n.maxRueckgang)
        assertTrue("Rueckgang ${n.maxRueckgang}", n.maxRueckgang!! < -39.0 && n.maxRueckgang!! > -41.0)
        assertNotNull(n.rendite10Median)
        assertTrue(n.rendite10Schlecht!! <= n.rendite10Median!!)
        // Windows that hit the crash at the end of the 10 years are below 5 %
        assertTrue(n.rendite10Schlecht!! < 4.9)
    }

    @Test fun smoothSeriesGivesExactReturnAndRealPurchasingPowerReturn() {
        val r = seriesOf(5.0, 800)
        val nominal = Gesamtrendite.returnKeyFigures(r)
        assertEquals(5.0, nominal.rendite10Median!!, 0.05)
        assertEquals(0.0, nominal.maxRueckgang!!, 1e-9)
        val cpi = pricesFor(2.0, 200)
        val real = Gesamtrendite.returnKeyFigures(r, true, "USD", cpi, null)!!
        assertEquals((1.05 / 1.02 - 1.0) * 100.0, real.rendite10Median!!, 0.1)
    }

    @Test fun tooShortHistoryGivesNoRollingReturn() {
        val n = Gesamtrendite.returnKeyFigures(seriesOf(5.0, 560))
        assertNull(n.rendite10Median)
        assertNull(n.rendite10Schlecht)
        assertNotNull(n.maxRueckgang)
    }

    @Test fun priceIndexByCurrency() {
        val us = pricesFor(3.0, 36)
        val eu = pricesFor(2.0, 36)
        assertSame(us, Gesamtrendite.priceIndexFor("USD", us, eu))
        assertSame(eu, Gesamtrendite.priceIndexFor(" eur", us, eu))
        assertNull(Gesamtrendite.priceIndexFor("GBp", us, eu))
        assertNull(Gesamtrendite.priceIndexFor(null, us, eu))
        assertNull(Gesamtrendite.priceIndexFor("USD", null, eu))
        // Real without a price index for the currency is null, nominal stays
        assertNull(Gesamtrendite.returnKeyFigures(seriesOf(5.0, 800), true, "GBp", us, eu))
        assertNotNull(Gesamtrendite.returnKeyFigures(seriesOf(5.0, 800), false, "GBp", us, eu))
    }

    @Test fun fredRowsWithGapsAreParsed() {
        val csv = "observation_date,CPIAUCSL\n2024-01-01,310.5\n2024-02-01,.\n2024-03-01,312.25\n"
        val m = Kaufkraft.parseFredSeries(csv)
        assertEquals(listOf("2024-01", "2024-03"), m.map { it.m })
        assertEquals(312.25, m[1].w, 0.0)
        assertTrue(Kaufkraft.FRED_USA.contains("id=CPIAUCSL"))
        assertEquals("U.S. Bureau of Labor Statistics", FredRegeln.seriesOwner("CPIAUCSL"))
    }
}
