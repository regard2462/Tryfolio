package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Bewertungsmodelle.Gattung
import app.tryfolio.engine.Bewertungsmodelle.Grund
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// calculation errors from the check by an external reviewer, each case computed by hand.
class Fassung082GeminiPruefungTest {

    private fun candleAt(tag: String, close: Double) = Candle(LocalDate.parse(tag).toEpochDay() * 86_400_000L, close, close, close, close)

    private fun inputFor(
        jahre: List<Qualitaet.Jahr>, kurs: Double? = 5.0, aktien: Double? = 400.0, kurse: List<Candle> = emptyList(),
        splits: List<Splits.Split> = emptyList(), dividende: Double = 0.0, dividendeJeAktie: Double? = null, dividende5J: Double = 0.0,
    ) = Bewertungsmodelle.Eingabe(
        gattung = Gattung.NORMAL, kurs = kurs, kgv = 20.0, verlust = false, jahre = jahre, aktien = aktien, kasse = null, schulden = null,
        ekRendite = null, buchwertJeAktie = null, dividendenrendite = dividende, ausschuettung = 0.0, dividendenrendite5J = dividende5J,
        beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null, kursHistorie = kurse, splits = splits, dividendeJeAktie = dividendeJeAktie,
    )

    // Black-Scholes with dividend yield: s = k = 100, t = 1, vol 0.2, r 5 %, q 3 %.
    // d1 = (0 + (0.05 - 0.03 + 0.02) * 1) / 0.2 = 0.2, d2 = 0. call = 100 * e^-0.03 * N(0.2) - 100 * e^-0.05 * 0.5 = 56.214 - 47.561 = 8.653.
    // put-call parity: call - put = 100 * e^-0.03 - 100 * e^-0.05 = 97.0446 - 95.1229 = 1.9216.
    @Test fun blackScholesWithDividend() {
        val c = Pricing.blackScholes(100.0, 100.0, 1.0, 0.2, true, 0.05, 0.03)
        val p = Pricing.blackScholes(100.0, 100.0, 1.0, 0.2, false, 0.05, 0.03)
        assertEquals(8.653, c.price, 0.01)
        assertEquals(1.92161, c.price - p.price, 1e-5)
        // delta of the call: e^-0.03 * N(0.2) = 0.9704 * 0.5793 = 0.5622
        assertEquals(0.5622, c.delta, 1e-3)
        // without dividend everything stays as before
        val alt = Pricing.blackScholes(100.0, 100.0, 1.0, 0.2, true, 0.05)
        val null0 = Pricing.blackScholes(100.0, 100.0, 1.0, 0.2, true, 0.05, 0.0)
        assertEquals(alt.price, null0.price, 0.0)
        assertEquals(10.4506, alt.price, 1e-3)
        // a dividend lowers the call and raises the put
        assertTrue(c.price < alt.price)
        assertTrue(p.price > Pricing.blackScholes(100.0, 100.0, 1.0, 0.2, false, 0.05).price)
    }

    // the contract multiplier 100 is in the unit count of the parts: one contract at 5.00 costs 500.00.
    @Test fun buySheetContractMultiplier() {
        assertEquals(100, OptionsrechnerPlan.STUECK_JE_KONTRAKT)
        val plan = OptionsrechnerPlan.planOf(
            listOf(Optionsrechner.Bein(Optionsrechner.Art.CALL, 1, 100.0, 5.0, 0.3)), 4_000_000_000L, 0L, true,
        ) as OptionsrechnerPlan.Plan.Kaufbar
        assertEquals(100, plan.teile.single().stueck)
        assertEquals(500.0, plan.teile.single().stueck * plan.teile.single().preis, 1e-9)
    }

    // Gordon: dividend per share 2.00, cost 7 %, growth capped at 4 %: 2 * 1.04 / 0.03 = 69.33, independent of the price.
    @Test fun gordonIndependentOfPrice() {
        val jahre = listOf(
            Qualitaet.Jahr("2021-12-31", nettogewinn = 100.0), Qualitaet.Jahr("2022-12-31", nettogewinn = 110.0), Qualitaet.Jahr("2023-12-31", nettogewinn = 121.0),
        )
        val a = Bewertungsmodelle.gordon(inputFor(jahre, kurs = 100.0, dividende = 2.0, dividendeJeAktie = 2.0, dividende5J = 2.0))
        val b = Bewertungsmodelle.gordon(inputFor(jahre, kurs = 50.0, dividende = 4.0, dividendeJeAktie = 2.0, dividende5J = 2.0))
        assertEquals(69.333, a.wertJeAktie!!, 1e-3)
        assertEquals(a.wertJeAktie!!, b.wertJeAktie!!, 1e-9)
        // without dividend per share, price times yield applies as before: 100 * 2 % = 2
        val c = Bewertungsmodelle.gordon(inputFor(jahre, kurs = 100.0, dividende = 2.0, dividende5J = 2.0))
        assertEquals(69.333, c.wertJeAktie!!, 1e-3)
    }

    // split 4:1 after the last statement. statements: 100 shares (unadjusted), prices retroactively converted to 5, today 400 shares.
    // P/S: market cap in today's shares 5 * 400 = 2000 divided by revenue 1000 = 2, value 2 * 1000 / 400 = 5. EV/EBIT: 2000 / 100 = 20, value 20 * 100 / 400 = 5.
    @Test fun historicalMultiplesWithSplit() {
        val jahre = (2021..2023).map { Qualitaet.Jahr("$it-12-31", aktien = 100.0, umsatz = 1000.0, ebit = 100.0, gesamtschulden = 0.0, kasse = 0.0) }
        val kurse = (2021..2023).map { candleAt("$it-12-31", 5.0) }
        val split = Splits.Split(LocalDate.parse("2024-06-03").toEpochDay() * 86_400_000L, 4.0, 1.0)
        val kuv = Bewertungsmodelle.historicalPs(inputFor(jahre, kurse = kurse, splits = listOf(split)))
        assertEquals(5.0, kuv.wertJeAktie!!, 1e-9)
        val ev = Bewertungsmodelle.historicalEvEbit(inputFor(jahre, kurse = kurse, splits = listOf(split)))
        assertEquals(5.0, ev.wertJeAktie!!, 1e-9)
        // without known splits it stays at the abort with reason SPLIT
        assertEquals(Grund.SPLIT, Bewertungsmodelle.historicalPs(inputFor(jahre, kurse = kurse)).grund)
        assertEquals(Grund.SPLIT, Bewertungsmodelle.historicalEvEbit(inputFor(jahre, kurse = kurse)).grund)
        // a split that does not explain the numbers (2:1 instead of 4:1) stays unexplained
        val falsch = Splits.Split(split.t, 2.0, 1.0)
        assertEquals(Grund.SPLIT, Bewertungsmodelle.historicalPs(inputFor(jahre, kurse = kurse, splits = listOf(falsch))).grund)
    }

    // fair value with dividends: earnings 10, price 100, growth 0, two years, P/E 10, required return 10 %, yield 5 %: d = 5 per year.
    // fair = 100 / 1.21 + 5 / 1.1 + 5 / 1.21 = 82.6446 + 4.5455 + 4.1322 = 91.3223. return: 5 / 1.05 + 105 / 1.05^2 = 100.
    @Test fun fairValueWithDividend() {
        val f = Analysis.fairValue(10.0, 100.0, 0.0, 2, 10.0, 10.0, 5.0)!!
        assertEquals(91.3223, f.fair, 1e-3)
        assertEquals(5.0, f.impliedReturn, 1e-6)
        assertEquals(10.0, f.dividenden, 1e-9)
        // without dividend as before: 100 / 1.21 = 82.6446, return 0 %
        val o = Analysis.fairValue(10.0, 100.0, 0.0, 2, 10.0, 10.0)!!
        assertEquals(82.6446, o.fair, 1e-3)
        assertEquals(0.0, o.impliedReturn, 1e-9)
    }

    // interest coverage: only an explicit zero is "no interest expense", missing data is not.
    @Test fun isInterestFree() {
        assertTrue(Kapitalkennzahlen.isInterestFree(Qualitaet.Jahr("2023-12-31", ebit = 1e9, zinsaufwand = 0.0)))
        assertFalse(Kapitalkennzahlen.isInterestFree(Qualitaet.Jahr("2023-12-31", ebit = 1e9, zinsaufwand = null)))
        assertFalse(Kapitalkennzahlen.isInterestFree(Qualitaet.Jahr("2023-12-31", ebit = -5.0, zinsaufwand = 0.0)))
        assertNull(Kapitalkennzahlen.interestCoverage(Qualitaet.Jahr("2023-12-31", ebit = 1e9, zinsaufwand = 0.0)))
        assertEquals(10.0, Kapitalkennzahlen.interestCoverage(Qualitaet.Jahr("2023-12-31", ebit = 100.0, zinsaufwand = 10.0))!!, 1e-9)
    }

    // backtest: two assets 50/50, asset B rises from 100 to 200 after 20 days, rebalanced monthly, fee 10 per order.
    // after costs less remains to invest: sum of the logged amounts is minus the costs (previously zero).
    @Test fun backtestLogAfterCosts() {
        val tag = PortfolioBacktest.TAG
        val von = LocalDate.parse("2023-01-01").toEpochDay()
        val a = (0..90).map { (von + it) * tag to 100.0 }
        val b = (0..90).map { (von + it) * tag to if (it < 20) 100.0 else 200.0 }
        val e = PortfolioBacktest.calculateIt(
            PortfolioBacktest.Eingabe(listOf(a, b), listOf(0.5, 0.5), PortfolioBacktest.Regel(PortfolioBacktest.Takt.MONATLICH), kosten = PortfolioBacktest.Kosten(0.0, 10.0)),
        )!!
        val um = e.geschaefte.filter { it.umschichtung }
        assertTrue(um.isNotEmpty())
        assertEquals(-um.sumOf { it.kosten }, um.sumOf { it.betrag }, 1e-6)
    }
}
