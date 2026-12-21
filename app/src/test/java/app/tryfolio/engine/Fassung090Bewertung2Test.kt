package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Bewertungsmodelle.Gattung
import app.tryfolio.i18n.Bewertung090Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

// 0.90 packages 2 and 5: DCF transparency, scenario, bank models, Kiyohara, Bazin, Rankia, EV/EBITDA history, leasing. Every calculation is re-checked by hand,
// the steps are in the KDoc of the function in Bewertungsmodelle090.
class Fassung090Bewertung2Test {

    private fun dayOf(iso: String) = Historie078.dayToMillis(Historie078.dateOf(iso)!!)

    // Input of a bank: equity 100 per year (total assets minus liabilities), one member per share, return from earnings divided by equity
    private fun bankYears(gewinn: Double = 15.0, ek: Double = 100.0, extra: (Qualitaet.Jahr) -> Qualitaet.Jahr = { it }) = listOf("2023-12-31", "2024-12-31", "2025-12-31").map {
        extra(Qualitaet.Jahr(it, nettogewinn = gewinn, bilanzsumme = ek + 1000.0, verbindlichkeiten = 1000.0, aktien = 1.0))
    }

    // risk-free 2 %, beta 1.6: cost of equity 2 + 5 times 1.6 = 10 %
    private fun bank(
        jahre: List<Qualitaet.Jahr> = bankYears(), ausschuettung: Double = 0.0, risikofrei: Double = 2.0, beta: Double? = 1.6, aktien: Double = 1.0,
        kurs: Double? = 150.0,
    ) = Bewertungsmodelle.Eingabe(
        gattung = Gattung.BANK, kurs = kurs, kgv = 10.0, verlust = false, jahre = jahre, aktien = aktien, kasse = null, schulden = null, ekRendite = null,
        buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = ausschuettung, dividendenrendite5J = 0.0, beta = beta, risikofrei = risikofrei,
        anleihezins = null, lynch = null,
    )

    private fun normal(
        jahre: List<Qualitaet.Jahr>, kurs: Double? = 20.0, kgv: Double? = 16.0, aktien: Double = 100.0, rf: Double = 5.0, beta: Double? = 1.0,
        sektor: String = "", branche: String = "", kasse: Double? = null, schulden: Double? = null, kurse: List<Candle> = emptyList(),
        gattung: Gattung = Gattung.NORMAL, ausschuettung: Double = 0.0, bazin: Double = 6.0,
        basen: List<Historie078.Basis> = emptyList(), sec: Boolean = false,
    ) = Bewertungsmodelle.Eingabe(
        gattung = gattung, kurs = kurs, kgv = kgv, verlust = false, jahre = jahre, aktien = aktien, kasse = kasse, schulden = schulden, ekRendite = null,
        buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = ausschuettung, dividendenrendite5J = 0.0, beta = beta, risikofrei = rf,
        anleihezins = null, lynch = null, kursHistorie = kurse, sektor = sektor, branche = branche, bazinZiel = bazin,
        ebitdaBasen = basen, ebitdaBasenSec = sec,
    )

    // ---------------------------------------------------------------- DCF core, transparency, scenario

    @Test fun dcfCoreByHand() {
        // Flat cash flow 100 without growth, rate 10 %, terminal growth 0: present value of the ten years 614.457 plus terminal value 1000 divided by 1.1^10 equals 385.543, together 1000
        val k = Bewertungsmodelle.dcfCore(100.0, 0.0, 10.0, 0.0)
        assertEquals(614.4567, k.summe, 1e-3)
        assertEquals(1000.0, k.endwertRoh, 1e-9)
        assertEquals(385.5433, k.ende, 1e-3)
        assertEquals(1000.0, k.summe + k.ende, 1e-9)
        assertEquals(1.0, k.faktor, 1e-12)
    }

    // Three years with constant earnings (growth 0) and free cash flow 10 000 with 100 shares: basis 100 per share, rate 5 + 5 times 1 = 10 %
    private fun dcfYears() = listOf("2023-12-31", "2024-12-31", "2025-12-31").map {
        Qualitaet.Jahr(it, nettogewinn = 12_000.0, freierCashflow = 10_000.0, aktien = 100.0)
    }

    @Test fun matrixCenterIsDcfValueAndTerminalShareMatches() {
        val e = normal(dcfYears())
        val dcf = Bewertungsmodelle.dcf(e)
        assertTrue(dcf.anwendbar)
        val t = Bewertungsmodelle090.dcfTransparency(e)!!
        // Center of the matrix equals DCF value (no cash in the example)
        assertEquals(dcf.wertJeAktie!!, t.matrix[1][1]!!, 1e-9)
        assertEquals(listOf(9.0, 10.0, 11.0), t.zins)
        assertEquals(listOf(2.0, 2.5, 3.0), t.wachstum)
        // A higher discount rate lowers, higher terminal growth raises the value
        for (j in 0..2) { assertTrue(t.matrix[0][j]!! > t.matrix[1][j]!!); assertTrue(t.matrix[1][j]!! > t.matrix[2][j]!!) }
        for (i in 0..2) { assertTrue(t.matrix[i][0]!! < t.matrix[i][1]!!); assertTrue(t.matrix[i][1]!! < t.matrix[i][2]!!) }
        // Terminal value share equals present value of the terminal value divided by present value of all cash flows
        val k = Bewertungsmodelle.dcfCore(100.0, 0.0, 10.0, 2.5)
        assertEquals(k.ende / (k.summe + k.ende) * 100.0, t.endwertAnteil, 1e-9)
        assertTrue(t.endwertAnteil in 30.0..70.0)
        // Exit FCF multiple: (1 plus 2.5 %) divided by (10 % minus 2.5 %) equals 13.6667
        assertEquals(1.025 / 0.075, t.exitFcf, 1e-9)
        // Exit P/E: multiple times cash flow divided by EPS on the same basis (mean of the three years, 12 000 divided by 100 shares equals 120; the trailing
        // earnings apply only where the cash flow is trailing): 13.6667 times 100 divided by 120 equals 11.39
        assertEquals(1.025 / 0.075 * 100.0 / 120.0, t.exitKgv!!, 1e-6)
        // Cost 10 minus terminal growth 2.5 equals 7.5, smallest gap of the matrix 9 minus 3 equals 6
        assertEquals(7.5, t.abstand, 1e-9)
        assertEquals(6.0, t.abstandMin, 1e-9)
        assertFalse(t.abstandWarnung)
    }

    @Test fun dcfWarnsWithGapBelowThreePoints() {
        assertTrue(Bewertungsmodelle090.isSpreadTooNarrow(5.5, 3.0))
        assertFalse(Bewertungsmodelle090.isSpreadTooNarrow(6.0, 3.0))
        assertFalse(Bewertungsmodelle090.isSpreadTooNarrow(10.0, 2.5))
        // Banks have no DCF and no transparency
        assertNull(Bewertungsmodelle090.dcfTransparency(bank()))
    }

    @Test fun exitPeComparesAverageWithAverageNotTodaysEarnings() {
        // One unit per share. Cash flow 2, 4 and trailing 12 (mean 6), earnings 3, 6 and trailing 15 (price 150 divided by P/E 10, mean 8).
        // Terminal value multiple (1 plus 2.5 %) divided by (10 % minus 2.5 %) equals 13.6667. Exit P/E 13.6667 times 6 divided by 8 equals 10.25.
        // Today's earnings alone (15) would give 13.6667 times 6 divided by 15 equals 5.47: average against peak value, the bug before 0.90.
        val cf = listOf(2.0, 4.0, 9.0)
        val gew = listOf(3.0, 6.0, 9.0)
        val ebit = listOf(90.0, 190.0, 290.0)
        val j = listOf("2023-12-31", "2024-12-31", "2025-12-31").mapIndexed { i, d ->
            Qualitaet.Jahr(
                d, nettogewinn = gew[i], freierCashflow = cf[i], aktien = 1.0, ebit = ebit[i], abschreibungen = 10.0, gesamtschulden = 400.0, kasse = 100.0,
                freierCashflowLaufend = if (i == 2) 12.0 else null,
            )
        }
        val e = normal(j, kurs = 150.0, kgv = 10.0, aktien = 1.0)
        val t = Bewertungsmodelle090.dcfTransparency(e)!!
        val mult = 1.025 / 0.075
        assertEquals(mult * 6.0 / 8.0, t.exitKgv!!, 1e-9)
        assertTrue(t.exitKgv!! > mult * 6.0 / 15.0 + 1.0)
        // EBITDA 100, 200, 300 equals mean 200 (not the last year 300); terminal value of the shareholders times F plus net debt 300 divided by EBITDA 200 times F
        val f = Bewertungsmodelle.dcfCore(6.0, Bewertungsmodelle.growthOf(e)!!, 10.0, 2.5).faktor
        assertEquals((mult * 6.0 * f + 300.0) / (200.0 * f), t.exitEvEbitda!!, 1e-6)
        // Without earnings in one year of the cash flow no exit P/E, never a comparison with today's earnings
        val ohne = j.mapIndexed { i, x -> if (i == 0) x.copy(nettogewinn = null) else x }
        assertNull(Bewertungsmodelle090.dcfTransparency(normal(ohne, kurs = 150.0, kgv = 10.0, aktien = 1.0))?.exitKgv)
    }

    @Test fun exitEvEbitdaWithDebtAndEbitda() {
        // EBITDA 300 (EBIT 250 plus 50), debt 400, cash 100. Cash flow and EBITDA grow over ten years by the same factor F (growth 0, then fading
        // to 2.5 %). Terminal value of the shareholders in year ten: 13.6667 times 100 per share times 100 shares times F,
        // plus net debt 300, divided by EBITDA 300 times F
        val j = dcfYears().map { it.copy(ebit = 250.0, abschreibungen = 50.0, gesamtschulden = 400.0, kasse = 100.0) }
        val t = Bewertungsmodelle090.dcfTransparency(normal(j))!!
        val f = Bewertungsmodelle.dcfCore(100.0, 0.0, 10.0, 2.5).faktor
        assertTrue(f > 1.05 && f < 1.1)
        assertEquals((1.025 / 0.075 * 100.0 * 100.0 * f + 300.0) / (300.0 * f), t.exitEvEbitda!!, 1e-6)
        // Without EBIT no value, never a zero
        assertNull(Bewertungsmodelle090.dcfTransparency(normal(dcfYears()))!!.exitEvEbitda)
    }

    @Test fun reinvestmentRateAndImpliedRone() {
        fun roneRatio(fcf: Double, gewinn: Double): Bewertungsmodelle090.Reinvest {
            val j = listOf("2023-12-31", "2024-12-31", "2025-12-31").map { Qualitaet.Jahr(it, nettogewinn = gewinn, freierCashflow = fcf, aktien = 100.0) }
            return Bewertungsmodelle090.reinvest(normal(j), 2.5, 10.0)!!
        }
        // Rate 1 minus 60/100 equals 0.4, RONE 2.5 divided by 0.4 equals 6.25 is below the cost of 10
        val a = roneRatio(60.0, 100.0)
        assertEquals(0.4, a.rate, 1e-12)
        assertEquals(6.25, a.rone!!, 1e-12)
        assertEquals(Bewertungsmodelle090.RoneHinweis.UNTER_KAPITALKOSTEN, a.hinweis)
        // Rate 0.03: RONE 83.3 is above 50
        assertEquals(Bewertungsmodelle090.RoneHinweis.ZU_HOCH, roneRatio(97.0, 100.0).hinweis)
        // Rate 0.2: RONE 12.5, above the cost and below 50: no note
        val ok = roneRatio(80.0, 100.0)
        assertEquals(12.5, ok.rone!!, 1e-12)
        assertEquals(Bewertungsmodelle090.RoneHinweis.OK, ok.hinweis)
        // FCF above earnings: rate not positive, no RONE
        val keine = roneRatio(120.0, 100.0)
        assertNull(keine.rone)
        assertEquals(Bewertungsmodelle090.RoneHinweis.KEINE_REINVESTITION, keine.hinweis)
        // Without earnings no statement
        assertNull(Bewertungsmodelle090.reinvest(normal(listOf(Qualitaet.Jahr("2025-12-31", freierCashflow = 5.0))), 2.5, 10.0))
    }

    @Test fun scenarioRangeByFivePointsOfGrowth() {
        val e = normal(dcfYears())
        val s = Bewertungsmodelle090.scenarioAnalysis(e)!!
        assertEquals(Bewertungsmodelle.dcf(e).wertJeAktie!!, s.basis, 1e-9)
        // Bear: growth 0 minus 5, bull: 0 plus 5, terminal growth 2.5 and rate 10 unchanged
        val baer = Bewertungsmodelle.dcfCore(100.0, -5.0, 10.0, 2.5).let { it.summe + it.ende }
        val bulle = Bewertungsmodelle.dcfCore(100.0, 5.0, 10.0, 2.5).let { it.summe + it.ende }
        assertEquals(baer, s.baer, 1e-9)
        assertEquals(bulle, s.bulle, 1e-9)
        assertTrue(s.baer < s.basis && s.basis < s.bulle)
        // does not count in the range: not a model of the list
        assertTrue(Bewertungsmodelle085.Modell.entries.none { it.name.contains("SZENARIO") })
    }

    // ---------------------------------------------------------------- bank: Excess Return, Justified P/B, book value without AOCI

    @Test fun excessReturnByHand() {
        // Book value 100, return 15 %, cost 10 %, growth equals interest 2 %: excess return 5, terminal value 5 divided by 0.08 equals 62.5, value 162.5
        val r = Bewertungsmodelle090.excessReturn(bank())
        assertTrue(r.anwendbar)
        assertEquals(162.5, r.wertJeAktie!!, 1e-9)
        // Banks only
        assertFalse(Bewertungsmodelle090.excessReturn(normal(bankYears())).anwendbar)
        // Return below cost: value below book value (return 6 %: excess return minus 4, [0.90] without growth: terminal value minus 40, value 60)
        assertEquals(60.0, Bewertungsmodelle090.excessReturn(bank(bankYears(gewinn = 6.0))).wertJeAktie!!, 1e-9)
        // Growth is never above 3 %, even with high interest (interest 5: growth 3, cost 5 + 8 = 13, terminal value (15-13) divided by 10 times 100 = 20, value 120)
        assertEquals(120.0, Bewertungsmodelle090.excessReturn(bank(risikofrei = 5.0)).wertJeAktie!!, 1e-9)
    }

    @Test fun justifiedPbByHand() {
        // Book value 50, return 12 % (earnings 6), payout 40 % (g 7.2 %, capped at 4 %), cost 2 + 5 times 1.4 equals 9 %:
        // P/B (12 minus 4) divided by (9 minus 4) equals 1.6, value 80
        val j = bankYears(gewinn = 6.0, ek = 50.0)
        val r = Bewertungsmodelle090.justifiedPb(bank(j, ausschuettung = 40.0, beta = 1.4))
        assertEquals(80.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.nebenwert)
        assertFalse(r.zaehlt)
        assertEquals(1.6, r.annahmen.first { it.art == Bewertungsmodelle085.Art.FAIRES_KBV }.wert, 1e-9)
        // Sustainable growth: without ratio and without history zero
        assertEquals(4.0, Bewertungsmodelle090.sustainableGrowth(12.0, 0.4, null, 9.0), 1e-12)
        assertEquals(2.0, Bewertungsmodelle090.sustainableGrowth(10.0, 0.8, null, 9.0), 1e-12)
        assertEquals(0.0, Bewertungsmodelle090.sustainableGrowth(10.0, null, null, 9.0), 1e-12)
    }

    @Test fun bookValueWithoutAociByHand() {
        // Common shareholders' equity 1000, AOCI minus 100: adjusted 1100. Earnings 110: return 10 %. Payout 20 % (g 8 %, capped 4 %), cost 9 %:
        // (10 minus 4) divided by (9 minus 4) times 1100 divided by 10 shares equals 132
        val j = bankYears(gewinn = 110.0, ek = 1000.0) { it.copy(eigenkapitalStamm = 1000.0, aoci = -100.0, nettogewinnStamm = 110.0) }
        val r = Bewertungsmodelle090.bookValueExAoci(bank(j, ausschuettung = 20.0, beta = 1.4, aktien = 10.0))
        assertEquals(132.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.nebenwert)
        // Without the field no value and the reason is stated, no zero
        val ohne = Bewertungsmodelle090.bookValueExAoci(bank(bankYears { it.copy(eigenkapitalStamm = 1000.0) }, aktien = 10.0))
        assertFalse(ohne.anwendbar)
        assertNull(ohne.wertJeAktie)
        assertEquals(Bewertungsmodelle085.Grund.KEIN_AOCI, ohne.grund)
    }

    @Test fun excessReturnReplacesResidualIncomeInRange() {
        val e = bank()
        val basis = Bewertungsmodelle.allOf(e)
        val stand = Bewertungsmodelle085.allOf(e)
        assertTrue(stand.modelle.first { it.modell == Bewertungsmodelle085.Modell.EXCESS_RETURN }.zaehlt)
        val ers = Bewertungsmodelle085.replacedModels(stand, Gattung.BANK)
        assertEquals(setOf(Bewertungsmodelle.Modell.RESIDUAL), ers)
        assertTrue(Bewertungsmodelle085.countedBaseResults(basis, stand, Gattung.BANK).none { it.modell == Bewertungsmodelle.Modell.RESIDUAL })
        // The Excess Return value is in the range, that of the residual income is not
        val werte = Bewertungsmodelle085.combinedValues(basis, stand, Gattung.BANK)
        assertTrue(werte.any { kotlin.math.abs(it - 162.5) < 1e-9 })
        val resWert = basis.first { it.modell == Bewertungsmodelle.Modell.RESIDUAL }.wertJeAktie!!
        assertTrue(werte.none { kotlin.math.abs(it - resWert) < 1e-9 })
        // Normal stocks: nothing replaced
        assertTrue(Bewertungsmodelle085.replacedModels(Bewertungsmodelle085.allOf(normal(dcfYears())), Gattung.NORMAL).isEmpty())
    }

    @Test fun bankTrapTreatsExcessReturnAsBalanceModel() {
        // The Excess Return value 162 is above the price 100: the balance sheet says cheap, so no bank trap. Without the value the bank would count as having no balance sheet model
        val basisOhneResidual = Bewertungsmodelle.allOf(bank(kurs = 100.0)).filter { it.modell != Bewertungsmodelle.Modell.RESIDUAL }
        val mit = Bewertungsmodelle.overallOf(basisOhneResidual, 100.0, zusatzWerte = listOf(162.5, 150.0, 140.0, 130.0), bilanzModell = 162.5)
        val ohne = Bewertungsmodelle.overallOf(basisOhneResidual, 100.0, zusatzWerte = listOf(162.5, 150.0, 140.0, 130.0))
        assertNotNull(mit)
        assertFalse(mit!!.bankOhneBilanz)
        assertTrue(ohne!!.bankOhneBilanz)
    }

    @Test fun bankMetricsPtbvRotcePpnr() {
        // Market value 3 times 100 equals 300, tangible book value 100, common shareholders' earnings 20: P/TBV 3, ROTCE 20 %.
        // PPNR equals pretax income 28 plus credit loss provision 7 equals 35: P/PPNR 300 divided by 35 equals 8.571
        val j = bankYears { it.copy(sachBuchwert = 100.0, nettogewinnStamm = 20.0, vorsteuergewinn = 28.0, kreditvorsorge = 7.0) }
        val b = Bewertungsmodelle090.bankMetrics(bank(j, kurs = 3.0, aktien = 100.0))!!
        assertEquals(3.0, b.ptbv!!, 1e-9)
        assertEquals(20.0, b.rotce!!, 1e-9)
        assertEquals(300.0 / 35.0, b.pPpnr!!, 1e-9)
        assertEquals(10.0, b.kapitalkosten, 1e-9)
        // Without credit loss provision (insurer) no P/PPNR, without TBV neither P/TBV nor ROTCE
        val ohneVorsorge = bankYears { it.copy(sachBuchwert = 100.0, nettogewinnStamm = 20.0, vorsteuergewinn = 28.0) }
        assertNull(Bewertungsmodelle090.bankMetrics(bank(ohneVorsorge, kurs = 3.0, aktien = 100.0))!!.pPpnr)
        assertNull(Bewertungsmodelle090.bankMetrics(bank()))
        // Normal stocks do not have them
        assertNull(Bewertungsmodelle090.bankMetrics(normal(j)))
    }

    // ---------------------------------------------------------------- Kiyohara, capex multiple

    @Test fun kiyoharaNetCashAndCnper() {
        // Current assets 500, securities 200 (70 % equals 140), liabilities 400: net cash 240. Market value 6 times 100 equals 600: ratio 0.4.
        // EPS 6 divided by P/E 15 equals 0.4, earnings 40: CNPER (600 minus 240) divided by 40 equals 9
        val j = listOf(Qualitaet.Jahr("2025-12-31", umlaufvermoegen = 500.0, wertpapiere = 200.0, verbindlichkeiten = 400.0, nettogewinn = 40.0, aktien = 100.0))
        val k = Bewertungsmodelle090.kiyohara(normal(j, kurs = 6.0, kgv = 15.0))!!
        assertEquals(240.0, k.netCash, 1e-9)
        assertEquals(0.4, k.quote, 1e-9)
        assertEquals(9.0, k.cnper!!, 1e-9)
        assertTrue(k.mitWertpapieren)
        // Without the securities field: only current assets minus liabilities, the row says so
        val ohne = Bewertungsmodelle090.kiyohara(normal(j.map { it.copy(wertpapiere = null) }, kurs = 6.0, kgv = 15.0))!!
        assertEquals(100.0, ohne.netCash, 1e-9)
        assertFalse(ohne.mitWertpapieren)
        // Negative net cash: ratio negative, no CNPER
        val minus = Bewertungsmodelle090.kiyohara(normal(j.map { it.copy(umlaufvermoegen = 100.0, wertpapiere = null) }, kurs = 6.0, kgv = 15.0))!!
        assertEquals(-300.0, minus.netCash, 1e-9)
        assertNull(minus.cnper)
        // Without current assets or liabilities no value, never a zero
        assertNull(Bewertungsmodelle090.kiyohara(normal(j.map { it.copy(umlaufvermoegen = null) }, kurs = 6.0, kgv = 15.0)))
        // Banks: never
        assertNull(Bewertungsmodelle090.kiyohara(bank(j)))
    }

    @Test fun evEbitdaCapexOnlyForCapitalIntensive() {
        // Market value 8 times 100 equals 800, debt 300, cash 100: enterprise value 1000. EBITDA 150 plus 50 equals 200, capex 80: 1000 divided by 120 equals 8.333
        val j = listOf(Qualitaet.Jahr("2025-12-31", ebit = 150.0, abschreibungen = 50.0, capex = -80.0, aktien = 100.0))
        val c = Bewertungsmodelle090.evEbitdaCapex(normal(j, kurs = 8.0, sektor = "Utilities", kasse = 100.0, schulden = 300.0))!!
        assertEquals(1000.0 / 120.0, c.evEbitdaCapex, 1e-9)
        assertEquals(5.0, c.evEbitda, 1e-9)
        assertEquals(40.0, c.capexAnteil, 1e-9)
        // Technology is not capital-intensive
        assertNull(Bewertungsmodelle090.evEbitdaCapex(normal(j, kurs = 8.0, sektor = "Technology", kasse = 100.0, schulden = 300.0)))
        assertTrue(Bewertungsmodelle090.isCapitalIntensive("Communication Services", "Telecom Services"))
        assertTrue(Bewertungsmodelle090.isCapitalIntensive("Industrials", "Machinery"))
        assertFalse(Bewertungsmodelle090.isCapitalIntensive("Consumer Defensive", "Beverages"))
        // Capex equals EBITDA: no denominator
        assertNull(Bewertungsmodelle090.evEbitdaCapex(normal(j.map { it.copy(capex = -200.0) }, kurs = 8.0, sektor = "Utilities", kasse = 100.0, schulden = 300.0)))
    }

    // ---------------------------------------------------------------- Bazin, Rankia

    private fun dividendYears(vararg d: Double) = d.mapIndexed { i, x -> Qualitaet.Jahr("${2021 + i}-12-31", dividenden = x, aktien = 100.0, nettogewinn = 500.0) }

    @Test fun bazinPriceCeiling() {
        // Dividend per share 1.0, 1.2, 1.4 (mean 1.2): at 6 % equals 20, at 5 % equals 24
        val j = dividendYears(100.0, 120.0, 140.0)
        assertEquals(20.0, Bewertungsmodelle090.bazin(normal(j)).wertJeAktie!!, 1e-9)
        assertEquals(24.0, Bewertungsmodelle090.bazin(normal(j, bazin = 5.0)).wertJeAktie!!, 1e-9)
        assertTrue(Bewertungsmodelle090.bazin(normal(j)).nebenwert)
        // More than five years: only the last five (mean of 1.2 to 2.0 equals 1.6)
        val lang = dividendYears(50.0, 100.0, 120.0, 140.0, 160.0, 180.0, 200.0)
        assertEquals(160.0 / 100.0 / 0.06, Bewertungsmodelle090.bazin(normal(lang)).wertJeAktie!!, 1e-9)
        // Fewer than three years or no dividend: no value
        assertEquals(Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE, Bewertungsmodelle090.bazin(normal(dividendYears(100.0, 120.0))).grund)
        assertEquals(Bewertungsmodelle085.Grund.KEINE_DIVIDENDE, Bewertungsmodelle090.bazin(normal(dividendYears(0.0, 0.0, 0.0))).grund)
    }

    @Test fun rankiaHalfGrowthByHand() {
        // Earnings 2, half growth 5 %, P/E 15, cost 9 %: 2 times 1.05^10 times 15 divided by 1.09^10 equals 20.64
        val hand = 2.0 * 1.05.pow(10) * 15.0 / 1.09.pow(10)
        assertEquals(20.64, hand, 0.005)
        // With data: EPS 2 (price 40 divided by P/E 20), earnings grow 10 % every year, price at every reference date 15 times earnings
        val ni = listOf(1.1.pow(-3), 1.1.pow(-2), 1.1.pow(-1), 1.0).map { it * 200.0 }
        val enden = listOf("2022-12-31", "2023-12-31", "2024-12-31", "2025-12-31")
        val j = enden.mapIndexed { i, d -> Qualitaet.Jahr(d, nettogewinn = ni[i], aktien = 100.0) }
        val kurse = enden.mapIndexed { i, d -> Candle(dayOf(d), 0.0, 0.0, 0.0, 15.0 * ni[i] / 100.0) }
        val e = normal(j, kurs = 40.0, kgv = 20.0, kurse = kurse)
        val r = Bewertungsmodelle090.rankia(e)
        assertTrue(r.anwendbar)
        val g = Bewertungsmodelle.growthOf(j)!!
        val kosten = Kapitalkosten.equityOf(e)
        assertEquals(10.0, g, 0.3)
        assertEquals(2.0 * (1.0 + g / 200.0).pow(10) * 15.0 / (1.0 + kosten / 100.0).pow(10), r.wertJeAktie!!, 1e-6)
        assertTrue(r.nebenwert)
        // Without price history no value
        assertFalse(Bewertungsmodelle090.rankia(normal(j, kurs = 40.0, kgv = 20.0)).anwendbar)
    }

    // ---------------------------------------------------------------- EV/EBITDA history, leasing

    private fun ebitdaYears(vararg enden: String) = enden.map { Qualitaet.Jahr(it, ebit = 200.0, abschreibungen = 50.0, gesamtschulden = 500.0, kasse = 100.0, aktien = 100.0, nettogewinn = 100.0) }

    // Price 16 at every reference date: enterprise value 16 times 100 plus 500 minus 100 equals 2000, divided by EBITDA 250 equals 8
    private fun prices16(vararg enden: String) = enden.map { Candle(dayOf(it), 16.0, 16.0, 16.0, 16.0) }

    @Test fun evEbitdaHistoryByHand() {
        val enden = arrayOf("2022-12-31", "2023-12-31", "2024-12-31", "2025-12-31")
        val e = normal(ebitdaYears(*enden), kurs = 20.0, kurse = prices16(*enden), kasse = 100.0, schulden = 500.0)
        val r = Bewertungsmodelle090.historicalEvEbitda(e)
        assertTrue(r.anwendbar)
        // Median 8 times today's EBITDA 250 minus debt 500 plus cash 100, divided by 100 shares equals 16
        assertEquals(16.0, r.wertJeAktie!!, 1e-9)
        assertTrue(r.zaehlt)
        assertEquals(8.0, r.annahmen.first { it.art == Bewertungsmodelle085.Art.EV_EBITDA }.wert, 1e-9)
        // From annual statements: debt includes leasing
        assertEquals(1.0, r.annahmen.first { it.art == Bewertungsmodelle085.Art.LEASING }.wert, 1e-9)
        // Banks calculate no EV model
        assertEquals(Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG, Bewertungsmodelle090.historicalEvEbitda(bank()).grund)
        // Fewer than four reference dates: no value
        val drei = normal(ebitdaYears(*enden.drop(1).toTypedArray()), kurs = 20.0, kurse = prices16(*enden), kasse = 100.0, schulden = 500.0)
        assertEquals(Bewertungsmodelle085.Grund.ZU_WENIG_STICHTAGE, Bewertungsmodelle090.historicalEvEbitda(drei).grund)
    }

    @Test fun preLeasing2019DatesCountForSecNotYahoo() {
        val alt = arrayOf("2017-12-31", "2018-12-31", "2019-12-31", "2020-12-31", "2021-12-31")
        // Annual statements: only 2019, 2020 and 2021 count (three reference dates, too few)
        val jahre = normal(ebitdaYears(*alt), kurs = 20.0, kurse = prices16(*alt), kasse = 100.0, schulden = 500.0)
        assertEquals(Bewertungsmodelle085.Grund.ZU_WENIG_STICHTAGE, Bewertungsmodelle090.historicalEvEbitda(jahre).grund)
        // SEC series (debt without leasing) count with all reference dates
        val basen = alt.map { Historie078.Basis(Historie078.dateOf(it)!!, 2.0, 1000.0, 100.0, 250.0, 100.0, 500.0, 100.0) }
        val sec = Bewertungsmodelle090.historicalEvEbitda(normal(ebitdaYears(*alt), kurs = 20.0, kurse = prices16(*alt), kasse = 100.0, schulden = 500.0, basen = basen, sec = true))
        assertTrue(sec.anwendbar)
        assertEquals(5.0, sec.annahmen.first { it.art == Bewertungsmodelle085.Art.JAHRE }.wert, 1e-9)
        assertEquals(0.0, sec.annahmen.first { it.art == Bewertungsmodelle085.Art.LEASING }.wert, 1e-9)
        // The same in the base EV/EBIT model: reference dates before 2019 do not count (of four years two remain, the model needs three)
        val vier = arrayOf("2017-12-31", "2018-12-31", "2019-12-31", "2020-12-31")
        val evEbit = Bewertungsmodelle.historicalEvEbit(normal(ebitdaYears(*vier), kurs = 20.0, kurse = prices16(*vier), kasse = 100.0, schulden = 500.0))
        assertEquals(Bewertungsmodelle.Grund.ZU_WENIG_JAHRE, evEbit.grund)
        // calculated from 2019: three years are enough, the assumption row names the leasing
        val ab19 = arrayOf("2019-12-31", "2020-12-31", "2021-12-31")
        val ok = Bewertungsmodelle.historicalEvEbit(normal(ebitdaYears(*ab19), kurs = 20.0, kurse = prices16(*ab19), kasse = 100.0, schulden = 500.0))
        assertTrue(ok.anwendbar)
        assertEquals(1.0, ok.annahmen.first { it.art == Bewertungsmodelle.Art.LEASING }.wert, 1e-9)
    }

    // ---------------------------------------------------------------- Yahoo fields

    private fun seriesOf(typ: String, vararg punkte: Pair<String, Double>): String {
        val werte = punkte.joinToString(",") { "{\"asOfDate\":\"${it.first}\",\"reportedValue\":{\"raw\":${it.second}}}" }
        return "{\"meta\":{\"type\":[\"$typ\"]},\"$typ\":[$werte]}"
    }

    private fun answerFor(vararg reihen: String) = "{\"timeseries\":{\"result\":[${reihen.joinToString(",")}],\"error\":null}}"

    @Test fun yahooFieldsOfBankAndSecurities() {
        val j = Qualitaet.readFrom(answerFor(
            seriesOf("annualCommonStockEquity", "2025-12-31" to 342_393.0), seriesOf("annualStockholdersEquity", "2025-12-31" to 362_438.0),
            seriesOf("annualTangibleBookValue", "2025-12-31" to 277_935.0), seriesOf("annualGainsLossesNotAffectingRetainedEarnings", "2025-12-31" to -4_290.0),
            seriesOf("annualNetIncomeCommonStockholders", "2025-12-31" to 55_681.0), seriesOf("annualPretaxIncome", "2025-12-31" to 72_595.0),
            seriesOf("annualCreditLossesProvision", "2025-12-31" to -14_240.0), seriesOf("annualProvisionForLoanLeaseAndOtherLosses", "2025-12-31" to 14_212.0),
            seriesOf("annualAvailableForSaleSecurities", "2025-12-31" to 11.0), seriesOf("annualInvestmentsAndAdvances", "2025-12-31" to 99.0),
        )).single()
        // Common shareholders' equity takes precedence over total equity (preferred shares)
        assertEquals(342_393.0, j.eigenkapitalStamm!!, 1e-9)
        assertEquals(277_935.0, j.sachBuchwert!!, 1e-9)
        assertEquals(-4_290.0, j.aoci!!, 1e-9)
        assertEquals(55_681.0, j.nettogewinnStamm!!, 1e-9)
        assertEquals(72_595.0, j.vorsteuergewinn!!, 1e-9)
        // CreditLossesProvision is negative when it is an expense: stored as positive expense
        assertEquals(14_240.0, j.kreditvorsorge!!, 1e-9)
        // Securities: AvailableForSaleSecurities before InvestmentsAndAdvances
        assertEquals(11.0, j.wertpapiere!!, 1e-9)
        val ersatz = Qualitaet.readFrom(answerFor(
            seriesOf("annualStockholdersEquity", "2025-12-31" to 5.0), seriesOf("annualProvisionForLoanLeaseAndOtherLosses", "2025-12-31" to 7.0),
            seriesOf("annualInvestmentinFinancialAssets", "2025-12-31" to 3.0), seriesOf("annualInvestmentsAndAdvances", "2025-12-31" to 9.0),
        )).single()
        assertEquals(5.0, ersatz.eigenkapitalStamm!!, 1e-9)
        assertEquals(7.0, ersatz.kreditvorsorge!!, 1e-9)
        assertEquals(3.0, ersatz.wertpapiere!!, 1e-9)
        // Fields that are missing stay null
        val leer = Qualitaet.readFrom(answerFor(seriesOf("annualNetIncome", "2025-12-31" to 1.0))).single()
        assertNull(leer.aoci); assertNull(leer.wertpapiere); assertNull(leer.sachBuchwert); assertNull(leer.kreditvorsorge)
        assertTrue(Qualitaet.FELDER.containsAll(listOf("annualTangibleBookValue", "annualGainsLossesNotAffectingRetainedEarnings", "annualCreditLossesProvision", "annualAvailableForSaleSecurities")))
    }

    // ---------------------------------------------------------------- texts and overall wiring

    @Test fun textsInBothLanguagesWithoutForbiddenCharacter() {
        assertEquals(Bewertung090Texte.keyOf(true), Bewertung090Texte.keyOf(false))
        val de = Bewertung090Texte.keyOf(true)
        for (m in Bewertungsmodelle090.modelsOf(normal(dcfYears())).map { it.modell }.distinct()) {
            for (p in listOf("m.", "e.", "r.", "q.")) assertTrue("$p${m.name}", "$p${m.name}" in de)
            if (m in Bewertungsmodelle090.NEBENWERTE) assertTrue("ni.${m.name}", "ni.${m.name}" in de)
        }
        for (a in listOf("BUCHWERT_JE_AKTIE", "BUCHWERT_BEREINIGT", "AOCI_JE_AKTIE", "UEBERRENDITE_JE_AKTIE", "EK_RENDITE", "FAIRES_KBV", "EV_EBITDA", "KGV", "GEWINN_JE_AKTIE", "ZIELRENDITE", "LEASING")) {
            assertTrue("a.$a", "a.$a" in de)
            Bewertungsmodelle085.Art.valueOf(a)
        }
        for (g in listOf("KEIN_AOCI", "KEIN_EBITDA", "ZU_WENIG_STICHTAGE")) assertTrue("g.$g", "g.$g" in de)
        for (de2 in listOf(true, false)) for (k in Bewertung090Texte.keyOf(de2)) {
            val t = Bewertung090Texte.text(de2, k)
            assertTrue(k, t.isNotBlank())
            assertFalse("$k: Semikolon", t.contains(';'))
            assertFalse("$k: Gedankenstrich", t.contains('—') || t.contains(" – "))
            assertFalse("$k: Emoji", t.any { it.code in 0x1F300..0x1FAFF })
        }
    }

    @Test fun newModelsAreListedAndSideValuesDoNotCount() {
        val stand = Bewertungsmodelle085.allOf(bank())
        val namen = stand.modelle.map { it.modell }
        for (m in listOf("EXCESS_RETURN", "EV_EBITDA_HISTORIE", "JUSTIFIED_PB", "BV_OHNE_AOCI", "BAZIN", "RANKIA")) assertTrue(m, namen.any { it.name == m })
        for (m in Bewertungsmodelle090.NEBENWERTE) assertFalse(m.gesamt)
        assertTrue(Bewertungsmodelle085.Modell.EXCESS_RETURN.gesamt)
        assertTrue(Bewertungsmodelle085.Modell.EV_EBITDA_HISTORIE.gesamt)
        // The bank's Justified P/B has a value but does not count: not in the values of the range
        val jp = stand.modelle.first { it.modell == Bewertungsmodelle085.Modell.JUSTIFIED_PB }
        assertTrue(jp.anwendbar)
        assertTrue(Bewertungsmodelle085.valuesOf(stand).none { kotlin.math.abs(it - jp.wertJeAktie!!) < 1e-9 })
        // The bank's addendum has no DCF rows, but metrics if fields are there
        assertNull(stand.zusatz.dcf)
        assertNull(stand.zusatz.szenario)
    }

    @Test fun blockedPerShareFiguresGiveNoRows() {
        val e = normal(dcfYears()).let {
            Bewertungsmodelle.Eingabe(
                gattung = it.gattung, kurs = it.kurs, kgv = it.kgv, verlust = false, jahre = it.jahre, aktien = it.aktien, kasse = null, schulden = null, ekRendite = null,
                buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 5.0, anleihezins = null, lynch = null,
                jeAktieGesperrt = true,
            )
        }
        assertTrue(Bewertungsmodelle090.extrasOf(e).leer)
        assertTrue(Bewertungsmodelle085.allOf(e).modelle.none { it.anwendbar })
    }
}
