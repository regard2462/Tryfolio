package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// Margin backtest: hand calculations for threshold, interest accrual, margin call top-up, forced sale and total loss.
class MarginBacktestTest {
    private val tag = 86_400_000L
    private val d0 = 19_000L

    // Points (day since start, basket level)
    private fun seriesOf(vararg p: Pair<Int, Double>) = p.map { (d0 + it.first) * tag to it.second }

    // 20 days at 1.0, then one step to (day, level)
    private fun flatThen(tagNr: Int, stand: Double, vararg weitere: Pair<Int, Double>) =
        seriesOf(*((0..19).map { it to 1.0 } + (tagNr to stand) + weitere.toList()).toTypedArray())

    private fun turnOn(r: List<Pair<Long, Double>>, hebel: Double, deckung: Double, start: Double = 1.0, zins: Double = 0.0, aufschlag: Double = 0.0,
                    zinsreihe: List<Pair<Long, Double>> = emptyList()) =
        MarginBacktest.calculateIt(MarginBacktest.Eingabe(r, hebel, deckung, start, zinsreihe, zins, aufschlag))

    @Test
    fun thresholdLeverage2Coverage25() {
        // 1 - (2 - 1) / (2 x 0,75) = 1 - 1 / 1,5 = 1/3
        assertEquals(1.0 / 3.0, MarginBacktest.declineUntilCall(2.0, 0.25)!!, 1e-12)
        // Leverage 3: 1 - 2 / (3 x 0.75) = 1 - 2 / 2.25 = 1/9
        assertEquals(1.0 / 9.0, MarginBacktest.declineUntilCall(3.0, 0.25)!!, 1e-12)
        // Leverage 1.5, margin ratio 10 percent: 1 - 0.5 / (1.5 x 0.9) = 1 - 0.37037 = 0.62963
        assertEquals(1.0 - 0.5 / 1.35, MarginBacktest.declineUntilCall(1.5, 0.10)!!, 1e-12)
    }

    @Test
    fun thresholdEdgeCases() {
        // No call without a loan
        assertNull(MarginBacktest.declineUntilCall(1.0, 0.25))
        // Margin ratio at start equals minimum margin (1/L = 50 percent): any decline triggers
        assertEquals(0.0, MarginBacktest.declineUntilCall(2.0, 0.5)!!, 1e-12)
        assertFalse(MarginBacktest.isUndercoveredAtStart(2.0, 0.5))
        // Above that the account is already under-margined at start: no threshold, no calculation
        assertTrue(MarginBacktest.isUndercoveredAtStart(2.0, 0.6))
        assertNull(MarginBacktest.declineUntilCall(2.0, 0.6))
        assertNull(turnOn(flatThen(21, 0.9), 2.0, 0.6))
        // Invalid inputs
        assertNull(turnOn(flatThen(21, 0.9), 0.5, 0.25))
        assertNull(turnOn(flatThen(21, 0.9), 2.0, 0.0))
    }

    @Test
    fun firstCallDayEqualsFirstDayBelowThreshold() {
        // Basket falls by 1 percentage point per day; without interest the call comes on the first day with level below 2/3
        val r = seriesOf(*(0..40).map { it to 1.0 - 0.01 * it }.toTypedArray())
        val e = turnOn(r, 2.0, 0.25)!!
        val schwelle = MarginBacktest.declineUntilCall(2.0, 0.25)!!
        val erster = (0..40).first { 1.0 - (1.0 - 0.01 * it) > schwelle }
        assertEquals(34, erster)
        assertEquals((d0 + 34) * tag, e.ersterCall!!.zeit)
        // Day before: level 0.67, margin ratio (1.34 - 1) / 1.34 = 25.37 percent, no call
        assertTrue(e.ersterCall!!.verhaeltnis < 0.25)
        assertEquals(0.32 / 1.32, e.ersterCall!!.verhaeltnis, 1e-12)
        // Exactly on the threshold (level 2/3) the margin ratio equals m and there is no call
        val auf = turnOn(flatThen(21, 2.0 / 3.0), 2.0, 0.25)!!
        assertTrue(auf.calls.isEmpty())
    }

    @Test
    fun marginCallAfterFortyPercentDrop() {
        // Starting capital 10,000, leverage 2, m = 25 percent: assets 20,000, loan 10,000. After minus 40 percent: assets 12,000,
        // equity 2,000, margin ratio 16.67 percent. Top-up 0.25 x 12,000 - 2,000 = 1,000, forced sale 12,000 - 2,000 / 0.25 = 4,000.
        val e = turnOn(flatThen(21, 0.6, 22 to 0.6), 2.0, 0.25, start = 10_000.0)!!
        assertEquals(1, e.calls.size)
        val c = e.ersterCall!!
        assertEquals((d0 + 21) * tag, c.zeit)
        assertEquals(12_000.0, c.vermoegen, 1e-6)
        assertEquals(10_000.0, c.kredit, 1e-6)
        assertEquals(2_000.0, c.eigen, 1e-6)
        assertEquals(1.0 / 6.0, c.verhaeltnis, 1e-12)
        assertEquals(1_000.0, c.ausgleich, 1e-6)
        assertEquals(4_000.0, c.verkauf, 1e-6)
        assertEquals(-0.4, c.korbSeitStart, 1e-12)
        assertFalse(c.totalverlust)
        // Sale is 1/m times the top-up
        assertEquals(c.ausgleich / 0.25, c.verkauf, 1e-9)
        // Afterwards 8,000 assets, 6,000 loan, 2,000 equity: margin ratio exactly 25 percent, no new call the following day
        assertEquals(2_000.0, e.endwert, 1e-6)
        assertEquals(4_000.0, e.verkauftGesamt, 1e-6)
        assertEquals(-0.8, e.rendite, 1e-12)
        // Top-up repays the loan: (2,000 + 1,000) / 12,000 = 25 percent
        assertEquals(0.25, (c.eigen + c.ausgleich) / c.vermoegen, 1e-12)
        // Sale: 2,000 / (12,000 - 4,000) = 25 percent
        assertEquals(0.25, c.eigen / (c.vermoegen - c.verkauf), 1e-12)
    }

    @Test
    fun interestAccrualByHand() {
        // Level stays 1.0, spacing 10 days, interest 3.6 percent: per step 3.6 % x 10 / 360 = 0.1 percent on the loan.
        // 20 steps: loan 1.001 to the power of 20, equity 2 - 1.001^20.
        val r = seriesOf(*(0..20).map { it * 10 to 1.0 }.toTypedArray())
        val e = turnOn(r, 2.0, 0.25, zins = 3.6)!!
        val kredit = 1.001.pow(20)
        assertEquals(2.0 - kredit, e.endwert, 1e-12)
        assertEquals(kredit - 1.0, e.zinsenGesamt, 1e-12)
        assertTrue(e.calls.isEmpty())
        // Surcharge of 0.4 percent on top: 4.0 percent, per step 0.11111 percent
        val m = turnOn(r, 2.0, 0.25, zins = 3.6, aufschlag = 0.4)!!
        assertEquals(2.0 - (1.0 + 0.04 * 10 / 360).pow(20), m.endwert, 1e-12)
        // Leverage 1: no loan, no interest
        val ohne = turnOn(r, 1.0, 0.25, zins = 3.6)!!
        assertEquals(1.0, ohne.endwert, 1e-12)
        assertEquals(0.0, ohne.zinsenGesamt, 0.0)
    }

    @Test
    fun rateSeriesIsReadDaily() {
        // Interest 0 until day 19, then 4 percent: the step from day 19 to day 379 (360 days) adds exactly 4 percent to the loan
        val zr = listOf((d0) to 0.0, (d0 + 19) to 4.0)
        // Level 0.70: loan 1.04, assets 1.40, equity 0.36, margin ratio 25.71 percent, no call
        val a = turnOn(flatThen(379, 0.70), 2.0, 0.25, zinsreihe = zr)!!
        assertTrue(a.calls.isEmpty())
        assertEquals(0.36, a.endwert, 1e-12)
        // Threshold with interest: 1.04 / (2 x 0.75) = 0.69333
        assertEquals(1.04 / 1.5, MarginBacktest.marginCallThreshold(2.0, 0.25, 1.04), 1e-12)
        // Level 0.69: assets 1.38, equity 0.34, margin ratio 24.64 percent: call. Top-up 0.25 x 1.38 - 0.34 = 0.005, sale 0.02
        val b = turnOn(flatThen(379, 0.69), 2.0, 0.25, zinsreihe = zr)!!
        val c = b.ersterCall!!
        assertEquals(1.04, c.kredit, 1e-12)
        assertEquals(0.005, c.ausgleich, 1e-12)
        assertEquals(0.02, c.verkauf, 1e-12)
        // Without interest there would be no call yet at 0.69: 0.69 is above 2/3
        assertTrue(turnOn(flatThen(379, 0.69), 2.0, 0.25)!!.calls.isEmpty())
    }

    @Test
    fun totalLossOnDailyJump() {
        // Leverage 3, m = 5 percent: assets 3, loan 2. Level 0.6: assets 1.8 are below the loan, equity minus 0.2
        val e = turnOn(flatThen(21, 0.6, 22 to 0.5), 3.0, 0.05)!!
        assertEquals((d0 + 21) * tag, e.totalverlustAm)
        val c = e.ersterCall!!
        assertTrue(c.totalverlust)
        assertEquals(0.2, c.fehlbetrag, 1e-12)
        assertEquals(0.0, e.endwert, 0.0)
        assertEquals(-1.0, e.rendite, 1e-12)
        assertEquals(-1.0, e.cagr ?: -1.0, 1e-12)
        assertEquals(-1.0, e.rueckgang, 1e-12)
        assertEquals(1, e.calls.size)
    }

    @Test
    fun secondCallAfterTheSale() {
        // After the sale the margin ratio is exactly at m, every further decline triggers again. Leverage 2, m = 25 percent, level 0.6:
        // assets 1.2, loan 1.0, equity 0.2, sale 0.4 (assets 0.8, loan 0.6). Then minus 10 percent to 0.54:
        // assets 0.72, equity 0.12, margin ratio 16.67 percent, sale 0.72 - 0.12 / 0.25 = 0.24
        val e = turnOn(flatThen(21, 0.6, 22 to 0.54), 2.0, 0.25)!!
        assertEquals(2, e.calls.size)
        assertEquals(0.24, e.calls[1].verkauf, 1e-12)
        assertEquals(0.12, e.endwert, 1e-12)
        assertEquals(0.64, e.verkauftGesamt, 1e-12)
    }

    @Test
    fun basketAppliesWithoutLoan() {
        val e = turnOn(flatThen(21, 0.8, 22 to 1.0), 1.0, 0.25, start = 100.0)!!
        assertTrue(e.calls.isEmpty())
        assertEquals(100.0, e.endwert, 1e-9)
        assertEquals(-0.2, e.rueckgang, 1e-12)
        assertEquals(1.0, e.tiefsteDeckung, 0.0)
        assertNull(e.schwelle)
    }

    @Test
    fun metricsFor() {
        // Without loan: level 1.21 after 730 days, years 730 / 365.25
        val r = seriesOf(*((0..19).map { it to 1.0 } + (730 to 1.21)).toTypedArray())
        val e = turnOn(r, 1.0, 0.25)!!
        assertEquals(0.21, e.rendite, 1e-12)
        assertEquals(1.21.pow(365.25 / 730.0) - 1.0, e.cagr!!, 1e-12)
        // With leverage 2 and interest 0: equity 1 + 2 x 0.21 = 1.42
        val m = turnOn(r, 2.0, 0.25)!!
        assertEquals(0.42, m.rendite, 1e-12)
        // No annual return below one year
        assertNull(turnOn(flatThen(100, 1.1), 2.0, 0.25)!!.cagr)
        // Sharpe agrees with the risk calculation on the same equity curve
        val welle = seriesOf(*(0..400).map { it to 1.0 + 0.02 * kotlin.math.sin(it / 7.0) + 0.0005 * it }.toTypedArray())
        val w = turnOn(welle, 2.0, 0.25, zins = 2.0)!!
        val direkt = Risiko.metricsFor(w.zeiten.indices.map { w.zeiten[it] to w.eigenkapital[it] }, 0.02)!!.sharpe
        assertNotNull(w.sharpe)
        assertEquals(direkt!!, w.sharpe!!, 1e-12)
    }

    @Test
    fun tooShortSeriesGivesNull() {
        assertNull(turnOn(seriesOf(0 to 1.0, 1 to 0.9), 2.0, 0.25))
    }
}
