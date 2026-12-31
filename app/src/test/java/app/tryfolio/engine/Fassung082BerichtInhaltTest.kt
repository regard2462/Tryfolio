package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.ExportTexte
import app.tryfolio.market.MarketApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// r29c (reviewer findings on NVIDIA, Apple, ASR): content and calculation as pure functions.
class Fassung082BerichtInhaltTest {

    private val jetzt = 1_795_000_000_000L // 18.11.2026

    // ------------------------------------------------------------ outdated quarter

    @Test fun quarterEndFromLabel() {
        // 4Q2017: last day 31.12.2017
        assertEquals(ExportAktuell.epochDayFromIso("2017-12-31"), QuartalFrische.periodEndDay("4Q2017"))
        assertEquals(ExportAktuell.epochDayFromIso("2026-09-30"), QuartalFrische.periodEndDay("3Q2026"))
        assertEquals(ExportAktuell.epochDayFromIso("2026-09-30"), QuartalFrische.periodEndDay("2026-09-30"))
        assertEquals(ExportAktuell.epochDayFromIso("2026-09-30"), QuartalFrische.periodEndDay("2026-09"))
        assertNull(QuartalFrische.periodEndDay("Q3 irgendwas"))
        assertNull(QuartalFrische.periodEndDay("5Q2026"))
        // end according to the provider takes precedence over the label
        assertEquals(1_700_000_000_000L / 86_400_000L, QuartalFrische.periodEndDay("4Q2017", 1_700_000_000_000L))
    }

    @Test fun quarterAfterTwoHundredDaysIsOutdated() {
        val asr = MarketApi.FinPeriod("4Q2017", 0L, 824e6, 100e6)
        assertTrue(QuartalFrische.isOutdated(asr, jetzt))
        assertTrue(QuartalFrische.isSeriesStale(listOf(MarketApi.FinPeriod("3Q2017", 0L, 800e6, 90e6), asr), jetzt))
        // 3rd quarter 2026 ends on 30.09.2026, 49 days before the reference date
        assertFalse(QuartalFrische.isOutdated(MarketApi.FinPeriod("3Q2026", 0L, 1e9, 1e8), jetzt))
        // limit: 200 days after quarter end still counts, 201 does not
        val ende = ExportAktuell.epochDayFromIso("2026-03-31")!!
        assertFalse(QuartalFrische.isOutdated(MarketApi.FinPeriod("1Q2026", 0L, 1.0, 1.0), (ende + 200) * 86_400_000L))
        assertTrue(QuartalFrische.isOutdated(MarketApi.FinPeriod("1Q2026", 0L, 1.0, 1.0), (ende + 201) * 86_400_000L))
        // unreadable or empty: no proof, not outdated
        assertFalse(QuartalFrische.isOutdated(MarketApi.FinPeriod("???", 0L, 1.0, 1.0), jetzt))
        assertFalse(QuartalFrische.isSeriesStale(emptyList(), jetzt))
    }

    private fun inputFor(q: MarketApi.FinPeriod?) = ExportAktuell.Eingabe(
        quartal = q, umsatzWachstum = 17.7, gewinnWachstum = 648.0, waehrung = "EUR", ausblick = null, erwartung = null,
        kurs = emptyList(), kursZeit = emptyList(), kursWaehrung = "EUR", nachrichten = emptyList(), jetztMs = jetzt, abruf = "18.11.2026",
    )

    @Test fun blockShowsNoOutdatedQuarter() {
        for (de in listOf(true, false)) {
            val alt = ExportAktuell.calculate(inputFor(MarketApi.FinPeriod("4Q2017", 0L, 824e6, 100e6)), de)!!
            // no amounts from 2017, only the provider's change without quarter name, plus the note
            assertEquals(2, alt.zeilen.size)
            assertTrue(alt.zeilen.none { it.first.contains("2017") || it.second.contains("824") })
            assertEquals(1, alt.absaetze.size)
            assertTrue(alt.absaetze[0].contains("2017"))
            val frisch = ExportAktuell.calculate(inputFor(MarketApi.FinPeriod("3Q2026", 0L, 824e6, 100e6)), de)!!
            assertEquals(2, frisch.zeilen.size)
            assertTrue(frisch.zeilen[0].first.contains("2026"))
            assertTrue(frisch.zeilen[0].second.contains("17"))
            assertTrue(frisch.absaetze.isEmpty())
        }
    }

    @Test fun outdatedByProviderPeriodEnd() {
        // ASR: quarter according to the provider 30.06.2026, chart up to 4Q2017: the change stays (141 days)
        assertFalse(QuartalFrische.isStaleMillis(1_782_777_600_000L, jetzt))
        assertTrue(QuartalFrische.isStaleMillis(1_700_000_000_000L - 300L * 86_400_000L, jetzt))
        assertFalse(QuartalFrische.isStaleMillis(0L, jetzt))
    }

    // ------------------------------------------------------------ verdict Uneinheitlich (mixed)

    private fun inconsistentData(): ExportDaten {
        val m = listOf(36.94, 100.0, 200.0, 454.33).mapIndexed { i, v -> ExportDaten.ModellZeile("M$i", "$v USD", "", "", v) }
        return ExportDaten(
            symbol = "NVDA", name = "NVIDIA", waehrung = "USD", kurs = 125.0, modelle = m,
            urteil = ExportDaten.Urteil(
                "Kaufen", 200.0, 0.37, "Unterbewertet", "Methode", stufe = Bewertungsmodelle.Einstufung.KAUFEN, grund = "Warum Kaufen: Marge +37 %", anzahl = 4,
                grenzeKurz = "Unterbewertet heißt nicht, dass der Kurs steigt.", medianAussage = "Kaufen/Unterbewertet",
            ),
        )
    }

    @Test fun inconsistentNamesOnlyOneWord() {
        for (de in listOf(true, false)) {
            val d = inconsistentData()
            assertTrue(ExportBericht.isInconsistent(d))
            val kurz = ExportBericht.shortOverview(d, de).first().befehle.filterIsInstance<SeitenText>().map { it.text }
            val kein = if (de) "Unterbewertet" else "Undervalued"
            // header and classification say Uneinheitlich, the classification of the median is not shown as verdict
            assertTrue(kurz.contains(ExportTexte.text(de, "urteil.uneinheitlich")))
            assertFalse(kurz.any { it.trim() == "Unterbewertet" })
            assertFalse(kurz.any { it.contains("Kaufen") && it.contains("Warum") })
            assertTrue(kein.isNotBlank())
            // the sentence on the median appears exactly once in the reason
            val grund = ExportBericht.reasonDisplay(d, de)
            assertTrue(grund.contains("Kaufen/Unterbewertet"))
            assertEquals(1, Regex("Kaufen/Unterbewertet").findAll(grund).count())
        }
    }

    // ------------------------------------------------------------ Numbers

    private fun candlesFor(vararg c: Double) = c.mapIndexed { i, v -> Candle(1_700_000_000_000L + i * 86_400_000L, v, v, v, v) }

    @Test fun returnAndChartUseSameSeries() {
        val k = candlesFor(268.56, 300.0, 342.56)
        val r = ExportRechnung.seriesReturn(k)!!
        assertEquals(342.56 / 268.56 - 1.0, r, 1e-12)
        // chart "Start = 100" ends at 100 times (1 plus return)
        assertEquals(100.0 * (1.0 + r), ExportRechnung.indexedSeries(k.map { it.close }, 3).last(), 1e-9)
        assertNull(ExportRechnung.seriesReturn(candlesFor(1.0)))
        assertNull(ExportRechnung.seriesReturn(candlesFor(0.0, 5.0)))
    }

    @Test fun atAverageBelowFiveHundredthsPercent() {
        assertTrue(ExportBericht.isAtAverage(0.0))
        assertTrue(ExportBericht.isAtAverage(-0.0004))
        assertFalse(ExportBericht.isAtAverage(-0.0006))
        assertFalse(ExportBericht.isAtAverage(0.01))
    }

    @Test fun equityExplanationOnlyForLowRatio() {
        fun daten(summe: Double, verb: Double, rueck: Double?) = ExportDaten(
            symbol = "X", name = "X", jahre = listOf(Qualitaet.Jahr("2026-01-31", bilanzsumme = summe, verbindlichkeiten = verb, rueckkauf = rueck)),
        )
        // NVIDIA: equity ratio 76 %
        assertFalse(ExportBericht.hasBuybackExplanation(daten(100.0, 24.0, 40.0)))
        // Apple: ratio 28 %, high buybacks
        assertTrue(ExportBericht.hasBuybackExplanation(daten(100.0, 72.0, 21.0)))
        assertFalse(ExportBericht.hasBuybackExplanation(daten(100.0, 72.0, null)))
        assertFalse(ExportBericht.hasBuybackExplanation(daten(100.0, 72.0, 0.0)))
    }

    @Test fun bookValueNoteOnlyOnDeviation() {
        // NVIDIA: book value 6.51 USD, P/B 11.3 at price 125.53: 11.11 USD per share
        val h = ExportHilfen.bookValueNote(6.51, 125.53, 11.3, "2026", "USD", true)
        assertNotNull(h)
        assertTrue(h!!.contains("2026"))
        assertTrue(h.contains("11,3"))
        assertNull(ExportHilfen.bookValueNote(11.0, 125.53, 11.3, "2026", "USD", true))
        assertNull(ExportHilfen.bookValueNote(null, 125.53, 11.3, "2026", "USD", true))
        assertNull(ExportHilfen.bookValueNote(6.51, 125.53, 0.0, "2026", "USD", true))
        assertNotNull(ExportHilfen.bookValueNote(6.51, 125.53, 11.3, "2026", "USD", false))
    }

    // ------------------------------------------------------------ banks and insurers in the report

    private fun allReportTexts(d: ExportDaten, de: Boolean = true) =
        ExportBericht.reportOf(d, de).flatMap { it.befehle }.filterIsInstance<SeitenText>().map { it.text }

    private fun yearsOf() = listOf("2024-12-31", "2025-12-31").map {
        Qualitaet.Jahr(
            it, umsatz = 13e9, nettogewinn = 5e8, cashflow = -1e9, freierCashflow = -1e9, capex = 3e7, zinsaufwand = 5e9, bilanzsumme = 150e9,
            verbindlichkeiten = 140e9, gesamtschulden = 9e9,
        )
    }

    @Test fun insurerShowsNoIndustrialMetricsAsWarning() {
        val d = ExportDaten(symbol = "ASRNL.AS", name = "ASR", waehrung = "EUR", jahre = yearsOf(), sektor = "Financial Services", branche = "Insurance - Diversified")
        val t = allReportTexts(d)
        assertTrue(t.contains(ExportTexte.text(true, "finanz.wenig")))
        assertFalse(t.contains(ExportTexte.text(true, "bilanz.cashflow")))
        assertFalse(t.contains(ExportTexte.text(true, "bilanz.zinsen")))
        assertFalse(t.any { it.contains("Mehr Barmittel als Schulden") })
        // the same numbers for an industrial company appear as a table
        val i = allReportTexts(ExportDaten(symbol = "X", name = "X", waehrung = "EUR", jahre = yearsOf(), sektor = "Industrials", branche = "Machinery"))
        assertTrue(i.contains(ExportTexte.text(true, "bilanz.cashflow")))
        assertFalse(i.contains(ExportTexte.text(true, "finanz.wenig")))
    }

    @Test fun orgChartOnlyFromThreeBoxes() {
        val k = OrgGrafik.Knoten("a", "ASR Nederland", art = OrgGrafik.KnotenArt.HERVOR)
        val g = OrgGrafik.Knoten("b", "Niederlande, 19 Töchter", art = OrgGrafik.KnotenArt.GRUPPE)
        assertFalse(ExportBericht.isOrgChartUsable(OrgGrafik.Modell(listOf(k, g), emptyList())))
        assertFalse(ExportBericht.isOrgChartUsable(OrgGrafik.Modell(listOf(k, g, OrgGrafik.Knoten("c", "Weitere 5", art = OrgGrafik.KnotenArt.WEITERE)), emptyList())))
        // two named boxes are enough
        assertTrue(ExportBericht.isOrgChartUsable(OrgGrafik.Modell(listOf(k, OrgGrafik.Knoten("c", "ASR Vitality")), emptyList())))
        assertFalse(ExportBericht.isOrgChartUsable(OrgGrafik.Modell(emptyList(), emptyList())))
    }

    @Test fun textsPresentInBothLanguages() {
        val keys = listOf(
            "akt.veraltet", "urteil.medianErgaebe", "urteil.grenzeUneinheitlich", "markt.amSchnitt", "finanz.wenig",
            "bilanz.cashflowGruppe", "bilanz.pioAltmanGruppe", "bilanz.zinsAelter", "modelle.buchwertZeit", "lk.LEITUNG.insider", "gl.EigenkapitalrenditeRueckkauf",
        )
        for (k in keys) for (de in listOf(true, false)) assertTrue("$k $de", ExportTexte.text(de, k).isNotBlank())
    }

    @Test fun fiscalYearEndFromProvider() {
        // Apple: table 30.09.2026 (month end), provider 26.09.2026
        assertEquals("2026-09-26", ExportBericht.displayYearEnd("2026-09-26", "2026-09-30"))
        assertEquals("2026-09-30", ExportBericht.displayYearEnd("", "2026-09-30"))
        // data far away (different year) does not apply
        assertEquals("2026-09-30", ExportBericht.displayYearEnd("2025-09-26", "2026-09-30"))
    }

    @Test fun derivationWhenInconsistentWithoutRatingWord() {
        val ergebnisse = listOf(
            Bewertungsmodelle.Modell.DCF to 36.94, Bewertungsmodelle.Modell.GRAHAM_ZAHL to 100.0,
            Bewertungsmodelle.Modell.EPV to 200.0, Bewertungsmodelle.Modell.GORDON to 454.33,
        ).map { (m, v) -> Bewertungsmodelle.Ergebnis(m, v, emptyList(), true, null) }
        val g = Bewertungsmodelle.overallOf(ergebnisse, 125.0, 39)!!
        fun derivationLines(unein: Pair<Double, String>?, de: Boolean = true) = app.tryfolio.i18n.BewertungsmodelleTexte.ratingDerivation(
            de, g, "150 USD", "125 USD", "Eher dafür", { it.toString() }, { it.toString() }, { ExportFormat.numberFrom(it, 1, de) }, uneinheitlich = unein,
        )
        for (de in listOf(true, false)) {
            val normal = derivationLines(null, de)
            assertTrue(normal.any { it.startsWith(if (de) "Einstufung:" else "Rating:") })
            val un = derivationLines(12.3 to "Kaufen/Unterbewertet", de)
            assertFalse(un.any { it.startsWith(if (de) "Einstufung:" else "Rating:") })
            assertFalse(un.any { it.contains(if (de) "Ohne Waage" else "Without the balance") })
            assertTrue(un.last().contains("Kaufen/Unterbewertet"))
            assertTrue(un.last().contains("12,3") || un.last().contains("12.3"))
        }
    }
}
