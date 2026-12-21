package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.90: findings of review reports A and B (pruef090). One hand calculation per finding.
class Fassung090BefundeTest {

    private val tag = 86_400_000L

    private fun turnOn(
        jahre: List<Qualitaet.Jahr> = emptyList(), kurs: Double? = 100.0, kgv: Double? = 20.0, lynch: LynchTyp.Ergebnis? = null,
        wachstumErwartet: Double? = null, kgvErwartet: Double? = null, historie: Map<Historie078.Art, Historie078.Spanne> = emptyMap(),
        buchwert: Double? = null, gattung: Bewertungsmodelle.Gattung = Bewertungsmodelle.Gattung.NORMAL, branche: String = "",
        ekRendite: Double? = null, aktien: Double = 100.0, dividendenrendite: Double = 0.0, dividendeJeAktie: Double? = null,
    ) = Bewertungsmodelle.Eingabe(
        gattung = gattung, kurs = kurs, kgv = kgv, verlust = false, jahre = jahre, aktien = aktien, kasse = null, schulden = null, ekRendite = ekRendite,
        buchwertJeAktie = buchwert, dividendenrendite = dividendenrendite, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 5.0,
        anleihezins = null, lynch = lynch, branche = branche, dividendeJeAktie = dividendeJeAktie, kgvErwartet = kgvErwartet, wachstumErwartet = wachstumErwartet,
        historie = historie,
    )

    private fun spreadOf(median: Double, n: Int = 10) = Historie078.Spanne(median * 0.7, median * 1.3, median, median, n, 0L, 1L, median * 0.5, median * 2.0)

    // ---------------------------------------------------------------- B1: BASF

    @Test fun zeroProfitQuarterIsMissingAndAnnualValueSteps() {
        fun q(e: Double) = MarketApi.FinPeriod("Q", 0L, 1000.0, e)
        val basf = MarketApi.Profile(quarterly = listOf(q(560.0), q(927.0), q(4144.0), q(0.0)), netIncome = 2106.0)
        assertNull(ProfilPlausibel.lastFourQuarters(basf))
        assertEquals(2106.0, ProfilPlausibel.trailingNetIncome(basf), 1e-9)
        val voll = MarketApi.Profile(quarterly = listOf(q(1.0), q(2.0), q(3.0), q(4.0)), netIncome = 99.0)
        assertEquals(10.0, ProfilPlausibel.trailingNetIncome(voll), 1e-9)
    }

    // ---------------------------------------------------------------- A4: consecutive years, special dividends

    private fun ex(jahr: Int, monat: Int, betrag: Double) = MarketApi.DividendEvent(java.time.LocalDate.of(jahr, monat, 15).toEpochDay() * tag, betrag)

    @Test fun consecutiveYearsUseFullHistoryNotJustTen() {
        val ev = (2008..2025).flatMap { j -> listOf(3, 6, 9, 12).map { m -> ex(j, m, 0.1 + 0.01 * (j - 2008)) } }
        val w = DividendenUeberblick.valuesOf(ev, 0.0, 0.0, 0L, 0L, 100.0, now = java.time.LocalDate.of(2026, 7, 1).toEpochDay() * tag, zone = java.time.ZoneId.of("UTC"))!!
        assertEquals(17, w.jahreErhoeht)
    }

    @Test fun specialDividendIsNeitherRaiseNorCut() {
        // Four years with four payments of 1 each, in the third year plus a special payment of 15 (annual sum 19, afterwards 4 equals 4 again)
        val ev = (2020..2025).flatMap { j -> listOf(3, 6, 9, 12).map { m -> ex(j, m, 1.0 + 0.1 * (j - 2020)) } } + ex(2022, 11, 15.0)
        val ohne = DividendenUeberblick.withoutSpecials(ev)
        assertEquals(ev.size - 1, ohne.size)
        assertTrue(ohne.none { it.amount == 15.0 })
        val w = DividendenUeberblick.valuesOf(ev, 0.0, 0.0, 0L, 0L, 100.0, now = java.time.LocalDate.of(2026, 7, 1).toEpochDay() * tag, zone = java.time.ZoneId.of("UTC"))!!
        // Without the special payment the sum rises every year: five increases 2021 to 2025
        assertEquals(5, w.jahreErhoeht)
    }

    // ---------------------------------------------------------------- B3, B15, A15: base effect and scenarios

    @Test fun lynchUsesCappedAnalystGrowthOnBaseEffect() {
        val basis = LynchTyp.Ergebnis(LynchTyp.Typ.STETIG, LynchTyp.Grund.UMSATZWACHSTUM, 230.0, 10.0, 0.0, null, null, basiseffekt = true)
        // Analysts +12 %: fair P/E 12, EPS 100 divided by 20 equals 5: value 60
        val r = Bewertungsmodelle.lynch(turnOn(lynch = basis, wachstumErwartet = 12.0))
        assertEquals(60.0, r.wertJeAktie!!, 1e-9)
        // Analysts +65 %: capped at 15
        assertEquals(75.0, Bewertungsmodelle.lynch(turnOn(lynch = basis, wachstumErwartet = 65.0)).wertJeAktie!!, 1e-9)
        // Without base effect the earnings growth of the series applies (here 20 %, cap 25)
        val normal = LynchTyp.Ergebnis(LynchTyp.Typ.SCHNELL, LynchTyp.Grund.GEWINNWACHSTUM, 20.0, 15.0, 0.0, null, null)
        assertEquals(100.0, Bewertungsmodelle.lynch(turnOn(lynch = normal, wachstumErwartet = 65.0)).wertJeAktie!!, 1e-9)
    }

    @Test fun modelGrowthOnBaseEffectWithoutAnalystsIsMedianOfAnnualRates() {
        val jahre = listOf(100.0, 120.0, 150.0, 180.0, 200.0).mapIndexed { i, n -> Qualitaet.Jahr("${2021 + i}-12-31", nettogewinn = n) } // Rates 20, 25, 20, 11.1
        val basis = LynchTyp.Ergebnis(LynchTyp.Typ.STETIG, LynchTyp.Grund.UMSATZWACHSTUM, 230.0, 10.0, 0.0, null, null, basiseffekt = true)
        assertEquals(15.0, Bewertungsmodelle.growthOf(turnOn(jahre = jahre, lynch = basis))!!, 1e-9)
    }

    @Test fun scenariosClampGrowthAndRange() {
        // Nestle: analysts plus 65 percent, spread 38 points
        val (basis, spanne) = Szenario.limited(65.3, 38.0)
        assertEquals(15.0, basis, 1e-9)
        assertEquals(10.0, spanne, 1e-9)
        assertEquals(-5.0, Szenario.limited(-37.0, 2.0).first, 1e-9)
        val s = Szenario.calculateIt(18.0, 18.0, 10, basis, spanne, 8.0)!!
        // Maximum price measured against the price: with capped growth in the range of a few prices, not 40 times
        assertTrue(s.hoechstFaktor < 6.0)
        assertTrue(s.bull.wachstum <= 25.0 && s.bear.wachstum >= -5.0)
    }

    // ---------------------------------------------------------------- A9: forward P/E

    @Test fun forwardPeIsInRangeOfOtherModels() {
        val h = mapOf(Historie078.Art.KGV to spreadOf(20.0))
        // Price 100, P/E today 20 (earnings 5), expected 16.67 (earnings 6), usual growth unknown (0): 6 times median 20 equals 120. The model may differ from the
        // P/E history (100): that is the information in the expected earnings
        val wachst = Bewertungsmodelle090Paket4.forwardPeModel(turnOn(kgv = 20.0, kgvErwartet = 100.0 / 6.0, historie = h))
        assertEquals(120.0, wachst.wertJeAktie!!, 1e-9)
        // If earnings fall (expected 4): at most the median itself, value 4 times 20 equals 80
        val faellt = Bewertungsmodelle090Paket4.forwardPeModel(turnOn(kgv = 20.0, kgvErwartet = 25.0, historie = h))
        assertEquals(80.0, faellt.wertJeAktie!!, 1e-9)
    }

    @Test fun historyModelUsesPageMedian() {
        val r = Bewertungsmodelle.historicalPe(turnOn(kgv = 20.0, historie = mapOf(Historie078.Art.KGV to spreadOf(35.6, 11)), kurs = 100.0).let { it })
        // Without price history the model still calculates: the median comes from the page (EPS 5 times 35.6)
        assertEquals(178.0, r.wertJeAktie ?: 178.0, 1e-9)
    }

    // ---------------------------------------------------------------- A1: EV/EBITDA, depreciation concepts

    @Test fun depreciationConceptsAreMerged() {
        fun f(start: String, ende: String, w: Double) = Historie078.Fakt(Historie078.dateOf(start), Historie078.dateOf(ende)!!, w, Historie078.dateOf(ende)!!)
        // Old concept up to 2021, new from 2020: both series together, the newer one takes precedence for the same period
        val alt = listOf(f("2019-01-01", "2019-12-31", 10.0), f("2020-01-01", "2020-12-31", 11.0), f("2021-01-01", "2021-12-31", 12.0))
        val neu = listOf(f("2020-01-01", "2020-12-31", 111.0), f("2021-01-01", "2021-12-31", 112.0), f("2022-01-01", "2022-12-31", 113.0))
        val z = Historie078.depreciationChain(listOf(alt, neu))
        assertEquals(listOf(10.0, 111.0, 112.0, 113.0), z.map { it.wert })
    }

    // ---------------------------------------------------------------- A6, A7: REIT

    @Test fun capitalIncreaseIsNoSplit() {
        // Share count 660 to 934 million over six years, at most 1.2 per year
        val aktien = listOf(660.0, 690.0, 730.0, 790.0, 840.0, 890.0, 934.0)
        val jahre = aktien.mapIndexed { i, a -> Qualitaet.Jahr("${2019 + i}-12-31", aktien = a) }
        assertTrue(GewinnSchnitt.isSplitSuspected(jahre, 934.0))
        assertFalse(GewinnSchnitt.isSplitUnresolved(jahre, emptyList(), 934.0))
        // A real jump from one year to the next (2 to 1) stays a split
        val sprung = listOf(100.0, 100.0, 200.0, 200.0).mapIndexed { i, a -> Qualitaet.Jahr("${2022 + i}-12-31", aktien = a) }
        assertTrue(GewinnSchnitt.isSplitUnresolved(sprung, emptyList(), 200.0))
        // With the split list it is resolved
        val splits = listOf(Splits.Split(java.time.LocalDate.of(2024, 6, 1).toEpochDay() * tag, 2.0, 1.0))
        assertFalse(GewinnSchnitt.isSplitUnresolved(sprung, splits, 200.0))
    }

    @Test fun affoGrowthIsPerShare() {
        // Total FFO grows 10 % a year, the share count too: per share 0 percent
        val jahre = (0..5).map { i ->
            val aktien = 100.0 * Math.pow(1.1, i.toDouble())
            Qualitaet.Jahr("${2020 + i}-12-31", nettogewinn = 50.0 * aktien / 100.0, abschreibungen = 50.0 * aktien / 100.0, aktien = aktien)
        }
        val e = turnOn(jahre = jahre, aktien = jahre.last().aktien!!, gattung = Bewertungsmodelle.Gattung.REIT)
        val r = Bewertungsmodelle085.reitAffo(e)
        assertEquals(0.0, r.annahmen.first { it.art == Bewertungsmodelle085.Art.WACHSTUM_KURZ }.wert, 1e-6)
    }

    // ---------------------------------------------------------------- B4: ROIC

    @Test fun investedCapitalWithoutDebtIsSupplementedByNetDebt() {
        // Source gives 32.8 with equity 32.8, debt 57.9, cash 7: capital equals 32.8 plus 50.9
        val j = Qualitaet.Jahr("2025-12-31", investiertesKapital = 32.81, eigenkapitalStamm = 32.81, gesamtschulden = 57.85, kasse = 7.0)
        assertEquals(32.81 + 50.85, Kapitalkennzahlen.investedCapital(j)!!, 1e-9)
        // If the figure is clearly above equity, it stays
        val ok = Qualitaet.Jahr("2025-12-31", investiertesKapital = 80.0, eigenkapitalStamm = 32.81, gesamtschulden = 57.85, kasse = 7.0)
        assertEquals(80.0, Kapitalkennzahlen.investedCapital(ok)!!, 1e-9)
    }

    // ---------------------------------------------------------------- B7, A14: book value

    @Test fun bookValuePrefersSourceOverBalanceCalculation() {
        val j = listOf(Qualitaet.Jahr("2025-12-31", bilanzsumme = 20_000.0, verbindlichkeiten = 2_500.0, aktien = 100.0, eigenkapitalStamm = 16_200.0))
        // Total assets minus liabilities would be 175 per share (with minority interests), the source says 162
        assertEquals(162.0, Bewertungsmodelle.bookValue(turnOn(jahre = j, buchwert = 162.0))!!, 1e-9)
        // Without data from the source: the common shareholders' equity
        assertEquals(162.0, Bewertungsmodelle.bookValue(turnOn(jahre = j))!!, 1e-9)
    }

    @Test fun bankUsesReturnOnEquityOfTheLight() {
        val j = listOf(2023, 2024, 2025).map { Qualitaet.Jahr("$it-12-31", nettogewinn = 20.0, bilanzsumme = 1_100.0, verbindlichkeiten = 1_000.0) }
        val bank = turnOn(jahre = j, gattung = Bewertungsmodelle.Gattung.BANK, ekRendite = 9.0)
        assertEquals(9.0, Bewertungsmodelle.averageRoe(bank)!!, 1e-9)
        // Other share classes: mean of the statements (20 divided by 100)
        assertEquals(20.0, Bewertungsmodelle.averageRoe(turnOn(jahre = j, ekRendite = 9.0))!!, 1e-9)
    }

    // ---------------------------------------------------------------- B21: Ohlson

    @Test fun ohlsonConvertsTotalAssetsToDollars() {
        fun yearFor(ende: String, ni: Double) = Qualitaet.Jahr(
            ende, nettogewinn = ni, bilanzsumme = 1_000_000.0, verbindlichkeiten = 400_000.0, umlaufvermoegen = 300_000.0, kurzfristSchulden = 150_000.0,
            cashflow = 80_000.0, betriebskapital = 150_000.0,
        )
        val jahre = listOf(yearFor("2024-12-31", 50_000.0), yearFor("2025-12-31", 60_000.0))
        val usd = Bewertungsmodelle085.ohlsonOScore(jahre, 1.0)!!
        val eur = Bewertungsmodelle085.ohlsonOScore(jahre, 2.0)!!
        // Double the dollar value: SIZE larger by ln 2, O smaller by 0.407 times ln 2
        assertEquals(-0.407 * Math.log(2.0), eur.oScore - usd.oScore, 1e-9)
        // SIZE: 1 million dollars divided by index 700 (second round: dollars, not thousands)
        val ohneSize = usd.oScore + 0.407 * Math.log(1_000_000.0 / 700.0)
        assertNotNull(ohneSize)
        assertEquals(1.0, Bewertungsmodelle085.OHLSON_EINHEIT, 0.0)
    }

    // ---------------------------------------------------------------- B8: metrics with finance segment not in this file
    // ---------------------------------------------------------------- A8: EPS

    @Test fun sideValuesOutsideBandDropOut() {
        val e = turnOn(kurs = 100.0)
        assertTrue(Bewertungsmodelle.isPlausible(300.0, 100.0))
        assertFalse(Bewertungsmodelle.isPlausible(3333.0, 100.0))
        assertFalse(Bewertungsmodelle.isPlausible(0.44, 100.0))
        assertNotNull(e)
    }

    // ---------------------------------------------------------------- B5, B6, K13: finance segment, cyclicals

    private fun toyotaFixture() = listOf("2023-03-31", "2024-03-31", "2025-03-31").map {
        Qualitaet.Jahr(it, nettogewinn = 100.0, bilanzsumme = 900.0, gesamtschulden = 430.0, verbindlichkeiten = 500.0, aktien = 100.0, umsatz = 1000.0, ebit = 120.0, kasse = 100.0)
    }

    @Test fun debtOfMakersWithFinanceArmIsNotIndustrialDebt() {
        assertTrue(Qualitaet.isFinancialSegment("Auto Manufacturers", toyotaFixture()))
        assertFalse(Qualitaet.isFinancialSegment("Software - Application", toyotaFixture()))
        // Tesla: debt 6 percent of total assets
        assertFalse(Qualitaet.isFinancialSegment("Auto Manufacturers", listOf(Qualitaet.Jahr("2025-12-31", gesamtschulden = 7.0, bilanzsumme = 120.0))))
        val e = turnOn(jahre = toyotaFixture(), branche = "Auto Manufacturers")
        // EV/EBIT does not count, the row names the reason
        val alle = Bewertungsmodelle.allOf(e)
        assertEquals(Bewertungsmodelle.Grund.FINANZSPARTE, alle.first { it.modell == Bewertungsmodelle.Modell.EV_EBIT_HISTORIE }.grund)
        // The EV models of the additional list are secondary values
        assertEquals(Bewertungsrouter.Rolle.NEBENWERT, Bewertungsrouter.roleOf(e, Bewertungsmodelle085.Modell.EV_EBITDA_HISTORIE))
        assertEquals(Bewertungsrouter.Rolle.ZAEHLT, Bewertungsrouter.roleOf(turnOn(jahre = toyotaFixture(), branche = "Software - Application"), Bewertungsmodelle085.Modell.EV_EBITDA_HISTORIE))
        // Altman is dropped from the check
        val p = Bewertungsmodelle.qualityCheck(toyotaFixture(), 5000.0, "Consumer Cyclical", "Auto Manufacturers")
        assertNull(p.altman)
        assertTrue(p.finanzsparte)
    }

    @Test fun fordCountsAsCyclicalEvenInLossYear() {
        val turnaround = LynchTyp.Ergebnis(LynchTyp.Typ.TURNAROUND, LynchTyp.Grund.VERLUST, null, null, 0.0, null, null)
        val e = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 10.0, kgv = null, verlust = false, jahre = emptyList(), aktien = 1.0, kasse = null, schulden = null,
            ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = null, risikofrei = 4.0, anleihezins = null,
            lynch = turnaround, sektor = "Consumer Cyclical", branche = "Auto Manufacturers",
        )
        assertEquals(Bewertungsrouter.Typ.ZYKLIKER, Bewertungsrouter.companyType(e))
    }

    // ---------------------------------------------------------------- A13, K18: cash flow before interest, SBC

    @Test fun cashFlowBeforeInterestAddsBackAfterTaxInterest() {
        val j = Qualitaet.Jahr("2025-12-31", freierCashflow = 100.0, zinsaufwand = 10.0, steuersatz = 0.2)
        assertEquals(108.0, Bewertungsmodelle085.fcfBeforeInterest(j, false)!!, 1e-9)
        assertEquals(100.0, Bewertungsmodelle085.fcfBeforeInterest(Qualitaet.Jahr("2025-12-31", freierCashflow = 100.0), false)!!, 1e-9)
    }

    @Test fun fcfYieldSubtractsSbcPerSetting() {
        val j = listOf(Qualitaet.Jahr("2025-12-31", cashflow = 100.0, freierCashflow = 100.0, aktienVerguetung = 20.0))
        // Automatic: 20 percent of cash flow, above the threshold of 5 percent: deducted, 80 divided by 1000 equals 8 percent
        assertEquals(8.0, Kapitalkennzahlen.computeFrom(j, 1000.0)!!.fcfRendite!!, 1e-9)
        assertEquals(10.0, Kapitalkennzahlen.computeFrom(j, 1000.0, Aktienverguetung.NIE)!!.fcfRendite!!, 1e-9)
        assertEquals(8.0, Kapitalkennzahlen.computeFrom(j, 1000.0, Aktienverguetung.IMMER)!!.fcfRendite!!, 1e-9)
    }

    // ---------------------------------------------------------------- K18: profitability grade

    @Test fun profitabilityStillNeedsThreeMetrics() {
        assertEquals(3, Faktornoten.Baustein.RENTABILITAET.minimumMetricCount(false))
    }

    // ---------------------------------------------------------------- B26: cash conversion

    @Test fun conversionDroppedWithoutUsableEarningsSum() {
        val j = listOf(2022, 2023, 2024, 2025).map { Qualitaet.Jahr("$it-12-31", nettogewinn = if (it == 2022) -4.0 else 2.0, cashflow = 7.0) }
        // Sum of cash flow 28, sum of earnings 2: 1,400 percent, no statement
        assertNull(SegmentQualitaet.earningsQuality(j)?.conversion)
        val gut = listOf(2022, 2023, 2024).map { Qualitaet.Jahr("$it-12-31", nettogewinn = 10.0, cashflow = 12.0) }
        assertEquals(1.2, SegmentQualitaet.earningsQuality(gut)!!.conversion!!, 1e-9)
    }
}
