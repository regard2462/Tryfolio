package app.tryfolio.engine

import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import app.tryfolio.i18n.FinderScoreTexte
import app.tryfolio.i18n.Scores090Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Package 3 of 0.90: Gross Profitability, Altman EM, Montier C, Mohanram G, QMJ-light and the finder templates. Every calculation with
// an example re-checked by hand.
class Fassung090Scores3Test {

    @Test
    fun grossProfitabilityIsGrossProfitOverTotalAssets() {
        // 40 / 200 = 0,2
        assertEquals(0.2, Scores090.grossProfitability(Qualitaet.Jahr("2025-12-31", bruttogewinn = 40.0, bilanzsumme = 200.0))!!, 1e-12)
        assertNull(Scores090.grossProfitability(Qualitaet.Jahr("2025-12-31", bilanzsumme = 200.0)))
        assertNull(Scores090.grossProfitability(Qualitaet.Jahr("2025-12-31", bruttogewinn = 40.0, bilanzsumme = 0.0)))
        // In the profitability grade of the factor grades as percent
        val aus = Faktornoten.metricsFromYears(listOf(Qualitaet.Jahr("2025-12-31", bruttogewinn = 40.0, bilanzsumme = 200.0, umsatz = 150.0)))
        assertEquals(20.0, aus.getValue(Faktornoten.Kz.GROSS_PROFIT), 1e-9)
        assertTrue(Faktornoten.Kz.GROSS_PROFIT in Faktornoten.Baustein.RENTABILITAET.normal)
    }

    @Test
    fun altmanEmIsZDoublePrimePlusThreePointTwoFive() {
        // WC 20, RE 30, EBIT 10, total assets 100, liabilities 60:
        // 6.56*0.2 + 3.26*0.3 + 6.72*0.1 + 1.05*(40/60) = 1.312 + 0.978 + 0.672 + 0.7 = 3.662; with constant 6.912
        val j = Qualitaet.Jahr("2025-12-31", bilanzsumme = 100.0, verbindlichkeiten = 60.0, betriebskapital = 20.0, gewinnruecklagen = 30.0, ebit = 10.0, umsatz = 80.0)
        val em = Scores090.altmanEm(j)!!
        assertEquals(6.912, em.z, 1e-9)
        assertEquals(Qualitaet.Zone.SICHER, em.zone)
        assertEquals(5.85, Scores090.EM_SICHER, 1e-12)
        assertEquals(4.35, Scores090.EM_GEFAEHRDET, 1e-12)
        assertEquals(Qualitaet.Zone.SICHER, Scores090.emZone(5.86))
        assertEquals(Qualitaet.Zone.GRAU, Scores090.emZone(5.85))
        assertEquals(Qualitaet.Zone.GRAU, Scores090.emZone(4.35))
        assertEquals(Qualitaet.Zone.GEFAEHRDET, Scores090.emZone(4.34))
        // Without retained earnings no value
        assertNull(Scores090.altmanEm(j.copy(gewinnruecklagen = null)))
    }

    private fun cPreviousYear() = Qualitaet.Jahr(
        "2024-12-31", nettogewinn = 100.0, cashflow = 110.0, bilanzsumme = 1000.0, forderungen = 100.0, umsatz = 1000.0, bruttogewinn = 400.0,
        vorraete = 120.0, sonstigesUmlauf = 50.0, abschreibungen = 40.0, sachanlagenBrutto = 400.0,
    )

    private fun cCurrentYear() = Qualitaet.Jahr(
        "2025-12-31", nettogewinn = 120.0, cashflow = 110.0, bilanzsumme = 1200.0, forderungen = 140.0, umsatz = 1100.0, bruttogewinn = 440.0,
        vorraete = 150.0, sonstigesUmlauf = 66.0, abschreibungen = 36.0, sachanlagenBrutto = 400.0,
    )

    @Test
    fun montierCCountsSixSignals() {
        // 1: (NI-CFO)/TA rises from -0.01 to 0.00833. 2: DSO rises from 36.5 to 46.45. 3: DSI rises from 120/600*365 = 73 to 150/660*365 = 82.95.
        // 4: other current assets per revenue 0.05 to 0.06. 5: depreciation per gross fixed assets falls from 0.1 to 0.09. 6: total assets +20 %.
        val r = Scores090.MontierC.computeFrom(listOf(cPreviousYear(), cCurrentYear()))!!
        assertEquals(6, r.punkte)
        assertEquals(6, r.geprueft)
        assertTrue(r.auffaellig)
        // Receivables 95 instead of 140: DSO 95/1100*365 = 31.5 falls, the signal drops
        val fuenf = Scores090.MontierC.computeFrom(listOf(cPreviousYear(), cCurrentYear().copy(forderungen = 95.0)))!!
        assertEquals(5, fuenf.punkte)
        assertEquals(false, fuenf.signale[Scores090.MontierC.Signal.FORDERUNGSTAGE])
        // Total assets +10 % (exactly at the limit) does not count
        val grenze = Scores090.MontierC.computeFrom(listOf(cPreviousYear(), cCurrentYear().copy(bilanzsumme = 1100.0)))!!
        assertEquals(false, grenze.signale[Scores090.MontierC.Signal.VERMOEGENSWACHSTUM])
        // Without inventories (service providers): five testable signals suffice, the inventory days are missing
        val ohneVorrat = Scores090.MontierC.computeFrom(listOf(cPreviousYear().copy(vorraete = null), cCurrentYear().copy(vorraete = null)))!!
        assertEquals(5, ohneVorrat.geprueft)
        assertNull(ohneVorrat.signale[Scores090.MontierC.Signal.VORRATSTAGE])
        assertEquals(5, ohneVorrat.punkte)
        // If two signals are missing, there is no value; with one year neither
        assertNull(Scores090.MontierC.computeFrom(listOf(cPreviousYear().copy(vorraete = null, sonstigesUmlauf = null), cCurrentYear().copy(vorraete = null, sonstigesUmlauf = null))))
        assertNull(Scores090.MontierC.computeFrom(listOf(cCurrentYear())))
    }

    private fun seriesOf(): List<Qualitaet.Jahr> {
        // Earnings 100, 200, 100, 200 with total assets 1000: ROA 0.1 / 0.2 / 0.1 / 0.2; revenue grows 10 % every year
        val umsatz = listOf(1000.0, 1100.0, 1210.0, 1331.0)
        val gewinn = listOf(100.0, 200.0, 100.0, 200.0)
        return (0..3).map { i ->
            Qualitaet.Jahr(
                "${2022 + i}-12-31", nettogewinn = gewinn[i], bilanzsumme = 1000.0, umsatz = umsatz[i], cashflow = 150.0,
                bruttogewinn = 200.0 + i * 20.0, forschung = 30.0, capex = -40.0, verbindlichkeiten = 400.0, dividenden = 20.0, rueckkauf = 10.0,
            )
        }
    }

    @Test
    fun rawValuesForGAndQmj() {
        val r = Scores090.rawForm(seriesOf())!!
        assertEquals(0.2, r.roa!!, 1e-12)
        assertEquals(0.15, r.cashflowRoa!!, 1e-12)
        assertEquals(false, r.cashflowUeberGewinn)
        // Standard deviation (n-1) of 0.1 / 0.2 / 0.1 / 0.2: variance 4 * 0.0025 / 3 = 0.003333, root 0.057735
        assertEquals(0.0577350269, r.roaStreuung!!, 1e-9)
        // Always +10 %: no dispersion
        assertEquals(0.0, r.umsatzStreuung!!, 1e-9)
        assertEquals(0.03, r.forschung!!, 1e-12)
        assertEquals(0.04, r.capex!!, 1e-12)
        assertNull(r.werbung)
        // Gross Profitability 0.2 in the first, 0.26 in the last year
        assertEquals(0.26, r.grossProfit!!, 1e-12)
        assertEquals(0.06, r.grossProfitWandel!!, 1e-12)
        assertEquals(0.4, r.schuldenQuote!!, 1e-12)
        assertEquals(0.03, r.ausschuettung!!, 1e-12)
        // With three years no dispersion (Mohanram needs several years, here at least four)
        assertNull(Scores090.rawForm(seriesOf().takeLast(3))!!.roaStreuung)
    }

    @Test
    fun mohanramGCountsSignalsAgainstIndustryMedian() {
        val r = Scores090.Roh(
            roa = 0.10, cashflowRoa = 0.12, cashflowUeberGewinn = true, roaStreuung = 0.01, umsatzStreuung = 0.05,
            forschung = 0.05, capex = 0.04, werbung = null,
        )
        val medien = mapOf(
            Scores090.MohanramG.Feld.ROA to 0.05, Scores090.MohanramG.Feld.CASHFLOW_ROA to 0.06, Scores090.MohanramG.Feld.ROA_STREUUNG to 0.02,
            Scores090.MohanramG.Feld.UMSATZ_STREUUNG to 0.08, Scores090.MohanramG.Feld.FORSCHUNG to 0.03, Scores090.MohanramG.Feld.CAPEX to 0.05,
        )
        // G1 yes, G2 yes, G3 yes, G4 yes (0.01 < 0.02), G5 yes (0.05 < 0.08), G6 yes, G7 no (0.04 < 0.05), G8 not testable: 6 of 7
        val g = Scores090.MohanramG.assess(r) { medien[it] }!!
        assertEquals(6, g.punkte)
        assertEquals(7, g.geprueft)
        assertEquals(6 * 8.0 / 7.0, g.hochgerechnet, 1e-12)
        // If research and advertising and capex are missing: only five testable, no value
        assertNull(Scores090.MohanramG.assess(r.copy(forschung = null, capex = null)) { medien[it] })
    }

    @Test
    fun mohanramGOnlyForHighPriceToBook() {
        // 40 values from 1 to 40: the top quintile is the 8 highest, the eighth highest is 33
        assertEquals(33.0, Scores090.MohanramG.pbLimit((1..40).map { it.toDouble() }), 1e-12)
        // Below 30 values the fixed approximation applies
        assertEquals(Scores090.MohanramG.KBV_FEST, Scores090.MohanramG.pbLimit((1..20).map { it.toDouble() }), 1e-12)
    }

    private fun marketOf(kbv: Double): List<Aktienfinder.Daten> = (1..12).map { i ->
        val roh = Scores090.Roh(
            roa = i * 0.01, cashflowRoa = i * 0.01, cashflowUeberGewinn = true, roaStreuung = (13 - i) * 0.001, umsatzStreuung = (13 - i) * 0.01,
            forschung = i * 0.01, capex = i * 0.01, grossProfit = i * 0.02, grossProfitWandel = i * 0.001, schuldenQuote = (13 - i) * 0.05,
            ausschuettung = i * 0.001,
        )
        Aktienfinder.Daten("S$i", "S$i", "DE", branche = "SOFTWARE", kbv = kbv, scores = FinderScores.Scores(roh090 = roh))
    }

    @Test
    fun listScoresComputeGAndQmjPerIndustry() {
        val l = Scores090.scoreList(marketOf(5.0))
        val best = l.first { it.symbol == "S12" }.scores
        // Medians: ROA 0.065, dispersion 0.0065 ...: S12 is ahead on all seven testable signals, advertising is missing
        assertEquals(7, best.gScore!!.punkte)
        assertEquals(7, best.gScore!!.geprueft)
        assertTrue(best.gAnwendbar)
        // QMJ: best value in all seven components, percentile (11 + 0.5) / 12 = 95.83
        assertEquals(11.5 / 12.0 * 100.0, best.qmj!!, 1e-9)
        val schlecht = l.first { it.symbol == "S1" }.scores
        assertEquals(0.5 / 12.0 * 100.0, schlecht.qmj!!, 1e-9)
        // Only G3 (cash flow above earnings) applies to all
        assertEquals(1, schlecht.gScore!!.punkte)
        // Low P/B: G-score not applicable, QMJ stays
        val flach = Scores090.scoreList(marketOf(1.5)).first { it.symbol == "S12" }.scores
        assertNull(flach.gScore)
        assertFalse(flach.gAnwendbar)
        assertNotNull(flach.qmj)
    }

    @Test
    fun finderSortValuesOfNewScores() {
        val c = Scores090.MontierC.Ergebnis("2025-12-31", "2024-12-31", mapOf(
            Scores090.MontierC.Signal.ERTRAG_CASHFLOW to true, Scores090.MontierC.Signal.FORDERUNGSTAGE to true, Scores090.MontierC.Signal.VORRATSTAGE to false,
            Scores090.MontierC.Signal.SONSTIGES_UMLAUF to false, Scores090.MontierC.Signal.ABSCHREIBUNG to false, Scores090.MontierC.Signal.VERMOEGENSWACHSTUM to null,
        ))
        val d = Aktienfinder.Daten(
            "X", "X", "DE", branche = "SOFTWARE", werte = mapOf(Feld.GP_BILANZ to 21.0),
            scores = FinderScores.Scores(cScore = c, gScore = Scores090.MohanramG.Ergebnis(6, 8), gAnwendbar = true, qmj = 77.0),
        )
        // 2 points with 5 testable, extrapolated to six 2.4; lower is better, hence negative
        assertEquals(-2.4, FinderScores.sortValue(d, FinderScores.Art.C_SCORE)!!, 1e-12)
        assertEquals(6.0, FinderScores.sortValue(d, FinderScores.Art.G_SCORE)!!, 1e-12)
        assertEquals(77.0, FinderScores.sortValue(d, FinderScores.Art.QMJ)!!, 1e-12)
        assertEquals(21.0, FinderScores.sortValue(d, FinderScores.Art.GROSS_PROFIT)!!, 1e-12)
        assertNull(FinderScores.sortValue(d.copy(scores = d.scores.copy(gAnwendbar = false)), FinderScores.Art.G_SCORE))
        // For banks (without balance sheet scores) no value
        assertNull(FinderScores.sortValue(d.copy(branche = "BANKEN"), FinderScores.Art.QMJ))
        // The new scores do not change the warning signs
        assertTrue(FinderScores.contagionWarnings(d).isEmpty())
        FinderScores.Art.entries.forEach { assertTrue(it.name, FinderScoreTexte.text(true, "sort." + it.name).isNotBlank()); assertTrue(it.name, FinderScoreTexte.text(false, "sort." + it.name).isNotBlank()) }
    }

    @Test
    fun fieldValuesFromAnnualStatements() {
        val jetzt = java.time.LocalDate.parse("2026-12-15").toEpochDay() * 86_400_000L
        val jahre = (0..3).map { i ->
            Qualitaet.Jahr(
                "${2023 + i}-06-30", bilanzsumme = 2000.0, bruttogewinn = 400.0, umsatz = 1000.0 * Math.pow(1.1, i.toDouble()),
                ebit = 100.0, abschreibungen = 50.0, gesamtschulden = 300.0, kasse = 100.0, dividenden = 30.0 + 10.0 * i, rueckkauf = if (i == 3) 30.0 else null,
            )
        }
        val w = Scores090.balanceSheetValues(jahre, 1000.0, true, jetzt)
        // Gross Profitability 400 / 2000 = 20 %
        assertEquals(20.0, w.getValue(Feld.GP_BILANZ), 1e-9)
        // EV 1000 + 300 - 100 = 1200, EBITDA 100 + 50 = 150: 8
        assertEquals(8.0, w.getValue(Feld.EV_EBITDA), 1e-9)
        // Dividend 60 in the last year plus buyback 30: 90 / 1000 = 9 %
        assertEquals(9.0, w.getValue(Feld.SHAREHOLDER_YIELD), 1e-9)
        // Mean 30, 40, 50, 60 = 45: 4.5 %
        assertEquals(4.5, w.getValue(Feld.BAZIN_RENDITE), 1e-9)
        // Revenue 1000 to 1331 in three years: 10 % a year
        assertEquals(10.0, w.getValue(Feld.UMSATZ_WACHSTUM), 1e-6)
        // Without the new fetch fields no EV/EBITDA; too old statements give nothing
        assertFalse(Feld.EV_EBITDA in Scores090.balanceSheetValues(jahre, 1000.0, false, jetzt))
        assertTrue(Scores090.balanceSheetValues(jahre, 1000.0, true, jetzt + 900L * 86_400_000L).isEmpty())
        // If cash is missing, no EV/EBITDA (never zero as cash)
        assertFalse(Feld.EV_EBITDA in Scores090.balanceSheetValues(jahre.map { it.copy(kasse = null) }, 1000.0, true, jetzt))
        // Only two dividend years: no Bazin value
        assertFalse(Feld.BAZIN_RENDITE in Scores090.balanceSheetValues(jahre.mapIndexed { i, j -> if (i < 2) j else j.copy(dividenden = null) }, 1000.0, true, jetzt))
    }

    @Test
    fun newTemplatesWithTextsInBothLanguages() {
        val ids = listOf("EBIT_EV", "VALUE_COMPOSITE", "LAKONISHOK", "BAZIN")
        assertEquals(ids, FinderVorlagen.VORLAGEN.filter { it.nummer in 46..49 }.map { it.id })
        for (id in ids) for (s in listOf(De, En)) {
            val v = FinderVorlagen.templateOf(id)!!
            assertTrue(id, s.afTemplate(id) != id)
            assertTrue(id, s.afTemplateIdea(id).isNotBlank())
            assertNotNull(id, s.afTemplateMissing(id))
            v.grenzen.forEach { assertTrue(it.feld.name, s.afField(it.feld.name).isNotBlank()) }
            listOfNotNull(s.afTemplate(id), s.afTemplateIdea(id), s.afTemplateMissing(id)).forEach { t ->
                assertFalse(t, t.contains('–') || t.contains('—') || t.contains('…'))
            }
            assertTrue(v.ohneBranchen.containsAll(setOf("BANKEN", "VERSICHERUNG")))
        }
        for (f in listOf(Feld.GP_BILANZ, Feld.EV_EBITDA, Feld.SHAREHOLDER_YIELD, Feld.BAZIN_RENDITE, Feld.UMSATZ_WACHSTUM)) {
            assertTrue(f.name, De.afField(f.name) != f.name)
            assertTrue(f.name, En.afField(f.name) != f.name)
            assertEquals(FinderVorlagen.Stufe.BILANZ, f.stufe)
        }
        // Value Composite: six fields in the rank sum, five of them the smaller the better, the shareholder yield the larger the better
        val vc = FinderVorlagen.templateOf("VALUE_COMPOSITE")!!
        assertEquals(6, vc.rang.size)
        assertEquals(listOf(false, false, false, false, false, true), vc.rang.map { it.oben })
        // EBIT/EV: the tenth with the highest earnings yield, sorted by it
        val e = FinderVorlagen.templateOf("EBIT_EV")!!
        assertEquals(Feld.GEWINNRENDITE, e.sortierung)
        assertEquals(0.1, e.grenzen.single().anteil!!, 1e-12)
        assertTrue(e.grenzen.single().oben)
        // Bazin: 6 %
        assertEquals(6.0, FinderVorlagen.templateOf("BAZIN")!!.grenzen.first { it.feld == Feld.BAZIN_RENDITE }.min!!, 1e-12)
    }

    @Test
    fun valueCompositeOrdersByRankSum() {
        // Three securities; A is cheapest in all metrics (smallest sum), C most expensive, the shareholder yield counts the other way round
        val kgv = mapOf("A" to 8.0, "B" to 12.0, "C" to 20.0)
        val kbv = mapOf("A" to 1.0, "B" to 2.0, "C" to 4.0)
        val rendite = mapOf("A" to 6.0, "B" to 3.0, "C" to 0.5)
        val summe = FinderRaster.rankSum(listOf(kgv to false, kbv to false, rendite to true))
        assertEquals(3.0, summe.getValue("A"), 1e-12)
        assertEquals(6.0, summe.getValue("B"), 1e-12)
        assertEquals(9.0, summe.getValue("C"), 1e-12)
    }

    @Test
    fun textKeysEqualInBothLanguages() {
        assertEquals(Scores090Texte.keyOf(true), Scores090Texte.keyOf(false))
        for (de in listOf(true, false)) for (k in Scores090Texte.keyOf(de)) {
            val t = Scores090Texte.text(de, k)
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('—') || t.contains('…'))
        }
    }
}
