package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Bewertungsmodelle.Gattung
import app.tryfolio.engine.Bewertungsmodelle.Grund
import app.tryfolio.engine.Bewertungsmodelle.Modell
import app.tryfolio.i18n.BewertungsmodelleTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// valuation by models: one hand-computed number per model, edge cases (loss, no dividend, bank, REIT),
// overall range and texts in both languages.
class Fassung081BewertungsmodelleTest {

    private fun yearFor(
        ende: String, netto: Double? = null, bilanzsumme: Double? = null, verbindlichkeiten: Double? = null, aktien: Double? = 100.0,
        umsatz: Double? = null, ebit: Double? = null, steuersatz: Double? = null, fcf: Double? = null, eps: Double? = null,
        umlauf: Double? = null, schulden: Double? = null, kasse: Double? = null,
    ) = Qualitaet.Jahr(
        ende = ende, nettogewinn = netto, bilanzsumme = bilanzsumme, verbindlichkeiten = verbindlichkeiten, aktien = aktien, umsatz = umsatz,
        ebit = ebit, steuersatz = steuersatz, freierCashflow = fcf, gewinnJeAktie = eps, umlaufvermoegen = umlauf, gesamtschulden = schulden, kasse = kasse,
    )

    // earnings 100, 110, 121: growth exactly 10 % per year. equity 400 (1000 minus 600), 100 shares, book value 4 per share.
    private fun yearsOfGrowth() = listOf(
        yearFor("2021-12-31", netto = 100.0, bilanzsumme = 1000.0, verbindlichkeiten = 600.0),
        yearFor("2022-12-31", netto = 110.0, bilanzsumme = 1000.0, verbindlichkeiten = 600.0),
        yearFor("2023-12-31", netto = 121.0, bilanzsumme = 1000.0, verbindlichkeiten = 600.0),
    )

    private fun inputFor(
        jahre: List<Qualitaet.Jahr> = yearsOfGrowth(), gattung: Gattung = Gattung.NORMAL, kurs: Double? = 100.0, kgv: Double? = 20.0,
        verlust: Boolean = false, aktien: Double? = 100.0, kasse: Double? = null, schulden: Double? = null, ekRendite: Double? = null,
        dividende: Double = 0.0, ausschuettung: Double = 0.0, dividende5J: Double = 0.0, beta: Double? = null, risikofrei: Double = 2.0,
        anleihe: Double? = 3.0, lynch: LynchTyp.Ergebnis? = null, kurse: List<Candle> = emptyList(), brancheKgv: Double? = null,
    ) = Bewertungsmodelle.Eingabe(
        gattung = gattung, kurs = kurs, kgv = kgv, verlust = verlust, jahre = jahre, aktien = aktien, kasse = kasse, schulden = schulden,
        ekRendite = ekRendite, buchwertJeAktie = null, dividendenrendite = dividende, ausschuettung = ausschuettung,
        dividendenrendite5J = dividende5J, beta = beta, risikofrei = risikofrei, anleihezins = anleihe, lynch = lynch,
        kursHistorie = kurse, brancheKgv = brancheKgv,
    )

    private fun candleAt(tag: String, close: Double) = Candle(LocalDate.parse(tag).toEpochDay() * 86_400_000L, close, close, close, close)

    private fun lynch(typ: LynchTyp.Typ, wachstum: Double?, dividende: Double = 0.0) =
        LynchTyp.Ergebnis(typ, LynchTyp.Grund.GEWINNWACHSTUM, wachstum, null, dividende, null, null)

    private fun valueFor(e: Bewertungsmodelle.Ergebnis): Double = requireNotNull(e.wertJeAktie)

    @Test fun costs_growth_and_share_class() {
        assertEquals(7.0, Bewertungsmodelle.costOfEquity(2.0, 1.0), 1e-9)
        assertEquals(11.0, Bewertungsmodelle.costOfEquity(4.0, 1.4), 1e-9)
        // beta is capped at 1.6, the costs at 14 %
        assertEquals(15.0, Bewertungsmodelle.costOfEquity(10.0, 2.0), 1e-9)
        // without beta 1 applies, low interest rates lift to the minimum value
        assertEquals(7.0, Bewertungsmodelle.costOfEquity(0.0, null), 1e-9)
        assertEquals(10.0, Bewertungsmodelle.growthOf(yearsOfGrowth())!!, 1e-9)
        // two years are not enough, without revenue no growth
        assertNull(Bewertungsmodelle.growthOf(yearsOfGrowth().take(2)))
        // cap at 15 %
        assertEquals(15.0, Bewertungsmodelle.growthOf(listOf(yearFor("2021-12-31", netto = 100.0), yearFor("2022-12-31", netto = 200.0), yearFor("2023-12-31", netto = 400.0)))!!, 1e-9)
        assertEquals(Gattung.BANK, Bewertungsmodelle.stockCategory("Financial Services", "Banks - Regional"))
        assertEquals(Gattung.REIT, Bewertungsmodelle.stockCategory("Real Estate", "REIT - Retail"))
        assertEquals(Gattung.NORMAL, Bewertungsmodelle.stockCategory("Real Estate", "Real Estate Services"))
        assertEquals(Gattung.NORMAL, Bewertungsmodelle.stockCategory("Financial Services", "Asset Management"))
    }

    @Test fun grahamNumber() {
        // EPS 100 / 20 = 5, book value 400 / 100 = 4: square root of 22.5 * 5 * 4 = square root of 450
        val e = Bewertungsmodelle.grahamNumber(inputFor())
        assertTrue(e.anwendbar)
        assertEquals(21.2132, valueFor(e), 1e-3)
    }

    @Test fun grahamFormula() {
        // 5 * (8,5 + 2 * 10) * 4,4 / (3 + 1) = 5 * 28,5 * 1,1
        val e = Bewertungsmodelle.grahamFormula(inputFor())
        assertEquals(156.75, valueFor(e), 1e-9)
        // without bond yield no calculation
        val ohne = Bewertungsmodelle.grahamFormula(inputFor(anleihe = null))
        assertFalse(ohne.anwendbar)
        assertEquals(Grund.KEIN_ANLEIHEZINS, ohne.grund)
        // the rate is floored at 1 %: 5 * 28.5 * 4.4 / 1
        assertEquals(627.0, valueFor(Bewertungsmodelle.grahamFormula(inputFor(anleihe = -2.0))), 1e-9)
    }

    @Test fun earningsPowerValue() {
        // [RM-4] margin 10 %, revenue 1000, tax 20 %: profit 80, via the WACC 6.958416 % (rate 2 %, beta 1, market cap 10,000, debt 100)
        // = 1149.687, plus cash 200, minus debt 100, divided by 100 shares equals 12.49687 (with a rigid 8 % it was 11.0)
        val j = (2021..2023).map { yearFor("$it-12-31", umsatz = 1000.0, ebit = 100.0, steuersatz = 0.2) }
        val e = Bewertungsmodelle.earningsPowerValue(inputFor(jahre = j, kasse = 200.0, schulden = 100.0))
        assertEquals(12.49687, valueFor(e), 1e-4)
        // without cash no value
        assertEquals(Grund.KEINE_DATEN, Bewertungsmodelle.earningsPowerValue(inputFor(jahre = j)).grund)
    }

    @Test fun gordon() {
        // dividend 100 * 3 % = 3, cost 7 %, growth: the smallest of return times retained earnings, 10 % earnings growth and 4 % is 4: 3 * 1.04 / 0.03 = 104
        val e = Bewertungsmodelle.gordon(inputFor(dividende = 3.0, ausschuettung = 50.0, dividende5J = 2.5, ekRendite = 10.0))
        assertEquals(104.0, valueFor(e), 1e-9)
        // no dividend, no stable dividend, payout too high
        assertEquals(Grund.KEINE_DIVIDENDE, Bewertungsmodelle.gordon(inputFor()).grund)
        assertEquals(Grund.DIVIDENDE_INSTABIL, Bewertungsmodelle.gordon(inputFor(dividende = 3.0, ausschuettung = 50.0)).grund)
        assertEquals(Grund.DIVIDENDE_INSTABIL, Bewertungsmodelle.gordon(inputFor(dividende = 3.0, ausschuettung = 95.0, dividende5J = 2.5)).grund)
        // one loss year among the last three earnings
        val verlust = yearsOfGrowth().dropLast(1) + yearFor("2023-12-31", netto = -5.0, bilanzsumme = 1000.0, verbindlichkeiten = 600.0)
        assertEquals(Grund.DIVIDENDE_INSTABIL, Bewertungsmodelle.gordon(inputFor(jahre = verlust, dividende = 3.0, ausschuettung = 50.0, dividende5J = 2.5)).grund)
    }

    @Test fun residualIncome() {
        // [RM-3] return on equity on average (25 + 27.5 + 30.25) / 3 = 27.5833 %, cost 7 %, book value 4, no payout information
        // (default 50 %, so 50 % retention): five years with growing book value, then fading excess return (0.90: omega 0.9,
        // previously 0.7 with 10.4866), recalculated by hand 14.2970
        val e = Bewertungsmodelle.residualIncome(inputFor())
        assertEquals(14.2970, valueFor(e), 1e-3)
        // return below cost pulls below book value
        val schwach = yearsOfGrowth().map { it.copy(nettogewinn = 12.0) }
        assertTrue(valueFor(Bewertungsmodelle.residualIncome(inputFor(jahre = schwach))) < 4.0)
        // a deep loss yields no positive value
        val tief = yearsOfGrowth().map { it.copy(nettogewinn = -400.0) }
        assertEquals(Grund.WERT_NEGATIV, Bewertungsmodelle.residualIncome(inputFor(jahre = tief)).grund)
    }

    @Test fun dcf() {
        // free cash flow 100 with 100 shares = 1 per share, growth 10 %, cost 7 %, terminal growth 2.5 %
        val j = yearsOfGrowth().map { it.copy(freierCashflow = 100.0) }
        assertEquals(35.446, valueFor(Bewertungsmodelle.dcf(inputFor(jahre = j))), 1e-3)
        // the current cash flow replaces that of the last year
        val laufend = j.dropLast(1) + j.last().copy(freierCashflowLaufend = 400.0)
        assertTrue(valueFor(Bewertungsmodelle.dcf(inputFor(jahre = laufend))) > 35.446)
        // negative cash flow
        val minus = j.map { it.copy(freierCashflow = -100.0) }
        assertEquals(Grund.KEIN_CASHFLOW, Bewertungsmodelle.dcf(inputFor(jahre = minus)).grund)
        // without cash flow data
        assertEquals(Grund.KEINE_DATEN, Bewertungsmodelle.dcf(inputFor()).grund)
    }

    @Test fun lynch() {
        // 5 * (15 + 2)
        val e = Bewertungsmodelle.lynch(inputFor(lynch = lynch(LynchTyp.Typ.STETIG, 15.0, 2.0)))
        assertEquals(85.0, valueFor(e), 1e-9)
        // growth is capped at 25 %: 5 * 25
        assertEquals(125.0, valueFor(Bewertungsmodelle.lynch(inputFor(lynch = lynch(LynchTyp.Typ.SCHNELL, 60.0)))), 1e-9)
        // types for which P/E against growth does not apply
        assertEquals(Grund.LYNCH_ZYKLIKER, Bewertungsmodelle.lynch(inputFor(lynch = lynch(LynchTyp.Typ.ZYKLIKER, 15.0))).grund)
        assertEquals(Grund.LYNCH_TURNAROUND, Bewertungsmodelle.lynch(inputFor(lynch = lynch(LynchTyp.Typ.TURNAROUND, 15.0))).grund)
        assertEquals(Grund.LYNCH_SUBSTANZ, Bewertungsmodelle.lynch(inputFor(lynch = lynch(LynchTyp.Typ.SUBSTANZ, 15.0))).grund)
    }

    @Test fun metricsAgainstHistory() {
        val kurse = listOf(candleAt("2021-12-31", 40.0), candleAt("2022-12-31", 75.0), candleAt("2023-12-31", 90.0))
        // P/E 40/4 = 10, 75/5 = 15, 90/6 = 15: median 15, EPS today 5: 75
        val kgv = (2021..2023).zip(listOf(4.0, 5.0, 6.0)).map { (y, g) -> yearFor("$y-12-31", eps = g) }
        assertEquals(75.0, valueFor(Bewertungsmodelle.historicalPe(inputFor(jahre = kgv, kurse = kurse))), 1e-9)
        // without price history, with two years
        assertEquals(Grund.KEINE_KURSHISTORIE, Bewertungsmodelle.historicalPe(inputFor(jahre = kgv)).grund)
        assertEquals(Grund.ZU_WENIG_JAHRE, Bewertungsmodelle.historicalPe(inputFor(jahre = kgv.drop(1), kurse = kurse)).grund)
        // P/S: market cap 4000, 7500, 9000 divided by revenue 1000 = 4, 7.5, 9; median 7.5 times 1000 / 100 shares
        val kuv = (2021..2023).map { yearFor("$it-12-31", umsatz = 1000.0) }
        assertEquals(75.0, valueFor(Bewertungsmodelle.historicalPs(inputFor(jahre = kuv, kurse = kurse))), 1e-9)
        // EV/EBIT: (market cap + 200 - 100) / 500 = 8.2, 15.2, 18.2; median 15.2; (15.2 * 500 - 200 + 100) / 100
        val ev = (2021..2023).map { yearFor("$it-12-31", ebit = 500.0, schulden = 200.0, kasse = 100.0) }
        assertEquals(75.0, valueFor(Bewertungsmodelle.historicalEvEbit(inputFor(jahre = ev, kurse = kurse))), 1e-9)
    }

    @Test fun industryAndNetNet() {
        // 12 * 5
        assertEquals(60.0, valueFor(Bewertungsmodelle.peOfSector(inputFor(brancheKgv = 12.0))), 1e-9)
        assertEquals(Grund.KEINE_BRANCHE, Bewertungsmodelle.peOfSector(inputFor()).grund)
        // current assets 800 minus liabilities 500 divided by 100 shares
        val j = listOf(yearFor("2023-12-31", umlauf = 800.0, verbindlichkeiten = 500.0))
        assertEquals(3.0, valueFor(Bewertungsmodelle.netNet(inputFor(jahre = j))), 1e-9)
        val nein = listOf(yearFor("2023-12-31", umlauf = 400.0, verbindlichkeiten = 500.0))
        assertEquals(Grund.NETTO_UMLAUF_NEGATIV, Bewertungsmodelle.netNet(inputFor(jahre = nein)).grund)
    }

    @Test fun lossGivesNoEarningsModels() {
        val e = inputFor(verlust = true, kgv = null, brancheKgv = 12.0, lynch = lynch(LynchTyp.Typ.STETIG, 15.0))
        assertEquals(Grund.VERLUST, Bewertungsmodelle.grahamNumber(e).grund)
        assertEquals(Grund.VERLUST, Bewertungsmodelle.grahamFormula(e).grund)
        assertEquals(Grund.VERLUST, Bewertungsmodelle.lynch(e).grund)
        assertEquals(Grund.VERLUST, Bewertungsmodelle.peOfSector(e).grund)
        // EPS otherwise comes from the last year if the P/E is missing
        val ohneKgv = inputFor(kgv = null, jahre = listOf(yearFor("2023-12-31", eps = 6.0, bilanzsumme = 1000.0, verbindlichkeiten = 600.0)))
        assertEquals(6.0, Bewertungsmodelle.earningsPerShare(ohneKgv)!!, 1e-9)
    }

    @Test fun banksAndReitsUseOnlyFittingModels() {
        val bank = Bewertungsmodelle.allOf(inputFor(gattung = Gattung.BANK, dividende = 3.0, ausschuettung = 40.0, dividende5J = 2.5, ekRendite = 10.0))
        assertEquals(Modell.entries.size, bank.size)
        val gestrichen = bank.filter { it.grund == Grund.BANK }.map { it.modell }.toSet()
        assertEquals(setOf(Modell.DCF, Modell.EPV, Modell.EV_EBIT_HISTORIE, Modell.KUV_HISTORIE, Modell.NETNET, Modell.KGV_BRANCHE, Modell.GRAHAM_FORMEL, Modell.GRAHAM_ZAHL), gestrichen)
        // it is computed; whether the value fits the price of the test data is checked by the plausibility check (UNPLAUSIBEL counts as computed)
        fun computed(l: List<Bewertungsmodelle.Ergebnis>, m: Modell) = l.first { it.modell == m }.let { it.anwendbar || it.grund == Grund.UNPLAUSIBEL }
        assertTrue(computed(bank, Modell.RESIDUAL))
        assertTrue(computed(bank, Modell.GORDON))
        val reit = Bewertungsmodelle.allOf(inputFor(gattung = Gattung.REIT))
        assertTrue(reit.filter { it.modell != Modell.DCF && it.modell != Modell.GORDON && it.modell != Modell.RESIDUAL }.all { it.grund == Grund.REIT })
        assertTrue(computed(reit, Modell.RESIDUAL))
    }

    @Test fun allYieldsOneResultPerModel() {
        val a = Bewertungsmodelle.allOf(inputFor())
        assertEquals(Modell.entries, a.map { it.modell })
        // whatever is applicable has a value, whatever is not has a reason
        assertTrue(a.all { if (it.anwendbar) it.wertJeAktie != null && it.grund == null else it.wertJeAktie == null && it.grund != null })
    }

    private fun resultFor(m: Modell, w: Double) = Bewertungsmodelle.Ergebnis(m, w, emptyList(), true, null)

    @Test fun overallRange() {
        val l = listOf(resultFor(Modell.DCF, 100.0), resultFor(Modell.GRAHAM_ZAHL, 120.0), resultFor(Modell.EPV, 140.0), resultFor(Modell.GORDON, 160.0), resultFor(Modell.NETNET, 5.0))
        val g = Bewertungsmodelle.overallOf(l, 110.0)!!
        // Net-Net does not count; median 130, lower quartile 115, upper 145
        assertEquals(4, g.anzahl)
        assertEquals(130.0, g.median, 1e-9)
        assertEquals(115.0, g.unten, 1e-9)
        assertEquals(145.0, g.oben, 1e-9)
        assertEquals(3, g.ueberKurs)
        assertEquals(Bewertungsmodelle.Lage.UNTER_SPANNE, g.lage)
        assertEquals(110.0 / 130.0 * 100.0 - 100.0, g.abstandMedian!!, 1e-9)
        assertEquals(100.0 - 110.0 / 130.0 * 100.0, g.sicherheitsmarge!!, 1e-9)
        assertEquals(30.0 / 130.0 * 100.0, g.streuung, 1e-9)
        assertEquals(Bewertungsmodelle.Lage.IN_SPANNE, Bewertungsmodelle.overallOf(l, 130.0)!!.lage)
        assertEquals(Bewertungsmodelle.Lage.UEBER_SPANNE, Bewertungsmodelle.overallOf(l, 200.0)!!.lage)
        // without price no position
        assertNull(Bewertungsmodelle.overallOf(l, null)!!.lage)
        // [0.90, third round] a verdict needs at least four models (before: three, with minimum to maximum as range): three, two and one are not enough.
        // the median of the three is shown only as information (infoMedian)
        val drei = listOf(resultFor(Modell.DCF, 100.0), resultFor(Modell.EPV, 200.0), resultFor(Modell.GORDON, 150.0))
        assertNull(Bewertungsmodelle.overallOf(drei, 150.0))
        assertEquals(150.0, Bewertungsmodelle.infoMedian(Bewertungsmodelle.valuesOf(drei))!!, 1e-9)
        assertNull(Bewertungsmodelle.overallOf(listOf(resultFor(Modell.DCF, 100.0), resultFor(Modell.EPV, 200.0)), 150.0))
        assertNull(Bewertungsmodelle.overallOf(listOf(resultFor(Modell.DCF, 100.0)), 90.0))
    }

    @Test fun verdictByFixedRules() {
        val l = listOf(resultFor(Modell.DCF, 100.0), resultFor(Modell.GRAHAM_ZAHL, 120.0), resultFor(Modell.EPV, 140.0), resultFor(Modell.GORDON, 160.0))
        fun g(kurs: Double) = Bewertungsmodelle.overallOf(l, kurs)!!
        // median 130 is the price target
        assertEquals(130.0, g(100.0).kursziel, 1e-9)
        // margin of safety 1 - 90 / 130 = 30.8 %: Buy, undervalued
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, g(90.0).einstufung)
        assertEquals(Bewertungsmodelle.Einordnung.UNTERBEWERTET, g(90.0).einordnung)
        // exactly 25 %: Buy; just below, Hold
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, g(97.5).einstufung)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, g(100.0).einstufung)
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, g(100.0).einordnung)
        // symmetric: price up to 25 % above the median (margin -25 %, price 162.5) is Hold, above it Sell
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, g(130.0).einstufung)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, g(150.0).einstufung)
        // price 162.5 lies exactly on the limit but above all four model values (maximum 160): then Sell applies
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, g(162.5).einstufung)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.ratingFor(-25.0))
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, g(163.0).einstufung)
        assertEquals(Bewertungsmodelle.Einordnung.UEBERBEWERTET, g(163.0).einordnung)
        // without price no verdict, the price target stays
        val ohne = Bewertungsmodelle.overallOf(l, null)!!
        assertNull(ohne.einstufung)
        assertNull(ohne.einordnung)
        assertEquals(130.0, ohne.kursziel, 1e-9)
        // thresholds as constants
        assertEquals(25.0, Bewertungsmodelle.KAUFEN_AB, 0.0)
        assertEquals(-25.0, Bewertungsmodelle.VERKAUFEN_UNTER, 0.0)
        assertEquals(-Bewertungsmodelle.KAUFEN_AB, Bewertungsmodelle.VERKAUFEN_UNTER, 0.0)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.ratingFor(-25.0))
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, Bewertungsmodelle.ratingFor(-25.01))
    }

    @Test fun balanceShiftsThresholds() {
        val l = listOf(resultFor(Modell.DCF, 100.0), resultFor(Modell.GRAHAM_ZAHL, 120.0), resultFor(Modell.EPV, 140.0), resultFor(Modell.GORDON, 160.0))
        fun g(kurs: Double, w: Int?) = Bewertungsmodelle.overallOf(l, kurs, w)!!
        // margin 1 - 104 / 130 = 20 %: without the scale Hold, scale +100 lowers Buy to 15 %: Buy
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, g(104.0, null).einstufung)
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, g(104.0, 100).einstufung)
        assertEquals(15.0, g(104.0, 100).herleitung!!.kaufenAb, 1e-9)
        // scale +60: Buy from 19 %, scale +40: Buy from 21 %
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, g(104.0, 60).einstufung)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, g(104.0, 40).einstufung)
        // the classification follows the rating: no „fair bewertet“ next to „Kaufen“
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, g(104.0, null).einordnung)
        assertEquals(Bewertungsmodelle.Einordnung.UNTERBEWERTET, g(104.0, 100).einordnung)
        // margin -30 % (price 169): the scale never lowers the Sell threshold (round 22), even +100 stays Sell and overvalued
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, g(169.0, null).einstufung)
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, g(169.0, 100).einstufung)
        assertEquals(Bewertungsmodelle.Einordnung.UEBERBEWERTET, g(169.0, 100).einordnung)
        // margin -20 % (price 156): scale -100 lifts Sell to below -15 %: Sell
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, g(156.0, null).einstufung)
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, g(156.0, -100).einstufung)
        // value trap: margin 50 % (price 65), scale -50 gives at most Hold, -49 still Buy
        val falle = g(65.0, -50)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, falle.einstufung)
        assertTrue(falle.herleitung!!.falle)
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, falle.herleitung!!.basis)
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, g(65.0, -49).einstufung)
        // calculation as text: lines in both languages, result at the end before the classification
        for (de in listOf(true, false)) {
            val z = BewertungsmodelleTexte.ratingDerivation(de, falle, "130", "65", "x", { "$it" }, { "$it" }, { "$it" })
            assertTrue(z.size >= 6)
            assertTrue(z.none { it.isBlank() || it.contains('{') })
            assertEquals(10, BewertungsmodelleTexte.boundsOf(de) { "$it" }.size)
        }
        assertEquals("−50", BewertungsmodelleTexte.balanceNumber(-50))
        assertEquals("+12", BewertungsmodelleTexte.balanceNumber(12))
    }

    @Test fun distanceToPrice() {
        assertEquals(25.0, Bewertungsmodelle.gapOf(125.0, 100.0)!!, 1e-9)
        assertEquals(-50.0, Bewertungsmodelle.gapOf(50.0, 100.0)!!, 1e-9)
        assertNull(Bewertungsmodelle.gapOf(50.0, null))
    }

    @Test fun checkYieldsThreeValuesOrNothing() {
        val p = Bewertungsmodelle.qualityCheck(yearsOfGrowth(), 5000.0, "Industrials", "Specialty Industrial Machinery")
        assertNotNull(p.piotroski)
        // banks are excluded as with Piotroski, Altman and Beneish
        val bank = Bewertungsmodelle.qualityCheck(yearsOfGrowth(), 5000.0, "Financial Services", "Banks - Regional")
        assertNull(bank.piotroski)
        assertNull(bank.altman)
        assertNull(bank.beneish)
    }

    @Test fun textsInBothLanguages() {
        assertEquals(BewertungsmodelleTexte.keyOf(true), BewertungsmodelleTexte.keyOf(false))
        for (de in listOf(true, false)) {
            val k = BewertungsmodelleTexte.keyOf(de)
            Modell.entries.forEach { m ->
                assertTrue("m.${m.name}", "m.${m.name}" in k)
                assertTrue("e.${m.name}", "e.${m.name}" in k)
                assertTrue("r.${m.name}", "r.${m.name}" in k)
            }
            Bewertungsmodelle.Art.entries.forEach { assertTrue("a.${it.name}", "a.${it.name}" in k) }
            Grund.entries.forEach { assertTrue("g.${it.name}", "g.${it.name}" in k) }
            Bewertungsmodelle.Lage.entries.forEach { assertTrue("lage.${it.name}", "lage.${it.name}" in k) }
            Bewertungsmodelle.Einstufung.entries.forEach { assertTrue("stufe.${it.name}", "stufe.${it.name}" in k) }
            Bewertungsmodelle.Einordnung.entries.forEach { assertTrue("ein.${it.name}", "ein.${it.name}" in k) }
            assertTrue("keineBeratung" in k && "regel" in k && "kursziel" in k)
            Gattung.entries.filter { it != Gattung.NORMAL }.forEach { assertTrue("gattung.${it.name}", "gattung.${it.name}" in k) }
            // no dashes, no semicolons, no text arrow
            k.forEach { key ->
                val t = BewertungsmodelleTexte.text(de, key)
                assertFalse(key, t.contains('—') || t.contains(';') || t.contains('▲') || t.contains('▼'))
            }
        }
    }
}
