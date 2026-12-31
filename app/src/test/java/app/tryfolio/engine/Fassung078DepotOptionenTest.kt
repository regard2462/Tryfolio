package app.tryfolio.engine

import app.tryfolio.engine.Bewertungsblick.Ampel
import app.tryfolio.engine.Optionsanalyse.Kontrakt
import app.tryfolio.engine.Optionsrechner.Art
import app.tryfolio.engine.Optionsrechner.Leg
import app.tryfolio.engine.Optionsrechner.Vorlage
import app.tryfolio.engine.OptionsrechnerPlan.Erwartung
import app.tryfolio.engine.OptionsrechnerPlan.Plan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Protection presets in the options calculator, thresholds in the portfolio check, threshold for rebalancing, drawdowns of
// performance and stability of the balance sheet.
class Fassung078DepotOptionenTest {
    private val tag = 86_400L
    // 15.01.2027, 12:00 UTC
    private val tagNull = 20_833L
    private val jetztS = tagNull * tag + 43_200L

    private fun expiryIn(tage: Int) = (tagNull + tage) * tag

    private fun chainOf(tage: Int): List<Kontrakt> = listOf(90.0, 95.0, 100.0, 105.0, 110.0).flatMap { k ->
        listOf(true, false).map { call -> Kontrakt(call, k, expiryIn(tage), 3.0, 2.9, 3.1, 10, 10, 0.40) }
    }

    private val ketten = chainOf(30) + chainOf(120) + chainOf(200) + chainOf(400)

    // ------------------------------------------------------------ Options calculator

    @Test
    fun collarHoldsStockBuysPutSellsCall() {
        val legs = Optionsrechner.templateOf(Vorlage.COLLAR, 100.0, ketten, expiryIn(30))!!
        assertEquals(listOf(Leg(Art.AKTIE, 1, 0.0), Leg(Art.PUT, 1, 95.0), Leg(Art.CALL, -1, 105.0)), legs)
        val beine = Optionsrechner.strategyLegs(100.0, ketten, expiryIn(30), legs, jetztS)!!
        val (gewinn, verlust) = Optionsrechner.boundsOf(beine)
        // Both options cost the same: profit up to the call, loss down to the put, 5 per share each
        assertEquals(500.0, gewinn.wert!!, 1e-6)
        assertEquals(-500.0, verlust.wert!!, 1e-6)
        assertEquals(listOf(100.0), Optionsrechner.breakEven(beine).map { Math.round(it * 100) / 100.0 })
        assertEquals(Erwartung.ABSICHERN, OptionsrechnerPlan.expectationOf(Vorlage.COLLAR))
    }

    @Test
    fun protectivePutLimitsLoss() {
        val legs = Optionsrechner.templateOf(Vorlage.SCHUTZ_PUT, 100.0, ketten, expiryIn(200))!!
        assertEquals(listOf(Leg(Art.AKTIE, 1, 0.0), Leg(Art.PUT, 1, 95.0)), legs)
        val beine = Optionsrechner.strategyLegs(100.0, ketten, expiryIn(200), legs, jetztS)!!
        val (gewinn, verlust) = Optionsrechner.boundsOf(beine)
        assertNull(gewinn.wert)
        // 5 down to the strike and 3 for the put, per share
        assertEquals(-800.0, verlust.wert!!, 1e-6)
        assertEquals(Erwartung.ABSICHERN, OptionsrechnerPlan.expectationOf(Vorlage.SCHUTZ_PUT))
        assertEquals(listOf(Vorlage.COLLAR, Vorlage.SCHUTZ_PUT), OptionsrechnerPlan.matchingTemplates(Erwartung.ABSICHERN))
    }

    @Test
    fun protectivePutJumpsToHalfYear() {
        val termine = listOf(30, 120, 200, 400).map { expiryIn(it) }
        // Expiry too short: first date with at least 182 days
        assertEquals(expiryIn(200), Optionsrechner.expiryForTemplate(Vorlage.SCHUTZ_PUT, termine, expiryIn(30), jetztS))
        // Long enough: stays
        assertEquals(expiryIn(400), Optionsrechner.expiryForTemplate(Vorlage.SCHUTZ_PUT, termine, expiryIn(400), jetztS))
        // No date long enough: the latest one
        assertEquals(expiryIn(120), Optionsrechner.expiryForTemplate(Vorlage.SCHUTZ_PUT, termine.take(2), expiryIn(30), jetztS))
        // Other presets have no requirement
        assertEquals(expiryIn(30), Optionsrechner.expiryForTemplate(Vorlage.COLLAR, termine, expiryIn(30), jetztS))
        assertEquals(0, Optionsrechner.minimumDays(Vorlage.LONG_PUT))
        assertEquals(182, Optionsrechner.minimumDays(Vorlage.SCHUTZ_PUT))
    }

    @Test
    fun bothPresetsGoIntoPortfolioInOneStep() {
        val jetztMs = jetztS * 1000
        for ((v, tage) in listOf(Vorlage.COLLAR to 30, Vorlage.SCHUTZ_PUT to 200)) {
            val legs = Optionsrechner.templateOf(v, 100.0, ketten, expiryIn(tage))!!
            val beine = Optionsrechner.strategyLegs(100.0, ketten, expiryIn(tage), legs, jetztS)
            val plan = OptionsrechnerPlan.planOf(beine, expiryIn(tage), jetztMs, waehrungPasst = true)
            assertTrue(v.name, plan is Plan.Kaufbar)
            val teile = (plan as Plan.Kaufbar).teile
            // 100 shares per contract
            assertEquals(100, teile.first { it.art == Art.AKTIE }.stueck)
            assertEquals(100, teile.first { it.art == Art.PUT }.stueck)
            if (v == Vorlage.COLLAR) {
                assertEquals(-100, teile.first { it.art == Art.CALL }.stueck)
                assertTrue(OptionsrechnerPlan.isGrouped(teile))
            } else assertFalse(OptionsrechnerPlan.isGrouped(teile))
        }
    }

    // ------------------------------------------------------------ Portfolio check

    private fun stocksOf(vararg werte: Double) = werte.mapIndexed { i, w -> DepotCheck.Wert("A$i", w, DepotCheck.Art.AKTIE, "EUR", "B${i % 7}", 0.0) }

    private fun checkFindings(werte: List<DepotCheck.Wert>) = DepotCheck.verify(werte, 0.0, 0.0, 0.0, 0, 0, mitKonto = false).associateBy { it.regel }

    @Test
    fun singlePositionOverFiveAndTenPercent() {
        assertEquals(DepotCheck.Stufe.GUT, DepotCheck.positionLevel(0.05))
        assertEquals(DepotCheck.Stufe.HINWEIS, DepotCheck.positionLevel(0.051))
        assertEquals(DepotCheck.Stufe.HINWEIS, DepotCheck.positionLevel(0.10))
        assertEquals(DepotCheck.Stufe.ACHTUNG, DepotCheck.positionLevel(0.101))
        assertEquals(DepotCheck.Stufe.KRITISCH, DepotCheck.positionLevel(0.21))
        // 25 securities at 4 % each
        val gleich = checkFindings(stocksOf(*DoubleArray(25) { 4.0 }))
        assertEquals(DepotCheck.Stufe.GUT, gleich.getValue(DepotCheck.Regel.GROESSTE).stufe)
        assertEquals(0, gleich.getValue(DepotCheck.Regel.GROESSTE).anzahl)
        // One with 7 %, one with 6 %, the rest 3 % each
        val hinweis = checkFindings(stocksOf(7.0, 6.0, *DoubleArray(29) { 3.0 }))
        assertEquals(DepotCheck.Stufe.HINWEIS, hinweis.getValue(DepotCheck.Regel.GROESSTE).stufe)
        assertEquals("A0", hinweis.getValue(DepotCheck.Regel.GROESSTE).name)
        assertEquals(2, hinweis.getValue(DepotCheck.Regel.GROESSTE).anzahl)
        // One with 12 %
        val deutlich = checkFindings(stocksOf(12.0, *DoubleArray(22) { 4.0 }))
        assertEquals(DepotCheck.Stufe.ACHTUNG, deutlich.getValue(DepotCheck.Regel.GROESSTE).stufe)
    }

    @Test
    fun fewerThanTwentyStocks() {
        assertEquals(DepotCheck.Stufe.HINWEIS, checkFindings(stocksOf(*DoubleArray(19) { 5.0 })).getValue(DepotCheck.Regel.ANZAHL).stufe)
        assertEquals(DepotCheck.Stufe.GUT, checkFindings(stocksOf(*DoubleArray(20) { 5.0 })).getValue(DepotCheck.Regel.ANZAHL).stufe)
        assertEquals(DepotCheck.Stufe.ACHTUNG, checkFindings(stocksOf(*DoubleArray(14) { 5.0 })).getValue(DepotCheck.Regel.ANZAHL).stufe)
        assertEquals(DepotCheck.Stufe.KRITISCH, checkFindings(stocksOf(*DoubleArray(7) { 5.0 })).getValue(DepotCheck.Regel.ANZAHL).stufe)
        // Half in ETFs: diversified, no note
        val mitEtf = stocksOf(*DoubleArray(10) { 5.0 }) + DepotCheck.Wert("Welt", 50.0, DepotCheck.Art.ETF, "EUR", null, 0.0)
        assertEquals(DepotCheck.Stufe.GUT, checkFindings(mitEtf).getValue(DepotCheck.Regel.ANZAHL).stufe)
        assertEquals(20, DepotCheck.ANZAHL_HINWEIS)
        assertEquals(0.05, DepotCheck.POSITION_HINWEIS, 0.0)
        assertEquals(0.10, DepotCheck.POSITION_DEUTLICH, 0.0)
    }

    // ------------------------------------------------------------ Rebalancing

    @Test
    fun thresholdTenPointsOrHalfOfTarget() {
        assertEquals(0.10, Umschichtschwelle.quantileThreshold(0.50), 1e-12)
        assertEquals(0.10, Umschichtschwelle.quantileThreshold(0.25), 1e-12)
        // Small building blocks: half of the target, at most 10 points
        assertEquals(0.10, Umschichtschwelle.quantileThreshold(0.20), 1e-12)
        assertEquals(0.05, Umschichtschwelle.quantileThreshold(0.10), 1e-12)
        assertEquals(0.0, Umschichtschwelle.quantileThreshold(0.0), 1e-12)
        assertTrue(Umschichtschwelle.isWithinBand(0.58, 0.50))
        assertFalse(Umschichtschwelle.isWithinBand(0.61, 0.50))
        assertTrue(Umschichtschwelle.isWithinBand(0.14, 0.10))
        assertFalse(Umschichtschwelle.isWithinBand(0.16, 0.10))
        assertFalse(Umschichtschwelle.isWithinBand(0.04, 0.10))
    }

    @Test
    fun rebalanceOnlyOutsideThreshold() {
        val werte = listOf("A" to 58.0, "B" to 42.0)
        val gewichte = listOf(50.0, 50.0)
        val trades = PortfolioTools.rebalance(werte, gewichte, 0.0, true)
        val innen = Umschichtschwelle.sharesOf(werte.map { it.second }, gewichte)
        assertFalse(Umschichtschwelle.isNeeded(innen))
        assertEquals(listOf(true, true), Umschichtschwelle.isWithinBand(innen))
        assertTrue(Umschichtschwelle.orders(trades, false).all { it.amount == 0.0 })

        val weit = listOf("A" to 62.0, "B" to 30.0, "C" to 8.0)
        val ziel = listOf(50.0, 40.0, 10.0)
        val bausteine = Umschichtschwelle.sharesOf(weit.map { it.second }, ziel)
        // A is 12 points above target, B exactly 10 below, C two points below a small target
        assertEquals(listOf(false, true, true), Umschichtschwelle.isWithinBand(bausteine))
        assertTrue(Umschichtschwelle.isNeeded(bausteine))
        val alle = PortfolioTools.rebalance(weit, ziel, 0.0, true)
        // Then the whole portfolio is brought to target
        assertEquals(alle, Umschichtschwelle.orders(alle, true))
        assertEquals(-12.0, alle[0].amount, 1e-9)
        // Lists that do not match each other
        assertTrue(Umschichtschwelle.sharesOf(listOf(1.0), ziel).isEmpty())
        assertFalse(Umschichtschwelle.isNeeded(emptyList()))
    }

    // ------------------------------------------------------------ Performance

    @Test
    fun timeUnderHighAndMeanDrawdown() {
        val reihe = listOf(0L to 1.0, 1L to 1.1, 2L to 0.99, 3L to 1.1, 4L to 1.2)
        val r = Performanceanalyse.drawdowns(reihe)!!
        // One section of four is 10 % below the high
        assertEquals(0.25, r.anteilUnterHoch, 1e-9)
        assertEquals(0.025, r.mittlerer, 1e-9)
        // Sections count with their duration
        val lang = Performanceanalyse.drawdowns(listOf(0L to 1.0, 10L to 0.8, 40L to 0.9, 50L to 1.0))!!
        assertEquals(0.8, lang.anteilUnterHoch, 1e-9)
        assertEquals((0.2 * 10 + 0.1 * 30) / 50, lang.mittlerer, 1e-9)
        // Only rising
        val hoch = Performanceanalyse.drawdowns(listOf(0L to 1.0, 1L to 1.1, 2L to 1.2))!!
        assertEquals(0.0, hoch.anteilUnterHoch, 0.0)
        assertEquals(0.0, hoch.mittlerer, 0.0)
        assertNull(Performanceanalyse.drawdowns(listOf(0L to 1.0)))
        assertNull(Performanceanalyse.drawdowns(emptyList()))
    }

    // ------------------------------------------------------------ Stability

    private fun zeile(l: List<Stabilitaet.Zeile>, k: Stabilitaet.Kennzahl) = l.first { it.kennzahl == k }

    @Test
    fun stabilityWithThresholds() {
        // Net debt 60
        val gut = Stabilitaet.computeFrom(100.0, 40.0, 300.0, 40.0, 30.0)
        assertEquals(20.0, zeile(gut, Stabilitaet.Kennzahl.GEARING).wert, 1e-9)
        assertEquals(Ampel.GRUEN, zeile(gut, Stabilitaet.Kennzahl.GEARING).ampel)
        assertEquals(1.5, zeile(gut, Stabilitaet.Kennzahl.TILGUNG).wert, 1e-9)
        assertEquals(Ampel.GRUEN, zeile(gut, Stabilitaet.Kennzahl.TILGUNG).ampel)
        assertEquals(2.0, zeile(gut, Stabilitaet.Kennzahl.EBITDA).wert, 1e-9)
        assertEquals(Ampel.GRUEN, zeile(gut, Stabilitaet.Kennzahl.EBITDA).ampel)

        val mittel = Stabilitaet.computeFrom(100.0, 40.0, 100.0, 20.0, 20.0)
        assertEquals(Ampel.GELB, zeile(mittel, Stabilitaet.Kennzahl.GEARING).ampel)
        assertEquals(Ampel.GELB, zeile(mittel, Stabilitaet.Kennzahl.TILGUNG).ampel)
        // Critical from 3
        assertEquals(3.0, zeile(mittel, Stabilitaet.Kennzahl.EBITDA).wert, 1e-9)
        assertEquals(Ampel.ROT, zeile(mittel, Stabilitaet.Kennzahl.EBITDA).ampel)

        val schwach = Stabilitaet.computeFrom(100.0, 40.0, 50.0, 12.0, 10.0)
        assertEquals(Ampel.ROT, zeile(schwach, Stabilitaet.Kennzahl.GEARING).ampel)
        // Critical from 5 years
        assertEquals(5.0, zeile(schwach, Stabilitaet.Kennzahl.TILGUNG).wert, 1e-9)
        assertEquals(Ampel.ROT, zeile(schwach, Stabilitaet.Kennzahl.TILGUNG).ampel)
        assertEquals(Ampel.GELB, Stabilitaet.gearingLight(100.0))
        assertEquals(Ampel.ROT, Stabilitaet.gearingLight(100.1))
        assertEquals(Ampel.GELB, Stabilitaet.repaymentLight(2.0))
    }

    @Test
    fun stabilityWithoutNetDebtAndWithGaps() {
        // Cash covers the debt
        val frei = Stabilitaet.computeFrom(100.0, 150.0, 300.0, -5.0, 0.0)
        assertEquals(3, frei.size)
        assertTrue(frei.all { it.lage == Stabilitaet.Lage.KEINE_NETTOSCHULDEN && it.ampel == Ampel.GRUEN })
        // Free cash flow negative, EBITDA missing, equity negative
        val luecke = Stabilitaet.computeFrom(100.0, 0.0, -20.0, -5.0, 0.0)
        assertEquals(listOf(Stabilitaet.Kennzahl.GEARING, Stabilitaet.Kennzahl.TILGUNG), luecke.map { it.kennzahl })
        assertTrue(luecke.all { it.lage == Stabilitaet.Lage.NENNER_NEGATIV && it.ampel == Ampel.ROT })
        // Without debt information no row
        assertTrue(Stabilitaet.computeFrom(0.0, 50.0, 300.0, 40.0, 30.0).isEmpty())
        assertTrue(Stabilitaet.computeFrom(null, null, null, null, null).isEmpty())
        assertEquals(60.0, Stabilitaet.netDebt(100.0, 40.0)!!, 0.0)
    }
}
