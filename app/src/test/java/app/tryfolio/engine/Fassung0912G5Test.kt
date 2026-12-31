package app.tryfolio.engine

import app.tryfolio.i18n.Zusatz0912Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// G5 (09.12.2026): remaining deviation after buying more, dividends in 5, 10 and 20 years, returns after stock compensation.
class Fassung0912G5Test {

    // ---------------------------------------------------------------- rebalancing, buying only

    @Test fun addOnPurchaseReachesTargetExactly() {
        val werte = listOf("A" to 600.0, "B" to 400.0)
        val gew = listOf(50.0, 50.0)
        val trades = PortfolioTools.rebalance(werte, gew, 500.0, sell = false)
        val rest = PortfolioTools.remainingDeviation(werte, gew, trades)!!
        assertEquals(0.0, rest.punkte, 1e-9)
    }

    @Test fun tooLittleMoneyLeavesTheExcess() {
        val werte = listOf("A" to 600.0, "B" to 400.0)
        val gew = listOf(50.0, 50.0)
        val trades = PortfolioTools.rebalance(werte, gew, 100.0, sell = false)
        val rest = PortfolioTools.remainingDeviation(werte, gew, trades)!!
        // A stays at 600, B rises to 500: both are 4.55 points off target (A above, B below)
        assertEquals(600.0 / 1100.0 * 100.0 - 50.0, kotlin.math.abs(rest.punkte), 1e-9)
    }

    @Test fun remainderGoesToStockWithLargestGapRoundedDown() {
        // Target 70/10/20, 100 euros are not enough: A gets everything and is then furthest below target
        val werte = listOf("A" to 100.0, "B" to 600.0, "C" to 300.0)
        val gew = listOf(70.0, 10.0, 20.0)
        val trades = PortfolioTools.rebalance(werte, gew, 100.0, sell = false)
        val rest = PortfolioTools.remainingDeviation(werte, gew, trades)!!
        assertEquals("A", rest.key)
        assertEquals(200.0 / 1100.0 * 100.0 - 70.0, rest.punkte, 1e-9)
        assertTrue(rest.punkte < 0)
    }

    @Test fun remainderWithoutValidInputIsNull() {
        assertNull(PortfolioTools.remainingDeviation(emptyList(), emptyList(), emptyList()))
        val werte = listOf("A" to 100.0)
        assertNull(PortfolioTools.remainingDeviation(werte, listOf(0.0), PortfolioTools.rebalance(werte, listOf(0.0), 0.0, false)))
    }

    // ---------------------------------------------------------------- dividend snowball

    private fun valueFor(d: Double, w: Double = 10_000.0, g: Double? = 5.0, q: Double? = 50.0, gw: Double? = null) = DividendenSchneeball.Wert(d, w, g, q, gw)

    @Test fun dividendConstantWithoutGrowthAndReinvestment() {
        val e = DividendenSchneeball.calculateIt(listOf(valueFor(400.0, g = 0.0)), listOf(5, 10, 20))!!
        e.punkte.forEach { assertEquals(400.0, it.ohneWiederanlage, 1e-9) }
        assertEquals(400.0, e.heute, 1e-9)
    }

    @Test fun growthCompoundsForward() {
        val e = DividendenSchneeball.calculateIt(listOf(valueFor(400.0, g = 5.0)), listOf(5, 10, 20))!!
        assertEquals(400.0 * 1.05.pow(10), e.punkte[1].ohneWiederanlage, 1e-9)
        assertEquals(400.0 * 1.05.pow(20), e.punkte[2].ohneWiederanlage, 1e-9)
    }

    @Test fun reinvestmentBuysSharesAtGrowingPrice() {
        // Yield 4 %, growth 0: 4 % more units every year
        val e = DividendenSchneeball.calculateIt(listOf(valueFor(400.0, 10_000.0, g = 0.0)), listOf(10))!!
        assertEquals(400.0 * 1.04.pow(10), e.punkte[0].mitWiederanlage, 1e-9)
        // Only half the amount is invested (tax): 2 % more units
        val halb = DividendenSchneeball.calculateIt(listOf(valueFor(400.0, 10_000.0, g = 0.0)), listOf(10), anlageAnteil = 0.5)!!
        assertEquals(400.0 * 1.02.pow(10), halb.punkte[0].mitWiederanlage, 1e-9)
        // Without investing equals the result without reinvestment
        val keine = DividendenSchneeball.calculateIt(listOf(valueFor(400.0, g = 5.0)), listOf(10), anlageAnteil = 0.0)!!
        assertEquals(keine.punkte[0].ohneWiederanlage, keine.punkte[0].mitWiederanlage, 1e-9)
    }

    @Test fun reinvestmentIsNeverSmallerThanWithout() {
        val e = DividendenSchneeball.calculateIt(listOf(valueFor(300.0, 8_000.0, g = 7.0), valueFor(100.0, 5_000.0, g = -3.0)), listOf(5, 10, 20))!!
        e.punkte.forEach { assertTrue(it.mitWiederanlage >= it.ohneWiederanlage) }
    }

    @Test fun growthIsCapped() {
        // Upper and lower limit
        assertEquals(15.0, DividendenSchneeball.cappedGrowth(40.0, 30.0, null).first, 0.0)
        assertEquals(-10.0, DividendenSchneeball.cappedGrowth(-25.0, 30.0, null).first, 0.0)
        // High payout ratio: not faster than earnings, without data not at all
        assertEquals(3.0, DividendenSchneeball.cappedGrowth(10.0, 90.0, 3.0).first, 0.0)
        assertEquals(0.0, DividendenSchneeball.cappedGrowth(10.0, 90.0, null).first, 0.0)
        assertEquals(0.0, DividendenSchneeball.cappedGrowth(10.0, 90.0, -8.0).first, 0.0)
        // Exactly 80 % does not yet count as high, a missing ratio neither
        assertEquals(10.0, DividendenSchneeball.cappedGrowth(10.0, 80.0, 3.0).first, 0.0)
        assertEquals(10.0, DividendenSchneeball.cappedGrowth(10.0, null, null).first, 0.0)
        // Without growth data 0 %, not counted as capped
        assertEquals(0.0 to false, DividendenSchneeball.cappedGrowth(null, 30.0, null))
        // Already below the limit: not capped
        assertEquals(2.0 to false, DividendenSchneeball.cappedGrowth(2.0, 90.0, 3.0))
    }

    @Test fun cappedStocksAreCountedAndEmptyDropped() {
        val e = DividendenSchneeball.calculateIt(listOf(valueFor(100.0, g = 30.0), valueFor(100.0, g = 5.0), valueFor(0.0)), listOf(5))!!
        assertEquals(1, e.begrenzt)
        assertEquals(2, e.werte)
        assertEquals(200.0, e.heute, 1e-9)
        assertNull(DividendenSchneeball.calculateIt(listOf(valueFor(0.0)), listOf(5)))
        assertNull(DividendenSchneeball.calculateIt(emptyList(), listOf(5)))
    }

    @Test fun yieldOnPurchasePrice() {
        assertEquals(5.0, DividendenSchneeball.yieldOnCost(500.0, 10_000.0)!!, 1e-9)
        assertNull(DividendenSchneeball.yieldOnCost(500.0, 0.0))
    }

    // ---------------------------------------------------------------- return after stock compensation

    private fun yearFor(rueck: Double? = 90e9, verg: Double? = 11e9, fcfNach: Double? = 95e9) =
        Kapitalverwendung.Jahr("2024-09-28", rueckkauf = rueck, verguetung = verg, fcfNachVerguetung = fcfNach)

    @Test fun yieldAfterCreditAndNet() {
        val r = Kapitalverwendung.afterCompensation(yearFor(), 3e12, 0.5)!!
        assertEquals(95e9 / 3e12 * 100.0, r.fcfRendite!!, 1e-9)
        assertEquals(0.5 + 90e9 / 3e12 * 100.0 - 11e9 / 3e12 * 100.0, r.netto!!, 1e-9)
        assertEquals(0.5, r.dividende!!, 1e-9)
    }

    @Test fun netCanBeNegative() {
        val r = Kapitalverwendung.afterCompensation(yearFor(rueck = 1e9, verg = 30e9), 1e12, 0.0)!!
        assertTrue(r.netto!! < 0.0)
    }

    @Test fun missingDataOmitsTheFigure() {
        // Without compensation: no net, the return after compensation stays
        val ohneVerg = Kapitalverwendung.afterCompensation(yearFor(verg = null), 3e12, 0.5)!!
        assertNull(ohneVerg.netto)
        assertNotNull(ohneVerg.fcfRendite)
        // Without buyback no net, without dividend data neither
        assertNull(Kapitalverwendung.afterCompensation(yearFor(rueck = null), 3e12, 0.5)!!.netto)
        assertNull(Kapitalverwendung.afterCompensation(yearFor(), 3e12, null)!!.netto)
        // Without free cash flow no return, net stays
        val ohneFcf = Kapitalverwendung.afterCompensation(yearFor(fcfNach = null), 3e12, 0.5)!!
        assertNull(ohneFcf.fcfRendite)
        assertNotNull(ohneFcf.netto)
        // Without market value nothing; without anything nothing
        assertNull(Kapitalverwendung.afterCompensation(yearFor(), null, 0.5))
        assertNull(Kapitalverwendung.afterCompensation(yearFor(), 0.0, 0.5))
        assertNull(Kapitalverwendung.afterCompensation(yearFor(null, null, null), 3e12, 0.5))
    }

    // ADR cases: market value (quote.marketCap in euros) and SEC amounts must be in the same currency before the ratio
    @Test fun adrMarketCapInReportingCurrency() {
        val fx = mapOf("USD" to 1.10, "TWD" to 35.0, "DKK" to 7.46)
        val p = app.tryfolio.market.MarketApi.Profile()
        val q = app.tryfolio.data.Quote("TSM", marketCap = 800e9)
        // 800 bn EUR are 28,000 bn TWD; with 1,400 bn TWD free cash flow after compensation that is 5 %
        val twd = app.tryfolio.ui.marketCapInReportCurrency("TWD", p, q, fx)!!
        assertEquals(800e9 * 35.0, twd, 1.0)
        val r = Kapitalverwendung.afterCompensation(Kapitalverwendung.Jahr("2024-12-31", fcfNachVerguetung = 1_400e9), twd, null)!!
        assertEquals(5.0, r.fcfRendite!!, 1e-9)
        // The same calculation with the euro value without conversion would be off by a factor of 35
        assertEquals(175.0, 1_400e9 / 800e9 * 100.0, 1e-9)
        // Danish krone
        assertEquals(800e9 * 7.46, app.tryfolio.ui.marketCapInReportCurrency("DKK", p, q, fx)!!, 1.0)
        // Dollar report of a dollar market value
        assertEquals(800e9 * 1.10, app.tryfolio.ui.marketCapInReportCurrency("USD", p, q, fx)!!, 1.0)
    }

    @Test fun noConversionNoMarketCapAndNoRow() {
        val p = app.tryfolio.market.MarketApi.Profile()
        val q = app.tryfolio.data.Quote("TSM", marketCap = 800e9)
        // No rate for the reporting currency: null, the rows are dropped
        val bw = app.tryfolio.ui.marketCapInReportCurrency("TWD", p, q, mapOf("USD" to 1.10))
        assertNull(bw)
        assertNull(Kapitalverwendung.afterCompensation(yearFor(), bw, 0.5))
        assertNull(app.tryfolio.ui.marketCapInReportCurrency("", p, q, mapOf("USD" to 1.10)))
    }

    // ---------------------------------------------------------------- Texts

    @Test fun textsInBothLanguagesWithSameKeys() {
        assertEquals(Zusatz0912Texte.keyOf(true), Zusatz0912Texte.keyOf(false))
        for (de in listOf(true, false)) for (k in Zusatz0912Texte.keyOf(de)) {
            val t = Zusatz0912Texte.text(de, k, "1", "2", "3")!!
            assertFalse(k, t.contains("·") || t.contains("—") || t.contains("–") || t.contains(";"))
            assertFalse(k, t.contains("Einstand"))
        }
        assertEquals("3,2 Punkte zu niedrig", Zusatz0912Texte.text(true, "um.rest.tief", "3,2"))
    }
}
