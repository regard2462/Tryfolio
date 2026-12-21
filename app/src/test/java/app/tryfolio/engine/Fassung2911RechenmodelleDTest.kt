package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Bewertungsmodelle.Grund
import app.tryfolio.engine.Bewertungsmodelle.Modell
import app.tryfolio.ui.bullBearPointText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// [29.11. RM-11, RM-12, RM-16, RM-18 (ROA), RM-19, RM-20, RM-23, RM-24, RM-26] All expected values are re-calculated by hand.
class Fassung2911RechenmodelleDTest {

    // ------------------------------------------------------------ RM-11
    private fun resultFor(m: Modell, w: Double) = Bewertungsmodelle.Ergebnis(m, w, emptyList(), true, null)
    private fun aus(m: Modell, g: Grund) = Bewertungsmodelle.Ergebnis(m, null, emptyList(), false, g)

    private fun bankResults(mitResidual: Boolean) = listOf(
        // [0.90, third round] four counting models even without residual income (minimum number for a verdict)
        resultFor(Modell.GORDON, 100.0), resultFor(Modell.LYNCH, 100.0), resultFor(Modell.KGV_HISTORIE, 100.0), resultFor(Modell.KUV_HISTORIE, 100.0),
        if (mitResidual) resultFor(Modell.RESIDUAL, 100.0) else aus(Modell.RESIDUAL, Grund.KEIN_BUCHWERT),
        aus(Modell.DCF, Grund.BANK), aus(Modell.GRAHAM_ZAHL, Grund.BANK),
    )

    @Test fun noUndervaluedForBankWithoutBookValueModel() {
        // Price 60 against median 100: margin of safety 40 %, above the threshold of 25 %
        val ohne = Bewertungsmodelle.overallOf(bankResults(false), 60.0)!!
        assertEquals(40.0, ohne.sicherheitsmarge!!, 1e-9)
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, ohne.herleitung!!.basis)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, ohne.einstufung)
        assertEquals(Bewertungsmodelle.Einordnung.FAIR, ohne.einordnung)
        assertTrue(ohne.herleitung!!.bankFalle)
        // With residual income (balance-sheet based) it stays Unterbewertet (undervalued)
        val mit = Bewertungsmodelle.overallOf(bankResults(true), 60.0)!!
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, mit.einstufung)
        assertFalse(mit.herleitung!!.bankFalle)
        // Residual income below the price (50 against 60): the balance sheet contradicts, no Unterbewertet
        val schwach = bankResults(true).map { if (it.modell == Modell.RESIDUAL) resultFor(Modell.RESIDUAL, 50.0) else it }
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, Bewertungsmodelle.overallOf(schwach, 60.0)!!.einstufung)
        // Without bank (no reason BANK) as before
        val industrie = Bewertungsmodelle.overallOf(bankResults(false).filter { it.grund != Grund.BANK }, 60.0)!!
        assertEquals(Bewertungsmodelle.Einstufung.KAUFEN, industrie.einstufung)
        // Expensive stays expensive: price 140 against median 100 (margin minus 40 percent) stays Ueberbewertet (overvalued)
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, Bewertungsmodelle.overallOf(bankResults(false), 140.0)!!.einstufung)
        // The sentence of the derivation is there in both languages
        for (de in listOf(true, false)) {
            val z = app.tryfolio.i18n.BewertungsmodelleTexte.ratingDerivation(de, ohne, "100", "60", null, { "$it" }, { "$it" }, { "$it" })
            assertTrue(z.any { it.contains(if (de) "Buchwert-Basis" else "book-value") })
        }
    }

    // ------------------------------------------------------------ RM-12
    private fun yearFor(ende: String, umsatz: Double? = null, ebit: Double? = null, schulden: Double? = null, kasse: Double? = null) = Qualitaet.Jahr(
        ende = ende, aktien = 100.0, umsatz = umsatz, ebit = ebit, gesamtschulden = schulden, kasse = kasse,
    )

    private fun candleAt(tag: String, close: Double) = Candle(LocalDate.parse(tag).toEpochDay() * 86_400_000L, close, close, close, close)

    private val kurse = listOf(candleAt("2021-12-31", 40.0), candleAt("2022-12-31", 75.0), candleAt("2023-12-31", 90.0))

    private fun inputFor(
        j: List<Qualitaet.Jahr>, kasse: Double? = null, schulden: Double? = null, umsatzTtm: Double? = null, ebitTtm: Double? = null,
    ) = Bewertungsmodelle.Eingabe(
        gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = 100.0, kgv = 20.0, verlust = false, jahre = j, aktien = 100.0, kasse = kasse,
        schulden = schulden, ekRendite = null, buchwertJeAktie = null, dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0,
        beta = null, risikofrei = 2.0, anleihezins = 3.0, lynch = null, kursHistorie = kurse, umsatzTtm = umsatzTtm, ebitTtm = ebitTtm,
    )

    @Test fun evEbitAndPsWithTrailingTwelveMonths() {
        val ev = (2021..2023).map { yearFor("$it-12-31", ebit = 500.0, schulden = 200.0, kasse = 100.0) }
        // Median of the years: (market value + 200 - 100) / 500 = 8.2, 15.2, 18.2 gives 15.2. Without data the last statement: 75
        assertEquals(75.0, Bewertungsmodelle.historicalEvEbit(inputFor(ev)).wertJeAktie!!, 1e-9)
        // EBIT 600, cash 300, debt 100 today: (15.2 * 600 - 100 + 300) / 100 = 93.2
        assertEquals(93.2, Bewertungsmodelle.historicalEvEbit(inputFor(ev, kasse = 300.0, schulden = 100.0, ebitTtm = 600.0)).wertJeAktie!!, 1e-9)
        // Only EBIT of the last twelve months, balance sheet from the statement: (15.2 * 600 - 200 + 100) / 100 = 90.2
        assertEquals(90.2, Bewertungsmodelle.historicalEvEbit(inputFor(ev, ebitTtm = 600.0)).wertJeAktie!!, 1e-9)
        // Only today's balance sheet: (15.2 * 500 - 100 + 300) / 100 = 78.0
        assertEquals(78.0, Bewertungsmodelle.historicalEvEbit(inputFor(ev, kasse = 300.0, schulden = 100.0)).wertJeAktie!!, 1e-9)
        // Loss in the last twelve months
        assertEquals(Grund.VERLUST, Bewertungsmodelle.historicalEvEbit(inputFor(ev, ebitTtm = -10.0)).grund)
        // P/S: median 7.5 times revenue / 100 shares: statement 1000 gives 75, last twelve months 1200 give 90
        val kuv = (2021..2023).map { yearFor("$it-12-31", umsatz = 1000.0) }
        assertEquals(75.0, Bewertungsmodelle.historicalPs(inputFor(kuv)).wertJeAktie!!, 1e-9)
        assertEquals(90.0, Bewertungsmodelle.historicalPs(inputFor(kuv, umsatzTtm = 1200.0)).wertJeAktie!!, 1e-9)
    }

    // ------------------------------------------------------------ RM-16 and RM-18
    private fun metricsFor(f: BullBear.Fakten) = BullBear.evaluate(f, emptyList(), 0L).mapNotNull { it.kennzahl }
    private fun pointOf(f: BullBear.Fakten, k: BullBear.Kennzahl) = BullBear.evaluate(f, emptyList(), 0L).firstOrNull { it.kennzahl == k }

    @Test fun shareholderYieldWithBuybacks() {
        val basis = BullBear.Fakten(kurs = 100.0, marktwert = 1000.0, dividendenRendite = 0.01, ausschuettung = 0.2, rueckkaufRendite = 0.03, freierCashflow = 80.0, gewinnMarge = 0.1)
        // 1 % dividend plus 3 % buybacks = 4 % (40 with market value 1000), cash flow 80 covers it
        val p = pointOf(basis, BullBear.Kennzahl.DIVIDENDE_SOLIDE)!!
        assertEquals(listOf(1.0, 20.0, 3.0), p.werte.map { Math.round(it * 1e9) / 1e9 })
        // Cash flow 30 does not cover 40
        assertNull(pointOf(basis.copy(freierCashflow = 30.0), BullBear.Kennzahl.DIVIDENDE_SOLIDE))
        // Without buybacks 1 % dividend does not count
        assertNull(pointOf(basis.copy(rueckkaufRendite = 0.0), BullBear.Kennzahl.DIVIDENDE_SOLIDE))
        // Together under 3 %: no item
        assertNull(pointOf(basis.copy(rueckkaufRendite = 0.015), BullBear.Kennzahl.DIVIDENDE_SOLIDE))
        // Dividend carries the item, cash flow does not cover the buybacks: the buyback share is not in the sentence
        val ungedeckt = pointOf(BullBear.Fakten(dividendenRendite = 0.035, ausschuettung = 0.5, rueckkaufRendite = 0.01, marktwert = 1000.0, freierCashflow = 30.0), BullBear.Kennzahl.DIVIDENDE_SOLIDE)!!
        assertEquals(0.0, ungedeckt.werte[2], 1e-12)
        assertTrue(bullBearPointText(ungedeckt, "USD", app.tryfolio.i18n.De) { "$it" }.startsWith("Dividendenrendite"))
        // The dividend alone stays as before: 3.5 % with payout 50 %
        val allein = pointOf(BullBear.Fakten(dividendenRendite = 0.035, ausschuettung = 0.5), BullBear.Kennzahl.DIVIDENDE_SOLIDE)!!
        assertEquals(0.0, allein.werte[2], 1e-12)
        // Uncovered dividend (ratio 90 %) blocks the buybacks too
        assertNull(pointOf(basis.copy(ausschuettung = 0.9), BullBear.Kennzahl.DIVIDENDE_SOLIDE))
        // Texts in both languages
        val de = bullBearPointText(p, "USD", app.tryfolio.i18n.De) { "$it" }
        val en = bullBearPointText(p, "USD", app.tryfolio.i18n.En) { "$it" }
        assertTrue(de, de.startsWith("Aktionärsrendite") && de.contains("Rückkäufe"))
        assertTrue(en, en.startsWith("Shareholder yield") && en.contains("buybacks"))
        val ohneRk = bullBearPointText(allein, "USD", app.tryfolio.i18n.De) { "$it" }
        assertTrue(ohneRk, ohneRk.startsWith("Dividendenrendite"))
    }

    @Test fun highReturnOnEquityWithReturnOnAssets() {
        // Debt 800 with market value 1000 and cash 0: above the limit 0.5 (high debt)
        val hebel = BullBear.Fakten(eigenkapitalRendite = 0.25, gewinnMarge = 0.1, schulden = 800.0, marktwert = 1000.0)
        assertFalse(BullBear.Kennzahl.RENDITE_HOCH in metricsFor(hebel))
        assertFalse(BullBear.Kennzahl.RENDITE_HOCH in metricsFor(hebel.copy(roa = 0.05)))
        assertTrue(BullBear.Kennzahl.RENDITE_HOCH in metricsFor(hebel.copy(roa = 0.08)))
        assertTrue(BullBear.Kennzahl.RENDITE_HOCH in metricsFor(hebel.copy(roa = 0.07)))
        // Without high debt as before
        assertTrue(BullBear.Kennzahl.RENDITE_HOCH in metricsFor(hebel.copy(schulden = 100.0)))
    }

    // ------------------------------------------------------------ RM-19
    @Test fun finderBalanceWithBalanceSheetSignalsAndNote() {
        val d = Aktienfinder.Daten(symbol = "X", name = "X", kgv = 20.0, mitDetails = true, fScore = 2.0, zone = Qualitaet.Zone.GEFAEHRDET)
        val w = BullBear.scaleFromFinderData(d, 0L)!!
        val k = w.punkte.mapNotNull { it.kennzahl }
        assertTrue(BullBear.Kennzahl.PIOTROSKI_SCHWACH in k)
        assertTrue(BullBear.Kennzahl.BILANZ_GEFAEHRDET in k)
        assertTrue(w.eingeschraenkt)
        // Piotroski 2 (1.0) and Altman (1.5) count as balance sheet cluster at most 2.5: scale minus 100
        assertEquals(-100, w.wert)
        // Good balance sheet: neither of the two items
        val gut = BullBear.scaleFromFinderData(d.copy(fScore = 8.0, zone = Qualitaet.Zone.SICHER, marge = 25.0), 0L)
        assertFalse(gut?.punkte.orEmpty().any { it.kennzahl == BullBear.Kennzahl.PIOTROSKI_SCHWACH || it.kennzahl == BullBear.Kennzahl.BILANZ_GEFAEHRDET })
        // The scale of the security page is not restricted
        assertFalse(BullBear.balanceScale(listOf(BullBear.Punkt(BullBear.Seite.BULL, kennzahl = BullBear.Kennzahl.MARGE_HOCH)))!!.eingeschraenkt)
        // Buybacks and return on total assets from the finder's fields
        val feld = Aktienfinder.Daten(
            symbol = "X", name = "X", kgv = 20.0, mitDetails = true, dividende = 1.0, boersenwert = 1000.0, freierCashflow = 80.0,
            werte = mapOf(FinderVorlagen.Feld.RUECKKAUF_RENDITE to 3.0, FinderVorlagen.Feld.AUSSCHUETTUNG to 20.0),
        )
        assertTrue(BullBear.Kennzahl.DIVIDENDE_SOLIDE in BullBear.scaleFromFinderData(feld, 0L)!!.punkte.mapNotNull { it.kennzahl })
        assertFalse(BullBear.Kennzahl.DIVIDENDE_SOLIDE in BullBear.scaleFromFinderData(feld.copy(werte = feld.werte - FinderVorlagen.Feld.RUECKKAUF_RENDITE), 0L)!!.punkte.mapNotNull { it.kennzahl })
        val hebel = Aktienfinder.Daten(symbol = "X", name = "X", kgv = 20.0, mitDetails = true, eigenkapitalRendite = 25.0, marge = 10.0, schulden = 800.0, kasse = 0.0, boersenwert = 1000.0)
        assertFalse(BullBear.Kennzahl.RENDITE_HOCH in BullBear.scaleFromFinderData(hebel, 0L)!!.punkte.mapNotNull { it.kennzahl })
        assertTrue(BullBear.Kennzahl.RENDITE_HOCH in BullBear.scaleFromFinderData(hebel.copy(werte = mapOf(FinderVorlagen.Feld.ROA to 8.0)), 0L)!!.punkte.mapNotNull { it.kennzahl })
    }

    // ------------------------------------------------------------ RM-20, RM-23, RM-24
    @Test fun priceImpliedExpectationMixesMultiYearGrowth() {
        // Jump of 40 % is capped at 25, five-year value 10: mean 17.5
        assertEquals(17.5, Aktienfinder.pricedInExpectation(40.0, 10.0)!!, 1e-9)
        assertEquals(12.0, Aktienfinder.pricedInExpectation(null, 12.0)!!, 1e-9)
        assertEquals(10.0, Aktienfinder.pricedInExpectation(10.0, null)!!, 1e-9)
        assertEquals(25.0, Aktienfinder.pricedInExpectation(40.0, null)!!, 1e-9)
        assertEquals(25.0, Aktienfinder.pricedInExpectation(null, 80.0)!!, 1e-9)
        assertNull(Aktienfinder.pricedInExpectation(null, null))
        // Dip year: earnings fall 80 % this year and jump back 100 %, five-year value 5 gives (25 + 5) / 2 = 15 instead of 25
        assertEquals(15.0, Aktienfinder.pricedInExpectation(100.0, 5.0)!!, 1e-9)
    }

    @Test fun marginMedianWithLossMakers() {
        // Six companies of a sector: margin -10, -5, 0, 10, 20, 30: median with losses (0 + 10) / 2 = 5, only winners would be 20
        val margen = listOf(-10.0, -5.0, 0.0, 10.0, 20.0, 30.0)
        assertEquals(5.0, Aktienfinder.medianWithLosses(margen)!!, 1e-9)
        assertNull(Aktienfinder.medianWithLosses(margen.take(4)))
        val liste = margen.mapIndexed { i, m -> Aktienfinder.Daten(symbol = "S$i", name = "S$i", branche = "X", marge = m) }
        val e = Aktienfinder.assess(liste).first { it.symbol == "S3" }
        // Margin 10 with median 5: absolute 30 + 28 = 58, relative 50 + 12.5 = 62.5, mean 60.25
        assertEquals(60.25, e.kennzahlen[Aktienfinder.Kennzahl.MARGE]!!, 1e-9)
    }

    @Test fun marginAgainstIndustryMedian() {
        // 20 % with median 10 %: absolute 30 + 56 = 86, relative 50 + 25 = 75, mean 80.5
        assertEquals(80.5, Aktienfinder.relativeMarginPoints(20.0, 10.0), 1e-9)
        assertEquals(86.0, Aktienfinder.relativeMarginPoints(20.0, null), 1e-9)
        // 5 % with median 25 %: absolute 44, relative 0, mean 22
        assertEquals(22.0, Aktienfinder.relativeMarginPoints(5.0, 25.0), 1e-9)
        // Equal to the median: relative 50
        assertEquals((Aktienfinder.marginPoints(8.0) + 50.0) / 2.0, Aktienfinder.relativeMarginPoints(8.0, 8.0), 1e-9)
    }

    @Test fun totalScoreWithoutNeutralFill() {
        val g = Aktienfinder.Bereich.entries.associateWith { it.gewicht.toDouble() }
        // Only valuation (25) and quality (15) have data: average (25 * 80 + 15 * 60) / 40 = 72.5, coverage 40 %,
        // factor 0.5 + 0.5 * 0.4 = 0.7: 50 + 22.5 * 0.7 = 65.75 (before with fill value 50: 50 + 22.5 * 0.4 = 59)
        val teil = mapOf<Aktienfinder.Bereich, Double?>(Aktienfinder.Bereich.BEWERTUNG to 80.0, Aktienfinder.Bereich.QUALITAET to 60.0)
        assertEquals(65.75, Aktienfinder.overallOf(teil, g), 1e-9)
        // Full coverage: the weighted average unchanged
        val voll = Aktienfinder.Bereich.entries.associateWith<Aktienfinder.Bereich, Double?> { 80.0 }
        assertEquals(80.0, Aktienfinder.overallOf(voll, g), 1e-9)
        // No data: 50
        assertEquals(50.0, Aktienfinder.overallOf(emptyMap(), g), 1e-9)
        // All areas at 50 stay 50, no matter how many are missing
        assertEquals(50.0, Aktienfinder.overallOf(mapOf<Aktienfinder.Bereich, Double?>(Aktienfinder.Bereich.BEWERTUNG to 50.0), g), 1e-9)
    }

    // ------------------------------------------------------------ RM-26
    private fun sentenceOrRate(code: String, kopf: Double? = null, wachstum: Double? = null, inflation: Double? = null, schulden: Double? = null, leistung: Double? = null): Imf.Datensatz {
        val werte = HashMap<String, HashMap<String, Map<Int, Double>>>()
        fun singleOf(kennung: String, v: Double?) { if (v != null) werte.getOrPut(kennung) { HashMap() }[code] = mapOf(2026 to v) }
        singleOf(Imf.BIP_KOPF_KKP, kopf); singleOf(Imf.INFLATION, inflation); singleOf(Imf.SCHULDEN, schulden); singleOf(Imf.LEISTUNG, leistung)
        wachstum?.let { w -> werte.getOrPut(Imf.WACHSTUM) { HashMap() }[code] = (2024..2028).associateWith { w } }
        return Imf.Datensatz(0L, werte, 3)
    }

    private fun pointsOf(d: Imf.Datensatz, code: String, b: GlobusGesamt.Bereich) = GlobusGesamt.countryCategories(d, code, 2026, null).first { it.bereich == b }.punkte

    @Test fun growthScaleFollowsIncome() {
        assertEquals(7.0, GlobusGesamt.growthCeiling(null), 1e-9)
        assertEquals(7.0, GlobusGesamt.growthCeiling(4_000.0), 1e-9)
        assertEquals(7.0, GlobusGesamt.growthCeiling(1_000.0), 1e-9)
        assertEquals(4.0, GlobusGesamt.growthCeiling(40_000.0), 1e-9)
        assertEquals(4.0, GlobusGesamt.growthCeiling(120_000.0), 1e-9)
        // Middle on the logarithm: 4000 * root(10) = 12649.11 gives 5.5
        assertEquals(5.5, GlobusGesamt.growthCeiling(4_000.0 * Math.sqrt(10.0)), 1e-9)
        // 4 % growth: rich country (40,000) 100 points, poor one (4,000) (4 + 2) / (7 + 2) = 66.67
        assertEquals(100.0, pointsOf(sentenceOrRate("X", kopf = 40_000.0, wachstum = 4.0), "X", GlobusGesamt.Bereich.WACHSTUM), 1e-9)
        assertEquals(200.0 / 3.0, pointsOf(sentenceOrRate("X", kopf = 4_000.0, wachstum = 4.0), "X", GlobusGesamt.Bereich.WACHSTUM), 1e-9)
        // Without income the old scale
        assertEquals(200.0 / 3.0, pointsOf(sentenceOrRate("X", wachstum = 4.0), "X", GlobusGesamt.Bereich.WACHSTUM), 1e-9)
    }

    @Test fun reserveCurrencyWithWiderLimits() {
        // Debt 150 %, inflation 2 % (100 points): reserve (150 - 250) / (30 - 250) = 45.4545, mean 72.7273; otherwise 0, mean 50
        assertEquals((100.0 / 2.2 + 100.0) / 2.0, pointsOf(sentenceOrRate("USA", schulden = 150.0, inflation = 2.0), "USA", GlobusGesamt.Bereich.STABILITAET), 1e-9)
        assertEquals(50.0, pointsOf(sentenceOrRate("DEU", schulden = 150.0, inflation = 2.0), "DEU", GlobusGesamt.Bereich.STABILITAET), 1e-9)
        // Current account minus 10 %: reserve (-10 + 15) / 15 = 33.33, otherwise 0
        assertEquals((100.0 / 3.0 + 100.0) / 2.0, pointsOf(sentenceOrRate("JPN", leistung = -10.0, inflation = 2.0), "JPN", GlobusGesamt.Bereich.STABILITAET), 1e-9)
        assertEquals(50.0, pointsOf(sentenceOrRate("FRA", leistung = -10.0, inflation = 2.0), "FRA", GlobusGesamt.Bereich.STABILITAET), 1e-9)
        // Debt under 30 % stays at 100 in both cases
        assertEquals(100.0, pointsOf(sentenceOrRate("CHE", schulden = 20.0, inflation = 2.0), "CHE", GlobusGesamt.Bereich.STABILITAET), 1e-9)
        assertTrue("USA" in GlobusGesamt.RESERVEWAEHRUNG && "DEU" !in GlobusGesamt.RESERVEWAEHRUNG)
    }
}
