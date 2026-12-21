package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// round 16, 1802: per-share figures against the totals (net income, equity).
class Fassung081R16Test {

    private fun profileOf(
        eps: Double, kgv: Double, kurs: Double, boersenwert: Double, aktien: Double, nettoQuartal: Double,
        eigenkapital: Double, buchwert: Double, waehrung: String = "EUR", dividende: Double = 0.0, quartale: Int = 4,
    ) = MarketApi.Profile(
        financialCurrency = waehrung, eps = eps, trailingPe = kgv, currentPrice = kurs, marketCap = boersenwert,
        equity = eigenkapital, priceToBook = 2.0, dividendRate = dividende, dividendYield = if (kurs > 0) dividende / kurs * 100.0 else 0.0,
        netIncome = nettoQuartal * 4,
        quarterly = List(quartale) { MarketApi.FinPeriod("q$it", 0L, 0.0, nettoQuartal) },
        mehr = MarketApi.MehrKennzahlen(aktien = aktien, buchwertJeAktie = buchwert),
    )

    // Michelin-like: 712 million shares at 32 euros, net income 1.9 billion, equity 11.5 billion; the source states 10.24 euros EPS
    private fun michelinStatements(eps: Double = 10.24, buchwert: Double = 16.15, dividende: Double = 0.0) =
        profileOf(eps, 3.1, 32.0, 22.8e9, 712e6, 475e6, 11.5e9, buchwert, dividende = dividende)

    @Test fun michelinLikeCaseIsBlockedAndComputedFromTotals() {
        val p = ProfilPlausibel.cleaned(michelinStatements(), kurs = 32.0, boersenwert = 22.8e9, handelsWaehrung = "EUR")
        assertTrue(p.jeAktieGesperrt)
        assertEquals(0.0, p.eps, 0.0)
        assertEquals(0.0, p.mehr.buchwertJeAktie, 0.0)
        assertEquals(22.8e9 / 1.9e9, p.trailingPe, 1e-9)
        assertEquals(22.8e9 / 11.5e9, p.priceToBook, 1e-9)
    }

    @Test fun wrongBookValueAloneBlocksEarningsToo() {
        val p = ProfilPlausibel.cleaned(michelinStatements(eps = 2.67, buchwert = 64.0), handelsWaehrung = "EUR")
        assertTrue(p.jeAktieGesperrt)
        assertEquals(0.0, p.eps, 0.0)
    }

    @Test fun dividendStaysOnlyIfTotalFitsEarnings() {
        val klein = ProfilPlausibel.cleaned(michelinStatements(dividende = 1.38), handelsWaehrung = "EUR")
        assertEquals(1.38, klein.dividendRate, 1e-9)
        val gross = ProfilPlausibel.cleaned(michelinStatements(dividende = 4.0), handelsWaehrung = "EUR")
        assertEquals(0.0, gross.dividendRate, 0.0)
        assertEquals(0.0, gross.dividendYield, 0.0)
    }

    @Test fun appleLikeCaseStaysUnchanged() {
        val p = profileOf(6.4, 31.0, 200.0, 3.0e12, 15e9, 24e9, 66e9, 4.4, waehrung = "USD")
        assertSame(p, ProfilPlausibel.cleaned(p, handelsWaehrung = "USD"))
    }

    @Test fun bankStaysUnchanged() {
        val p = profileOf(19.7, 12.7, 250.0, 700e9, 2.8e9, 13.8e9, 330e9, 116.0, waehrung = "USD")
        assertSame(p, ProfilPlausibel.cleaned(p, handelsWaehrung = "USD"))
    }

    @Test fun lossMakingCompanyIsNotChecked() {
        val p = profileOf(-2.0, 0.0, 10.0, 1e9, 100e6, -125e6, 1e9, 5.0, waehrung = "USD")
        assertSame(p, ProfilPlausibel.cleaned(p, handelsWaehrung = "USD"))
        // negative equity
        val q = profileOf(3.0, 10.0, 30.0, 3e9, 100e6, 75e6, -2e9, -20.0, waehrung = "USD")
        assertSame(q, ProfilPlausibel.cleaned(q, handelsWaehrung = "USD"))
    }

    @Test fun otherReportingOrUnknownTradingCurrencyIsNoCase() {
        val adr = michelinStatements().copy(financialCurrency = "TWD")
        assertSame(adr, ProfilPlausibel.cleaned(adr, handelsWaehrung = "USD"))
        val m = michelinStatements()
        assertSame(m, ProfilPlausibel.cleaned(m))
    }

    @Test fun pencePriceFitsMarketCapInPounds() {
        // price 3200 pence, market cap 22.8 billion pounds, 712 million shares, EPS 2.67 pounds, report in pounds
        val p = profileOf(2.67, 12.0, 3200.0, 22.8e9, 712e6, 475e6, 11.5e9, 16.15, waehrung = "GBP")
        assertSame(p, ProfilPlausibel.cleaned(p, kurs = 3200.0, boersenwert = 22.8e9, handelsWaehrung = "GBp"))
        // the same stock with wrong EPS is also detected in pence
        assertTrue(ProfilPlausibel.cleaned(p.copy(eps = 10.24), kurs = 3200.0, boersenwert = 22.8e9, handelsWaehrung = "GBp").jeAktieGesperrt)
    }

    @Test fun lastFiscalYearAppliesWithoutFourQuarters() {
        val p = michelinStatements().copy(quarterly = emptyList(), netIncome = 1.9e9)
        assertEquals(1.9e9, ProfilPlausibel.trailingNetIncome(p), 1.0)
        assertTrue(ProfilPlausibel.cleaned(p, handelsWaehrung = "EUR").jeAktieGesperrt)
    }

    @Test fun mismatchedMarketCapYieldsNoNewPe() {
        // share count of the source 2 billion, market cap divided by price only 712 million: both figures contradict each other
        val r = Runde16.verify(10.24, 16.15, 32.0, 22.8e9, 2e9, 1.9e9, 11.5e9, true)
        assertTrue(r.unbrauchbar)
        assertNull(r.kgv)
        assertNull(r.kbv)
    }

    @Test fun factorTwoIsTheLimit() {
        // total earnings 1.9 billion against 3.7 billion (factor 1.95): fits; against 4.0 billion (factor 2.1): unusable
        assertFalse(Runde16.verify(5.2, 0.0, 32.0, 22.8e9, 712e6, 1.9e9, 0.0, true).unbrauchbar)
        assertTrue(Runde16.verify(5.6, 0.0, 32.0, 22.8e9, 712e6, 1.9e9, 0.0, true).unbrauchbar)
    }
}
