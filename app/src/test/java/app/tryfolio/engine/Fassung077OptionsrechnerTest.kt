package app.tryfolio.engine

import app.tryfolio.engine.Optionsanalyse.Kontrakt
import app.tryfolio.engine.Optionsrechner.Art
import app.tryfolio.engine.Optionsrechner.Bein
import app.tryfolio.engine.Optionsrechner.Vorlage
import app.tryfolio.engine.OptionsrechnerPlan.Erwartung
import app.tryfolio.engine.OptionsrechnerPlan.Gewinn
import app.tryfolio.engine.OptionsrechnerPlan.Plan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

// Options calculator: expectation per preset, free expiry date, profit range, purchase plan and price proximity of the warrant.
class Fassung077OptionsrechnerTest {
    private val tag = 86_400L
    // 15.01.2027, 12:00 UTC (winter time in Berlin)
    private val tagNull = 20_833L
    private val jetztS = tagNull * tag + 43_200L

    private fun expiryIn(tage: Int) = (tagNull + tage) * tag

    private fun chainOf(tage: Int, iv: Double): List<Kontrakt> = listOf(90.0, 95.0, 100.0, 105.0, 110.0).flatMap { k ->
        listOf(true, false).map { call -> Kontrakt(call, k, expiryIn(tage), 3.0, 2.9, 3.1, 10, 10, iv) }
    }

    private val ketten = chainOf(30, 0.50) + chainOf(60, 0.40) + chainOf(120, 0.35)

    @Test
    fun everyPresetBelongsToExactlyOneExpectation() {
        for (v in Vorlage.entries.filter { it != Vorlage.EIGENE }) {
            assertNotNull(v.name, OptionsrechnerPlan.expectationOf(v))
            assertEquals(1, Erwartung.entries.count { v in OptionsrechnerPlan.matchingTemplates(it) })
        }
        assertEquals(null, OptionsrechnerPlan.expectationOf(Vorlage.EIGENE))
        for (e in Erwartung.entries) assertTrue(e.name, OptionsrechnerPlan.matchingTemplates(e).isNotEmpty())
        assertEquals(Vorlage.LONG_CALL, OptionsrechnerPlan.matchingTemplates(Erwartung.STEIGT).first())
    }

    @Test
    fun varianceIsLinearlyInterpolatedBetweenExpiries() {
        // 45 days lie right in the middle between 30 and 60 days
        val t1 = 30 * tag / (365.0 * tag); val t2 = 60 * tag / (365.0 * tag); val t = 45 * tag / (365.0 * tag)
        val w = 0.25 * t1 + (0.16 * t2 - 0.25 * t1) * (t - t1) / (t2 - t1)
        val erwartet = sqrt(w / t)
        val iv = OptionsrechnerPlan.freeIv(ketten, true, 100.0, expiryIn(45), jetztS)!!
        // The contracts run until midnight, now it is noon: the deviation due to the half day stays small
        assertEquals(erwartet, iv, 0.01)
        assertTrue(iv < 0.50 && iv > 0.40)
        // Outside: next expiry date
        assertEquals(0.50, OptionsrechnerPlan.freeIv(ketten, true, 100.0, expiryIn(10), jetztS)!!, 1e-9)
        assertEquals(0.35, OptionsrechnerPlan.freeIv(ketten, false, 95.0, expiryIn(200), jetztS)!!, 1e-9)
        // Strike without a contract
        assertEquals(null, OptionsrechnerPlan.freeIv(ketten, true, 77.0, expiryIn(45), jetztS))
    }

    @Test
    fun freeDateTakesStrikesFromNearestExpiry() {
        // 50 days are closer to 60 than to 30; the 60-day expiry only has strikes 90 to 110 without 100
        val ohne100 = ketten.filter { !(it.verfall == expiryIn(60) && it.strike == 100.0) }
        val frei = OptionsrechnerPlan.freeOnes(100.0, ohne100, expiryIn(50), jetztS)
        assertEquals(8, frei.size)
        assertTrue(frei.none { it.strike == 100.0 })
        assertTrue(frei.all { it.verfall == expiryIn(50) && it.letzter > 0 && it.iv in 0.3..0.55 })
        // The price is Black-Scholes with the volatility of the contract
        val k = frei.first { it.call && it.strike == 105.0 }
        val bs = Pricing.blackScholes(100.0, 105.0, Optionsrechner.daysOf(expiryIn(50), jetztS) / 365.0, k.iv, true).price
        assertEquals(bs, k.letzter, 1e-9)
        // Without expiry dates nothing
        assertTrue(OptionsrechnerPlan.freeOnes(100.0, emptyList(), expiryIn(50), jetztS).isEmpty())
    }

    @Test
    fun freeDateComputesAsUsualInCalculator() {
        val frei = OptionsrechnerPlan.freeOnes(100.0, ketten, expiryIn(45), jetztS)
        val liste = ketten + frei
        val legs = Optionsrechner.templateOf(Vorlage.LONG_CALL, 100.0, liste, expiryIn(45))!!
        val beine = Optionsrechner.strategyLegs(100.0, liste, expiryIn(45), legs, jetztS)!!
        assertEquals(1, beine.size)
        assertTrue(beine[0].preis > 0 && beine[0].iv in 0.40..0.50)
        val e = Optionsrechner.evaluate(beine, 100.0, liste, expiryIn(45), jetztS)
        assertEquals(1, e.breakEven.size)
        assertTrue(e.chance!! in 0.0..1.0)
    }

    @Test
    fun dateLimitsUpToTwoYearsAfterLastExpiry() {
        val (von, bis) = OptionsrechnerPlan.dateBounds(listOf(expiryIn(30), expiryIn(120)), jetztS)
        assertEquals((tagNull + 1) * tag, von)
        assertEquals(expiryIn(120) + 730 * tag, bis)
    }

    private fun optionLegFixture(art: Art, menge: Int, strike: Double, preis: Double, iv: Double = 0.5) = Bein(art, menge, strike, preis, iv)

    @Test
    fun profitRangePerStrategy() {
        val longCall = listOf(optionLegFixture(Art.CALL, 1, 30.0, 2.08))
        assertEquals(32.08, (OptionsrechnerPlan.profitRange(longCall) as Gewinn.Ueber).a, 1e-6)
        val longPut = listOf(optionLegFixture(Art.PUT, 1, 30.0, 2.0))
        assertEquals(28.0, (OptionsrechnerPlan.profitRange(longPut) as Gewinn.Unter).a, 1e-6)
        val bull = listOf(optionLegFixture(Art.CALL, 1, 30.0, 2.08), optionLegFixture(Art.CALL, -1, 35.0, 0.5))
        assertEquals(31.58, (OptionsrechnerPlan.profitRange(bull) as Gewinn.Ueber).a, 1e-6)
        val covered = listOf(optionLegFixture(Art.AKTIE, 1, 0.0, 30.33, 0.0), optionLegFixture(Art.CALL, -1, 35.0, 2.10))
        assertEquals(28.23, (OptionsrechnerPlan.profitRange(covered) as Gewinn.Ueber).a, 1e-6)
        val straddle = listOf(optionLegFixture(Art.CALL, 1, 30.0, 2.0), optionLegFixture(Art.PUT, 1, 30.0, 1.5))
        val aus = OptionsrechnerPlan.profitRange(straddle) as Gewinn.Ausserhalb
        assertEquals(26.5, aus.a, 1e-6); assertEquals(33.5, aus.b, 1e-6)
        val fly = listOf(optionLegFixture(Art.CALL, 1, 25.0, 6.0), optionLegFixture(Art.CALL, -2, 30.0, 3.0), optionLegFixture(Art.CALL, 1, 35.0, 1.0))
        val zw = OptionsrechnerPlan.profitRange(fly) as Gewinn.Zwischen
        assertEquals(26.0, zw.a, 1e-6); assertEquals(34.0, zw.b, 1e-6)
        val condor = listOf(optionLegFixture(Art.PUT, 1, 20.0, 0.5), optionLegFixture(Art.PUT, -1, 25.0, 1.5), optionLegFixture(Art.CALL, -1, 35.0, 1.5), optionLegFixture(Art.CALL, 1, 40.0, 0.5))
        assertTrue(OptionsrechnerPlan.profitRange(condor) is Gewinn.Zwischen)
    }

    @Test
    fun onlyBoughtLegsArePurchasable() {
        val jetztMs = jetztS * 1000
        val verfall = expiryIn(30)
        val call = listOf(optionLegFixture(Art.CALL, 2, 100.0, 5.0))
        val einzeln = OptionsrechnerPlan.planOf(call, verfall, jetztMs, true) as Plan.Kaufbar
        assertEquals(200, einzeln.teile.single().stueck)
        assertEquals(verfall, einzeln.teile.single().verfall)
        val straddle = listOf(optionLegFixture(Art.CALL, 1, 100.0, 5.0), optionLegFixture(Art.PUT, 1, 100.0, 4.0))
        assertEquals(listOf(100, 100), (OptionsrechnerPlan.planOf(straddle, verfall, jetztMs, true) as Plan.Kaufbar).teile.map { it.stueck })
        val mitAktie = listOf(optionLegFixture(Art.AKTIE, 1, 0.0, 100.0, 0.0), optionLegFixture(Art.CALL, 1, 100.0, 5.0))
        val teile = (OptionsrechnerPlan.planOf(mitAktie, verfall, jetztMs, true) as Plan.Kaufbar).teile
        assertEquals(Art.AKTIE, teile[0].art); assertEquals(100, teile[0].stueck)
        // The portfolio keeps sold options as a writer position (0.77), not sold stocks
        val spread = listOf(optionLegFixture(Art.CALL, 1, 100.0, 5.0), optionLegFixture(Art.CALL, -1, 110.0, 2.0))
        assertEquals(listOf(100, -100), (OptionsrechnerPlan.planOf(spread, verfall, jetztMs, true) as Plan.Kaufbar).teile.map { it.stueck })
        val covered = listOf(optionLegFixture(Art.AKTIE, 1, 0.0, 100.0, 0.0), optionLegFixture(Art.CALL, -1, 110.0, 2.0))
        assertTrue((OptionsrechnerPlan.planOf(covered, verfall, jetztMs, true) as Plan.Kaufbar).teile[1].verkauft)
        val leer = listOf(optionLegFixture(Art.AKTIE, -1, 0.0, 100.0, 0.0))
        assertEquals(Plan.Leerverkauf, OptionsrechnerPlan.planOf(leer, verfall, jetztMs, true))
        // No button: expiry passed, price missing, currency does not fit, no units
        assertEquals(Plan.Keiner, OptionsrechnerPlan.planOf(call, expiryIn(-2), jetztMs, true))
        assertEquals(Plan.Keiner, OptionsrechnerPlan.planOf(listOf(optionLegFixture(Art.CALL, 1, 100.0, 0.0)), verfall, jetztMs, true))
        assertEquals(Plan.Keiner, OptionsrechnerPlan.planOf(call, verfall, jetztMs, false))
        assertEquals(Plan.Keiner, OptionsrechnerPlan.planOf(null, verfall, jetztMs, true))
        assertEquals(Plan.Keiner, OptionsrechnerPlan.planOf(emptyList(), verfall, jetztMs, true))
    }

    @Test
    fun warrantCarriesStrikeExpiryAndVolatility() {
        val teil = OptionsrechnerPlan.Teil(Art.PUT, 100, 95.0, expiryIn(30), 0.43, 3.0)
        val d = OptionsrechnerPlan.warrantFrom("SMCI", "Super Micro", "USD", teil, jetztS * 1000)
        assertEquals(app.tryfolio.data.DerivativeKind.PUT, d.kind)
        assertEquals(95.0, d.strike, 0.0)
        assertEquals(0.43, d.vol, 0.0)
        assertEquals(1.0, d.ratio, 0.0)
        assertEquals("USD", d.ccy)
        assertTrue(d.expiry > expiryIn(30) * 1000 && d.expiry < expiryIn(31) * 1000)
        assertTrue(Derivatives.tradable(d, jetztS * 1000))
    }

    @Test
    fun warrantPriceIsNearCalculatorPrice() {
        // Calculator price: Black-Scholes with whole remaining days; warrant price: until 17:30 on the expiry day, in the app
        for ((tage, call, strike) in listOf(Triple(30, true, 100.0), Triple(30, false, 95.0), Triple(60, true, 105.0), Triple(90, false, 100.0))) {
            val iv = 0.40
            val verfall = expiryIn(tage)
            val rechner = Pricing.blackScholes(100.0, strike, Optionsrechner.daysOf(verfall, jetztS) / 365.0, iv, call).price
            val teil = OptionsrechnerPlan.Teil(if (call) Art.CALL else Art.PUT, 100, strike, verfall, iv, rechner)
            val d = OptionsrechnerPlan.warrantFrom("X", "X", "USD", teil, jetztS * 1000)
            val schein = Pricing.price(d, 100.0, jetztS * 1000, 1.0)
            val abw = abs(schein / rechner - 1)
            println("Preisabweichung $tage Tage ${if (call) "Call" else "Put"} $strike: ${"%.2f".format(abw * 100)} %")
            assertTrue("Abweichung $abw", abw < 0.05)
        }
    }

    @Test
    fun warrantStartsAtContractPriceEvenWithDifferentVolatility() {
        // The contract costs 6.83, its reported volatility would give a different price
        for ((call, strike, preis) in listOf(Triple(true, 355.0, 6.83), Triple(false, 340.0, 2.55), Triple(true, 375.0, 1.24))) {
            val teil = OptionsrechnerPlan.Teil(if (call) Art.CALL else Art.PUT, 100, strike, expiryIn(15), 0.60, preis)
            val d = OptionsrechnerPlan.warrantFrom("X", "X", "USD", teil, jetztS * 1000, 355.63)
            val schein = Pricing.price(d, 355.63, jetztS * 1000, 1.0)
            assertEquals(preis, schein, 0.01)
        }
        // Without a price or with an impossible price the reported volatility remains
        val teil = OptionsrechnerPlan.Teil(Art.CALL, 100, 300.0, expiryIn(15), 0.33, 1.0)
        assertEquals(0.33, OptionsrechnerPlan.warrantFrom("X", "X", "USD", teil, jetztS * 1000).vol, 0.0)
        assertEquals(0.33, OptionsrechnerPlan.warrantFrom("X", "X", "USD", teil, jetztS * 1000, 355.63).vol, 0.0)
    }
}
