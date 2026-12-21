package app.tryfolio.engine

import app.tryfolio.engine.Bewertungsblick.Ampel
import app.tryfolio.engine.Widerspruch.Art
import app.tryfolio.engine.Widerspruch.Grund
import app.tryfolio.engine.Widerspruch.Treiber
import app.tryfolio.i18n.Widerspruch081Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// contradictions on the security page: special situation, outlier year, reason of the finance row, balance sheet from one logic,
// Altman per industry, minimum volume of options, texts in both languages.
class Fassung081WiderspruchTest {

    private fun yearFor(j: Int, netto: Double?, ebit: Double? = null, abschreibungen: Double? = null, bilanzsumme: Double? = null) =
        Qualitaet.Jahr(ende = "$j-12-31", nettogewinn = netto, ebit = ebit, abschreibungen = abschreibungen, bilanzsumme = bilanzsumme)

    private fun seriesOf(vararg gewinne: Double) = gewinne.mapIndexed { i, g -> yearFor(2020 + i, g) }

    // ---------------------------------------------------------------- special situation

    @Test fun lossAfterProfitableYears() {
        // earnings 500, 520, 480, 450 and then a loss of 1500: special situation with median 490 of the previous years
        val s = Widerspruch.specialSituation(seriesOf(500.0, 520.0, 480.0, 450.0, -1500.0))
        assertNotNull(s)
        assertTrue(s!!.verlust)
        assertEquals(2024, s.jahr)
        assertEquals(490.0, s.median, 1e-9)
        assertEquals(1.0 + 1500.0 / 490.0, s.unterMedian, 1e-9)
        assertFalse(s.abschreibungen)
        assertFalse(s.betriebsgewinn)
    }

    @Test fun earningsSlumpWithoutLoss() {
        val s = Widerspruch.specialSituation(seriesOf(500.0, 520.0, 480.0, 450.0, 150.0))!!
        assertEquals(setOf(Art.EINBRUCH), s.arten)
        assertEquals(1.0 - 150.0 / 490.0, s.unterMedian, 1e-9)
        // just below the median is not a slump
        assertNull(Widerspruch.specialSituation(seriesOf(500.0, 520.0, 480.0, 450.0, 400.0)))
    }

    @Test fun normalOrTooFewProfitYearsAreNoSpecialSituation() {
        assertNull(Widerspruch.specialSituation(seriesOf(100.0, 110.0, 120.0, 130.0)))
        // only one profit year before the loss: that is not a special situation after profit years
        assertNull(Widerspruch.specialSituation(seriesOf(-50.0, -20.0, 80.0, -300.0)))
        // series too short
        assertNull(Widerspruch.specialSituation(seriesOf(100.0, -300.0)))
        // loss company that always makes a loss
        assertNull(Widerspruch.specialSituation(seriesOf(-10.0, -20.0, -30.0, -40.0, -50.0)))
    }

    @Test fun largeOneOffItems() {
        // write-downs jump from 50 to 400 (total assets 5000, two percent are 100), earnings are below the median
        val j = listOf(
            yearFor(2020, 500.0, abschreibungen = 50.0, bilanzsumme = 5000.0), yearFor(2021, 520.0, abschreibungen = 50.0, bilanzsumme = 5000.0),
            yearFor(2022, 480.0, abschreibungen = 50.0, bilanzsumme = 5000.0), yearFor(2023, 300.0, abschreibungen = 400.0, bilanzsumme = 5000.0),
        )
        val s = Widerspruch.specialSituation(j)!!
        assertTrue(Art.EINMALPOSTEN in s.arten)
        assertTrue(s.abschreibungen)
        // loss with positive operating result: special item below the operating result
        val b = Widerspruch.specialSituation(seriesOf(500.0, 520.0, 480.0).dropLast(0) + yearFor(2023, -100.0, ebit = 200.0))!!
        assertTrue(b.betriebsgewinn)
        assertTrue(b.verlust)
        // small write-downs relative to the balance sheet do not count
        val klein = listOf(
            yearFor(2020, 500.0, abschreibungen = 5.0, bilanzsumme = 90000.0), yearFor(2021, 520.0, abschreibungen = 5.0, bilanzsumme = 90000.0),
            yearFor(2022, 480.0, abschreibungen = 5.0, bilanzsumme = 90000.0), yearFor(2023, 300.0, abschreibungen = 20.0, bilanzsumme = 90000.0),
        )
        assertNull(Widerspruch.specialSituation(klein))
    }

    // ---------------------------------------------------------------- outlier year, two readings

    @Test fun outlierAtStartShowsBothReadings() {
        // loss year at the start: with it the growth is not computable, without it 3.8 percent per year (500 to 580 in four years)
        val l = Widerspruch.earningsReadings(seriesOf(-300.0, 500.0, 520.0, 540.0, 560.0, 580.0))!!
        assertEquals(2020, l.jahr)
        assertNull(l.mit)
        assertEquals(((580.0 / 500.0).let { Math.pow(it, 0.25) }) * 100.0 - 100.0, l.ohne!!, 1e-9)
        assertEquals(540.0, l.medianOhne, 1e-9)
    }

    @Test fun outlierAtTheEnd() {
        val l = Widerspruch.earningsReadings(seriesOf(500.0, 520.0, 480.0, 450.0, 470.0, -1500.0))!!
        assertEquals(2025, l.jahr)
        assertNull(l.mit)
        assertNotNull(l.ohne)
        assertTrue(l.ohne!! < 0)
    }

    @Test fun noOutlierNoReadings() {
        assertNull(Widerspruch.earningsReadings(seriesOf(100.0, 110.0, 121.0, 133.0, 146.0, 161.0)))
        // two outliers: no unambiguous reading
        assertNull(Widerspruch.earningsReadings(seriesOf(-300.0, 500.0, 520.0, 540.0, -400.0, 580.0)))
        assertNull(Widerspruch.earningsReadings(seriesOf(100.0, 120.0, 130.0)))
    }

    // ---------------------------------------------------------------- finance row with reason

    @Test fun outlierSetsNoRedCross() {
        // revenue +2 percent, earnings from 450 to minus 1500: without special situation red with reason loss
        val rot = Widerspruch.verdictOf(2.0, -433.0, -1500.0, 450.0, sonder = false)!!
        assertEquals(Ampel.ROT, rot.ampel)
        assertEquals(listOf(Grund.VERLUST), rot.gruende)
        // with special situation yellow, the reason is the outlier year
        val gelb = Widerspruch.verdictOf(2.0, -433.0, -1500.0, 450.0, sonder = true)!!
        assertEquals(Ampel.GELB, gelb.ampel)
        assertEquals(listOf(Grund.AUSREISSER), gelb.gruende)
    }

    @Test fun fallingRevenueStaysRedEvenInSpecialSituation() {
        val u = Widerspruch.verdictOf(-8.0, -433.0, -1500.0, 450.0, sonder = true)!!
        assertEquals(Ampel.ROT, u.ampel)
        assertTrue(Grund.UMSATZ_FAELLT in u.gruende)
        assertFalse(Grund.AUSREISSER in u.gruende)
    }

    @Test fun everyNonGreenLightStatesReason() {
        val faelle = listOf(
            Triple(10.0, 5.0, "gruen"), Triple(2.0, 5.0, "gelb"), Triple(10.0, -5.0, "gelb"), Triple(-5.0, 5.0, "rot"),
            Triple(10.0, -30.0, "rot"), Triple(0.0, 0.0, "gelb"),
        )
        faelle.forEach { (u, g, erwartet) ->
            val x = Widerspruch.verdictOf(u, g, if (g < 0) 80.0 else 100.0, 100.0, sonder = false)!!
            val ampel = when (erwartet) { "gruen" -> Ampel.GRUEN; "gelb" -> Ampel.GELB; else -> Ampel.ROT }
            assertEquals("$u $g", ampel, x.ampel)
            if (x.ampel == Ampel.GRUEN) assertTrue(x.gruende.isEmpty()) else assertTrue("$u $g", x.gruende.isNotEmpty())
        }
        assertNull(Widerspruch.verdictOf(null, null, null, null, sonder = false))
    }

    // ---------------------------------------------------------------- balance sheet from one logic

    private fun piotroski(erfuellt: Int, von: Int = 9) = Qualitaet.Piotroski(
        "2024-12-31", "2023-12-31",
        Qualitaet.Punkt.entries.take(von).mapIndexed { i, p -> Qualitaet.Pruefung(p, i < erfuellt) },
    )

    private fun altman(zone: Qualitaet.Zone) = Qualitaet.Altman(2.0, zone, 0.0, 0.0, 0.0, 0.0, 0.0)

    @Test fun balanceRowAndPiotroskiUseSameLogic() {
        // all combinations of Piotroski level and Altman zone: the row is as Bewertungsblick.bilanz computes it,
        // and every driver comes from the same level as the card
        listOf(9, 5, 1).forEach { punkte ->
            Qualitaet.Zone.entries.forEach { zone ->
                val f = piotroski(punkte)
                val z = altman(zone)
                val b = Bewertungsblick.balanceOf(f, z)!!
                val lage = Widerspruch.balanceSituation(f, z, false)!!
                assertEquals(b.ampel, lage.ampel)
                val stufe = Qualitaet.levelOf(f)!!
                assertTrue(lage.treiber.any { it.name == "PIOTROSKI_" + stufe.name })
                assertTrue(lage.treiber.any { it.name == "ALTMAN_" + zone.name })
                // green without a bad driver, red with at least one
                if (lage.ampel == Ampel.GRUEN) assertTrue(lage.treiber.none { it.gut == false })
                if (lage.ampel == Ampel.ROT) assertTrue(lage.treiber.any { it.gut == false })
            }
        }
    }

    @Test fun criticalDebtTurnsGreenYellowAndIsInRow() {
        val f = piotroski(9)
        val z = altman(Qualitaet.Zone.SICHER)
        assertEquals(Ampel.GRUEN, Widerspruch.balanceSituation(f, z, false)!!.ampel)
        val s = Widerspruch.balanceSituation(f, z, true)!!
        assertEquals(Ampel.GELB, s.ampel)
        assertTrue(Treiber.SCHULDEN_KRITISCH in s.treiber)
        // a red result stays red
        assertEquals(Ampel.ROT, Widerspruch.balanceSituation(piotroski(1), z, true)!!.ampel)
        assertNull(Widerspruch.balanceSituation(null, null, true))
    }

    @Test fun piotroskiWithFewCheckablePointsIsNotWeak() {
        // below six checkable points there is no level: neither driver nor red traffic light from Piotroski
        val f = piotroski(2, von = 5)
        assertNull(Qualitaet.levelOf(f))
        val l = Widerspruch.balanceSituation(f, altman(Qualitaet.Zone.SICHER), false)!!
        assertTrue(l.treiber.none { it.name.startsWith("PIOTROSKI") })
        assertEquals(Ampel.GRUEN, l.ampel)
    }

    // ---------------------------------------------------------------- Altman per industry

    @Test fun altmanVariantPerIndustry() {
        val g = Widerspruch::altmanApplicability
        assertEquals(Widerspruch.AltmanGeltung.INDUSTRIE, g("Basic Materials", "Specialty Chemicals"))
        assertEquals(Widerspruch.AltmanGeltung.INDUSTRIE, g("Industrials", "Specialty Industrial Machinery"))
        assertEquals(Widerspruch.AltmanGeltung.INDUSTRIE, g("Consumer Cyclical", "Auto Manufacturers"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_INDUSTRIE, g("Consumer Cyclical", "Specialty Retail"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_INDUSTRIE, g("Consumer Defensive", "Grocery Stores"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_INDUSTRIE, g("Consumer Cyclical", "Auto & Truck Dealerships"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_INDUSTRIE, g("Industrials", "Industrial Distribution"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_INDUSTRIE, g("Communication Services", "Telecom Services"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_INDUSTRIE, g("Technology", "Software - Application"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_INDUSTRIE, g("Utilities", "Utilities - Regulated Electric"))
        // financials and real estate not at all
        assertEquals(Widerspruch.AltmanGeltung.NICHT_ANWENDBAR, g("Financial Services", "Banks - Regional"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_ANWENDBAR, g("Financial Services", "Insurance - Life"))
        assertEquals(Widerspruch.AltmanGeltung.NICHT_ANWENDBAR, g("Real Estate", "REIT - Retail"))
    }

    @Test fun altmanZonesPerVariant() {
        // Z 2.0 is grey zone for the industrial version, 1.5 at risk; for non-industry 1.5 is enough for the grey zone
        assertEquals(Qualitaet.Zone.GRAU, Qualitaet.zone(2.0, Qualitaet.Fassung.HERSTELLER))
        assertEquals(Qualitaet.Zone.GEFAEHRDET, Qualitaet.zone(1.5, Qualitaet.Fassung.HERSTELLER))
        assertEquals(Qualitaet.Zone.GRAU, Qualitaet.zone(1.5, Qualitaet.Fassung.ANDERE))
        assertEquals(Qualitaet.Zone.SICHER, Qualitaet.zone(3.0, Qualitaet.Fassung.HERSTELLER))
        assertEquals(Qualitaet.Zone.GRAU, Qualitaet.zone(2.5, Qualitaet.Fassung.ANDERE))
        assertEquals(Qualitaet.Zone.SICHER, Qualitaet.zone(2.7, Qualitaet.Fassung.ANDERE))
    }

    @Test fun altmanNotComputedForFinancials() {
        val jahre = listOf(
            Qualitaet.Jahr(
                ende = "2024-12-31", bilanzsumme = 1000.0, verbindlichkeiten = 600.0, betriebskapital = 100.0, gewinnruecklagen = 200.0,
                ebit = 80.0, umsatz = 500.0,
            ),
        )
        assertNull(Bewertungsmodelle.qualityCheck(jahre, 900.0, "Financial Services", "Banks - Regional").altman)
        assertNull(Bewertungsmodelle.qualityCheck(jahre, 900.0, "Real Estate", "REIT - Retail").altman)
        val industrie = Bewertungsmodelle.qualityCheck(jahre, 900.0, "Industrials", "Specialty Industrial Machinery").altman
        assertEquals(Qualitaet.Fassung.HERSTELLER, industrie!!.fassung)
        val handel = Bewertungsmodelle.qualityCheck(jahre, 900.0, "Consumer Cyclical", "Specialty Retail").altman
        assertEquals(Qualitaet.Fassung.ANDERE, handel!!.fassung)
    }

    // ---------------------------------------------------------------- option volume

    @Test fun optionShareOnlyFromMinimumVolume() {
        assertFalse(Optionsanalyse.hasEnoughTrading(Optionsanalyse.MIN_UMSATZ - 1))
        assertTrue(Optionsanalyse.hasEnoughTrading(Optionsanalyse.MIN_UMSATZ))
        // with open contracts the threshold is higher
        assertFalse(Optionsanalyse.hasEnoughTrading(Optionsanalyse.MIN_OFFEN - 1, offen = true))
        assertTrue(Optionsanalyse.hasEnoughTrading(Optionsanalyse.MIN_OFFEN, offen = true))
        assertFalse(Optionsanalyse.hasEnoughTrading(0))
    }

    @Test fun resultReportsTotalChainVolume() {
        val jetzt = 1_700_000_000L
        fun k(call: Boolean, umsatz: Long) = Optionsanalyse.Kontrakt(
            call = call, strike = 100.0, verfall = jetzt + 10 * 86_400L, letzter = 1.0, geld = 0.9, brief = 1.1, umsatz = umsatz, offen = 100L,
            iv = 0.3, handel = jetzt,
        )
        // 30 calls and 20 puts: the ratio exists, but the volume is not enough for a statement
        val duenn = Optionsanalyse.evaluate(100.0, listOf(k(true, 30), k(false, 20)), jetzt)
        assertEquals(50L, duenn.umsatzGesamt)
        assertNotNull(duenn.pcrUmsatz)
        assertFalse(Optionsanalyse.hasEnoughTrading(duenn.umsatzGesamt))
        val dick = Optionsanalyse.evaluate(100.0, listOf(k(true, 3000), k(false, 2000)), jetzt)
        assertEquals(5000L, dick.umsatzGesamt)
        assertTrue(Optionsanalyse.hasEnoughTrading(dick.umsatzGesamt))
    }

    // ---------------------------------------------------------------- separation of models and analysts, texts

    @Test fun modelsAndAnalystsAreSeparateWithSource() {
        listOf(true, false).forEach { de ->
            val m = Widerspruch081Texte.text(de, "w.kern.modelle", "X")
            val a = Widerspruch081Texte.text(de, "w.kern.analysten", "Y")
            assertTrue(m.contains("X") && a.contains("Y"))
            assertTrue(m != a)
            assertTrue(Widerspruch081Texte.text(de, "w.modelle.n", "7", "12").contains("7"))
            assertTrue(Widerspruch081Texte.text(de, "w.an.n", "12").contains("12"))
            assertTrue(Widerspruch081Texte.text(de, "w.stufe").isNotBlank())
        }
        assertTrue(Widerspruch081Texte.text(true, "w.kern.modelle", "X").startsWith("Eigene Modelle"))
        assertTrue(Widerspruch081Texte.text(true, "w.kern.analysten", "Y").startsWith("Analysten"))
    }

    @Test fun specialSentenceNamesYearAndReasonInBothLanguages() {
        val verlust = Widerspruch.specialSituation(seriesOf(500.0, 520.0, 480.0, 450.0, -1500.0))!!
        val einbruch = Widerspruch.specialSituation(seriesOf(500.0, 520.0, 480.0, 450.0, 150.0))!!
        listOf(true, false).forEach { de ->
            val a = Widerspruch081Texte.specialSentence(de, verlust, "406 %")
            assertTrue(a.contains("2024"))
            assertFalse(a.contains("{"))
            val b = Widerspruch081Texte.specialSentence(de, einbruch, "69 %")
            assertTrue(b.contains("2024") && b.contains("69 %"))
            assertFalse(b.contains("{"))
        }
        val abschr = Widerspruch.Sonder(setOf(Art.EINMALPOSTEN), 2024, 100.0, 400.0, 0.75, abschreibungen = true, betriebsgewinn = false)
        assertTrue(Widerspruch081Texte.specialSentence(true, abschr, "75 %").contains("Abschreibungen"))
        assertTrue(Widerspruch081Texte.specialSentence(false, abschr, "75 %").contains("write-downs"))
    }

    @Test fun textKeysMatchInBothLanguagesWithoutDashes() {
        assertEquals(Widerspruch081Texte.keyOf(true), Widerspruch081Texte.keyOf(false))
        listOf(true, false).forEach { de ->
            Widerspruch081Texte.keyOf(de).forEach { k ->
                val t = Widerspruch081Texte.text(de, k, "a", "b", "c", "d")
                assertTrue(k, t.isNotBlank())
                assertFalse(k, t.contains('—') || t.contains('–') || t.contains(" - "))
                // the word of the UI is not „Signale“
                assertFalse(k, t.contains("Signal"))
            }
        }
        // periods are in the titles
        assertTrue(Widerspruch081Texte.text(true, "z.bewertung").contains("12 Monate"))
        assertTrue(Widerspruch081Texte.text(true, "b.titel", "2024").contains("Geschäftsjahr 2024"))
        assertTrue(Widerspruch081Texte.text(false, "b.titel", "2024").contains("fiscal year 2024"))
        assertEquals("Zu wenig Handel für eine Aussage", Widerspruch081Texte.text(true, "o.zuWenig"))
    }
}
