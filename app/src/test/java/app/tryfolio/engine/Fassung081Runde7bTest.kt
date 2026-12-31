package app.tryfolio.engine

import app.tryfolio.FinderStand
import app.tryfolio.data.Quote
import app.tryfolio.i18n.NewsThemenTexte
import app.tryfolio.i18n.Runde7bTexte
import app.tryfolio.i18n.Widerspruch081Texte
import app.tryfolio.market.Investoren
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.ui.CopyRouten
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// round 7b: rework from the re-check (ETF heatmap, reference price, options, valuation, copy trading, dates, portfolio).
class Fassung081Runde7bTest {

    // A: valuation, assessments in the overview, valuation by models, finances and balance sheet

    private fun testSeries(vararg g: Double) = g.mapIndexed { i, v -> Qualitaet.Jahr("${2020 + i}-12-31", nettogewinn = v) }

    @Test fun a_missingEarningsIsNotMinusHundredPercent() {
        // a value missing in the data arrives as 0: no change, no statement
        assertNull(Widerspruch.positiveAnnualValue(0.0))
        assertNull(Widerspruch.positiveAnnualValue(null))
        assertNull(Widerspruch.positiveAnnualValue(Double.NaN))
        assertEquals(5.0, Widerspruch.positiveAnnualValue(5.0)!!, 0.0)
        assertEquals(-3.0, Widerspruch.positiveAnnualValue(-3.0)!!, 0.0)
        assertNull(Bewertungsblick.changeBetween(Widerspruch.positiveAnnualValue(0.0), Widerspruch.positiveAnnualValue(920.0)))
        assertEquals(-100.0, Bewertungsblick.changeBetween(0.0, 920.0)!!, 1e-9)
        // without an earnings value only revenue remains of the verdict, no reason regarding earnings
        val u = Widerspruch.verdictOf(-5.0, null, null, null, sonder = false)!!
        assertEquals(listOf(Widerspruch.Grund.UMSATZ_FAELLT), u.gruende)
    }

    @Test fun a_lossSmallerOrLargerInsteadOfEarningsGrowth() {
        assertEquals(Widerspruch.VerlustLage.KLEINER, Widerspruch.lossSituation(-3650.0, -4750.0))
        assertEquals(Widerspruch.VerlustLage.GROESSER, Widerspruch.lossSituation(-5000.0, -4750.0))
        assertEquals(Widerspruch.VerlustLage.KEINE, Widerspruch.lossSituation(100.0, -50.0))
        assertEquals(Widerspruch.VerlustLage.KEINE, Widerspruch.lossSituation(-50.0, 100.0))
        assertEquals(Widerspruch.VerlustLage.KEINE, Widerspruch.lossSituation(-50.0, -50.0))
        assertEquals(Widerspruch.VerlustLage.KEINE, Widerspruch.lossSituation(null, -50.0))
        // the percentage refers to the amount of the previous year: from -4.75 to -3.65 billion are +23 %
        assertEquals(23.16, Bewertungsblick.changeBetween(-3650.0, -4750.0)!!, 0.01)
    }

    @Test fun a_outlierBetweenStartAndEndHasANumber() {
        // loss year in the middle: both series begin and end the same, the growth per year is the same
        val mitte = Widerspruch.earningsReadings(testSeries(500.0, 520.0, -1500.0, 540.0, 560.0, 580.0))!!
        assertEquals(2022, mitte.jahr)
        assertTrue(mitte.gleich)
        // loss year at the start: with it not computable, then not the same
        val anfang = Widerspruch.earningsReadings(testSeries(-300.0, 500.0, 520.0, 540.0, 560.0, 580.0))!!
        assertFalse(anfang.gleich)
    }

    @Test fun a_notesOnlyWhereMeaningful() {
        // normal case (Apple): nothing, and the standard sentence on models and analysts is omitted
        val normal = testSeries(100.0, 110.0, 121.0, 133.0, 146.0, 161.0)
        val leer = Widerspruch.structureClues(Widerspruch.specialSituation(normal), Widerspruch.earningsReadings(normal), normal, 7, 39, verlust = false)
        assertTrue(leer.leer)
        assertFalse(Widerspruch.isModelFootnoted(null, leer))
        // recovery after a loss year (turnaround): sentence with the loss year
        val erholung = testSeries(500.0, 520.0, 540.0, 560.0, -1500.0, 420.0)
        assertNull(Widerspruch.specialSituation(erholung))
        val h = Widerspruch.structureClues(null, Widerspruch.earningsReadings(erholung), erholung, 6, 15, verlust = false)
        assertEquals(Widerspruch.Zusatz.ERHOLUNG, h.zusatz)
        assertEquals(2024, h.jahr)
        assertTrue(Widerspruch.isModelFootnoted(null, h))
        // outlier year without recovery (in the middle of the series, profit afterwards)
        val ausreisser = testSeries(500.0, 520.0, 1900.0, 540.0, 560.0, 580.0)
        val a = Widerspruch.structureClues(null, Widerspruch.earningsReadings(ausreisser), ausreisser, 6, 15, verlust = false)
        assertEquals(Widerspruch.Zusatz.AUSREISSER, a.zusatz)
        assertEquals(2022, a.jahr)
        // special situation of the last year has its own sentence: no second addition
        val einbruch = testSeries(500.0, 520.0, 480.0, 450.0, 150.0)
        val s = Widerspruch.specialSituation(einbruch)!!
        assertNull(Widerspruch.structureClues(s, Widerspruch.earningsReadings(einbruch), einbruch, 2, 15, verlust = false).zusatz)
        assertTrue(Widerspruch.isModelFootnoted(s, leer))
        // loss company without model row, a loss without model row is a sentence only there
        assertTrue(Widerspruch.structureClues(null, null, null, null, 25, verlust = true).keineModelleVerlust)
        assertFalse(Widerspruch.structureClues(null, null, null, null, 25, verlust = false).keineModelleVerlust)
        assertFalse(Widerspruch.structureClues(null, null, null, 6, 25, verlust = true).keineModelleVerlust)
        // thin basis: one analyst, two models
        val duenn = Widerspruch.structureClues(null, null, null, 2, 1, verlust = false)
        assertEquals(2, duenn.duennModelle)
        assertEquals(1, duenn.duennAnalysten)
        val genug = Widerspruch.structureClues(null, null, null, Widerspruch.MIN_MODELLE_URTEIL, Widerspruch.MIN_ANALYSTEN, verlust = false)
        assertNull(genug.duennModelle)
        assertNull(genug.duennAnalysten)
        assertNull(Widerspruch.structureClues(null, null, null, 4, 0, verlust = false).duennAnalysten)
    }

    @Test fun a_specialSentenceNamesTheNumberOfPriorYears() {
        val s = Widerspruch.specialSituation(testSeries(500.0, 520.0, 480.0, 450.0, 150.0))!!
        assertEquals(4, s.vorjahre)
        assertTrue(Widerspruch081Texte.specialSentence(true, s, "70 %").contains("Median der 4 Vorjahre"))
        assertTrue(Widerspruch081Texte.specialSentence(false, s, "70 %").contains("median of the 4 prior years"))
        // the sentence no longer says that metrics and models with the latest earnings did not show the slump
        assertTrue(Widerspruch081Texte.specialSentence(true, s, "70 %").contains("Modelle mit dem letzten Jahr sehen den Einbruch"))
    }

    @Test fun a_thresholdsFollowTheUsualDistance() {
        // the usual distance is fairly valued, also if the price is above all models
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.ratingDerivation(-Bewertungsmodelle.USUAL_ABOVE, null, seite = 1).ergebnis)
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, Bewertungsmodelle.ratingFor(10.0))
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.ratingFor(9.9))
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.ratingFor(-75.0))
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, Bewertungsmodelle.ratingFor(-75.1))
        // even the best scale never calls a price above the model value undervalued
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.ratingDerivation(-0.1, 100).ergebnis)
        // the constant fits the bundled look back
        val f = listOf("src/main/assets/", "../app/src/main/assets/").map { java.io.File(it + ValuationBacktestStats.FILE) }.first { it.isFile }
        assertEquals(Bewertungsmodelle.USUAL_ABOVE, (1.0 / ValuationBacktestStats.read(f.readText())!!.level!! - 1.0) * 100.0, 3.0)
        // Apple: price 350.66 against value 318.63 (margin -10 %) is no longer overvalued
        val m = Bewertungsmodelle.safetyMarginPerModel(318.63, 350.66)!!
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, Bewertungsmodelle.classificationPerModel(Bewertungsmodelle.Modell.DCF, 318.63, 350.66))
        assertTrue(m < 0 && m > Bewertungsmodelle.VERKAUFEN_UNTER)
    }

    @Test fun a_classificationFollowsTheRating() {
        fun resultFor(m: Bewertungsmodelle.Modell, w: Double) = Bewertungsmodelle.Ergebnis(m, w, emptyList(), true, null)
        // median 24.6, price 9 % below: base threshold 10 gives Hold (fair), scale +100 lowers to 0 and gives Buy
        val l = listOf(
            resultFor(Bewertungsmodelle.Modell.DCF, 24.0), resultFor(Bewertungsmodelle.Modell.GRAHAM_ZAHL, 24.4), resultFor(Bewertungsmodelle.Modell.EPV, 24.8),
            resultFor(Bewertungsmodelle.Modell.KGV_HISTORIE, 25.0),
        )
        val kurs = 24.6 * 0.91
        val ohne = Bewertungsmodelle.overallOf(l, kurs, null)!!
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, ohne.einstufung)
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, ohne.einordnung)
        val mit = Bewertungsmodelle.overallOf(l, kurs, 100)!!
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, mit.einstufung)
        assertEquals(Bewertungsmodelle.Einordnung.UNTERBEWERTET, mit.einordnung)
    }

    @Test fun a_earningsValueWithHighDebtStatesOwnReason() {
        val j = (2021..2023).map { Qualitaet.Jahr("$it-12-31", umsatz = 1000.0, ebit = 100.0, steuersatz = 0.2) }
        val e = Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 20.0, verlust = false, jahre = j, aktien = 100.0, kasse = 0.0,
            schulden = 1_000_000.0, ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0,
            dividendenrendite5J = 0.0, beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null,
        )
        val r = Bewertungsmodelle.earningsPowerValue(e)
        assertFalse(r.anwendbar)
        assertEquals(Bewertungsmodelle.Grund.EPV_NICHT_POSITIV, r.grund)
    }

    @Test fun a_averageAfterLossYearIsNoEarningsPeak() {
        fun averageFor(verlustjahr: Boolean, stetig: Boolean = false) =
            GewinnSchnitt.Ergebnis(40.0, 5.0, 5, 2025, 20.0, 300.0, GewinnSchnitt.Lage.UEBER, stetig, verlustjahr)
        // earnings far above the average because a loss year depresses the average: the valuation stays with the P/E of the last twelve months
        assertNull(GewinnSchnitt.peakEarningsPe(averageFor(verlustjahr = true), zyklisch = false))
        assertEquals(40.0, GewinnSchnitt.peakEarningsPe(averageFor(verlustjahr = false), zyklisch = false)!!, 0.0)
        // cyclicals keep the average over the cycle
        assertEquals(40.0, GewinnSchnitt.peakEarningsPe(averageFor(verlustjahr = true), zyklisch = true)!!, 0.0)
        // berechne detects the loss year in the series
        val j = testSeries(500.0, 520.0, -1500.0, 540.0, 800.0).map { it.copy(aktien = 100.0) }
        val e = GewinnSchnitt.computeFrom(j, emptyList(), 100.0, 30.0)
        assertTrue(e!!.verlustjahr)
    }

    @Test fun a_singleInsiderIsNoClearPicture() {
        assertEquals(InsiderTrend.Stufe.EHER_VERKAUFEND, SignalUeberblick.insiderLevel(InsiderTrend.Stufe.KLAR_VERKAUFEND, 1))
        assertEquals(InsiderTrend.Stufe.EHER_KAUFEND, SignalUeberblick.insiderLevel(InsiderTrend.Stufe.KLAR_KAUFEND, 1))
        assertEquals(InsiderTrend.Stufe.KLAR_VERKAUFEND, SignalUeberblick.insiderLevel(InsiderTrend.Stufe.KLAR_VERKAUFEND, 2))
        assertEquals(InsiderTrend.Stufe.GEMISCHT, SignalUeberblick.insiderLevel(InsiderTrend.Stufe.GEMISCHT, 1))
    }

    @Test fun a_textsCompleteWithoutDashes() {
        val de = Runde7bTexte.keyOf(true).filter { it.startsWith("a.") }.toSet()
        val en = Runde7bTexte.keyOf(false).filter { it.startsWith("a.") }.toSet()
        assertEquals(de, en)
        assertTrue(de.isNotEmpty())
        for (deutsch in listOf(true, false)) for (k in de) {
            val t = Runde7bTexte.text(deutsch, k, "x", "y", "z")
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('{'))
            assertFalse(k, t.contains('—') || t.contains('–') || t.contains(" - "))
        }
        assertEquals("Verlust 23 % kleiner", Runde7bTexte.text(true, "a.verlust.kleiner", "23 %"))
        assertEquals("Loss 23 % smaller", Runde7bTexte.text(false, "a.verlust.kleiner", "23 %"))
    }

    // @@A-TESTS
    // B: news tags, dates and links, header price of the advanced chart

    @Test fun b_newsNamePerTopicEverywhere() {
        for (th in NewsThemen.Thema.entries) for (de in listOf(true, false)) {
            assertEquals(NewsThemenTexte.markOf(de, th), NewsThemenTexte.name(de, th))
        }
        assertEquals(NewsThemenTexte.markOf(true, NewsThemen.Thema.CHIPS_KI), NewsThemenTexte.companyBundle(true))
        assertEquals(NewsThemenTexte.markOf(false, NewsThemen.Thema.CHIPS_KI), NewsThemenTexte.companyBundle(false))
    }

    @Test fun b_newsChipsAndAiMatchesAiChipNews() {
        assertTrue(NewsThemen.topicsOf("Trump's New A.I. Chip Rules Rattle Southeast Asia").contains(NewsThemen.Thema.CHIPS_KI))
        assertTrue(NewsThemen.topicsOf("Applied Optoelectronics verliert 8 % nach Kursziel-Senkung").contains(NewsThemen.Thema.CHIPS_KI))
        assertEquals(listOf(NewsThemen.Thema.CHIPS_KI), NewsThemen.topicsOf("OpenAI launches new language model"))
    }

    @Test fun b_newsCompanyNameAloneIsNoAiNews() {
        assertEquals(listOf(NewsThemen.Thema.FINANZIERUNG), NewsThemen.topicsOf("Anthropic files for IPO at 300 billion valuation"))
        assertEquals(
            listOf(NewsThemen.Thema.FINANZIERUNG, NewsThemen.Thema.KRYPTO),
            NewsThemen.topicsOf("Binance Wallet Sets Eight-Hour Anthropic IPO Token Window"),
        )
        // even with an AI word in the teaser, chips and AI yields to the topic of the title
        assertEquals(
            listOf(NewsThemen.Thema.FINANZIERUNG),
            NewsThemen.topicsOf("Anthropic files for IPO", "The AI startup plans to list next year."),
        )
    }

    @Test fun b_eventLinkHttpBecomesHttpsAndOldIrHostIsDropped() {
        assertEquals("https://example.com/ir", EreignisLink.addressFrom("http://example.com/ir"))
        val l = EreignisLink.links("http://phx.corporate-ir.net/phoenix.zhtml?c=116466&p=irol-IRHome", "https://www.nvidia.com", "1045810")
        assertEquals(listOf(EreignisLink.Art.FIRMA, EreignisLink.Art.SEC), l.map { it.art })
        assertEquals("https://investor.example.com/ir", EreignisLink.links("http://investor.example.com/ir", null, null)[0].adresse)
        assertTrue(EreignisLink.links("http://phx.corporate-ir.net/x", null, null).isEmpty())
    }

    @Test fun b_pastDateWithResultsIsNoLongerUpcoming() {
        val tag = 20_400L
        val d = 86_400_000L
        val jetzt = tag * d + 6 * 3_600_000L
        val gestern = (tag - 1) * d + 22 * 3_600_000L
        // quarter ended 17 days before the date: figures are available
        assertFalse(Zahlentermine.isUpcoming(gestern, jetzt, tag - 1, emptyList(), listOf(tag - 1 - 17)))
        // previous quarter ended 109 days before: figures of the date are still missing
        assertTrue(Zahlentermine.isUpcoming(gestern, jetzt, tag - 1, emptyList(), listOf(tag - 1 - 109)))
        // reported day of publication
        assertFalse(Zahlentermine.isUpcoming(gestern, jetzt, tag - 1, listOf(tag - 1), emptyList()))
        // a date in the future stays upcoming
        assertTrue(Zahlentermine.isUpcoming(jetzt + 3_600_000L, jetzt, tag, listOf(tag), listOf(tag - 17)))
        // more than one day past: as before no longer upcoming
        assertFalse(Zahlentermine.isUpcoming(jetzt - 2 * d, jetzt, tag - 2, emptyList(), emptyList()))
    }

    @Test fun b_twoQuartersOnSameDayAreOneDate() {
        // June and September quarter, only the October date known: the date belongs to the September quarter
        assertEquals(setOf(20_000L), Zahlentermine.displacedQuarters(listOf(20_000L, 20_092L), listOf(20_113L)))
        // different days: nothing is dropped
        assertTrue(Zahlentermine.displacedQuarters(listOf(20_000L, 20_092L), listOf(20_030L, 20_113L)).isEmpty())
    }

    @Test fun b_chartHeaderPriceIsSecurityPagePrice() {
        val q = Quote(symbol = "X", price = 162.87, marketTime = 2_000L)
        val w = KopfKurs.chooseValue(q, 1_000L, 155.39)
        assertEquals(162.87, w!!.preis, 1e-9)
        assertEquals(2_000L, w.zeit)
        // older than the last candle, without price, wrong price: the candle applies
        assertNull(KopfKurs.chooseValue(q.copy(marketTime = 500L), 1_000L, 155.39))
        assertNull(KopfKurs.chooseValue(q.copy(price = 0.0), 1_000L, 155.39))
        assertNull(KopfKurs.chooseValue(q.copy(price = 300.0), 1_000L, 155.39))
        assertNull(KopfKurs.chooseValue(null, 1_000L, 155.39))
    }

    @Test fun b_drawingInComparisonConvertsPercentBackToPrice() {
        assertEquals(91.4, ChartVergleich.priceFromPercent(-8.6, 100.0), 1e-9)
        assertEquals(5.0, ChartVergleich.priceFromPercent(5.0, 0.0), 1e-9)
        val z = listOf(Zeichnung(ChartZeichnungen.WAAGERECHT, 1L, 91.4))
        assertEquals(-8.6, ChartVergleich.drawingsToPercent(z, 100.0)[0].p1, 1e-9)
    }

    // @@B-TESTS
    // C: copy trading (investors, politics, replicating, strategies)

    private fun testHolding(name: String, kuerzel: String?, wert: Double, art: String = "aktie") =
        Investoren.Position(name, kuerzel, name, wert, wert / 10, art)

    private fun testInvestor(summe: Double, positionen: List<Investoren.Position>, eingereicht: String = "2026-08-14") = Investoren.Investor(
        "x", "X", "X", "0000000001", "", "",
        listOf(Investoren.Quartal("2026-06-30", eingereicht, summe, positionen)),
    )

    @Test fun c_fundNamesFrom13fBecomeReadable() {
        assertEquals("iShares Trust", CopyRouten.name(null, "ISHARES TR"))
        assertEquals("Global Payments INC", CopyRouten.name(null, "GLOBAL PMTS INC"))
        assertEquals("United Therapeutics Corp", CopyRouten.name(null, "UNITED THERAPEUTICS CORP DEL"))
        assertEquals("Mueller Industries INC", CopyRouten.name(null, "MUELLER INDUSTRIES INC"))
    }

    @Test fun c_optionsOutsideTotalHaveNoShare() {
        // total value 100 = only the stocks; put with nominal value 900 would otherwise be at 900 %
        val inv = testInvestor(100.0, listOf(testHolding("PUT", "PLTR", 900.0, "put"), testHolding("A", "AAA", 60.0), testHolding("B", "BBB", 40.0)))
        val z = Investoren.linesFor(inv) { _, _, _ -> 1.0 }
        assertEquals(1.0, z.sumOf { it.anteil }, 1e-9)
        val put = z.first { it.position.art == "put" }
        assertTrue(put.nennwert)
        assertEquals(0.0, put.anteil, 0.0)
        assertFalse(z.first { it.position.name == "A" }.nennwert)
        // if the option is in the total value (sum of all positions), it keeps its share
        val drin = Investoren.linesFor(testInvestor(1000.0, listOf(testHolding("PUT", "PLTR", 100.0, "put"), testHolding("A", "AAA", 900.0)))) { _, _, _ -> 1.0 }
        assertFalse(drin.any { it.nennwert })
        assertEquals(0.1, drin.first { it.position.art == "put" }.anteil, 1e-9)
    }

    @Test fun c_nonTradablePositionsAreNamed() {
        val inv = testInvestor(100.0, listOf(testHolding("FONDS", null, 25.0), testHolding("A", "AAA", 40.0), testHolding("B", "BBB", 30.0), testHolding("C", "CCC", 5.0)))
        // with two stocks the fund (25) stands behind the two largest (40, 30): nothing is missing
        assertTrue(Investoren.untradablePositions(inv, 2).isEmpty())
        // with three or more stocks it would be included, but is not tradable
        val f = Investoren.untradablePositions(inv, 3)
        assertEquals(listOf("FONDS"), f.map { it.first.name })
        assertEquals(0.25, f.first().second, 1e-9)
        // weights stay distributed over the tradable stocks
        assertEquals(listOf("AAA", "BBB", "CCC"), Investoren.weightsOf(inv, 3).map { it.first })
        assertEquals(1.0, Investoren.weightsOf(inv, 3).sumOf { it.second }, 1e-9)
    }

    @Test fun c_cappingAndStaleFilingAreRecognizable() {
        fun q(n: Int) = Investoren.Quartal("2026-09-30", "2026-11-16", 1.0, List(n) { testHolding("P$it", "K$it", 1.0) })
        assertTrue(Investoren.isTruncated(q(Investoren.KAPPUNG)))
        assertFalse(Investoren.isTruncated(q(Investoren.KAPPUNG - 1)))
        val heute = java.time.LocalDate.of(2026, 11, 18).toEpochDay() * 86_400_000L
        assertEquals("2025-11-03", Investoren.outdatedSince(testInvestor(1.0, emptyList(), "2025-11-03"), heute))
        assertNull(Investoren.outdatedSince(testInvestor(1.0, emptyList(), "2026-08-14"), heute))
    }

    @Test fun c_filingGapIsDifferenceOfShownNumbers() {
        val a = Portfolioverlauf.MeldeAbstand(0L, 0.6474, 0.6106, 3.68)
        // 64.7 minus 61.1
        assertEquals(3.6, Portfolioverlauf.shownGap(a), 1e-9)
    }

    @Test fun c_investorInitialsAreDistinct() {
        val namen = listOf(
            "GAMCO (Mario Gabelli)", "Gotham (Joel Greenblatt)", "GMO (Jeremy Grantham)", "Glenn Greenberg", "Carl Icahn", "Citadel (Ken Griffin)",
        )
        val k = Initialen.makeUnique(namen)
        assertEquals(listOf("GA", "GO", "GM", "GG", "CAI", "CIT"), namen.map { k.getValue(it) })
        assertEquals(namen.size, k.values.toSet().size)
    }

    @Test fun c_textsExistInBothLanguages() {
        val de = Runde7bTexte.keyOf(true).filter { it.startsWith("c.") }.toSet()
        assertEquals(de, Runde7bTexte.keyOf(false).filter { it.startsWith("c.") }.toSet())
        assertTrue(de.isNotEmpty())
        assertEquals("2 holdings are missing, not tradable: X", Runde7bTexte.text(false, "c.fehltN", "2", "X"))
    }

    // @@C-TESTS
    // D: portfolio, trading, stock finder, portfolio check

    @Test fun d_partialFinderOutageIsNotTotal() {
        // market switch: most stocks have fresh metrics, some never answer
        assertFalse(FinderStand.isOutage(3, 0, 517))
        // nothing fresh and nothing received: outage
        assertTrue(FinderStand.isOutage(520, 0, 0))
        assertFalse(FinderStand.isOutage(520, 1, 0))
        assertFalse(FinderStand.isOutage(0, 0, 0))
    }

    @Test fun d_portfolioCheckHeaderNamesAllLights() {
        val b = listOf(
            DepotCheck.Befund(DepotCheck.Regel.GROESSTE, DepotCheck.Stufe.KRITISCH),
            DepotCheck.Befund(DepotCheck.Regel.LAND, DepotCheck.Stufe.KRITISCH),
            DepotCheck.Befund(DepotCheck.Regel.BRANCHE, DepotCheck.Stufe.ACHTUNG),
            DepotCheck.Befund(DepotCheck.Regel.HEBEL, DepotCheck.Stufe.GUT),
            DepotCheck.Befund(DepotCheck.Regel.SPARPLAN, DepotCheck.Stufe.HINWEIS),
        )
        val z = DepotCheck.tallyOf(b)
        assertEquals(1, z.gut)
        assertEquals(4, z.bewertet)
        assertEquals(2, z.kritisch)
        assertEquals(1, z.achtung)
        assertEquals(1, z.hinweise)
        assertEquals(z.bewertet, z.gut + z.achtung + z.kritisch)
        assertEquals(b.size, z.bewertet + z.hinweise)
    }

    @Test fun d_currencyPairCountsAsForeignCurrency() {
        // home USD: the pair EUR/USD counts as euro, so foreign; home EUR: as dollar, so foreign
        assertEquals("EUR", DepotStreuung.itemCurrency("EURUSD=X", "USD", "USD"))
        assertEquals("USD", DepotStreuung.itemCurrency("EURUSD=X", "USD", "EUR"))
        assertEquals("USD", DepotStreuung.itemCurrency("EURUSD=X", "EUR", "CHF"))
        assertEquals("EUR", DepotStreuung.itemCurrency("EUNL.DE", "EUR", "USD"))
        val werte = listOf(
            DepotCheck.Wert("Paar", 35.0, DepotCheck.Art.SONST, "USD", null, 0.0, symbol = "EURUSD=X"),
            DepotCheck.Wert("Aktie", 65.0, DepotCheck.Art.AKTIE, "USD", null, 0.0, symbol = "AAPL"),
        )
        assertEquals(0.35, DepotCheck.foreignCurrencyShare(werte, "USD"), 1e-9)
        assertEquals(1.0, DepotCheck.foreignCurrencyShare(werte, "EUR"), 1e-9)
    }

    // @@D-TESTS

    // E: ETF heatmap, reference price before the open, options, page swipe

    private val katalog = listOf(
        app.tryfolio.market.Catalog.Stock("AMZN", "Amazon", "US"), app.tryfolio.market.Catalog.Stock("GOOGL", "Alphabet (A)", "US"),
        app.tryfolio.market.Catalog.Stock("GOOG", "Alphabet (C)", "US"), app.tryfolio.market.Catalog.Stock("LLY", "Eli Lilly", "US"),
        app.tryfolio.market.Catalog.Stock("XOM", "ExxonMobil", "US"), app.tryfolio.market.Catalog.Stock("BRK-B", "Berkshire Hathaway (B)", "US"),
        app.tryfolio.market.Catalog.Stock("AAPL", "Apple", "US"), app.tryfolio.market.Catalog.Stock("AAA", "Alpha Corp", "US"),
        app.tryfolio.market.Catalog.Stock("AAB", "Alpha Corp.", "US"),
    )

    @Test fun e_filingNamesMatchCatalogOffline() {
        val m = app.tryfolio.mapNamesToSymbols(
            listOf(
                "AMAZON.COM INC", "ALPHABET INC-CL A", "ALPHABET INC-CL C", "ELI LILLY & CO", "EXXON MOBIL CORP", "BERKSHIRE HATHAWAY INC-CL B",
                "APPLE INC", "Alpha Corp", "Unbekannt Firma",
            ),
            katalog,
        )
        assertEquals("AMZN", m["AMAZON.COM INC"])
        assertEquals("GOOGL", m["ALPHABET INC-CL A"])
        assertEquals("GOOG", m["ALPHABET INC-CL C"])
        assertEquals("LLY", m["ELI LILLY & CO"])
        assertEquals("XOM", m["EXXON MOBIL CORP"])
        assertEquals("BRK-B", m["BERKSHIRE HATHAWAY INC-CL B"])
        assertEquals("AAPL", m["APPLE INC"])
        // two identical catalog names without share class stay ambiguous, unknown stays without ticker
        assertNull(m["Alpha Corp"])
        assertNull(m["Unbekannt Firma"])
    }

    @Test fun e_shareClassInNameAndCatalog() {
        assertEquals("A", app.tryfolio.shareClassInName("ALPHABET INC-CL A"))
        assertEquals("C", app.tryfolio.shareClassInName("Alphabet Inc Class C"))
        assertNull(app.tryfolio.shareClassInName("Amazon.com Inc"))
        assertEquals("B", app.tryfolio.shareClassInCatalog("Berkshire Hathaway (B)"))
        assertNull(app.tryfolio.shareClassInCatalog("Amazon"))
    }

    @Test fun e_matchingStaysFastWithLargeCatalog() {
        // 500 names against 1,400 catalog stocks: previously about 700,000 name pairs with several cleanups each
        val gross = (1..1400).map { app.tryfolio.market.Catalog.Stock("S$it", "Firma$it Holding", "US") } + katalog
        val namen = (1..500).map { "FIRMA$it HOLDING INC" } + "AMAZON.COM INC"
        val start = System.nanoTime()
        val m = app.tryfolio.mapNamesToSymbols(namen, gross)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertEquals("AMZN", m["AMAZON.COM INC"])
        assertEquals("S7", m["FIRMA7 HOLDING INC"])
        assertTrue("zu langsam: $ms ms", ms < 20_000)
    }

    @Test fun e_lastSessionCountsWithoutPreMarketPrice() {
        val versatz = 3_600_000L
        val letzter = 1_000_000_000_000L
        val nachts = letzter + 30 * 3_600_000L
        // Xetra at night: state PREPRE, no pre-market price: the reference is the close before, not the last price (otherwise 0.00 %)
        assertEquals(129.975, Runde7Logik.changeReferencePrice(true, 127.08, 129.975, letzter, versatz, nachts, vorKurs = false), 1e-9)
        assertTrue(Runde7Logik.useLastSessionAsReference(true, false, 129.975, letzter, versatz, nachts))
        // with pre-market price the last close stays the reference, without pre-trading likewise the close before
        assertEquals(127.08, Runde7Logik.changeReferencePrice(true, 127.08, 129.975, letzter, versatz, nachts, vorKurs = true), 1e-9)
        assertFalse(Runde7Logik.useLastSessionAsReference(true, true, 129.975, letzter, versatz, nachts))
        assertFalse(Runde7Logik.useLastSessionAsReference(false, false, 129.975, letzter, versatz, nachts))
        // the change of the last session is not a movement of today (number next to a news item)
        val q = app.tryfolio.data.Quote("EUNL.DE", price = 139.69, prevClose = 138.2, regularPrice = 139.69, marketState = "PREPRE", marketTime = nachts - 3_600_000L, letzteSitzung = true)
        assertNull(q.todayPct(nachts))
        assertEquals(139.69 / 138.2 * 100 - 100, q.changePct, 1e-9)
    }

    @Test fun e_expiryDaysByCalendar() {
        val tag = 86_400L
        val nachts = 20_410 * tag + 3 * 3_600L
        assertEquals(0, Optionsrechner.calendarDaysUntil(20_410 * tag, nachts))
        assertEquals(2, Optionsrechner.calendarDaysUntil(20_412 * tag, nachts))
        assertEquals(7, Optionsrechner.calendarDaysUntil(20_417 * tag, nachts))
        assertEquals(0, Optionsrechner.calendarDaysUntil(20_400 * tag, nachts))
        assertEquals(1, Optionsrechner.daysOf(20_412 * tag, nachts))
    }

    @Test fun e_remainderTileAndOtherSheetNameRank() {
        assertEquals("203 Positionen ab Rang 301, zusammen 5,72 %", Runde7bTexte.text(true, "hm.sonstigeAb", "203", "301", "5,72 %"))
        assertEquals("473 holdings from rank 31, together 18,76%", Runde7bTexte.text(false, "hm.sonstigeAb", "473", "31", "18,76%"))
    }

    @Test fun textsMatchBothLanguagesWithoutAnyDash() {
        assertEquals(Runde7bTexte.keyOf(true), Runde7bTexte.keyOf(false))
        assertTrue(Runde7bTexte.keyOf(true).isNotEmpty())
        for (k in Runde7bTexte.keyOf(true)) for (d in listOf(true, false)) {
            val text = Runde7bTexte.text(d, k, "1", "2", "3")
            assertTrue("$k ($d) leer", text.isNotBlank())
            assertFalse("$k ($d) mit Gedankenstrich", text.contains('—') || text.contains('–') || text.contains(" - "))
            assertFalse("$k ($d) mit Platzhalter", text.contains("{0}") || text.contains("{1}") || text.contains("{2}"))
        }
    }
}
