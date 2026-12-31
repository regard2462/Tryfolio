package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.ui.InsiderNetzStand
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.90, third round: minimum of four models for a verdict, Yahoo path of the bands (EPS from earnings, order of magnitude for MSFT, SAP, ASML, Toyota),
// SEC series with lagging earnings (Exxon), sector phase in chunks of 20, insider network state before scale and insider row.
class Fassung090Befunde3Test {

    // ---------------------------------------------------------------- 1. minimum of four models

    @Test fun aVerdictNeedsAtLeastFourModels() {
        assertEquals(4, Bewertungsmodelle.SPANNE_MIN_MODELLE)
        // a single number for page, dossier, finder and notes
        assertEquals(Bewertungsmodelle.SPANNE_MIN_MODELLE, Widerspruch.MIN_MODELLE_URTEIL)
        assertTrue(Runde17x.isVerdictViable(4))
        assertFalse(Runde17x.isVerdictViable(3))
        // Allianz: three models (Gordon 636.94, Excess Return 713, Lynch 741.55) all above the price 488: formerly "Unterbewertet" (undervalued), now no classification
        assertNull(Bewertungsmodelle.overallOf(emptyList(), 488.0, zusatzWerte = listOf(636.94, 713.0, 741.55)))
        // with a fourth model the verdict is there again
        val vier = Bewertungsmodelle.overallOf(emptyList(), 488.0, zusatzWerte = listOf(636.94, 713.0, 741.55, 448.85))
        assertNotNull(vier)
        assertEquals(4, vier!!.anzahl)
        assertNotNull(vier.einstufung)
    }

    @Test fun medianOnlyInformationalWithTooFewModels() {
        // three values: the median 713 is shown for information only, without classification
        assertEquals(713.0, Bewertungsmodelle.infoMedian(listOf(741.55, 636.94, 713.0))!!, 1e-9)
        // two values: mean of both (Deutsche Bank: Gordon 25.06, Excess Return 50.39)
        assertEquals((25.06 + 50.39) / 2.0, Bewertungsmodelle.infoMedian(listOf(50.39, 25.06))!!, 1e-9)
        // one value is no median; from four values the classification applies, not the information
        assertNull(Bewertungsmodelle.infoMedian(listOf(10.0)))
        assertNull(Bewertungsmodelle.infoMedian(listOf(10.0, 20.0, 30.0, 40.0)))
        assertNull(Bewertungsmodelle.infoMedian(emptyList()))
    }

    @Test fun uncertaintyLevelNoLongerKnowsThree() {
        assertEquals(Bewertungsmodelle085.Unsicherheit.ERHOEHT, Bewertungsmodelle085.uncertaintyFor(4))
        assertNull(Bewertungsmodelle085.uncertaintyFor(3))
    }

    @Test fun finderWithoutVerdictForThreeModels() {
        // The finder reads the same function: without a total no margin, no model count
        val b = FinderScores.valuationOf(null, Bewertungsmodelle.overallOf(emptyList(), 488.0, zusatzWerte = listOf(636.94, 713.0, 741.55)))
        assertNull(b)
    }

    // ---------------------------------------------------------------- 2. Yahoo path of the bands

    private fun seriesOf(typ: String, vararg punkte: Pair<String, Double>): String =
        """{"meta":{"type":["$typ"]},"$typ":[""" + punkte.joinToString(",") { """{"asOfDate":"${it.first}","reportedValue":{"raw":${it.second}}}""" } + "]}"

    private fun answerFor(vararg reihen: String) = """{"timeseries":{"result":[""" + reihen.joinToString(",") + "]}}"

    // MSFT with Yahoo's raw values of 15.12.2026 (without EPS): revenue 346.445 bn, earnings 142.631 bn, shares 7.427 bn, equity 470.509 bn
    private val msft = answerFor(
        seriesOf("trailingOperatingRevenue", "2025-06-30" to 281.724e9, "2026-09-30" to 346.445e9),
        seriesOf("annualOperatingRevenue", "2025-06-30" to 281.724e9, "2026-06-30" to 331.839e9),
        seriesOf("trailingNetIncomeCommonStockholders", "2025-06-30" to 101.832e9, "2026-09-30" to 142.631e9),
        seriesOf("annualNetIncomeCommonStockholders", "2025-06-30" to 101.832e9, "2026-06-30" to 133.749e9),
        seriesOf("quarterlyOrdinarySharesNumber", "2025-06-30" to 7.434158655e9, "2026-06-30" to 7.428434704e9, "2026-09-30" to 7.427e9),
        seriesOf("quarterlyStockholdersEquity", "2026-06-30" to 442.387e9, "2026-09-30" to 470.509e9),
        seriesOf("trailingOperatingCashFlow", "2026-09-30" to 195.878e9),
        seriesOf("quarterlyTotalDebt", "2026-09-30" to 57.2e9),
        seriesOf("quarterlyCashCashEquivalentsAndShortTermInvestments", "2026-09-30" to 64.294e9),
        seriesOf("trailingEBIT", "2026-09-30" to 180.809e9),
        seriesOf("trailingDepreciationAndAmortization", "2026-09-30" to 42.131e9),
    )

    @Test fun yahooPathGivesMsftPeNot22TimesTooLowMultiples() {
        val basen = Historie078.yahooBases(Historie078.yahooSeries(msft))
        val b = basen.last()
        // EPS from earnings divided by shares: 142.631 bn divided by 7.427 bn equals 19.20 (SEC: 19.15)
        assertEquals(19.2, b.eps!!, 0.01)
        val kurs = 429.33
        assertEquals(22.36, Historie078.valuationMultiple(Historie078.Art.KGV, b, kurs)!!, 0.05)
        // Metrics page: P/S 9.2, P/B 6.8, P/CF 16.2 (price times shares divided by the TTM values), not 0.4 / 0.3 / 0.8
        assertEquals(9.2, Historie078.valuationMultiple(Historie078.Art.KUV, b, kurs)!!, 0.1)
        assertEquals(6.8, Historie078.valuationMultiple(Historie078.Art.KBV, b, kurs)!!, 0.1)
        assertEquals(16.3, Historie078.valuationMultiple(Historie078.Art.KCV, b, kurs)!!, 0.1)
        assertEquals(14.2, Historie078.valuationMultiple(Historie078.Art.EV_EBITDA, b, kurs)!!, 0.3)
    }

    @Test fun yahooPathMagnitudeForOtherExchangesAndCurrencies() {
        // Last reference dates of the raw data of 15.12.2026: revenue and share count in the reporting currency, price in the trading currency (same currency)
        fun psRatio(umsatz: Double, aktien: Double, kurs: Double) =
            Historie078.valuationMultiple(Historie078.Art.KUV, Historie078.Basis(0L, null, umsatz, null, null, aktien, null, null), kurs)!!
        assertEquals(5.40, psRatio(3.9387e10, 1.154204232e9, 184.30), 0.01)       // SAP.DE, euro
        assertEquals(11.63, psRatio(3.94735e10, 3.85417742e8, 1191.40), 0.01)      // ASML.AS, euro
        assertEquals(0.76, psRatio(5.3016662e13, 1.1778247313e10, 3429.0), 0.01)    // 7203.T, yen (revenue in yen, price in yen)
    }

    @Test fun noEpsPointWithoutShareCountOrWithLoss() {
        val r = Historie078.yahooSeries(answerFor(seriesOf("trailingNetIncome", "2026-09-30" to 1.0e9, "2025-09-30" to -2.0e9)))
        val aktien = listOf(Historie078.Punkt(Historie078.dateOf("2026-09-30")!!, 1.0e9))
        val eps = Historie078.epsFromEarnings(r, aktien)
        assertEquals(1, eps.size)
        assertEquals(1.0, eps.single().wert, 1e-9)
        assertTrue(Historie078.epsFromEarnings(r, emptyList()).isEmpty())
        // If Yahoo itself supplies an EPS, it applies
        val mit = Historie078.yahooBases(
            Historie078.yahooSeries(answerFor(seriesOf("trailingDilutedEPS", "2026-09-30" to 7.5), seriesOf("trailingNetIncome", "2026-09-30" to 1.0e9), seriesOf("quarterlyOrdinarySharesNumber", "2026-09-30" to 1.0e9))),
        )
        assertEquals(7.5, mit.single().eps!!, 1e-9)
    }

    // ---------------------------------------------------------------- 3. Realty Income: AFFO per share

    private fun reitInput(jahre: List<Qualitaet.Jahr>, aktienHeute: Double) = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.Gattung.REIT, kurs = 59.17, kgv = 40.5, verlust = false, jahre = jahre, aktien = aktienHeute, kasse = null, schulden = null, ekRendite = null,
        buchwertJeAktie = null, dividendenrendite = 5.5, ausschuettung = 0.0, dividendenrendite5J = 5.1, beta = 0.8, risikofrei = 4.3,
        anleihezins = null, lynch = null, branche = "REIT - Retail",
    )

    @Test fun affoPerShareUsesEachYearsShareCount() {
        // Realty Income, Yahoo's raw values (15.12.2026): earnings plus depreciation per year, shares at year end (capital increases: 660 to 934 million)
        val jahre = listOf(
            Qualitaet.Jahr("2022-12-31", nettogewinn = 869.408e6, abschreibungen = 1670.389e6, aktien = 660.300195e6),
            Qualitaet.Jahr("2023-12-31", nettogewinn = 872.309e6, abschreibungen = 1895.177e6, aktien = 752.46e6),
            Qualitaet.Jahr("2024-12-31", nettogewinn = 860.772e6, abschreibungen = 2395.644e6, aktien = 891.511e6),
            Qualitaet.Jahr("2025-12-31", nettogewinn = 1058.59e6, abschreibungen = 2524.2e6, aktien = 933.975e6),
        )
        val e = reitInput(jahre, aktienHeute = 951e6)
        val r = Bewertungsmodelle085.reitAffo(e)
        val basis = r.annahmen.first { it.art == Bewertungsmodelle085.Art.AFFO_JE_AKTIE }.wert
        // Without maintenance CapEx 85 % of FFO applies: per year divided by that year's shares (3.13 / 3.11 / 3.26), mean of the last three years
        assertEquals(3.164, basis, 0.001)
        // Reviewer's own calculation: mean of the totals divided by today's shares (951 million): 2.86, because the later capital increases dilute retroactively
        val summen = jahre.takeLast(3).map { (it.nettogewinn!! + it.abschreibungen!!) * 0.85 }
        val pruefer = summen.average() / 951e6
        assertEquals(2.862, pruefer, 0.001)
        assertTrue(basis > pruefer * 1.10)
        // FFO per share 2022 to 2025: 3.85 to 3.84, so no growth (total +12 % a year): growth 0
        assertEquals(0.0, r.annahmen.first { it.art == Bewertungsmodelle085.Art.WACHSTUM_KURZ }.wert, 1e-9)
        // Value per share by the formula (five years g, five years fading to 2 %, 2 % forever) with the model's rate: 45.7 at 8.3 %; the reviewer gets 41 to 47
        val k = Kapitalkosten.sentenceOrRate(e).eigenkapital
        fun valueFor(b: Double, g: Double, rr: Double, gt: Double = 2.0): Double {
            var cf = b; var summe = 0.0
            for (t in 1..10) { val w = if (t <= 5) g else g + (gt - g) * (t - 5) / 5; cf *= 1 + w / 100; summe += cf / Math.pow(1 + rr / 100, t.toDouble()) }
            return summe + cf * (1 + gt / 100) / ((rr - gt) / 100) / Math.pow(1 + rr / 100, 10.0)
        }
        assertEquals(valueFor(basis, 0.0, k), r.wertJeAktie!!, 0.01)
        assertEquals(8.3, k, 0.001)
        assertTrue(r.wertJeAktie!! in 41.0..48.0)
    }

    // ---------------------------------------------------------------- 4. Exxon: SEC series despite lagging earnings

    @Test fun secSeriesWithLaggingEarningsStaysUsable() {
        // Exxon on 15.12.2026: SEC EPS 5.94 (to 31.03.), page 9.72 (to 30.09.), price 151.23: P/E SEC 25.5 vs. page 15.56, ratio 1.64 (just under 1.67);
        // with a slightly higher price or earnings it was above, the card fell back to the four years from Yahoo
        val sec = listOf(Historie078.Basis(1L, 5.94, 3.34e11, null, null, 4.14e9, null, null))
        val seite = 15.56
        val kgvSec = 151.23 / 5.94
        assertTrue(Historie078.isAdsConsistent(kgvSec, seite))
        val hoeher = kgvSec * 1.06
        assertFalse(Historie078.isAdsConsistent(hoeher, seite))
        // Share count of the page 4.2 bn: same unit, the SEC series counts despite the gap
        assertTrue(Historie078.isSourceUsable(hoeher, seite, sec, 4.2e9, sec = true))
        // Depositary receipt: the page counts 5.19 bn receipts, the series 25.9 bn common shares, and the P/E is five times higher: no usable source
        val ads = listOf(Historie078.Basis(1L, 2.0, 3.0e12, null, null, 25.9e9, null, null))
        assertFalse(Historie078.isSourceUsable(5.0 * 20.0, 20.0, ads, 5.19e9, sec = true))
        // The exception applies only to SEC series, not to Yahoo (whose earnings now come from earnings divided by shares per common share)
        assertFalse(Historie078.isSourceUsable(hoeher, seite, sec, 4.2e9, sec = false))
        // without a share count of the page only the P/E counts
        assertFalse(Historie078.isSourceUsable(hoeher, seite, sec, null, sec = true))
        assertFalse(Historie078.isShareCountConsistent(emptyList(), 4.2e9))
    }

    @Test fun exxonSecSeriesFromHoldingAndPredecessor() {
        // Since 2026 the ticker XOM in the SEC list leads to ExxonMobil Holdings Corp (CIK 2115436, only recent reports); the history is at Exxon Mobil Corp (CIK 34088)
        val kuerzel = """{"0":{"cik_str":2115436,"ticker":"XOM","title":"ExxonMobil Holdings Corp"}}"""
        assertEquals("2115436", app.tryfolio.market.SecFormen.cikFromTickers(kuerzel, "XOM"))
        assertEquals(listOf("34088"), app.tryfolio.market.SecFormen.VORGAENGER["XOM"])
        fun dayOf(iso: String) = Historie078.dateOf(iso)!!
        fun q(von: String, bis: String, w: Double, filed: String) = Historie078.Fakt(dayOf(von), dayOf(bis), w, dayOf(filed))
        val holding = listOf(q("2026-07-01", "2026-09-30", 9.9, "2026-11-02"), q("2026-01-01", "2026-03-31", 1.0, "2026-05-04"))
        val vorgaengerin = listOf(q("2025-10-01", "2025-12-31", 1.7, "2026-02-18"), q("2026-01-01", "2026-03-31", 0.5, "2026-05-04"), q("2025-07-01", "2025-09-30", 1.76, "2025-11-03"))
        val z = Historie078.factsFromCiks(listOf(holding, vorgaengerin))
        // four periods, ascending; the duplicate period (Q1 2026) has the value of the holding company
        assertEquals(4, z.size)
        assertEquals(listOf("2025-09-30", "2025-12-31", "2026-03-31", "2026-09-30"), z.map { java.time.LocalDate.ofEpochDay(it.ende).toString() })
        assertEquals(1.0, z.first { it.ende == dayOf("2026-03-31") }.wert, 1e-9)
        // a single list stays unchanged
        assertEquals(holding, Historie078.factsFromCiks(listOf(holding)))
    }

    // ---------------------------------------------------------------- 5. sector phase in chunks of 20

    @Test fun queryInBatchesOfTwenty() {
        val symbole = (1..21).map { "S$it" }
        val stuecke = MarketApi.quoteChunks(symbole)
        assertEquals(listOf(20, 1), stuecke.map { it.size })
        assertEquals(symbole, stuecke.flatten())
        assertTrue(MarketApi.quoteChunks(emptyList()).isEmpty())
        // the USA list of the sector phase has 21 entries, none gets lost
        assertEquals(Branchenphase.USA.size, MarketApi.quoteChunks(Branchenphase.USA.map { it.symbol }).sumOf { it.size })
    }

    // ---------------------------------------------------------------- 6. insider network state before scale and insider row

    @Test fun insiderNetworkFastFetchAndDeadlineFallbackOncePerStock() = runBlocking {
        InsiderNetzStand.forgetAll()
        var aufrufe = 0
        // Network response within the deadline
        assertFalse(InsiderNetzStand.brokerListReadiness("AAPL|"))
        assertTrue(InsiderNetzStand.backUp("AAPL|", frist = 500L) { aufrufe++ })
        assertTrue(InsiderNetzStand.brokerListReadiness("AAPL|"))
        // second call does not fetch again
        assertTrue(InsiderNetzStand.backUp("AAPL|", frist = 500L) { aufrufe++ })
        assertEquals(1, aufrufe)
        // Network too slow: after the deadline the device state applies, the value is noted as done (no later jumping)
        var lang = 0
        assertFalse(InsiderNetzStand.backUp("ZZZ|", frist = 50L) { lang++; delay(2_000L) })
        assertTrue(InsiderNetzStand.brokerListReadiness("ZZZ|"))
        assertTrue(InsiderNetzStand.backUp("ZZZ|", frist = 50L) { lang++ })
        assertEquals(1, lang)
        InsiderNetzStand.forgetAll()
    }

    @Test fun insiderDeadlineIsEightSeconds() {
        assertEquals(8_000L, app.tryfolio.ui.INSIDER_FRIST_MS)
    }
}
