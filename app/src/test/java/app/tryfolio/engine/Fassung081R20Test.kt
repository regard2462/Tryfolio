package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// round 20: missing EPS blocks P/E, models and verdict (Michelin 1802, 3801), verdict only from three models, median against price,
// EBITDA against gross profit and EPS against share count (NVIDIA 3953).
class Fassung081R20Test {

    // profile like Michelin's: EPS missing (cleared by the fetch), the P/E comes only from the price fetch
    private fun withoutEps() = MarketApi.Profile(
        financialCurrency = "EUR", eps = 0.0, trailingPe = 0.0, priceToBook = 1.2,
        netIncome = 1.9e9, equity = 22.8e9, marketCap = 0.0,
        mehr = MarketApi.MehrKennzahlen(aktien = 712e6),
    )

    @Test fun missingEarningsBlockStocksPermanently() {
        val p = ProfilPlausibel.cleaned(withoutEps(), kurs = 33.3, boersenwert = null, handelsWaehrung = "EUR", aktie = true)
        assertTrue(p.jeAktieGesperrt)
        assertEquals(0.0, p.trailingPe, 0.0)
        // a remembered profile with P/E but without EPS gets no P/E
        val alt = ProfilPlausibel.cleaned(withoutEps().copy(trailingPe = 3.15), kurs = 33.3, boersenwert = null, handelsWaehrung = "EUR", aktie = true)
        assertTrue(alt.jeAktieGesperrt)
        assertEquals(0.0, alt.trailingPe, 0.0)
        // ETF and crypto remain untouched
        val etf = ProfilPlausibel.cleaned(withoutEps().copy(trailingPe = 20.0), kurs = 33.3, boersenwert = null, handelsWaehrung = "EUR", aktie = false)
        assertFalse(etf.jeAktieGesperrt)
        assertEquals(20.0, etf.trailingPe, 0.0)
        // with EPS everything stays as it is
        val ok = ProfilPlausibel.cleaned(withoutEps().copy(eps = 2.7, trailingPe = 12.0), kurs = 33.3, boersenwert = null, handelsWaehrung = "EUR", aktie = true)
        assertFalse(ok.jeAktieGesperrt)
        assertEquals(12.0, ok.trailingPe, 0.0)
    }

    private fun resultFor(m: Bewertungsmodelle.Modell, w: Double) = Bewertungsmodelle.Ergebnis(m, w, emptyList(), true, null)

    @Test fun verdictOnlyFromFourModelsAndMedianNearPrice() {
        val sieben = listOf(
            Bewertungsmodelle.Modell.DCF, Bewertungsmodelle.Modell.GRAHAM_ZAHL, Bewertungsmodelle.Modell.GRAHAM_FORMEL, Bewertungsmodelle.Modell.EPV,
            Bewertungsmodelle.Modell.GORDON, Bewertungsmodelle.Modell.RESIDUAL, Bewertungsmodelle.Modell.LYNCH,
        ).map { resultFor(it, 68.78) }
        // Michelin: median 68.78 at price 36.54 (1.88 times), metrics missing: no verdict
        assertNull(Bewertungsmodelle.overallOf(sieben, 36.54, null, true))
        // the same models with full metrics: verdict as before
        assertTrue(Bewertungsmodelle.overallOf(sieben, 36.54, null, false) != null)
        // less than 0.45 times
        assertNull(Bewertungsmodelle.overallOf(sieben, 160.0, null, true))
        // within the limits despite missing metrics
        assertTrue(Bewertungsmodelle.overallOf(sieben, 50.0, null, true) != null)
        // two models: never a verdict
        assertNull(Bewertungsmodelle.overallOf(sieben.take(2), 60.0, null, false))
        // [0.90] even three models carry no verdict (minimum number four)
        assertNull(Bewertungsmodelle.overallOf(sieben.take(3), 60.0, null, false))
        // [RM-35] the Graham formula does not count toward the range: four models without it
        val ohneGraham = sieben.filter { it.modell != Bewertungsmodelle.Modell.GRAHAM_FORMEL }
        assertTrue(Bewertungsmodelle.overallOf(ohneGraham.take(4), 60.0, null, false) != null)
        assertNull(Bewertungsmodelle.overallOf(sieben.take(4), 60.0, null, false))
    }

    @Test fun areMetricsMissing() {
        assertTrue(Runde20.areMetricsMissing(0.0, 1e9, 12.0, false))
        assertTrue(Runde20.areMetricsMissing(2.0, null, 12.0, false))
        assertTrue(Runde20.areMetricsMissing(2.0, 1e9, null, false))
        assertTrue(Runde20.areMetricsMissing(2.0, 1e9, 12.0, true))
        assertFalse(Runde20.areMetricsMissing(2.0, 1e9, 12.0, false))
    }

    @Test fun ebitdaAboveGrossProfitIsDropped() {
        // NVIDIA: EBITDA 201.27 on revenue 215.94 and gross margin 74.7 %, without gross profit in the statements
        assertTrue(Runde20.isEbitdaWrong(201.27e9, 215.94e9, 74.7, null))
        assertTrue(Runde20.isEbitdaWrong(201.27e9, 215.94e9, 74.7, 0.0))
        assertFalse(Runde20.isEbitdaWrong(120.0e9, 215.94e9, 74.7, null))
        // with gross profit from the statements
        assertTrue(Runde20.isEbitdaWrong(180e9, 215.94e9, null, 161.0e9))
        // without data no decision
        assertFalse(Runde20.isEbitdaWrong(180e9, null, null, null))
        val p = MarketApi.Profile(
            ebitda = 201.27e9, revenue = 215.94e9, grossMargin = 74.7, mehr = MarketApi.MehrKennzahlen(ebitdaMarge = 93.2),
            yearly = listOf(MarketApi.FinPeriod("2026", 0L, 215.94e9, 120.07e9)),
        )
        val b = ProfilPlausibel.cleaned(p, aktie = true)
        assertEquals(0.0, b.ebitda, 0.0)
        assertEquals(0.0, b.mehr.ebitdaMarge, 0.0)
    }

    @Test fun epsAgainstShareCount() {
        // NVIDIA: 9.31 times 24.15 billion shares is 225 billion, the annual earnings next to it 120.07 billion: does not fit, fits the twelve months
        assertEquals(Runde20.EpsZeile.ZWOELF_MONATE, Runde20.epsLine(9.31, 24.15e9, 120.07e9, 224.0e9, false))
        // fits neither of the two: dropped
        assertEquals(Runde20.EpsZeile.WEG, Runde20.epsLine(9.31, 24.15e9, 120.07e9, 150.0e9, false))
        // the quarter page already names the period: only normal or gone
        assertEquals(Runde20.EpsZeile.WEG, Runde20.epsLine(9.31, 24.15e9, 120.0e9, 120.0e9, true))
        assertEquals(Runde20.EpsZeile.NORMAL, Runde20.epsLine(4.97, 24.15e9, 120.07e9, 224.0e9, false))
        // 35 % deviation is allowed
        assertEquals(Runde20.EpsZeile.NORMAL, Runde20.epsLine(1.0, 100.0, 134.0, null, false))
        assertEquals(Runde20.EpsZeile.WEG, Runde20.epsLine(1.0, 100.0, 160.0, null, false))
        // without share count or earnings nothing to check
        assertEquals(Runde20.EpsZeile.NORMAL, Runde20.epsLine(9.31, null, 120.07e9, null, false))
        assertEquals(Runde20.EpsZeile.NORMAL, Runde20.epsLine(9.31, 24.15e9, null, null, false))
    }
}
