package app.tryfolio.engine

import app.tryfolio.engine.Entnahmeplan.Einkunft
import app.tryfolio.engine.Entnahmeplan.Folge
import app.tryfolio.engine.Entnahmeplan.NormalParameter
import app.tryfolio.engine.Entnahmeplan.Plan
import app.tryfolio.engine.Entnahmeplan.Regel
import app.tryfolio.engine.Entnahmeplan.Steuer
import app.tryfolio.engine.Entnahmeplan.Verfahren
import app.tryfolio.i18n.EntnahmeTexte
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// expansion of the withdrawal planner (waves 1 to 3): target ratio, flexible 75/100, Gompertz lifetime, strategy comparison,
// income in retirement, return haircut, bootstrap/normal distribution, Vorabpauschale, church tax, spending decline.
class Fassung084EntnahmeplanTest {

    private val e = Entnahmeplan

    private fun sequenceOf(vararg aktien: Double, sicher: Double = 0.0, inflation: Double = 0.0) =
        Folge(aktien, DoubleArray(aktien.size) { sicher }, DoubleArray(aktien.size) { inflation })

    private fun seriesOf(n: Int, aktien: (Int) -> Double = { 0.05 }, sicher: (Int) -> Double = { 0.01 }, inflation: Double = 0.02) =
        Entnahmeplan.Reihe(
            "TEST",
            IntArray(n) { 1900 + it },
            DoubleArray(n) { aktien(it) },
            DoubleArray(n) { sicher(it) },
            DoubleArray(n) { inflation },
        )

    // ------------------------------------------------------------ wave 1

    @Test fun selectableTargetRateIsMonotonic() {
        val r = seriesOf(90, aktien = { if (it % 9 == 0) -0.35 else 0.08 })
        val p = Plan(1_000_000.0, 40_000.0, 30, 0.8, 0.002)
        val entnahmen = Entnahmeplan.ZIELQUOTEN.map { q -> e.maxWithdrawal(r, p, q)!! }
        // higher target ratio requires lower or equal withdrawal
        for (i in 0 until entnahmen.size - 1) {
            assertTrue("Quote ${Entnahmeplan.ZIELQUOTEN[i]} vs ${Entnahmeplan.ZIELQUOTEN[i + 1]}", entnahmen[i] >= entnahmen[i + 1] - 1e-6)
        }
        assertTrue(entnahmen.first() > entnahmen.last())
        // target assets rise with the target ratio
        val z70 = e.targetWealth(r, p, 0.70)!!
        val z95 = e.targetWealth(r, p, 0.95)!!
        assertTrue(z95 >= z70)
        // freedom takes over the chosen target ratio
        val f80 = e.financialFreedom(r, 50_000.0, 50_000.0, 1_500.0, p, anteil = 0.80)!!
        val f95 = e.financialFreedom(r, 50_000.0, 50_000.0, 1_500.0, p, anteil = 0.95)!!
        assertTrue(f95.ziel >= f80.ziel)
    }

    @Test fun finalWealthPercentilesAndRigidVsFlexible() {
        val r = seriesOf(90, aktien = { if (it % 8 == 0) -0.30 else 0.07 })
        val p = Plan(1_000_000.0, 40_000.0, 30, 0.7, 0.002)
        val erg = e.historicalSimulation(r, p)!!
        assertTrue(erg.p25[30] <= erg.p50[30] + 1e-9)
        assertTrue(erg.p50[30] <= erg.p75[30] + 1e-9)
        // flexible (75 to 100 %) allows at least as much initial withdrawal as rigid
        val sf = e.fixedVsFlexible(r, p, 0.90)!!
        assertTrue(sf.flexibel >= sf.starr)
        assertTrue(sf.unterschiedAnteil >= 0.0)
        assertTrue(sf.flexibelMin <= sf.flexibel + 1e-6)
        assertTrue(sf.flexibelMin >= 0.0)
    }

    // ------------------------------------------------------------ wave 2

    @Test fun gompertzLifespanCalibratedToDestatisE65() {
        assertEquals(Lebensdauer.E65_MAENNER, Lebensdauer.remainingLifeExpectancy(65, Lebensdauer.Geschlecht.MAENNER), 0.05)
        assertEquals(Lebensdauer.E65_FRAUEN, Lebensdauer.remainingLifeExpectancy(65, Lebensdauer.Geschlecht.FRAUEN), 0.05)
        assertEquals(Lebensdauer.E65_GEMISCHT, Lebensdauer.remainingLifeExpectancy(65, Lebensdauer.Geschlecht.GEMISCHT), 0.05)
        // women have a higher survival probability than men
        val sMann = Lebensdauer.survivalProbability(65, 90, Lebensdauer.Geschlecht.MAENNER)
        val sFrau = Lebensdauer.survivalProbability(65, 90, Lebensdauer.Geschlecht.FRAUEN)
        assertTrue(sMann in 0.05..0.50)
        assertTrue(sFrau > sMann)
        // monotonically falling with target age
        assertEquals(1.0, Lebensdauer.survivalProbability(65, 65, Lebensdauer.Geschlecht.GEMISCHT), 1e-12)
        assertTrue(Lebensdauer.survivalProbability(65, 80, Lebensdauer.Geschlecht.GEMISCHT) > Lebensdauer.survivalProbability(65, 95, Lebensdauer.Geschlecht.GEMISCHT))
        // sum of the annual death probabilities + survival at the end = 1
        val n = 30
        val summeTod = (0 until n).sumOf { Lebensdauer.deathProbabilityInYear(65, it, Lebensdauer.Geschlecht.GEMISCHT) }
        val ueberlebt = Lebensdauer.survivalProbability(65, 65 + n, Lebensdauer.Geschlecht.GEMISCHT)
        assertEquals(1.0, summeTod + ueberlebt, 1e-9)
    }

    @Test fun mortalityWeightedRateAndSufficiencyPerYear() {
        val r = seriesOf(80, aktien = { if (it == 20) -0.5 else 0.0 }, sicher = { 0.0 }, inflation = 0.0)
        val erg = e.historicalSimulation(r, Plan(100.0, 5.0, 25, 1.0, 0.0))!!
        assertEquals(25, erg.reichtJeJahr.size)
        for (k in 0 until 24) {
            assertTrue(erg.reichtJeJahr[k] >= erg.reichtJeJahr[k + 1] - 1e-12)
        }
        assertEquals(erg.anteil, erg.reichtJeJahr.last(), 1e-12)
        val gew = Lebensdauer.mortalityWeightedRate(erg.reichtJeJahr, 65, Lebensdauer.Geschlecht.GEMISCHT)
        assertTrue(gew >= erg.anteil - 1e-9)
        assertTrue(gew <= 1.0)
        // edge cases
        assertEquals(1.0, Lebensdauer.mortalityWeightedRate(DoubleArray(30) { 1.0 }, 65, Lebensdauer.Geschlecht.MAENNER), 1e-9)
        assertEquals(0.0, Lebensdauer.mortalityWeightedRate(DoubleArray(30) { 0.0 }, 65, Lebensdauer.Geschlecht.FRAUEN), 1e-9)
        assertEquals(0.0, Lebensdauer.mortalityWeightedRate(DoubleArray(0), 65, Lebensdauer.Geschlecht.GEMISCHT), 0.0)
    }

    @Test fun strategyComparisonYieldsAllFiveRules() {
        val r = seriesOf(90, aktien = { if (it % 10 == 0) -0.25 else 0.07 })
        val p = Plan(1_000_000.0, 40_000.0, 30, 0.7, 0.002, zins = e.meanReturn(r, 0.7, 0.002))
        val v = e.compareStrategies(r, p, 0.90)
        assertEquals(listOf("FEST", "PROZENT", "LEITPLANKEN", "RESTLAUFZEIT", "FLEXIBEL"), v.map { it.kennung })
        v.forEach { ein ->
            assertTrue(ein.kennung, ein.hoechsteEntnahme > 0.0)
            assertTrue(ein.kennung, ein.niedrigsteEntnahme >= 0.0)
            assertTrue(ein.kennung, ein.restMitte >= 0.0)
        }
    }

    @Test fun retirementIncomeRelievesPortfolio() {
        // 100 euros assets, 10 euros need, 0 % return, 15 years: without pension empty in year 10
        val f = sequenceOf(*DoubleArray(15), inflation = 0.05)
        val ohne = e.runOnce(Plan(100.0, 10.0, 15, 1.0, 0.0, startAlter = 65), f)
        assertEquals(10, ohne.leerIm)
        // with 5 euros pension from age 65 (inflation-adjusted): only 5 euros from portfolio -> lasts the full 15 years (rest 25)
        val mitRente = e.runOnce(
            Plan(100.0, 10.0, 15, 1.0, 0.0, startAlter = 65, einkuenfte = listOf(Einkunft("Rente", 5.0, 65, true))),
            f,
        )
        assertNull(mitRente.leerIm)
        assertEquals(25.0, mitRente.vermoegen[15], 1e-6)
        assertEquals(10.0, mitRente.entnahmen[0], 1e-6)
        // later start (from age 70): effective only from year 5 -> less final assets than from 65
        val spaet = e.runOnce(
            Plan(100.0, 10.0, 15, 1.0, 0.0, startAlter = 65, einkuenfte = listOf(Einkunft("Rente", 5.0, 70, true))),
            f,
        )
        assertTrue(spaet.vermoegen[15] < mitRente.vermoegen[15])
        // without inflation adjustment at 5 % inflation: real pension shrinks, final assets are smaller
        val nominal = e.runOnce(
            Plan(100.0, 10.0, 15, 1.0, 0.0, startAlter = 65, einkuenfte = listOf(Einkunft("Miete", 5.0, 65, false))),
            f,
        )
        assertTrue(nominal.vermoegen[15] < mitRente.vermoegen[15])
    }

    // [RM-27] percentage rule with pension: the ratio applies only to the portfolio, the pension comes on top
    @Test fun percentRuleRateAppliesOnlyToPortfolio() {
        val f = sequenceOf(0.0, 0.0)
        // 100 euros, 10 need, 4 pension from the start: portfolio ratio 6 %. Previously the total spending was scaled (10, 9.4 total; portfolio 6, 5.4).
        val l = e.runOnce(Plan(100.0, 10.0, 2, 1.0, 0.0, Regel.PROZENT, startAlter = 65, einkuenfte = listOf(Einkunft("Rente", 4.0, 65, true))), f)
        assertArrayEquals(doubleArrayOf(10.0, 9.64), l.entnahmen, 1e-9)
        assertArrayEquals(doubleArrayOf(100.0, 94.0, 88.36), l.vermoegen, 1e-9)
        // pension only from age 66: in the first year 10 from the portfolio (ratio 10 %), after that 9 from the portfolio and 4 pension on top
        val spaet = e.runOnce(Plan(100.0, 10.0, 2, 1.0, 0.0, Regel.PROZENT, startAlter = 65, einkuenfte = listOf(Einkunft("Rente", 4.0, 66, true))), f)
        assertArrayEquals(doubleArrayOf(10.0, 13.0), spaet.entnahmen, 1e-9)
        assertArrayEquals(doubleArrayOf(100.0, 90.0, 81.0), spaet.vermoegen, 1e-9)
        // pension above the need: portfolio stays untouched
        val viel = e.runOnce(Plan(100.0, 10.0, 2, 1.0, 0.0, Regel.PROZENT, startAlter = 65, einkuenfte = listOf(Einkunft("Rente", 12.0, 65, true))), f)
        assertArrayEquals(doubleArrayOf(100.0, 100.0, 100.0), viel.vermoegen, 1e-9)
        assertArrayEquals(doubleArrayOf(12.0, 12.0), viel.entnahmen, 1e-9)
    }

    @Test fun returnHaircutLowersGrowthAndMaxWithdrawal() {
        val f = sequenceOf(0.08, 0.08, 0.08, 0.08, 0.08)
        val ohne = e.runOnce(Plan(100.0, 5.0, 5, 1.0, 0.0), f)
        val mit = e.runOnce(Plan(100.0, 5.0, 5, 1.0, 0.0, renditeAbschlag = 0.02), f)
        assertTrue(mit.vermoegen[5] < ohne.vermoegen[5])
        val r = seriesOf(80, aktien = { 0.06 })
        assertTrue(e.meanReturn(r, 1.0, 0.0, 0.02) < e.meanReturn(r, 1.0, 0.0, 0.0))
        assertTrue(
            e.maxWithdrawal(r, Plan(100.0, 4.0, 30, 1.0, 0.0, renditeAbschlag = 0.02), 0.95)!! <
                e.maxWithdrawal(r, Plan(100.0, 4.0, 30, 1.0, 0.0), 0.95)!!,
        )
    }

    // ------------------------------------------------------------ wave 3

    @Test fun bootstrapAndNormalDistributionWithoutExternalData() {
        val r = seriesOf(90, aktien = { if (it % 7 == 0) -0.25 else 0.08 })
        val p = Plan(1_000_000.0, 40_000.0, 30, 0.7, 0.002)
        // bootstrap deterministic for all block lengths 1, 5, 10
        for (block in Entnahmeplan.BOOTSTRAP_BLOECKE) {
            val a = e.bootstrap(r, p, verlaeufe = 200, block = block)!!
            val b = e.bootstrap(r, p, verlaeufe = 200, block = block)!!
            assertEquals(200, a.faelle)
            assertEquals(a.reicht, b.reicht)
            assertEquals(30, a.reichtJeJahr.size)
        }
        // normal distribution runs completely without a historical series
        val param = NormalParameter(aktienRendite = 0.055, aktienStreuung = 0.16, sicherRendite = 0.01, sicherStreuung = 0.06, korrelation = 0.1)
        val n1 = e.normalDistribution(p, param, verlaeufe = 300)!!
        val n2 = e.normalDistribution(p, param, verlaeufe = 300)!!
        assertEquals(300, n1.faelle)
        assertEquals(n1.reicht, n2.reicht)
        assertTrue(n1.anteil in 0.0..1.0)
        // estimate parameters from series
        val geschaetzt = e.normalParametersFromSeries(r)
        assertTrue(geschaetzt.aktienStreuung > 0.0)
        // methods in comparison
        val vv = e.compareMethods(r, p, block = 5, normalParam = param, verlaeufe = 200)
        assertNotNull(vv.historisch)
        assertNotNull(vv.bootstrap)
        assertNotNull(vv.normalverteilung)
        // without series the normal distribution stays available
        val vvOhne = e.compareMethods(null, p, normalParam = param, verlaeufe = 200)
        assertNull(vvOhne.historisch)
        assertNull(vvOhne.bootstrap)
        assertNotNull(vvOhne.normalverteilung)
    }

    @Test fun churchTaxAndVorabpauschale() {
        val st0 = Steuer(0.26375, 0.30, 1_000.0, 0.50, kirchensteuer = 0.0)
        val st8 = st0.copy(kirchensteuer = 0.08)
        val st9 = st0.copy(kirchensteuer = 0.09)
        assertEquals(0.26375, st0.gesamtSatz, 1e-9)
        assertEquals(0.278186, st8.gesamtSatz, 1e-4)
        assertEquals(0.279951, st9.gesamtSatz, 1e-4)
        assertTrue(st9.gesamtSatz > st8.gesamtSatz && st8.gesamtSatz > st0.gesamtSatz)

        val f = sequenceOf(0.08, 0.08, 0.08, 0.08, 0.08, inflation = 0.02)
        val l0 = e.runOnce(Plan(500_000.0, 20_000.0, 5, 1.0, 0.0, steuer = st0), f)
        val l9 = e.runOnce(Plan(500_000.0, 20_000.0, 5, 1.0, 0.0, steuer = st9), f)
        assertTrue(l9.steuern > l0.steuern)

        // Vorabpauschale with positive base rate and gain: higher ongoing tax than without
        val stVorab = Steuer(0.26375, 0.30, 0.0, 0.0, vorabpauschale = true, basiszins = 0.032)
        val stOhneVorab = stVorab.copy(vorabpauschale = false)
        val lVorab = e.runOnce(Plan(500_000.0, 0.0, 5, 1.0, 0.0, steuer = stVorab), f)
        val lOhneVorab = e.runOnce(Plan(500_000.0, 0.0, 5, 1.0, 0.0, steuer = stOhneVorab), f)
        assertEquals(0.0, lOhneVorab.steuern, 1e-9)
        assertTrue(lVorab.steuern > 0.0)
        assertTrue(lVorab.vermoegen[5] < lOhneVorab.vermoegen[5])

        // in a loss year no Vorabpauschale is due
        val lVerlust = e.runOnce(Plan(500_000.0, 0.0, 3, 1.0, 0.0, steuer = stVorab), sequenceOf(-0.10, -0.10, -0.10, inflation = 0.0))
        assertEquals(0.0, lVerlust.steuern, 1e-9)
    }

    @Test fun spendingDeclineInOldAge() {
        val f = sequenceOf(*DoubleArray(10))
        val p = Plan(200.0, 10.0, 10, 1.0, 0.0, ausgabenRueckgang = 0.02)
        val l = e.runOnce(p, f)
        assertEquals(10.0, l.entnahmen[0], 1e-9)
        assertEquals(10.0 * 0.98.pow(5), l.entnahmen[5], 1e-9)
        assertEquals(10.0 * 0.98.pow(9), l.entnahmen[9], 1e-9)
        val ohne = e.runOnce(p.copy(ausgabenRueckgang = 0.0), f)
        assertTrue(l.vermoegen[10] > ohne.vermoegen[10])
    }

    @Test fun newTextsCompleteAndCompliant() {
        assertEquals(EntnahmeTexte.keyOf(true), EntnahmeTexte.keyOf(false))
        assertTrue(EntnahmeTexte.text(true, "hinweis.grenzen").contains("Keine Anlageberatung"))
        assertTrue(EntnahmeTexte.text(false, "hinweis.grenzen").contains("Not investment advice"))
        Verfahren.entries.forEach { v ->
            assertTrue(EntnahmeTexte.text(true, "verfahren." + v.name).isNotBlank())
            assertTrue(EntnahmeTexte.text(false, "verfahren." + v.name).isNotBlank())
        }
        Lebensdauer.Geschlecht.entries.forEach { g ->
            assertTrue(EntnahmeTexte.text(true, "alter." + g.name).isNotBlank())
            assertTrue(EntnahmeTexte.text(false, "alter." + g.name).isNotBlank())
        }
        for (deutsch in listOf(true, false)) {
            EntnahmeTexte.keyOf(deutsch).forEach { schluessel ->
                val txt = EntnahmeTexte.text(deutsch, schluessel)
                assertFalse(schluessel, txt.contains('—') || txt.contains('–') || txt.contains('…') || txt.contains(';') || txt.contains("..."))
            }
        }
    }
}
