package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [29.11. RM-1, RM-10, RM-13 to RM-15] DCF with cash and debt, cluster limits of the scale, lognormal withdrawal plan.
// All expected values are re-calculated by hand (Python).
class Fassung2911RechenmodelleATest {

    // ------------------------------------------------------------ RM-1
    private fun yearFor(ende: String, netto: Double, fcf: Double, kasse: Double? = null, schulden: Double? = null) = Qualitaet.Jahr(
        ende = ende, nettogewinn = netto, bilanzsumme = 1000.0, verbindlichkeiten = 600.0, aktien = 100.0, freierCashflow = fcf,
        gesamtschulden = schulden, kasse = kasse,
    )

    // Earnings 100, 110, 121 (growth 10 %), free cash flow 100 with 100 shares, cost 7 %
    private fun yearsOf(kasse: Double? = null, schulden: Double? = null) = listOf(
        yearFor("2021-12-31", 100.0, 100.0), yearFor("2022-12-31", 110.0, 100.0), yearFor("2023-12-31", 121.0, 100.0, kasse, schulden),
    )

    private fun inputFor(j: List<Qualitaet.Jahr>, kasse: Double? = null, schulden: Double? = null, gattung: Bewertungsmodelle.Gattung = Bewertungsmodelle.Gattung.NORMAL) = Bewertungsmodelle.Eingabe(
        gattung = gattung, kurs = 100.0, kgv = 20.0, verlust = false, jahre = j, aktien = 100.0, kasse = kasse,
        schulden = schulden, ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0,
        beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null,
    )

    @Test fun dcfAddsOnlyCash() {
        // Without data it remains the present value of the cash flows: 35.446012
        assertEquals(35.446012, Bewertungsmodelle.dcf(inputFor(yearsOf())).wertJeAktie!!, 1e-5)
        // Cash 200 with 100 shares: plus 2.00 per share, the debt does not count
        val mit = Bewertungsmodelle.dcf(inputFor(yearsOf(), kasse = 200.0, schulden = 100.0))
        assertEquals(37.446012, mit.wertJeAktie!!, 1e-5)
        assertTrue(mit.annahmen.any { it.art == Bewertungsmodelle.Art.KASSE_JE_AKTIE && Math.abs(it.wert - 2.0) < 1e-9 })
        // If today's state is missing, the last statement applies: cash 300 gives plus 3.00
        assertEquals(38.446012, Bewertungsmodelle.dcf(inputFor(yearsOf(kasse = 300.0, schulden = 100.0))).wertJeAktie!!, 1e-5)
        // Debt alone changes nothing: debt 1000 with cash 0 gives the pure present value
        assertEquals(35.446012, Bewertungsmodelle.dcf(inputFor(yearsOf(), kasse = null, schulden = 1000.0)).wertJeAktie!!, 1e-5)
        // Even very high debt subtracts nothing
        assertEquals(35.446012, Bewertungsmodelle.dcf(inputFor(yearsOf(), schulden = 5000.0)).wertJeAktie!!, 1e-5)
        // REIT like all categories: only the cash (200 / 100 shares = 2.00): 37.446012
        assertEquals(37.446012, Bewertungsmodelle.dcf(inputFor(yearsOf(), kasse = 200.0, schulden = 1000.0, gattung = Bewertungsmodelle.Gattung.REIT)).wertJeAktie!!, 1e-5)
        // Without net position no additional assumption
        assertFalse(Bewertungsmodelle.dcf(inputFor(yearsOf())).annahmen.any { it.art == Bewertungsmodelle.Art.KASSE_JE_AKTIE })
    }

    // ------------------------------------------------------------ RM-13 to RM-15
    private fun p(k: BullBear.Kennzahl, faktor: Double = 1.0) = BullBear.Punkt(k.seite, kennzahl = k, faktor = faktor)

    @Test fun earningsClusterCountsAtMostThree() {
        val rohe = listOf(p(BullBear.Kennzahl.WACHSTUM), p(BullBear.Kennzahl.GEWINNWACHSTUM), p(BullBear.Kennzahl.GEWINNE_STEIGEN), p(BullBear.Kennzahl.ZYKLISCH))
        // before 4.0 vs. 0.5 (scale 78), now 3.0 vs. 0.5: (3.0 - 0.5) / 3.5 = 71.4 rounded 71
        val w = BullBear.balanceScale(rohe)!!
        assertEquals(3.0, w.dafuer, 1e-9)
        assertEquals(0.5, w.dagegen, 1e-9)
        assertEquals(71, w.wert)
        // Factor 0.75 per item: 1.5 times 0.75 = 1.125 and 1.0 times 0.75 = 0.75
        assertEquals(1.125, w.punkte.first { it.kennzahl == BullBear.Kennzahl.WACHSTUM }.gewicht, 1e-9)
        assertEquals(0.75, w.punkte.first { it.kennzahl == BullBear.Kennzahl.GEWINNE_STEIGEN }.gewicht, 1e-9)
        // exactly at the limit (1.5 plus 1.5) everything stays unchanged
        val zwei = BullBear.balanceScale(listOf(p(BullBear.Kennzahl.WACHSTUM), p(BullBear.Kennzahl.GEWINNWACHSTUM)))!!
        assertEquals(3.0, zwei.dafuer, 1e-9)
        assertEquals(1.5, zwei.punkte.first().gewicht, 1e-9)
        // Opposite side: shrinking revenue 1.5 plus falling earnings 1.5 plus loss 2.0 gives 3.0
        val minus = BullBear.balanceScale(listOf(p(BullBear.Kennzahl.SCHRUMPFT), p(BullBear.Kennzahl.GEWINN_FAELLT), p(BullBear.Kennzahl.VERLUST)))!!
        assertEquals(3.0, minus.dagegen, 1e-9)
        assertEquals(-100, minus.wert)
    }

    @Test fun balanceClusterCountsAtMostTwoAndHalf() {
        // Debt 1.5 plus Altman 1.5 plus Piotroski 1.0 are 4.0, capped at 2.5. Plus one plus item 2.5: scale exactly 0.
        val w = BullBear.balanceScale(
            listOf(p(BullBear.Kennzahl.SCHULDEN), p(BullBear.Kennzahl.BILANZ_GEFAEHRDET), p(BullBear.Kennzahl.PIOTROSKI_SCHWACH), p(BullBear.Kennzahl.MARGE_HOCH, 2.5)),
        )!!
        assertEquals(2.5, w.dagegen, 1e-9)
        assertEquals(2.5, w.dafuer, 1e-9)
        assertEquals(0, w.wert)
        // Factor 0.625: debt 1.5 times 0.625 = 0.9375
        assertEquals(0.9375, w.punkte.first { it.kennzahl == BullBear.Kennzahl.SCHULDEN }.gewicht, 1e-9)
        // Beneish (accounting anomaly) is a different sign and still counts fully
        val mitBeneish = BullBear.balanceScale(listOf(p(BullBear.Kennzahl.SCHULDEN), p(BullBear.Kennzahl.BILANZ_AUFFAELLIG)))!!
        assertEquals(2.5, mitBeneish.dagegen, 1e-9)
    }

    @Test fun analystClusterCountsAtMostOnePointFive() {
        // Price target 1.0 plus upgrades with a lead of 2 (0.5 times 2 = 1.0) are 2.0, capped at 1.5
        val w = BullBear.balanceScale(listOf(p(BullBear.Kennzahl.ANALYSTEN_POSITIV), p(BullBear.Kennzahl.STUFEN_HOCH, 2.0)))!!
        assertEquals(1.5, w.dafuer, 1e-9)
        assertEquals(0.75, w.punkte.first { it.kennzahl == BullBear.Kennzahl.ANALYSTEN_POSITIV }.gewicht, 1e-9)
        // Opposite side: skeptical 1.0 plus downgrades 1.0 gives 1.5
        val minus = BullBear.balanceScale(listOf(p(BullBear.Kennzahl.ANALYSTEN_SKEPTISCH), p(BullBear.Kennzahl.STUFEN_AB, 2.0)))!!
        assertEquals(1.5, minus.dagegen, 1e-9)
        // Price target and upgrade below 1.5 (1.0 plus 0.5) stay unchanged
        val klein = BullBear.balanceScale(listOf(p(BullBear.Kennzahl.ANALYSTEN_POSITIV), p(BullBear.Kennzahl.STUFEN_HOCH)))!!
        assertEquals(1.5, klein.dafuer, 1e-9)
        assertEquals(1.0, klein.punkte.first { it.kennzahl == BullBear.Kennzahl.ANALYSTEN_POSITIV }.gewicht, 1e-9)
        // The limit does not affect headline topics and other metrics
        val sonst = BullBear.balanceScale(listOf(p(BullBear.Kennzahl.INSIDER_KAUFEN), p(BullBear.Kennzahl.NETTOKASSE), p(BullBear.Kennzahl.CASHFLOW_POSITIV)))!!
        assertEquals(4.0, sonst.dafuer, 1e-9)
    }

    // ------------------------------------------------------------ RM-10
    @Test fun lognormalParametersMatchMeanAndDeviation() {
        // Stocks 5.5 % mean, 17 % dispersion: s = 0.1601059, mu = 0.0407238
        assertEquals(0.1601059, Entnahmeplan.logSigma(0.055, 0.17), 1e-6)
        assertEquals(0.0407238, Entnahmeplan.logMean(0.055, 0.17), 1e-6)
        // Safe 1 % and 7 %: s = 0.0692239, mu = 0.0075544
        assertEquals(0.0692239, Entnahmeplan.logSigma(0.01, 0.07), 1e-6)
        assertEquals(0.0075544, Entnahmeplan.logMean(0.01, 0.07), 1e-6)
        // Expectation and variance of the return match the inputs exactly
        val s = Entnahmeplan.logSigma(0.055, 0.17)
        val mu = Entnahmeplan.logMean(0.055, 0.17)
        assertEquals(1.055, Math.exp(mu + s * s / 2), 1e-12)
        assertEquals(0.0289, (Math.exp(s * s) - 1) * Math.exp(2 * mu + s * s), 1e-12)
        // no dispersion: the return is the mean
        assertEquals(0.0, Entnahmeplan.logSigma(0.03, 0.0), 1e-12)
        assertEquals(Math.log(1.03), Entnahmeplan.logMean(0.03, 0.0), 1e-12)
    }

    @Test fun lognormalSequencesMatchMeanDeviationNeverTotalLoss() {
        val param = Entnahmeplan.NormalParameter(aktienRendite = 0.055, aktienStreuung = 0.17, sicherRendite = 0.01, sicherStreuung = 0.07, korrelation = 0.1)
        val folgen = Entnahmeplan.normalSequences(10, param, verlaeufe = 5_000)
        assertEquals(5_000, folgen.size)
        val alle = folgen.flatMap { it.aktien.toList() }
        val mittel = alle.average()
        val sd = Math.sqrt(alle.sumOf { (it - mittel) * (it - mittel) } / alle.size)
        // 50 000 draws: mean 5.5 % and dispersion 17 % accurate to half a point
        assertEquals(0.055, mittel, 0.005)
        assertEquals(0.17, sd, 0.005)
        // Lognormal: right-skewed, median below the mean (exp(mu) - 1 = 4.16 %)
        val median = alle.sorted()[alle.size / 2]
        assertEquals(Math.exp(0.0407238) - 1.0, median, 0.005)
        assertTrue(median < mittel)
        // Even with extreme dispersion every return stays above minus 100 %
        val wild = Entnahmeplan.normalSequences(10, param.copy(aktienStreuung = 0.9), verlaeufe = 2_000)
        assertTrue(wild.all { f -> f.aktien.all { it > -1.0 } && f.sicher.all { it > -1.0 } })
        // same input, same result
        val b = Entnahmeplan.normalSequences(10, param, verlaeufe = 5_000)
        assertEquals(folgen[17].aktien[3], b[17].aktien[3], 0.0)
        assertNotNull(Entnahmeplan.normalDistribution(Entnahmeplan.Plan(1_000_000.0, 40_000.0, 30, 0.7, 0.002), param, verlaeufe = 300))
    }
}
