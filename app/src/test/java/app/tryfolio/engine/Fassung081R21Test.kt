package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// round 21: P/E and net margin against the totals (NVIDIA 4002), logo only for the matching name (4004).
class Fassung081R21Test {

    private fun quartale(umsatz: Double, gewinn: Double) =
        (1..4).map { MarketApi.FinPeriod("${it}Q26", 0L, umsatz / 4, gewinn / 4) }

    private fun nvidiaCase() = MarketApi.Profile(
        financialCurrency = "USD", eps = 9.31, trailingPe = 16.21, profitMargin = 64.0,
        netIncome = 120.07e9, equity = 100e9, marketCap = 3646.4e9, currentPrice = 151.01,
        quarterly = quartale(215.94e9, 120.07e9),
        mehr = MarketApi.MehrKennzahlen(aktien = 24.3e9),
    )

    @Test fun peAndEpsFromTotals() {
        val p = ProfilPlausibel.cleaned(nvidiaCase(), kurs = 151.01, boersenwert = 3646.4e9, handelsWaehrung = "USD", aktie = true)
        assertEquals(3646.4 / 120.07, p.trailingPe, 0.01)
        assertEquals(120.07e9 / 24.3e9, p.eps, 0.01)
        assertEquals(120.07 / 215.94 * 100.0, p.profitMargin, 0.01)
        assertTrue(p.kgvAbgeglichen)
        assertFalse(p.jeAktieGesperrt)
    }

    @Test fun matchingNumbersRemain() {
        val ok = nvidiaCase().copy(trailingPe = 29.0, eps = 4.9, profitMargin = 55.6)
        val p = ProfilPlausibel.cleaned(ok, kurs = 151.01, boersenwert = 3646.4e9, handelsWaehrung = "USD", aktie = true)
        assertEquals(29.0, p.trailingPe, 0.0)
        assertEquals(4.9, p.eps, 0.0)
        assertEquals(55.6, p.profitMargin, 0.0)
        assertFalse(p.kgvAbgeglichen)
    }

    @Test fun noPeAdjustmentWithoutMarketCapOrSameCurrency() {
        val a = Runde20.matchUp(16.2, null, 151.0, 24e9, 120e9, 216e9, 64.0, true)
        assertNull(a.kgv)
        assertNotNull(a.marge)
        val b = Runde20.matchUp(16.2, 3646e9, 151.0, 24e9, 120e9, 216e9, 55.6, false)
        assertNull(b.kgv)
        assertNull(b.marge)
        // market cap does not fit the share count: it itself counts as wrong
        val c = Runde20.matchUp(16.2, 3646e9, 151.0, 5e9, 120e9, 216e9, 55.6, true)
        assertNull(c.kgv)
    }

    @Test fun marginOnlyFromThreePercentagePoints() {
        assertNull(Runde20.matchUp(null, null, null, null, 120e9, 216e9, 58.0, true).marge)
        assertNotNull(Runde20.matchUp(null, null, null, null, 120e9, 216e9, 59.0, true).marge)
    }

    @Test fun oldTickerCarriesLogoOnlyWithMatchingName() {
        assertFalse(LogoDarstellung.isLogoMatch("FB", "ProShares S&P 500 Dynamic Daily Buffer"))
        assertTrue(LogoDarstellung.isLogoMatch("FB", "Meta Platforms, Inc."))
        assertTrue(LogoDarstellung.isLogoMatch("AAPL", "Apple Inc."))
        assertTrue(LogoDarstellung.isLogoMatch("FB", "FB"))
    }
}
