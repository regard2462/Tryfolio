package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.ExportTexte
import app.tryfolio.i18n.KonzernTexte
import app.tryfolio.i18n.S
import app.tryfolio.ui.ExportBauer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 0.86 review 2 (valuation and report): page, sheet and report compute with the same models, figures and rules.
// All values invented.
class Fassung0212BewertungKonsistenzTest {

    private fun ms(iso: String): Long = LocalDate.parse(iso).toEpochDay() * 86_400_000L
    private fun candleAt(iso: String, close: Double) = Candle(ms(iso), close, close, close, close)

    private fun inputFor(kurs: Double): Bewertungsmodelle.Eingabe {
        val kurse = listOf(candleAt("2022-12-31", 80.0), candleAt("2023-12-31", 100.0), candleAt("2024-12-31", 120.0))
        val jahre = listOf(
            Qualitaet.Jahr("2022-12-31", nettogewinn = 400.0, umsatz = 2000.0, ebit = 500.0, freierCashflow = 400.0, aktien = 100.0, gesamtschulden = 500.0, kasse = 1500.0, steuersatz = 0.2),
            Qualitaet.Jahr("2023-12-31", nettogewinn = 480.0, umsatz = 2400.0, ebit = 600.0, freierCashflow = 500.0, aktien = 100.0, gesamtschulden = 500.0, kasse = 1500.0, steuersatz = 0.2),
            Qualitaet.Jahr("2024-12-31", nettogewinn = 576.0, umsatz = 2880.0, ebit = 720.0, freierCashflow = 625.0, aktien = 100.0, gesamtschulden = 500.0, kasse = 2500.0, steuersatz = 0.2),
        )
        return Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.Gattung.NORMAL, kurs = kurs, kgv = 22.0, verlust = false,
            jahre = jahre, aktien = 100.0, kasse = 2500.0, schulden = 500.0, ekRendite = 25.0, buchwertJeAktie = null,
            dividendenrendite = 0.0, ausschuettung = 0.0, dividendenrendite5J = 0.0, beta = 1.0, risikofrei = 3.5,
            anleihezins = 4.0, lynch = null, kursHistorie = kurse,
            // [0.90, third round] A verdict needs four models: the sector's P/E is the fourth counting model of this input
            brancheKgv = 20.0,
        )
    }

    // ---- A1: one source for model set, median and verdict

    @Test fun modelSetMedianAndVerdictComeFromOneEvaluation() {
        val a = Bewertungsmodelle085.evaluate(inputFor(130.0), null, false)
        val g = a.gesamt
        assertNotNull(g)
        // Basic and additional models count together: the same number in the range, in the list and in the verdict
        val basisZaehlend = a.zaehlendeBasis.count { it.anwendbar && it.modell.gesamt && (it.wertJeAktie ?: 0.0) > 0.0 }
        assertEquals(basisZaehlend + a.zaehlendeErweiterung.size, a.werte.size)
        assertEquals(a.werte.size, g!!.anzahl)
        assertTrue("Zusatzmodelle zaehlen mit", a.zaehlendeErweiterung.isNotEmpty())
        // The median of the verdict is the weighted median of these models (ValuationFamilies: related models count less together)
        val named = a.zaehlendeBasis.filter { it.anwendbar && it.modell.gesamt }.map { it.modell.name to it.wertJeAktie!! } + a.zaehlendeErweiterung.map { it.modell.name to it.wertJeAktie!! }
        val sizes = named.groupingBy { ValuationFamilies.familyOf(it.first) }.eachCount()
        assertEquals(0, g.combined!!.cappedLow + g.combined!!.cappedHigh)
        val expected = ValuationFamilies.weightedQuantile(named.map { it.second to 2.0 / (sizes.getValue(ValuationFamilies.familyOf(it.first)) + 1) }, 0.5)!!
        assertEquals(expected, g.median, 1e-9)
        // Basic models alone would give a different set than the page: that was the bug (13 against 9 models). Basic models with too short a series do not count (second round)
        assertTrue(a.werte.size > Bewertungsmodelle.valuesOf(a.zaehlendeBasis).size)
    }

    @Test fun inconsistentAppliesToPageAndReportBySameRule() {
        // Values far apart: highest divided by lowest = 10 (above 5)
        val weit = Bewertungsmodelle.overallOf(emptyList(), 100.0, null, false, listOf(10.0, 20.0, 60.0, 100.0))!!
        assertTrue(Bewertungsmodelle085.isInconsistent(weit, Runde17x.dispersionOf(listOf(10.0, 20.0, 60.0, 100.0))))
        // Close together: no caveat
        val eng = Bewertungsmodelle.overallOf(emptyList(), 100.0, null, false, listOf(80.0, 90.0, 100.0, 110.0))!!
        assertFalse(Bewertungsmodelle085.isInconsistent(eng, Runde17x.dispersionOf(listOf(80.0, 90.0, 100.0, 110.0))))
        // Without a verdict (no price) there is nothing
        val ohneKurs = Bewertungsmodelle.overallOf(emptyList(), null, null, false, listOf(10.0, 20.0, 60.0, 100.0))!!
        assertFalse(Bewertungsmodelle085.isInconsistent(ohneKurs, 10.0))
        assertEquals(Bewertungsmodelle085.STREUUNG_UNEINHEITLICH, ExportBericht.STREUUNG_UNEINHEITLICH, 0.0)
    }

    // ---- A2: verdict and reasoning name the same rule

    @Test fun rationaleNamesRuleThatTriggeredVerdict() {
        // Margin -45.3 % with the price above all model values: sell/overvalued because of the range, not because of the base threshold
        val h = Bewertungsmodelle.ratingDerivation(-45.3, null, false, seite = 1)
        assertEquals(Bewertungsmodelle.Einstufung.VERKAUFEN, h.ergebnis)
        assertTrue(h.spanne > 0)
        val de = ExportBauer.derivationSentence(h, 7, true)
        assertTrue(de, de.contains("über allen 7 Modellwerten"))
        assertTrue(de, de.contains("-45,3") || de.contains("−45,3"))
        assertFalse(de, de.contains("75"))
        val en = ExportBauer.derivationSentence(h, 7, false)
        assertTrue(en, en.contains("above all 7 model values"))
        // Without a range the basic threshold applies and the sentence names it
        val ohne = Bewertungsmodelle.ratingDerivation(-84.8, null, false, seite = 0)
        assertTrue(ExportBauer.derivationSentence(ohne, 7, true).contains("75"))
        // Scale clearly against: margin is enough for buy, the verdict is hold, the sentence says why
        val falle = Bewertungsmodelle.ratingDerivation(40.0, -60, false, seite = 0)
        assertEquals(Bewertungsmodelle.Einstufung.HALTEN, falle.ergebnis)
        assertTrue(ExportBauer.derivationSentence(falle, 7, true).contains("Waage"))
    }

    // ---- A6: priced-in and past growth from the same calculation, with period

    private fun allReportTexts(d: ExportDaten, de: Boolean = true) =
        ExportBericht.reportOf(d, de).flatMap { it.befehle }.filterIsInstance<SeitenText>().map { it.text }

    @Test fun reportGrowthFollowsPageCalculation() {
        val jahre = listOf(
            Qualitaet.Jahr("2022-12-31", nettogewinn = 100.0, umsatz = 1000.0),
            Qualitaet.Jahr("2023-12-31", nettogewinn = 140.0, umsatz = 1100.0),
            Qualitaet.Jahr("2024-12-31", nettogewinn = 215.0, umsatz = 1200.0),
            Qualitaet.Jahr("2025-12-31", nettogewinn = 220.0, umsatz = 1300.0),
        )
        val d = ExportDaten(
            symbol = "TST", name = "Testwerk", waehrung = "USD", kurs = 100.0, jahre = jahre,
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 30.0, gewinnJeAktie = 3.33),
            wachstum = ExportDaten.Wachstum(ReverseDcf.Ergebnis(15.6, false), 15.0, 63.5, "2021", "2025", 12.0),
        )
        for (de in listOf(true, false)) {
            val t = allReportTexts(d, de)
            // Figures and period of the page, not those from the annual statements (there it would be 30.1 % for 2022 to 2025)
            assertTrue(t.any { it.contains(ExportFormat.percentOf(15.6, 1, de)) })
            assertTrue(t.any { it.contains(ExportFormat.percentOf(63.5, 1, de, true)) })
            assertTrue(t.any { it.contains("2021") && it.contains("2025") })
            assertFalse(t.any { it.contains(ExportFormat.percentOf(30.1, 1, de, true)) })
        }
    }

    // ---- A7: one distance to the price target, basis price

    @Test fun priceTargetDistanceAlwaysBasedOnPrice() {
        assertEquals(-1.2, Kennzahlvergleich.distanceToTarget(351.6, 347.36)!!, 0.05)
        assertEquals(10.0, Kennzahlvergleich.distanceToTarget(100.0, 110.0)!!, 1e-9)
    }

    // ---- F2: estimated expected P/E with marking

    @Test fun estimatedForwardPeIsMarkedInReport() {
        val d = ExportDaten(
            symbol = "TST", name = "Testwerk", waehrung = "USD", kurs = 100.0,
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 12.0, kgvErwartet = 10.5, kgvErwartetGeschaetzt = true, gewinnJeAktie = 8.3),
        )
        for (de in listOf(true, false)) {
            val t = allReportTexts(d, de)
            assertTrue(t.contains(ExportTexte.text(de, "bew.kgvErwGeschaetzt")))
            assertFalse(t.any { it.contains(ExportTexte.text(de, "bew.nichtDa", listOf(if (de) "KGV erwartet" else "forward P/E"))) })
        }
        val echt = d.let {
            ExportDaten(symbol = "TST", name = "Testwerk", waehrung = "USD", kurs = 100.0, multiplikatoren = ExportDaten.Multiplikatoren(kgv = 12.0, kgvErwartet = 10.5, gewinnJeAktie = 8.3))
        }
        assertFalse(allReportTexts(echt).contains(ExportTexte.text(true, "bew.kgvErwGeschaetzt")))
    }

    // ---- F3: interest rate only with a plausible value

    @Test fun interestRateOnlyForPlausibleValue() {
        // 60.29 billion interest expense against 43,205 billion debt: 0.14 %, not a rate of a real debt
        assertFalse(ExportBericht.isPlausibleInterestRate(60.29 / 43_205.0 * 100.0))
        assertTrue(ExportBericht.isPlausibleInterestRate(3.9 / 100.0 * 100.0))
        assertFalse(ExportBericht.isPlausibleInterestRate(45.0))
        assertFalse(ExportBericht.isPlausibleInterestRate(Double.NaN))
    }

    // ---- B4: the coverage of the maturities can be recalculated

    @Test fun coverageShowsBothOperands() {
        val f = Kapitalverwendung.Faelligkeit("2026-09-26", listOf(10.0e9, 9.0e9, 5.0e9, 5.0e9, 4.0e9), 50.0e9, 57.0e9, 136.0e9)
        val d = ExportDaten(
            symbol = "TST", name = "Testwerk", waehrung = "USD", kurs = 100.0, jahreWaehrung = "USD",
            kapital = Kapitalverwendung.Ergebnis(emptyList(), null, f),
        )
        for (de in listOf(true, false)) {
            val t = allReportTexts(d, de)
            val tx = { k: String -> app.tryfolio.i18n.Kapital083Texte.text(de, k) }
            assertTrue(t.any { it.startsWith(tx("p.faellig.mittel")) || it == tx("p.faellig.mittel") })
            assertTrue(t.contains(tx("p.faellig.zwei")))
            // (57 + 136) / 19 = 10.2: both figures are there
            assertTrue(t.any { it.contains("193") })
            assertTrue(t.any { it.contains("19,00") || it.contains("19.00") })
        }
    }

    // ---- B5: filings of different days are shown with a period, not under one date

    @Test fun insiderRowWithSeveralDaysNamesPeriod() {
        val d = ExportDaten(
            symbol = "TST", name = "Testwerk", waehrung = "USD", kurs = 100.0,
            insider = listOf(
                ExportDaten.InsiderZeile("2026-04-02", "Erika Muster", "CEO", false, 16.5e6),
                ExportDaten.InsiderZeile("2026-10-02", "Erika Muster", "CEO", false, 63.8e6),
                ExportDaten.InsiderZeile("2026-09-01", "Max Beispiel", "CFO", false, 1.0e6),
            ),
        )
        for (de in listOf(true, false)) {
            val t = allReportTexts(d, de)
            assertTrue(t.contains(ExportFormat.iso("2026-04-02", de)))
            assertTrue(t.contains(ExportTexte.text(de, "ins.bis", listOf(ExportFormat.iso("2026-10-02", de)))))
            // The single filing stays with its one date
            assertTrue(t.contains(ExportFormat.iso("2026-09-01", de)))
        }
    }

    // ---- B6: org chart in German

    @Test fun boardsAndRegionsAreInGerman() {
        assertEquals("Verwaltungsrat", KonzernTexte.text(true, "org.board"))
        assertEquals("Geschäftsleitung", KonzernTexte.text(true, "org.officers"))
        assertEquals("Amerika", ExportBericht.regionName("Americas Segment", true))
        assertEquals("Übriges Asien-Pazifik", ExportBericht.regionName("Rest Of Asia Pacific Segment", true))
        assertEquals("Vorsitz mit operativer Rolle", RollenTitel.inGerman("Executive Chair"))
    }

    // ---- Visual check: report with invented values as text (and as PDF in the build folder)

    @Test fun reportVerdictRationaleAndModelSetAreConsistent() {
        val h = Bewertungsmodelle.ratingDerivation(-45.3, null, false, seite = 1)
        val namen = listOf("DCF", "Graham-Zahl", "Lynch", "Ertragswert", "Gordon", "KGV Historie", "KGV Branche", "EV/FCF", "Entity-FCF", "EVA", "Dividenden-H")
        val werte = listOf(175.0, 190.0, 210.0, 240.0, 260.0, 280.0, 297.3, 300.0, 305.0, 308.1, 250.0)
        val zeilen = namen.indices.map { i -> ExportDaten.ModellZeile(namen[i], "${werte[i]} USD", "", "", werte[i]) }
        val d = ExportDaten(
            symbol = "TST", name = "Testwerk", waehrung = "USD", kurs = 432.0, stand = "01.12.2026 23:31",
            modelle = zeilen,
            urteil = ExportDaten.Urteil(
                einstufung = "Überbewertet", kursziel = 297.3, sicherheitsmarge = -0.453, einordnung = "Kurs über allen Modellwerten",
                methode = "Median", stufe = Bewertungsmodelle.Einstufung.VERKAUFEN, anzahl = zeilen.size,
                grund = ExportBauer.derivationSentence(h, zeilen.size, true), waehrung = "USD",
            ),
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 39.4, gewinnJeAktie = 8.91),
            wachstum = ExportDaten.Wachstum(ReverseDcf.Ergebnis(15.6, false), 20.0, 14.2, "2022", "2025", 11.0),
        )
        val seiten = ExportBericht.reportOf(d, true)
        val t = seiten.flatMap { it.befehle }.filterIsInstance<SeitenText>().map { it.text }
        assertTrue(t.any { it.contains("Warum ") && it.contains("über allen 11 Modellwerten") })
        assertFalse(t.any { it.contains("überbewertet gilt unter") })
        // Output for the visual check in the build folder (not in the repo)
        val dir = java.io.File("build/fix2").apply { mkdirs() }
        java.io.File(dir, "fix2-bew-bericht.pdf").writeBytes(ExportPdf.writeOut(seiten, "Testwerk"))
        java.io.File(dir, "fix2-bew-bericht.txt").writeText(t.joinToString("\n"))
    }

    // ---- C3: marker options, no loose number word

    @Test fun optionsMarkerNamesCallsAndPuts() {
        val wert = S.sgOptionsValue(1, 1, 0)
        assertFalse(wert, wert.startsWith("1  "))
        assertTrue(wert, wert.contains("Call") && wert.contains("0 Put"))
        assertTrue(S.sgOptionsValue(5, 3, 2).contains("3") && S.sgOptionsValue(5, 3, 2).contains("2"))
    }
}
