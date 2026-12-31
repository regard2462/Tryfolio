package app.tryfolio.engine

import app.tryfolio.engine.Entnahmeplan.Plan
import app.tryfolio.engine.Entnahmeplan.Regel
import app.tryfolio.engine.HistorieJst.Art
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.EntnahmeTexte
import app.tryfolio.ui.PortfolioTool
import app.tryfolio.ui.WERKZEUG_GRUPPEN
import app.tryfolio.ui.toolShapes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// „Entnahmeplan“ tool (withdrawal plan): every withdrawal rule and the tax on small series that can be checked by hand,
// edge cases, saving up and target assets, the bundled returns, texts in both languages.
class Fassung078EntnahmeplanTest {
    private val e = Entnahmeplan

    private fun sequenceOf(vararg aktien: Double, inflation: Double = 0.0) =
        Entnahmeplan.Folge(aktien, DoubleArray(aktien.size), DoubleArray(aktien.size) { inflation })

    // Annual series from 1900 with equal return for stocks and the safe investment
    private fun seriesOf(n: Int, rendite: (Int) -> Double = { 0.0 }, inflation: Double = 0.0) =
        Entnahmeplan.Reihe("TEST", IntArray(n) { 1900 + it }, DoubleArray(n) { rendite(it) }, DoubleArray(n) { rendite(it) }, DoubleArray(n) { inflation })

    private fun planOf(v: Double, w: Double, jahre: Int, regel: Regel = Regel.FEST) = Plan(v, w, jahre, 1.0, 0.0, regel)

    // ------------------------------------------------------------ Rules

    @Test fun fixedAmountWithoutReturn() {
        val l = e.runOnce(planOf(100.0, 10.0, 10), sequenceOf(*DoubleArray(10)))
        assertArrayEquals(DoubleArray(11) { 100.0 - 10.0 * it }, l.vermoegen, 1e-9)
        assertArrayEquals(DoubleArray(10) { 10.0 }, l.entnahmen, 1e-9)
        assertNull(l.leerIm)
        // One euro more per year: in the tenth year it is no longer enough
        val knapp = e.runOnce(planOf(100.0, 11.0, 10), sequenceOf(*DoubleArray(10)))
        assertEquals(9, knapp.leerIm)
        assertEquals(1.0, knapp.entnahmen[9], 1e-9)
        assertEquals(0.0, knapp.vermoegen[10], 0.0)
    }

    @Test fun fixedAmountWithReturnCostsAndMix() {
        // Withdrawal at the start of the year, then 10 % return: (100 - 10) * 1.1 = 99; (99 - 10) * 1.1 = 97.9
        val l = e.runOnce(planOf(100.0, 10.0, 2), sequenceOf(0.10, 0.10))
        assertArrayEquals(doubleArrayOf(100.0, 99.0, 97.9), l.vermoegen, 1e-9)
        // Half stocks (+20 %), half safe (0 %), 1 % costs: 90 * 1.10 * 0.99 = 98.01
        val gemischt = e.runOnce(Plan(100.0, 10.0, 1, 0.5, 0.01), sequenceOf(0.20))
        assertEquals(98.01, gemischt.vermoegen[1], 1e-9)
    }

    @Test fun fixedPercentageWithBounds() {
        val f = sequenceOf(0.0, 0.0, 0.0)
        assertArrayEquals(doubleArrayOf(10.0, 9.0, 8.1), e.runOnce(planOf(100.0, 10.0, 3, Regel.PROZENT), f).entnahmen, 1e-9)
        // Floor 95 % of the need: 10; 9.5 instead of 9; 9.5 instead of 8.05
        val unten = e.runOnce(planOf(100.0, 10.0, 3, Regel.PROZENT).copy(untergrenze = 0.95), f)
        assertArrayEquals(doubleArrayOf(10.0, 9.5, 9.5), unten.entnahmen, 1e-9)
        // Ceiling 110 % of the need after a doubling: 10 % of 180 would be 18
        val oben = e.runOnce(planOf(100.0, 10.0, 2, Regel.PROZENT).copy(obergrenze = 1.1), sequenceOf(1.0, 0.0))
        assertArrayEquals(doubleArrayOf(10.0, 11.0), oben.entnahmen, 1e-9)
        // Without a limit the money never runs out
        assertNull(e.runOnce(planOf(100.0, 10.0, 3, Regel.PROZENT), sequenceOf(-0.5, -0.5, -0.5)).leerIm)
    }

    @Test fun remainingTermSpreadsAsAnnuity() {
        // Interest 0: a quarter, a third, half, everything
        val gleich = e.runOnce(planOf(100.0, 0.0, 4, Regel.RESTLAUFZEIT), sequenceOf(0.0, 0.0, 0.0, 0.0))
        assertArrayEquals(doubleArrayOf(25.0, 25.0, 25.0, 25.0), gleich.entnahmen, 1e-9)
        assertEquals(0.0, gleich.vermoegen[4], 1e-9)
        // Interest 10 % and 10 % return: two equal instalments of 100 * 1.1 / 2.1
        val mitZins = e.runOnce(planOf(100.0, 0.0, 2, Regel.RESTLAUFZEIT).copy(zins = 0.10), sequenceOf(0.10, 0.10))
        assertArrayEquals(doubleArrayOf(110.0 / 2.1, 110.0 / 2.1), mitZins.entnahmen, 1e-9)
        assertEquals(1.0, e.annuityFactor(0.05, 1), 0.0)
        assertEquals(0.1, e.annuityFactor(0.0, 10), 1e-12)
    }

    @Test fun guardrailsCutAndRaise() {
        // Halving in the first year: 5 / 47.5 is more than 20 % above 5 %, so 10 % less
        val runter = e.runOnce(planOf(100.0, 5.0, 20, Regel.LEITPLANKEN), sequenceOf(-0.5, *DoubleArray(19)))
        assertEquals(5.0, runter.entnahmen[0], 1e-9)
        assertEquals(4.5, runter.entnahmen[1], 1e-9)
        // Doubling: 5 / 190 is more than 20 % below 5 %, so 10 % more
        val hoch = e.runOnce(planOf(100.0, 5.0, 20, Regel.LEITPLANKEN), sequenceOf(1.0, *DoubleArray(19)))
        assertEquals(5.5, hoch.entnahmen[1], 1e-9)
        // Within the band the withdrawal stays
        val ruhig = e.runOnce(planOf(100.0, 5.0, 20, Regel.LEITPLANKEN), sequenceOf(0.05, *DoubleArray(19)))
        assertEquals(5.0, ruhig.entnahmen[1], 1e-9)
        // In the last 15 years there are no more cuts
        val spaet = e.runOnce(planOf(100.0, 5.0, 15, Regel.LEITPLANKEN), sequenceOf(-0.5, *DoubleArray(14)))
        assertEquals(5.0, spaet.entnahmen[1], 1e-9)
    }

    @Test fun guardrailsSkipInflationAfterLossYear() {
        // Real -50 % at 10 % inflation: nominal loss, rate above the initial one. The withdrawal loses the inflation
        // (5 / 1.1) and is then cut by 10 %.
        val l = e.runOnce(planOf(100.0, 5.0, 20, Regel.LEITPLANKEN), sequenceOf(-0.5, *DoubleArray(19), inflation = 0.10))
        assertEquals(5.0 / 1.1 * 0.9, l.entnahmen[1], 1e-9)
        // Real -5 % at 10 % inflation is a nominal gain: full adjustment, rate 5 / 90.25 within the band
        val gewinn = e.runOnce(planOf(100.0, 5.0, 20, Regel.LEITPLANKEN), sequenceOf(-0.05, *DoubleArray(19), inflation = 0.10))
        assertEquals(5.0, gewinn.entnahmen[1], 1e-9)
    }

    // ------------------------------------------------------------ Tax

    @Test fun saleWithTax() {
        // Half of the proceeds is gain, rate 25 %: gross = 1000 / (1 - 0.125)
        val v = e.saleOf(1_000.0, 10_000.0, 5_000.0, 0.25, 0.0, 0.0)
        assertEquals(1_000.0 / 0.875, v.brutto, 1e-9)
        assertEquals(v.brutto * 0.5 * 0.25, v.steuer, 1e-9)
        assertEquals(1_000.0, v.netto, 1e-9)
        // Allowance 100: gross = (1000 - 25) / 0.875, tax on the gain above 100
        val frei = e.saleOf(1_000.0, 10_000.0, 5_000.0, 0.25, 0.0, 100.0)
        assertEquals(975.0 / 0.875, frei.brutto, 1e-9)
        assertEquals((frei.brutto * 0.5 - 100.0) * 0.25, frei.steuer, 1e-9)
        // Gain below the allowance: no tax
        assertEquals(0.0, e.saleOf(100.0, 10_000.0, 5_000.0, 0.25, 0.0, 100.0).steuer, 0.0)
        // Partial exemption 30 %: only 70 % of the gain counts
        val tf = e.saleOf(1_000.0, 10_000.0, 5_000.0, 0.25, 0.30, 0.0)
        assertEquals(1_000.0 / (1.0 - 0.25 * 0.5 * 0.7), tf.brutto, 1e-9)
        // Holding at a loss: no tax
        assertEquals(0.0, e.saleOf(1_000.0, 10_000.0, 12_000.0, 0.25, 0.0, 0.0).steuer, 0.0)
        // Holding not enough: everything is sold, net stays below
        val alles = e.saleOf(1_000.0, 800.0, 400.0, 0.25, 0.0, 0.0)
        assertEquals(800.0, alles.brutto, 0.0)
        assertEquals(700.0, alles.netto, 1e-9)
    }

    @Test fun runWithTax() {
        val steuer = Entnahmeplan.Steuer(0.25, 0.0, 0.0, 0.5)
        val l = e.runOnce(Plan(10_000.0, 1_000.0, 2, 1.0, 0.0, steuer = steuer), sequenceOf(0.0, 0.0))
        // Year 1: gross 1142.857; the cost basis falls in the same ratio, the gain share stays 50 %
        val brutto = 1_000.0 / 0.875
        assertEquals(10_000.0 - brutto, l.vermoegen[1], 1e-9)
        assertEquals(10_000.0 - 2 * brutto, l.vermoegen[2], 1e-9)
        assertEquals(2 * (brutto - 1_000.0), l.steuern, 1e-9)
        assertArrayEquals(doubleArrayOf(1_000.0, 1_000.0), l.entnahmen, 1e-9)
        // Partial exemption applies only to the stock share: half stocks, half effect
        val halb = e.runOnce(Plan(10_000.0, 1_000.0, 1, 0.5, 0.0, steuer = steuer.copy(teilfreistellung = 0.30)), sequenceOf(0.0))
        assertEquals(10_000.0 - 1_000.0 / (1.0 - 0.25 * 0.5 * 0.85), halb.vermoegen[1], 1e-9)
        // Inflation shrinks the cost basis in purchasing power: with no gain at the start one arises in the second year
        val ohne = e.runOnce(Plan(10_000.0, 1_000.0, 2, 1.0, 0.0, steuer = steuer.copy(gewinnanteil = 0.0)), sequenceOf(0.0, 0.0, inflation = 0.10))
        assertEquals(9_000.0, ohne.vermoegen[1], 1e-9)
        assertTrue(ohne.steuern > 0.0)
        assertEquals(1_000.0 / (1.0 - 0.25 * (1.0 - 1.0 / 1.1)), 9_000.0 - ohne.vermoegen[2], 1e-9)
    }

    // ------------------------------------------------------------ Edge cases

    @Test fun withdrawalPlanEdgeCases() {
        val r = seriesOf(80)
        // Withdrawal 0: the money always lasts, the assets remain
        val null0 = e.historicalSimulation(r, planOf(100.0, 0.0, 30))!!
        assertEquals(null0.faelle, null0.reicht)
        assertEquals(100.0, null0.p50[30], 1e-9)
        // Assets 0: never lasts, nothing is paid out
        val leer = e.historicalSimulation(r, planOf(0.0, 10.0, 30))!!
        assertEquals(0, leer.reicht)
        assertEquals(0, leer.schlechtLeerIm)
        assertEquals(0.0, leer.entMin, 0.0)
        // Assets 0 and withdrawal 0: nothing is missing
        assertEquals(51, e.historicalSimulation(r, planOf(0.0, 0.0, 30))!!.reicht)
        // Duration longer than the data or than the upper limit: no result
        assertNull(e.historicalSimulation(seriesOf(40), planOf(100.0, 1.0, 50)))
        assertNull(e.historicalSimulation(r, planOf(100.0, 1.0, 61)))
        assertNull(e.maxWithdrawal(seriesOf(40), planOf(100.0, 1.0, 50), 1.0))
        assertNull(e.targetWealth(seriesOf(40), planOf(0.0, 1.0, 50)))
        assertNull(e.sampledRun(r, planOf(100.0, 1.0, 61)))
        // Too few start years: 30 years in 40 years of data give only 11
        assertNull(e.historicalSimulation(seriesOf(40), planOf(100.0, 1.0, 30)))
        assertEquals(0.0, e.maxWithdrawal(r, planOf(0.0, 1.0, 30), 1.0)!!, 0.0)
        assertEquals(0.0, e.targetWealth(r, planOf(0.0, 0.0, 30))!!, 0.0)
    }

    @Test fun startsAndSequences() {
        // Gap after the third year
        val r = Entnahmeplan.Reihe("X", intArrayOf(1900, 1901, 1902, 1904, 1905), DoubleArray(5), DoubleArray(5), DoubleArray(5))
        assertArrayEquals(intArrayOf(0, 1, 3), e.starts(r, 2))
        assertArrayEquals(intArrayOf(0), e.starts(r, 3))
        assertEquals(0, e.starts(r, 4).size)
        assertEquals(0, e.starts(r, 0).size)
        // Monthly series: twelve periods are chained into a year, every month is a start
        val m = Entnahmeplan.Reihe("M", IntArray(36) { 1900 * 12 + it }, DoubleArray(36) { 0.01 }, DoubleArray(36), DoubleArray(36), perJahr = 12)
        assertEquals(13, e.starts(m, 2).size)
        val f = e.sequenceOf(m, 5, 2)
        assertEquals(2, f.jahre)
        assertEquals(Math.pow(1.01, 12.0) - 1.0, f.aktien[1], 1e-12)
        assertEquals(1900, m.yearFor(11))
        assertEquals(1901, m.yearFor(12))
        assertEquals(Math.pow(1.01, 12.0) - 1.0, e.meanReturn(m, 1.0, 0.0), 1e-12)
    }

    // ------------------------------------------------------------ Evaluation

    @Test fun historicalCountsAndFindsWorstStart() {
        // Only the year 1910 loses 50 %, otherwise 0 %: whoever starts in 1910 loses the most
        val r = seriesOf(60, { if (it == 10) -0.5 else 0.0 })
        val x = e.historicalSimulation(r, planOf(100.0, 5.0, 20))!!
        assertEquals(41, x.faelle)
        assertEquals(1900, x.ersterStart)
        assertEquals(1940, x.letzterStart)
        // Start 1910: (100 - 5) / 2 = 47.5 last for nine more years, in the eleventh year (counting from 0: 10) money is missing.
        // Start 1909 lasts one year longer: (95 - 5) / 2 = 45 last for nine years after the second.
        assertEquals(1910, x.schlechtStart)
        assertEquals(10, x.schlechtLeerIm)
        // Without the slump in the period it is exactly enough (20 * 5 = 100): the 30 starts from 1911
        assertEquals(30, x.reicht)
        assertEquals(100.0, x.p50[0], 0.0)
        assertEquals(5.0, x.entMedian, 1e-9)
        assertEquals(0.0, x.entMin, 1e-9)
    }

    @Test fun maxWithdrawalAndTargetWealth() {
        val r = seriesOf(80)
        // Without return exactly assets / years holds
        assertEquals(100.0 / 30, e.maxWithdrawal(r, planOf(100.0, 1.0, 30), 1.0)!!, 1e-6)
        assertEquals(300.0, e.targetWealth(r, planOf(0.0, 10.0, 30))!!, 1e-6)
        // Fixed percentage without a limit sustains every rate
        assertEquals(100.0, e.maxWithdrawal(r, planOf(100.0, 1.0, 30, Regel.PROZENT), 1.0)!!, 1e-6)
        // With one bad year: all paths demand less than 95 % of the paths
        val s = seriesOf(80, { if (it == 40) -0.5 else 0.0 })
        val alle = e.maxWithdrawal(s, planOf(100.0, 1.0, 20), 1.0)!!
        val teil = e.maxWithdrawal(s, planOf(100.0, 1.0, 20), 0.5)!!
        assertTrue(alle < teil)
        assertEquals(5.0, teil, 1e-6)
    }

    @Test fun blockSamplingIsDeterministicAndBounded() {
        val r = seriesOf(80, { if (it % 7 == 0) -0.3 else 0.08 })
        val p = planOf(100.0, 5.0, 30)
        val a = e.sampledRun(r, p)!!
        val b = e.sampledRun(r, p)!!
        assertEquals(Entnahmeplan.ZIEHUNGEN, a.verlaeufe)
        assertEquals(a.reicht, b.reicht)
        assertTrue(a.reicht in 1 until a.verlaeufe)
        assertEquals(Entnahmeplan.MAX_ZIEHUNGEN, e.sampledRun(r, p, verlaeufe = 1_000_000)!!.verlaeufe)
        assertEquals(Entnahmeplan.BLOCK_JAHRE, a.block)
        // Without return and without withdrawal every path suffices
        assertEquals(1.0, e.sampledRun(seriesOf(80), planOf(100.0, 0.0, 30))!!.anteil, 0.0)
    }

    @Test fun orderChangesTheResult() {
        val f = sequenceOf(-0.5, 0.0, 1.0)
        val p = planOf(100.0, 10.0, 3)
        // (100-10)*0.5 = 45; 35; (35-10)*2 = 50   versus   (100-10)*2 = 180; 170; (170-10)*0.5 = 80
        assertEquals(50.0, e.runOnce(p, f).vermoegen[3], 1e-9)
        assertEquals(80.0, e.runOnce(p, f.reversedSequence()).vermoegen[3], 1e-9)
    }

    // ------------------------------------------------------------ Saving up

    @Test fun accumulatingWithoutReturn() {
        val r = seriesOf(80)
        // 100 a month up to 12,000: exactly ten years in every path
        val a = e.accumulationPhase(r, 0.0, 0.0, 100.0, 12_000.0, 1.0, 0.0)!!
        assertEquals(60, a.horizont)
        assertEquals(21, a.faelle)
        assertEquals(21, a.erreicht)
        assertEquals(10.0, a.min!!, 1e-9)
        assertEquals(10.0, a.max!!, 1e-9)
        assertEquals(10.0, a.median!!, 1e-9)
        assertEquals(0.0, a.gewinnanteil!!, 1e-9)
        assertEquals(6_000.0, a.p50[5], 1e-9)
        // Starting value already at the target
        assertEquals(0.0, e.accumulationPhase(r, 500.0, 500.0, 0.0, 400.0, 1.0, 0.0)!!.max!!, 0.0)
        // Without savings rate and without return the target is never reached
        val nie = e.accumulationPhase(r, 100.0, 100.0, 0.0, 400.0, 1.0, 0.0)!!
        assertEquals(0, nie.erreicht)
        assertNull(nie.median)
        assertNull(nie.min)
        // Shorter series: the window shrinks until there are enough start years
        assertEquals(40, e.accumulationPhase(seriesOf(65), 0.0, 0.0, 100.0, 12_000.0, 1.0, 0.0)!!.horizont)
        assertNull(e.accumulationPhase(seriesOf(45), 0.0, 0.0, 100.0, 12_000.0, 1.0, 0.0))
        assertEquals(10, e.fullYears(10.0))
        assertEquals(11, e.fullYears(10.01))
    }

    @Test fun accumulatingWithReturnAndGainShare() {
        // 1 % a month is an annual return of 1.01^12 - 1; after twelve months at 100 a month: future value of an annuity
        val r = seriesOf(80, { Math.pow(1.01, 12.0) - 1.0 })
        val endwert = 100.0 * (Math.pow(1.01, 12.0) - 1.0) / 0.01
        val a = e.accumulationPhase(r, 0.0, 0.0, 100.0, endwert - 1e-6, 1.0, 0.0)!!
        assertEquals(1.0, a.max!!, 1e-9)
        assertEquals(1.0 - 1_200.0 / endwert, a.gewinnanteil!!, 1e-6)
    }

    @Test fun freedomLinksGoalAndPath() {
        val r = seriesOf(80)
        val ohne = e.financialFreedom(r, 0.0, 0.0, 1_000.0, planOf(0.0, 12_000.0, 30))!!
        assertEquals(360_000.0, ohne.ziel, 1e-3)
        assertEquals(30.0, ohne.ansparen.median!!, 1.0 / 12 + 1e-9)
        // With tax and inflation the same withdrawal needs more assets
        val teuer = seriesOf(80, inflation = 0.03)
        val mit = e.financialFreedom(teuer, 0.0, 0.0, 1_000.0, planOf(0.0, 12_000.0, 30).copy(steuer = Entnahmeplan.Steuer(0.26375, 0.3, 1_000.0, 0.0)))!!
        assertTrue(mit.ziel > 360_000.0)
        assertTrue(mit.ansparen.gewinnanteil!! > 0.0)
    }

    // ------------------------------------------------------------ Country returns (invented table)

    private val jst get() = JstTestdaten.datei

    @Test fun seriesFromTheTable() {
        val k = e.countryIds(jst)
        assertEquals("USA", k[0])
        assertEquals(Entnahmeplan.WELT, k[1])
        assertTrue(k.size >= 10)
        assertFalse("CAN" in k)
        val usa = e.seriesOf(jst, "USA")!!
        // Every year of the series has all three values of the table
        val land = jst.laender.getValue("USA")
        for (i in usa.zeit.indices) {
            val j = usa.zeit[i]
            assertEquals(land.reihen.getValue(Art.AKTIEN)[j - land.von]!!, usa.aktien[i], 0.0)
            assertEquals(land.reihen.getValue(Art.ANLEIHEN)[j - land.von]!!, usa.sicher[i], 0.0)
            assertEquals(land.reihen.getValue(Art.INFLATION)[j - land.von]!!, usa.inflation[i], 0.0)
        }
        assertTrue(usa.zeit.size >= 140)
        assertNull(e.seriesOf(jst, "CAN"))
        assertNull(e.seriesOf(jst, "XXX"))
        assertTrue(e.seriesOf(jst, Entnahmeplan.WELT)!!.laender >= HistorieRechner.MIN_LAENDER)
    }

    @Test fun calculationWithHistoricalReturns() {
        val usa = e.seriesOf(jst, "USA")!!
        val p = Plan(1_000_000.0, 40_000.0, 30, 0.6, 0.002)
        val x = e.historicalSimulation(usa, p)!!
        assertTrue(x.faelle >= 100)
        assertTrue(x.anteil > 0.5 && x.anteil <= 1.0)
        // More withdrawal suffices less often, less more often
        assertTrue(e.historicalSimulation(usa, p.copy(entnahme = 70_000.0))!!.reicht < x.reicht)
        assertTrue(e.historicalSimulation(usa, p.copy(entnahme = 20_000.0))!!.reicht >= x.reicht)
        val alle = e.maxWithdrawal(usa, p, 1.0)!!
        val teil = e.maxWithdrawal(usa, p, Entnahmeplan.ZIEL_ANTEIL)!!
        assertTrue(alle > 10_000.0 && alle <= teil && teil < 100_000.0)
        assertEquals(x.faelle, e.historicalSimulation(usa, p.copy(entnahme = alle))!!.reicht)
        // Target assets and maximum withdrawal are the same boundary seen from two sides
        val ziel = e.targetWealth(usa, p)!!
        assertEquals(40_000.0, e.maxWithdrawal(usa, p.copy(vermoegen = ziel), Entnahmeplan.ZIEL_ANTEIL)!!, 40.0)
        // Tax and costs cost assets
        val steuer = Entnahmeplan.Steuer(Steuerwerte.EINGEBAUT.jahre.getValue("2026").satz, 0.3, 1_000.0, 0.5)
        assertTrue(e.targetWealth(usa, p.copy(steuer = steuer))!! > ziel)
        assertTrue(e.targetWealth(usa, p.copy(kosten = 0.01))!! > ziel)
        // Guardrails cut in weak starts: the lowest withdrawal is below the first
        val gk = e.historicalSimulation(usa, p.copy(entnahme = 55_000.0, regel = Regel.LEITPLANKEN))!!
        assertTrue(gk.entMin < 55_000.0 && gk.entTief.size == 30)
        val rest = e.historicalSimulation(usa, p.copy(regel = Regel.RESTLAUFZEIT, zins = e.meanReturn(usa, 0.6, 0.002)))!!
        assertEquals(rest.faelle, rest.reicht)
        assertTrue(rest.entMin > 0.0 && rest.entMinJahr in 1..30)
        val f = e.financialFreedom(usa, 50_000.0, 40_000.0, 1_500.0, p.copy(steuer = steuer))!!
        assertTrue(f.ansparen.erreicht > 0 && f.ansparen.min!! < f.ansparen.max!!)
        assertNotNull(e.sampledRun(usa, p))
    }

    // ------------------------------------------------------------ Texts and place in the list

    @Test fun textsInBothLanguages() {
        assertEquals(EntnahmeTexte.keyOf(true), EntnahmeTexte.keyOf(false))
        Regel.entries.forEach { assertTrue(it.name, EntnahmeTexte.text(true, "regel." + it.name).isNotBlank()) }
        for (deutsch in listOf(true, false)) {
            EntnahmeTexte.keyOf(deutsch).forEach { k ->
                val t = EntnahmeTexte.text(deutsch, k)
                assertTrue(k, t.isNotBlank())
                // No dashes, no ellipses
                assertFalse(k, t.contains('–') || t.contains('—') || t.contains('…'))
            }
        }
        // Placeholders the same in both languages
        EntnahmeTexte.keyOf(true).forEach { k ->
            fun placeFor(deutsch: Boolean) = Regex("\\{\\d}").findAll(EntnahmeTexte.text(deutsch, k)).map { it.value }.toSet()
            assertEquals(k, placeFor(true), placeFor(false))
        }
        assertTrue(EntnahmeTexte.text(true, "hinweis").startsWith("Historisch und hypothetisch"))
        assertTrue(EntnahmeTexte.text(false, "hinweis").startsWith("Historical and hypothetical"))
        assertEquals("Entnahmeplan", De.ptTitle("WITHDRAWAL"))
        assertEquals("Withdrawal plan", En.ptTitle("WITHDRAWAL"))
        assertTrue(De.ptSubtitle("WITHDRAWAL").isNotBlank() && En.ptSubtitle("WITHDRAWAL").isNotBlank())
    }

    @Test fun placementAndSources() {
        assertTrue(WERKZEUG_GRUPPEN[1].second.any { PortfolioTool.WITHDRAWAL.name in it.werkzeuge })
        assertTrue(toolShapes("WITHDRAWAL").isNotEmpty())
        assertEquals(3, Entnahmeplan.QUELLEN.size)
        Entnahmeplan.QUELLEN.forEach { q -> assertTrue(q.name, q.url.startsWith("https://") && !q.url.contains(' ')) }
    }
}
