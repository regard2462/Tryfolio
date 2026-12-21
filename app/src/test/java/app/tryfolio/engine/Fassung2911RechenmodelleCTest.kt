package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [29.11. RM-4, RM-5, RM-6, RM-29, RM-35] All expected values re-calculated by hand (Python).
class Fassung2911RechenmodelleCTest {

    private fun yearFor(ende: String, netto: Double, ebit: Double? = null, umsatz: Double? = null, steuer: Double? = null) = Qualitaet.Jahr(
        ende = ende, nettogewinn = netto, bilanzsumme = 1000.0, verbindlichkeiten = 600.0, aktien = 100.0, ebit = ebit, umsatz = umsatz, steuersatz = steuer,
    )

    // Margin 10 %, revenue 1000, tax 20 %: sustainable earnings 80
    private fun epvYears() = (2021..2023).map { yearFor("$it-12-31", 100.0, ebit = 100.0, umsatz = 1000.0, steuer = 0.2) }

    private fun inputFor(j: List<Qualitaet.Jahr>, risikofrei: Double = 2.0, beta: Double? = null) = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 20.0, verlust = false, jahre = j, aktien = 100.0, kasse = 200.0,
        schulden = 100.0, ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0,
        beta = beta, risikofrei = risikofrei, anleihezins = 3.0, lynch = null,
    )

    // ------------------------------------------------------------ RM-4
    @Test fun earningsValueWithWacc() {
        // Interest 2 %, beta 1: cost of equity 7 %, debt capital 3.5 % after tax 2.8 %; market value 10 000, debt 100:
        // WACC (10 000 times 7 + 100 times 3.5 times 0.8) / 10 100 = 6.958416 %. Earnings value 80 / 0.06958416 plus 200 minus 100 equals 1249.687 per 100 shares
        val e = Bewertungsmodelle.earningsPowerValue(inputFor(epvYears()))
        assertEquals(12.496870, e.wertJeAktie!!, 1e-4)
        assertEquals(6.958416, e.annahmen.first { it.art == Bewertungsmodelle.Art.KAPITALKOSTEN }.wert, 1e-5)
        // Interest 4 %, beta 1.4: cost of equity 11 %, WACC 10.934653 %, earnings value 8.316190
        assertEquals(8.316190, Bewertungsmodelle.earningsPowerValue(inputFor(epvYears(), risikofrei = 4.0, beta = 1.4)).wertJeAktie!!, 1e-4)
        // without cost of capital data it stays at 8 %: (80 / 0.08 plus 100) / 100 = 11
        assertEquals(11.0, Ertragswert.computeFrom(epvYears(), 200.0, 100.0, 100.0)!!.jeAktie, 1e-9)
        assertEquals(Ertragswert.KAPITALKOSTEN, Ertragswert.computeFrom(epvYears(), 200.0, 100.0, 100.0)!!.kapitalkosten, 1e-9)
        // 10 % cost of capital: (80 / 0.10 plus 100) / 100 = 9
        assertEquals(9.0, Ertragswert.computeFrom(epvYears(), 200.0, 100.0, 100.0, 10.0)!!.jeAktie, 1e-9)
        // unusable cost of capital falls back to 8 %
        assertEquals(11.0, Ertragswert.computeFrom(epvYears(), 200.0, 100.0, 100.0, Double.NaN)!!.jeAktie, 1e-9)
    }

    // ------------------------------------------------------------ RM-5
    @Test fun reverseDcfWithDividends() {
        // without dividend as before: P/E 15 equals target P/E 15 and return 8 demands exactly 8 % growth
        assertEquals(8.0, ReverseDcf.growthOf(15.0, 8.0, 15.0)!!.wachstum, 1e-9)
        // 3 % dividend yield at P/E 15 is 45 % payout; the required growth falls to 4.8544 %
        assertEquals(0.45, ReverseDcf.payoutShareFor(15.0, 3.0), 1e-12)
        val mit = ReverseDcf.growthOf(15.0, 8.0, 15.0, dividendenrendite = 3.0)!!
        assertEquals(4.8544, mit.wachstum, 1e-3)
        // Cross-check: with this growth and 45 % payout the value today equals the P/E
        assertEquals(15.0, ReverseDcf.presentValue(mit.wachstum, 10, 15.0, 8.0, 0.45), 1e-6)
        // P/E 30, target 15, 2 % dividend (60 % payout): 12.4481 % instead of 15.7515 % without
        assertEquals(12.4481, ReverseDcf.growthOf(30.0, 8.0, 15.0, dividendenrendite = 2.0)!!.wachstum, 1e-3)
        assertEquals(15.7515, ReverseDcf.growthOf(30.0, 8.0, 15.0)!!.wachstum, 1e-3)
        // the payout is limited to 100 % (20 % return at P/E 10), without return zero
        assertEquals(1.0, ReverseDcf.payoutShareFor(10.0, 20.0), 1e-12)
        assertEquals(0.0, ReverseDcf.payoutShareFor(10.0, 0.0), 1e-12)
        assertEquals(0.0, ReverseDcf.payoutShareFor(10.0, Double.NaN), 1e-12)
        // fair value: 5 % growth, P/E 15, 3 % dividend (45 % payout): 100 times value today 15.1841 divided by 15 equals 101.2275
        assertEquals(101.2275, Bewertungsblick.fairPrice(100.0, 15.0, 5.0, 15.0, 3.0)!!, 1e-3)
        // at the priced-in growth the fair value is exactly the price
        assertEquals(150.0, Bewertungsblick.fairPrice(150.0, 15.0, mit.wachstum, 15.0, 3.0)!!, 1e-6)
    }

    // ------------------------------------------------------------ RM-6
    @Test fun bankCostOfCapitalFromCentralRate() {
        // [0.90] Without a passed rate: fallback interest 2 % plus 5 % times beta (without beta 1), limits 7 to 15 % as in all models
        // without beta: 2 + 5 = 7 %, reasonable (14 - 2) / (7 - 2) = 2.4
        val ohne = Bewertungsblick.bankValuation(1.2, 14.0)!!
        assertEquals(2.4, ohne.angemessen!!, 1e-12)
        assertEquals(7.0, ohne.kapitalkosten, 1e-12)
        // Beta 1.6: 2 + 8 = 10 %, reasonable 12 / 8 = 1.5
        val hoch = Bewertungsblick.bankValuation(1.2, 14.0, 1.6)!!
        assertEquals(10.0, hoch.kapitalkosten, 1e-12)
        assertEquals(1.5, hoch.angemessen!!, 1e-12)
        // Beta above 1.6 counts as 1.6
        assertEquals(10.0, Bewertungsblick.bankCostOfCapital(5.0), 1e-12)
        // A passed rate (interest by currency, premium, country premium) applies: 11 %, reasonable 12 / 9
        val satz = Bewertungsblick.bankValuation(1.2, 14.0, 1.0, 11.0)!!
        assertEquals(11.0, satz.kapitalkosten, 1e-12)
        assertEquals(1.3333, satz.angemessen!!, 1e-3)
    }

    // ------------------------------------------------------------ RM-29
    @Test fun balanceSentenceOnlyForShiftedThreshold() {
        val k = Bewertungsmodelle.KAUFEN_AB
        val v = Bewertungsmodelle.VERKAUFEN_UNTER
        val kaufen = Bewertungsmodelle.Einstufung.KAUFEN
        val verkaufen = Bewertungsmodelle.Einstufung.VERKAUFEN
        val halten = Bewertungsmodelle.Einstufung.HALTEN
        // a positive scale only lowers the Buy threshold: for Sell no sentence, for Buy and Hold there is one
        assertTrue(Bewertungsmodelle.isStatedThresholdShifted(k - 5.0, v, kaufen))
        assertFalse(Bewertungsmodelle.isStatedThresholdShifted(k - 5.0, v, verkaufen))
        assertTrue(Bewertungsmodelle.isStatedThresholdShifted(k - 5.0, v, halten))
        // a negative scale raises both thresholds
        assertTrue(Bewertungsmodelle.isStatedThresholdShifted(k + 10.0, v + 10.0, verkaufen))
        // nothing shifted: never a sentence
        for (e in listOf(kaufen, halten, verkaufen)) assertFalse(Bewertungsmodelle.isStatedThresholdShifted(k, v, e))
        // Shift under 0.05 points does not count
        assertFalse(Bewertungsmodelle.isStatedThresholdShifted(k - 0.04, v, kaufen))
    }

    // ------------------------------------------------------------ RM-35
    @Test fun grahamFormulaOnlySideValue() {
        assertFalse(Bewertungsmodelle.Modell.GRAHAM_FORMEL.gesamt)
        val j = listOf(yearFor("2021-12-31", 100.0), yearFor("2022-12-31", 110.0), yearFor("2023-12-31", 121.0))
        val alle = Bewertungsmodelle.allOf(inputFor(j))
        val graham = alle.first { it.modell == Bewertungsmodelle.Modell.GRAHAM_FORMEL }
        // it is still calculated: 5 times (8.5 plus 2 times 10) times 4.4 divided by 4 = 156.75
        assertEquals(156.75, graham.wertJeAktie!!, 1e-9)
        // it does not enter the range and the median
        val werte = Bewertungsmodelle.valuesOf(alle)
        assertNotNull(werte)
        assertTrue(werte.none { Math.abs(it - 156.75) < 1e-9 })
    }

    // ------------------------------------------------------------ RM-32
    @Test fun gordonNamesForwardDividend() {
        // Dividend 100 times 3 % = 3, cost 7 %, growth 4 %: value 3 times 1.04 / 0.03 = 104, the row names 3.12 as next year's dividend
        val j = listOf(yearFor("2021-12-31", 100.0), yearFor("2022-12-31", 110.0), yearFor("2023-12-31", 121.0))
        val e = inputFor(j).let {
            Bewertungsmodelle.Eingabe(
                gattung = it.gattung, kurs = 100.0, kgv = 20.0, verlust = false, jahre = j, aktien = 100.0, kasse = null, schulden = null, ekRendite = 10.0,
                buchwertJeAktie = null, dividendenrendite = 3.0, ausschuettung = 50.0, dividendenrendite5J = 2.5, beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null,
            )
        }
        val g = Bewertungsmodelle.gordon(e)
        assertEquals(104.0, g.wertJeAktie!!, 1e-9)
        assertEquals(3.12, g.annahmen.first { it.art == Bewertungsmodelle.Art.DIVIDENDE_FORWARD }.wert, 1e-9)
        assertEquals(3.0, g.annahmen.first { it.art == Bewertungsmodelle.Art.DIVIDENDE_JE_AKTIE }.wert, 1e-9)
    }
}
