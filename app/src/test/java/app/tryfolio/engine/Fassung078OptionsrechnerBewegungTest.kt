package app.tryfolio.engine

import app.tryfolio.engine.Optionsanalyse.Kontrakt
import app.tryfolio.engine.Optionsrechner.Art
import app.tryfolio.engine.Optionsrechner.Bein
import app.tryfolio.engine.Optionsrechner.Leg
import app.tryfolio.engine.Optionsrechner.Vorlage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 0.78: options calculator and expected move per expiry. All numbers are invented.
class Fassung078OptionsrechnerBewegungTest {

    private val jetzt = 1_700_000_000L
    private val v30 = jetzt + 30 * 86_400L
    private val v60 = jetzt + 60 * 86_400L

    private fun optionContract(call: Boolean, strike: Double, verfall: Long, mitte: Double, iv: Double = 0.3) =
        Kontrakt(call, strike, verfall, mitte, mitte - 0.05, mitte + 0.05, 100, 1000, iv)

    // Chain around price 100 with strikes 80 to 120 in steps of two, prices by Black-Scholes.
    private fun chainOf(verfall: Long, tage: Int): List<Kontrakt> = (40..60).flatMap { i ->
        val k = i * 2.0
        val t = tage / 365.0
        listOf(true, false).map { c -> optionContract(c, k, verfall, Pricing.blackScholes(100.0, k, t, 0.3, c).price.coerceAtLeast(0.05)) }
    }

    private fun optionLegFixture(art: Art, menge: Int, strike: Double, preis: Double) = Bein(art, menge, strike, preis, 0.3)

    @Test fun longCallBreakEvenIsStrikePlusPremium() {
        val b = listOf(optionLegFixture(Art.CALL, 1, 100.0, 4.0))
        assertEquals(listOf(104.0), Optionsrechner.breakEven(b))
        val (g, v) = Optionsrechner.boundsOf(b)
        assertNull(g.wert)
        assertEquals(-400.0, v.wert!!, 1e-9)
    }

    @Test fun bullCallSpreadHasCappedProfitAndLoss() {
        val b = listOf(optionLegFixture(Art.CALL, 1, 100.0, 5.0), optionLegFixture(Art.CALL, -1, 110.0, 2.0))
        assertEquals(listOf(103.0), Optionsrechner.breakEven(b))
        val (g, v) = Optionsrechner.boundsOf(b)
        assertEquals(700.0, g.wert!!, 1e-9)
        assertEquals(-300.0, v.wert!!, 1e-9)
        assertEquals(300.0, Optionsrechner.evaluate(b, 100.0, emptyList(), v30, jetzt).einsatz, 1e-9)
    }

    @Test fun ironCondorHasTwoBreakEvensAndFixedLoss() {
        val b = listOf(
            optionLegFixture(Art.PUT, 1, 80.0, 0.5), optionLegFixture(Art.PUT, -1, 90.0, 1.5),
            optionLegFixture(Art.CALL, -1, 110.0, 1.5), optionLegFixture(Art.CALL, 1, 120.0, 0.5),
        )
        assertEquals(listOf(88.0, 112.0), Optionsrechner.breakEven(b))
        val (g, v) = Optionsrechner.boundsOf(b)
        assertEquals(200.0, g.wert!!, 1e-9)
        assertEquals(-800.0, v.wert!!, 1e-9)
    }

    @Test fun straddleHasTwoBreakEvensAndUnlimitedProfit() {
        val b = listOf(optionLegFixture(Art.CALL, 1, 100.0, 3.0), optionLegFixture(Art.PUT, 1, 100.0, 3.0))
        assertEquals(listOf(94.0, 106.0), Optionsrechner.breakEven(b))
        assertNull(Optionsrechner.boundsOf(b).first.wert)
        assertEquals(-600.0, Optionsrechner.boundsOf(b).second.wert!!, 1e-9)
    }

    @Test fun coveredCallHasCappedLegs() {
        val b = listOf(optionLegFixture(Art.AKTIE, 1, 0.0, 100.0), optionLegFixture(Art.CALL, -1, 105.0, 2.0))
        assertEquals(listOf(98.0), Optionsrechner.breakEven(b))
        val (g, v) = Optionsrechner.boundsOf(b)
        assertEquals(700.0, g.wert!!, 1e-9)
        assertEquals(-9800.0, v.wert!!, 1e-9)
    }

    @Test fun nakedCallHasUnlimitedLoss() {
        val b = listOf(optionLegFixture(Art.CALL, -1, 100.0, 4.0))
        assertNull(Optionsrechner.boundsOf(b).second.wert)
        assertEquals(400.0, Optionsrechner.boundsOf(b).first.wert!!, 1e-9)
    }

    @Test fun dateCurveBeforeExpiryCarriesTimeValue() {
        val b = listOf(optionLegFixture(Art.CALL, 1, 100.0, 4.0))
        val verfall = Optionsrechner.profitAtExpiry(b, 100.0)
        val heute = Optionsrechner.profitOnDate(b, 100.0, 30 / 365.0)
        assertEquals(-400.0, verfall, 1e-9)
        assertTrue(heute > verfall)
        // at expiry the date curve coincides with the payoff
        assertEquals(Optionsrechner.profitAtExpiry(b, 110.0), Optionsrechner.profitOnDate(b, 110.0, 0.0), 1e-9)
    }

    @Test fun probabilityMatchesLognormalDistribution() {
        // Short put far out of the money: high chance of profit, long call at the money: below half
        val sp = listOf(optionLegFixture(Art.PUT, -1, 80.0, 0.8))
        val lc = listOf(optionLegFixture(Art.CALL, 1, 100.0, 4.0))
        val c1 = Optionsrechner.exerciseChance(sp, 100.0, 30, 0.3)
        val c2 = Optionsrechner.exerciseChance(lc, 100.0, 30, 0.3)
        assertTrue(c1 > 0.9)
        assertTrue(c2 < 0.5 && c2 > 0.2)
        // Straddle plus counterpart cover everything: chance of profit with a loss zone between the break-evens
        val st = listOf(optionLegFixture(Art.CALL, 1, 100.0, 3.0), optionLegFixture(Art.PUT, 1, 100.0, 3.0))
        val c3 = Optionsrechner.exerciseChance(st, 100.0, 30, 0.3)
        assertTrue(c3 in 0.2..0.5)
    }

    @Test fun probabilityWithoutRootIsOneOrZero() {
        val gewinn = listOf(optionLegFixture(Art.PUT, -1, 50.0, 60.0))
        assertTrue(Optionsrechner.breakEven(gewinn).isEmpty())
        assertEquals(1.0, Optionsrechner.exerciseChance(gewinn, 100.0, 30, 0.3), 1e-9)
        val verlust = listOf(optionLegFixture(Art.PUT, 1, 50.0, 60.0))
        assertEquals(0.0, Optionsrechner.exerciseChance(verlust, 100.0, 30, 0.3), 1e-9)
    }

    @Test fun bandEnclosesThePrice() {
        val (lo, hi) = Optionsrechner.band(100.0, 30, 0.3)
        assertTrue(lo < 100.0 && hi > 100.0)
        // roughly 100 * (1 -+ 0.3 * sqrt(30/365))
        assertEquals(100 * (1 + 0.3 * Math.sqrt(30 / 365.0)), hi, 1.5)
    }

    @Test fun templatesYieldTheRightLegCount() {
        val k = chainOf(v30, 30)
        val erwartet = mapOf(
            Vorlage.LONG_CALL to 1, Vorlage.LONG_PUT to 1, Vorlage.COVERED_CALL to 2, Vorlage.CASH_SECURED_PUT to 1,
            Vorlage.BULL_CALL_SPREAD to 2, Vorlage.BEAR_PUT_SPREAD to 2, Vorlage.STRADDLE to 2, Vorlage.STRANGLE to 2,
            Vorlage.IRON_CONDOR to 4, Vorlage.BUTTERFLY to 3,
        )
        for ((v, n) in erwartet) {
            val legs = Optionsrechner.templateOf(v, 100.0, k, v30)
            assertNotNull(v.name, legs)
            assertEquals(v.name, n, legs!!.size)
            assertNotNull(v.name, Optionsrechner.strategyLegs(100.0, k, v30, legs, jetzt))
        }
        assertNull(Optionsrechner.templateOf(Vorlage.EIGENE, 100.0, k, v30))
    }

    @Test fun templatesAreAlwaysAtTheMoney() {
        val k = chainOf(v30, 30)
        val st = Optionsrechner.templateOf(Vorlage.STRADDLE, 100.0, k, v30)!!
        assertTrue(st.all { it.strike == 100.0 })
        val ic = Optionsrechner.templateOf(Vorlage.IRON_CONDOR, 100.0, k, v30)!!
        val puts = ic.filter { it.art == Art.PUT }
        val calls = ic.filter { it.art == Art.CALL }
        assertTrue(puts.all { it.strike < 100.0 } && calls.all { it.strike > 100.0 })
        // Butterfly: wings equally far from the body, body sold twice
        val bf = Optionsrechner.templateOf(Vorlage.BUTTERFLY, 100.0, k, v30)!!
        assertEquals(-2, bf[1].menge)
        assertEquals(bf[1].strike - bf[0].strike, bf[2].strike - bf[1].strike, 1e-9)
    }

    @Test fun priceIsBidAskMidElseLast() {
        val mitMarkt = Kontrakt(true, 100.0, v30, 3.0, 4.0, 4.2, 10, 10, 0.3)
        val ohneMarkt = Kontrakt(false, 100.0, v30, 2.5, 0.0, 0.0, 10, 10, 0.3)
        val legs = listOf(Leg(Art.CALL, 1, 100.0), Leg(Art.PUT, 1, 100.0))
        val b = Optionsrechner.strategyLegs(100.0, listOf(mitMarkt, ohneMarkt), v30, legs, jetzt)!!
        assertEquals(4.1, b[0].preis, 1e-9)
        assertEquals(2.5, b[1].preis, 1e-9)
    }

    @Test fun missingStrikeYieldsNull() {
        val k = chainOf(v30, 30)
        assertNull(Optionsrechner.strategyLegs(100.0, k, v30, listOf(Leg(Art.CALL, 1, 101.0)), jetzt))
    }

    @Test fun sumsGreeksOfTheWholePosition() {
        val b = listOf(optionLegFixture(Art.AKTIE, 1, 0.0, 100.0), optionLegFixture(Art.CALL, -1, 100.0, 4.0))
        val g = Optionsrechner.positionGreeks(b, 100.0, 30 / 365.0)
        // Stock 100 delta, short call ATM about minus 53: covered call about 47
        assertTrue(g.delta in 40.0..55.0)
        assertTrue(g.gamma < 0 && g.vega < 0 && g.theta > 0)
    }

    @Test fun movePerExpiryIsTheStraddle() {
        val k = chainOf(v30, 30) + chainOf(v60, 60)
        val l = Optionsrechner.moversCard(100.0, k, jetzt)
        assertEquals(2, l.size)
        assertEquals(30, l[0].tage)
        assertTrue(l[1].betrag > l[0].betrag)
        assertEquals(l[0].betrag / 100.0 * 100, l[0].prozent, 1e-9)
        assertEquals(100.0 - l[0].betrag, l[0].von, 1e-9)
        // ATM straddle at 30 % volatility and 30 days about 0.8 * 0.3 * sqrt(30/365) * 100
        assertEquals(6.9, l[0].betrag, 1.0)
    }

    @Test fun moveSkipsExpiryWithoutPrices() {
        val leer = listOf(Kontrakt(true, 100.0, v30, 0.0, 0.0, 0.0, 0, 0, 0.0), Kontrakt(false, 100.0, v30, 0.0, 0.0, 0.0, 0, 0, 0.0))
        assertTrue(Optionsrechner.moversCard(100.0, leer, jetzt).isEmpty())
    }

    @Test fun evaluateSummarizes() {
        val k = chainOf(v30, 30)
        val legs = Optionsrechner.templateOf(Vorlage.BULL_CALL_SPREAD, 100.0, k, v30)!!
        val b = Optionsrechner.strategyLegs(100.0, k, v30, legs, jetzt)!!
        val e = Optionsrechner.evaluate(b, 100.0, k, v30, jetzt)
        assertEquals(1, e.breakEven.size)
        assertNotNull(e.maxGewinn.wert)
        assertNotNull(e.maxVerlust.wert)
        assertTrue(e.einsatz > 0)
        assertTrue(e.chance!! in 0.2..0.6)
        assertNotNull(e.band)
    }
}
