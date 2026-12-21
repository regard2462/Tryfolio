package app.tryfolio.engine

import app.tryfolio.engine.Makroregime.Regime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

// Macro regime: direction of growth and inflation, four fields, mapping of the sectors from prices. All values invented.
class Fassung0112MakroRegimeTest {
    private val start = YearMonth.of(2015, 1)
    private fun m(i: Int) = start.plusMonths(i.toLong())

    // Series with a value per month number
    private fun seriesOf(n: Int, f: (Int) -> Double): Map<YearMonth, Double> = (0 until n).associate { m(it) to f(it) }

    // Price index with a fixed annual rate per month; from month knick on it accelerates by an additional extra percentage points per year
    private fun index(n: Int, rate: Double, knick: Int = Int.MAX_VALUE, extra: Double = 0.0): Map<YearMonth, Double> {
        var w = 100.0
        val aus = HashMap<YearMonth, Double>()
        for (i in 0 until n) {
            aus[m(i)] = w
            val r = if (i >= knick) rate + extra else rate
            w *= Math.pow(1 + r / 100, 1.0 / 12)
        }
        return aus
    }

    @Test fun fourQuadrants() {
        assertEquals(Regime.AUFSCHWUNG, Makroregime.regimeOf(true, false))
        assertEquals(Regime.UEBERHITZUNG, Makroregime.regimeOf(true, true))
        assertEquals(Regime.STAGFLATION, Makroregime.regimeOf(false, true))
        assertEquals(Regime.ABSCHWUNG, Makroregime.regimeOf(false, false))
    }

    @Test fun directionsOverSixMonths() {
        val cli = seriesOf(40) { 100.0 + it * 0.1 }
        assertEquals(true, Makroregime.isGrowthRising(cli, m(30)))
        val fallend = seriesOf(40) { 100.0 - it * 0.1 }
        assertEquals(false, Makroregime.isGrowthRising(fallend, m(30)))
        // equal counts as rising
        assertEquals(true, Makroregime.isGrowthRising(seriesOf(40) { 100.0 }, m(30)))
        // missing comparison month
        assertNull(Makroregime.isGrowthRising(cli, m(3)))
        val preise = index(60, 2.0, knick = 40, extra = 3.0)
        assertEquals(2.0, Makroregime.yearlyInflation(preise, m(30))!!, 0.01)
        assertEquals(true, Makroregime.isInflationRising(preise, m(50)))
        assertEquals(false, Makroregime.isInflationRising(index(60, 3.0, knick = 40, extra = -2.0), m(55)))
    }

    @Test fun regimeFromSeries() {
        val cli = seriesOf(60) { 100.0 + it * 0.1 }
        val preise = index(60, 2.0, knick = 45, extra = 3.0)
        val l = Makroregime.situationOf(cli, preise, m(59))!!
        assertEquals(Regime.UEBERHITZUNG, l.regime)
        assertEquals(m(59), l.monat)
        assertTrue(l.wachstumSteigt && l.inflationSteigt)
        // too old
        assertNull(Makroregime.situationOf(cli, preise, m(59).plusMonths(12)))
        // empty series
        assertNull(Makroregime.situationOf(emptyMap(), preise, m(59)))
    }

    @Test fun regimeTakesLatestMonthWithAllValues() {
        val cli = seriesOf(60) { 100.0 + it * 0.1 }.filterKeys { it <= m(57) }
        val preise = index(60, 2.0)
        assertEquals(m(57), Makroregime.situationOf(cli, preise, m(59))!!.monat)
    }

    @Test fun meanNeedsEnoughCountries() {
        val a = seriesOf(10) { 100.0 }
        val b = seriesOf(8) { 102.0 }
        val mit = Makroregime.meanOf(listOf(a, b), mindestens = 2)
        assertEquals(8, mit.size)
        assertEquals(101.0, mit.getValue(m(0)), 1e-9)
        assertEquals(10, Makroregime.meanOf(listOf(a, b)).size)
    }

    @Test fun cliFromDbnomicsWithFullHistory() {
        val text = """{"series":{"docs":[
            {"dimensions":{"REF_AREA":"USA"},"period":["2025-01","2025-02","2025-03"],"value":[99.5,"NA",100.2]},
            {"dimensions":{"REF_AREA":"G7"},"period":["2025-01"],"value":[100.0]}]}}"""
        val r = Makroregime.cliSeries(text, setOf("USA"))
        assertEquals(setOf("USA"), r.keys)
        assertEquals(2, r.getValue("USA").size)
        assertEquals(100.2, r.getValue("USA").getValue(YearMonth.of(2025, 3)), 1e-9)
        assertTrue(Makroregime.cliSeries("kaputt", setOf("USA")).isEmpty())
    }

    // Prices: sector A rises only in months after "Aufschwung" (upswing), sector B only after "Abschwung" (downturn); six others neutral.
    private fun daysOf(monate: Int, schritt: (Int) -> Double): List<Pair<Long, Double>> {
        var k = 100.0
        return (0 until monate).map { i ->
            k *= 1 + schritt(i) / 100
            val d = m(i).atDay(15).toEpochDay() * 86_400_000L
            d to k
        }
    }

    @Test fun assignmentFromPrices() {
        val n = 120
        // Regime changes every 12 months: upswing, downturn, ...
        val verlauf = (0 until n).associate { m(it) to if ((it / 12) % 2 == 0) Regime.AUFSCHWUNG else Regime.ABSCHWUNG }
        val kurse = HashMap<String, List<Pair<Long, Double>>>()
        // Return in month i depends on the regime of the previous month
        fun im(i: Int) = verlauf[m(i - 1)]
        kurse["A"] = daysOf(n) { i -> if (im(i) == Regime.AUFSCHWUNG) 2.0 else 0.0 }
        kurse["B"] = daysOf(n) { i -> if (im(i) == Regime.ABSCHWUNG) 2.0 else 0.0 }
        for (s in listOf("C", "D", "E", "F", "G", "H")) kurse[s] = daysOf(n) { 0.5 }
        val z = Makroregime.regimeAssignment(Regime.AUFSCHWUNG, verlauf, kurse)!!
        assertEquals("A", z.vorn.first().symbol)
        assertEquals("B", z.hinten.first().symbol)
        assertEquals(Makroregime.SPITZE, z.vorn.size)
        assertTrue(z.vorn.first().ueberrendite > 0.5)
        assertTrue(z.hinten.first().ueberrendite < 0)
        assertTrue(z.monate >= Makroregime.MIN_MONATE)
        val ab = Makroregime.regimeAssignment(Regime.ABSCHWUNG, verlauf, kurse)!!
        assertEquals("B", ab.vorn.first().symbol)
        assertEquals("A", ab.hinten.first().symbol)
    }

    @Test fun assignmentOnlyWithEnoughMonthsAndIndustries() {
        val n = 120
        val verlauf = (0 until n).associate { m(it) to Regime.AUFSCHWUNG }
        val kurse = ('A'..'H').associate { it.toString() to daysOf(n) { 0.5 } }
        assertNotNull(Makroregime.regimeAssignment(Regime.AUFSCHWUNG, verlauf, kurse))
        // the other regime never occurred
        assertNull(Makroregime.regimeAssignment(Regime.STAGFLATION, verlauf, kurse))
        // too few sectors
        assertNull(Makroregime.regimeAssignment(Regime.AUFSCHWUNG, verlauf, kurse.entries.take(4).associate { it.key to it.value }))
        // too few months of the regime
        val kurz = (0 until 8).associate { m(it) to Regime.AUFSCHWUNG }
        assertNull(Makroregime.regimeAssignment(Regime.AUFSCHWUNG, kurz, kurse))
    }

    @Test fun monthlyReturnsOnlyForConsecutiveMonths() {
        val tage = listOf(m(0), m(1), m(3)).mapIndexed { i, ym -> ym.atDay(20).toEpochDay() * 86_400_000L to 100.0 + i * 10 }
        val r = Makroregime.monthlyReturns(tage)
        assertEquals(1, r.size)
        assertEquals(10.0, r.getValue(m(1)), 1e-9)
    }
}
