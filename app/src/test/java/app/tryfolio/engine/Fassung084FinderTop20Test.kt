package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.FinderTop20.Ende
import app.tryfolio.engine.FinderTop20.Stichtag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Version 0.84: review Top 20 per month (engine without network): format, freezing, return, series, carrying forward.
class Fassung084FinderTop20Test {

    private fun dayOf(d: String) = LocalDate.parse(d).toEpochDay()

    // daily candles: every calendar day from start on, price per day from f
    private fun seriesOf(start: String, tage: Int, f: (Int) -> Double): List<Candle> = (0 until tage).map { i ->
        val c = f(i)
        Candle((dayOf(start) + i) * FinderRueckblick.TAG_MS, c, c, c, c)
    }

    private fun referenceDay(t: String = "2020-01-31", kauf: String = "2020-02-03", k: List<String> = listOf("AAA", "BBB")) = Stichtag(
        t = t, kauf = kauf, ph = "C", soll = 500, gem = 450, bew = 440, ana = 95, dat = listOf(90, 80, 95, 100), k = k,
        p = k.map { 700 }, b = k.flatMap { listOf(70, 80, 50, 65) },
    )

    @Test
    fun phasesByCoverage() {
        assertEquals("A", FinderTop20.phase(0.01))
        assertEquals("A", FinderTop20.phase(0.62))
        assertEquals("B", FinderTop20.phase(0.70))
        assertEquals("B", FinderTop20.phase(0.84))
        assertEquals("C", FinderTop20.phase(0.85))
        assertEquals("C", FinderTop20.phase(0.99))
    }

    @Test
    fun formatWriteAndRead() {
        val kopf = FinderTop20.Kopf(
            stand = "2026-11-24", bis = "2026-11-23", mitgliederStand = "2026-08-18", gewichte = mapOf("BEWERTUNG" to 25.0),
            bereiche = listOf("BEWERTUNG"), vergleich = mapOf("spx" to "^SP500TR"), vergleichEnde = mapOf("spx" to Ende(15000.0, 7500.0, "2026-11-23")),
            kostenKauf = 10.0, phasen = mapOf("B" to 0.7, "C" to 0.85), werte = mapOf("AAA" to Ende(120.0, 100.0, "2026-11-23")),
        )
        val d = FinderTop20.Datei(kopf, listOf(referenceDay(), referenceDay("2020-02-28", "2020-03-02")))
        val text = FinderTop20.writeOut(d)
        // one row per reference date
        assertEquals(2, text.lines().count { it.startsWith("{\"t\":") })
        val zurueck = FinderTop20.readFrom(text)
        assertNotNull(zurueck)
        assertEquals(d, zurueck)
        assertNull(FinderTop20.readFrom("kein json"))
        assertNull(FinderTop20.readFrom("{\"schema\":1}"))
    }

    @Test
    fun freezingKeepsOldList() {
        val alt = referenceDay(k = listOf("AAA", "BBB")).copy(r = listOf(0.1, 0.05, 0.04, 0.06))
        val neuAndereListe = referenceDay(k = listOf("ZZZ", "YYY")).copy(ph = "A", ik = listOf(10.0, 20.0), r = listOf(0.3, 0.2, 0.1, 0.15), qp = listOf(1100, 1300))
        val dazu = referenceDay("2020-02-28", "2020-03-02")
        val aus = FinderTop20.mergeEntries(listOf(alt), listOf(dazu, neuAndereListe))
        assertEquals(listOf("2020-01-31", "2020-02-28"), aus.map { it.t })
        // list, phase and points stay, performance is new
        assertEquals(listOf("AAA", "BBB"), aus[0].k)
        assertEquals("C", aus[0].ph)
        assertEquals(listOf(0.3, 0.2, 0.1, 0.15), aus[0].r)
        assertEquals(listOf(1100, 1300), aus[0].qp)
        assertEquals(dazu, aus[1])
        // without new calculation the old reference date stays entirely
        assertEquals(listOf(alt), FinderTop20.mergeEntries(listOf(alt), emptyList()))
    }

    @Test
    fun gridEveryThreeMonthsAndEnd() {
        val g = FinderTop20.weeklyGrid(dayOf("2020-02-03"), dayOf("2021-01-15"))
        assertEquals(listOf(dayOf("2020-05-03"), dayOf("2020-08-03"), dayOf("2020-11-03"), dayOf("2021-01-15")), g)
        // end of data before the first quarter mark: only the end
        assertEquals(listOf(dayOf("2020-03-01")), FinderTop20.weeklyGrid(dayOf("2020-02-03"), dayOf("2020-03-01")))
    }

    @Test
    fun equalWeightedPerformanceWithCostsAndComparison() {
        val kauf = "2020-02-03"
        // AAA doubles, BBB stays the same, average additionally CCC (halved)
        val a = seriesOf("2020-01-01", 400) { i -> if (i < 33) 100.0 else 100.0 + (i - 33) * (100.0 / 366) }
        val b = seriesOf("2020-01-01", 400) { 50.0 }
        val c = seriesOf("2020-01-01", 400) { i -> if (i < 60) 10.0 else 5.0 }
        val spx = seriesOf("2020-01-01", 400) { i -> 1000.0 + i }
        val msci = seriesOf("2020-01-01", 400) { 80.0 }
        val bis = dayOf("2020-01-01") + 399
        val s = referenceDay(t = "2020-01-31", kauf = kauf)
        val l = FinderTop20.performanceScore(s, bis, listOf(a, b), spx, msci, listOf(a, b, c), 0.001)
        val endeA = a.last().close / a[33].close
        // portfolio: mean of (endeA, 1) times (1 - costs)
        assertEquals(((endeA + 1.0) / 2.0 * 0.999) - 1.0, l.r[0]!!, 0.0001)
        assertEquals(spx.last().close / spx[33].close - 1.0, l.r[1]!!, 0.0001)
        assertEquals(0.0, l.r[2]!!, 0.0001)
        assertEquals((endeA + 1.0 + 0.5) / 3.0 - 1.0, l.r[3]!!, 0.0001)
        assertEquals(2, l.nr)
        assertEquals(3, l.nd)
        assertEquals(0, l.ne)
        assertEquals("AAA", l.best[0])
        assertEquals("BBB", l.schlecht[0])
        // S&P 500 TR rises here only little, about 1 percent per 10 days, AAA beats it, BBB does not
        assertEquals(1, l.ue)
        // series: quarter marks and end, initial value 100 corresponds to 1000
        assertEquals(FinderTop20.weeklyGrid(dayOf(kauf), bis).size, l.qp.size)
        assertEquals(Math.round(((endeA + 1.0) / 2.0 * 0.999) * 1000.0).toInt(), l.qp.last())
        assertEquals(2, l.ik.size)
        assertEquals(100.0 + 0.0, l.ik[0]!!, 0.0001)
    }

    @Test
    fun departedStockStaysAtLastPrice() {
        // BBB ends in June 2020 at 40 (purchase at 50), counts as delisted afterwards
        val b = seriesOf("2020-01-01", 160) { if (it < 40) 50.0 else 40.0 }
        val a = seriesOf("2020-01-01", 400) { 100.0 }
        val spx = seriesOf("2020-01-01", 400) { 1000.0 }
        val bis = dayOf("2020-01-01") + 399
        val l = FinderTop20.performanceScore(referenceDay(), bis, listOf(a, b), spx, spx, listOf(a, b), 0.0)
        assertEquals(1, l.ne)
        assertEquals(-0.1, l.r[0]!!, 0.0001)
    }

    @Test
    fun stockWithoutPriceOnBuyDayDoesNotCount() {
        val a = seriesOf("2020-01-01", 400) { 100.0 }
        val spx = seriesOf("2020-01-01", 400) { 1000.0 }
        val bis = dayOf("2020-01-01") + 399
        // series begins only after the purchase date
        val spaet = seriesOf("2020-06-01", 200) { 10.0 }
        val l = FinderTop20.performanceScore(referenceDay(), bis, listOf(a, spaet), spx, spx, listOf(a), 0.0)
        assertEquals(1, l.nr)
        assertNull(l.ik[1])
        assertEquals(0.0, l.r[0]!!, 0.0001)
    }

    @Test
    fun perYearOnlyFromOneYear() {
        assertNull(FinderTop20.perYear(0.5, 0.9))
        assertNull(FinderTop20.perYear(null, 5.0))
        assertEquals(0.1, FinderTop20.perYear(1.1 * 1.1 - 1.0, 2.0)!!, 1e-9)
        val s = referenceDay(kauf = "2020-02-03")
        assertEquals(1.0, FinderTop20.yearsOf(s, "2021-02-02"), 0.01)
    }

    @Test
    fun portfolioTodayContinuesWithCurrentPrices() {
        // index on the purchase date 100 and 50, at the end of data 150 and 50, closing price 120 and 40
        val s = referenceDay().copy(ik = listOf(100.0, 50.0), ks = 2000.0)
        val werte = mapOf("AAA" to Ende(150.0, 120.0, "2026-11-23"), "BBB" to Ende(50.0, 40.0, "2026-11-23"))
        // without today's prices: (1.5 + 1.0) / 2
        assertEquals(1.25, FinderTop20.portfolioToday(s, werte, "2026-11-23", emptyMap(), 0.0)!!, 1e-9)
        // AAA +10 percent, BBB -50 percent: (1.5 * 1.1 + 1.0 * 0.5) / 2, after costs 0.1 percent
        val heute = mapOf("AAA" to 132.0, "BBB" to 20.0)
        assertEquals((1.65 + 0.5) / 2.0 * 0.999, FinderTop20.portfolioToday(s, werte, "2026-11-23", heute, 0.001)!!, 1e-9)
        // delisted stock: final value stays, even if a price is available
        val alt = werte + ("BBB" to Ende(50.0, 40.0, "2024-05-01"))
        assertEquals((1.65 + 1.0) / 2.0, FinderTop20.portfolioToday(s, alt, "2026-11-23", heute, 0.0)!!, 1e-9)
        // stock without price on the purchase date is missing, the others carry everything
        val ohne = s.copy(ik = listOf(100.0, null))
        assertEquals(1.65, FinderTop20.portfolioToday(ohne, werte, "2026-11-23", heute, 0.0)!!, 1e-9)
        assertNull(FinderTop20.portfolioToday(s.copy(ik = emptyList()), werte, "2026-11-23", heute, 0.0))
        // comparison line
        assertEquals(15000.0 * 1.02 / 10000.0, FinderTop20.benchmarkReturnToday(10000.0, Ende(15000.0, 7500.0, "2026-11-23"), 7650.0)!!, 1e-9)
        assertEquals(1.5, FinderTop20.benchmarkReturnToday(10000.0, Ende(15000.0, 7500.0, "2026-11-23"), null)!!, 1e-9)
        assertNull(FinderTop20.benchmarkReturnToday(null, Ende(1.0, 1.0, "2026-11-23"), 1.0))
    }

    @Test
    fun summaryByPhaseWithMedian() {
        fun s(t: String, kauf: String, ph: String, r: Double, spx: Double) = referenceDay(t, kauf).copy(ph = ph, r = listOf(r, spx, 0.0, 0.0))
        val st = listOf(
            s("2012-01-31", "2012-02-01", "A", 5.0, 4.0),
            s("2013-01-31", "2013-02-01", "C", 2.0, 2.5),
            s("2019-01-31", "2019-02-01", "C", 1.0, 0.8),
            s("2026-09-30", "2026-10-01", "C", 0.02, 0.03),
        )
        val z = FinderTop20.summarize(st, "2026-11-23")
        assertEquals(4, z.anzahl)
        assertEquals(2, z.schlagen)
        assertEquals((1.0 - 0.5 + 0.2 - 0.01) / 4.0, z.mittel!!, 1e-9)
        // median of -0.5 / -0.01 / 0.2 / 1.0
        assertEquals((-0.01 + 0.2) / 2.0, z.median!!, 1e-9)
        // per year only from one year on: the last reference date does not count
        assertEquals(3, z.anzahlProJahr)
        val c = FinderTop20.summarize(st, "2026-11-23", "C")
        assertEquals(3, c.anzahl)
        assertEquals(1, c.schlagen)
        assertTrue(FinderTop20.summarize(emptyList(), "2026-11-23").mittel == null)
    }

    @Test
    fun roundingToFourDecimals() {
        assertEquals(1234.0, FinderTop20.significantDigits(1234.4), 0.0)
        assertEquals(12.35, FinderTop20.significantDigits(12.3456), 1e-9)
        assertEquals(0.1235, FinderTop20.significantDigits(0.123456), 1e-12)
        assertEquals(-0.1235, FinderTop20.significantDigits(-0.123456), 1e-12)
        assertEquals(0.0, FinderTop20.significantDigits(0.0), 0.0)
        // error in the ratio below 0.05 percent
        val x = 187.4321
        assertTrue(Math.abs(FinderTop20.significantDigits(x) / x - 1.0) < 0.0005)
    }
}
