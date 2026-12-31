package app.tryfolio.engine

import app.tryfolio.engine.SegmentQualitaet.SegmentGewinn
import app.tryfolio.engine.SegmentQualitaet.Stufe
import app.tryfolio.i18n.Qualitaet083Texte
import app.tryfolio.market.Firmenberichte
import app.tryfolio.market.SecBericht
import app.tryfolio.market.Xbrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// earnings per segment (excerpts of real SEC annual reports under src/test/resources/sec/gewinn_*.xml), earnings quality and coverage
// of the distribution with fixed numbers.
class Fassung083SegmentQualitaetTest {

    private fun reportOf(name: String): SecBericht.Auswertung {
        val xml = javaClass.classLoader!!.getResourceAsStream("sec/$name.xml")!!.readBytes().decodeToString()
        return Xbrl.evaluate(Xbrl.readFrom(xml.byteInputStream(), SecBericht.MAX_BYTES))!!
    }

    private fun yearFor(
        ende: String, ni: Double? = null, cf: Double? = null, ta: Double? = null, fcf: Double? = null, capex: Double? = null,
        div: Double? = null, rueck: Double? = null,
    ) = Qualitaet.Jahr(ende = ende, nettogewinn = ni, cashflow = cf, bilanzsumme = ta, freierCashflow = fcf, capex = capex, dividenden = div, rueckkauf = rueck)

    // ------------------------------------------------------------ segments from real reports

    @Test(timeout = 20_000)
    fun appleSegmentProfitsAndCorporate() {
        val b = reportOf("gewinn_apple")
        assertEquals("USD", b.gewinnWaehrung)
        assertEquals(158_063_000_000.0, b.gewinnGesamt!!, 1.0)
        assertEquals(SecBericht.FORMAT, b.format)
        assertEquals(5, b.segGewinne.size)
        val am = b.segGewinne.first { it.n == "Americas" }
        assertEquals(86_008_000_000.0, am.g, 1.0)
        assertEquals(198_083_000_000.0, am.u, 1.0)
        val e = SegmentQualitaet.topSegments(b)!!
        // Americas ahead, margin 86,008 to 198,083, share of group earnings 158,063
        assertEquals("Americas", e.zeilen[0].name)
        assertEquals(86_008.0 / 198_083.0, e.zeilen[0].marge!!, 1e-9)
        assertEquals(86_008.0 / 158_063.0, e.zeilen[0].anteil!!, 1e-9)
        // headquarters (research, corporate costs) appear as the difference: -54,405 million
        assertEquals(-54_405_000_000.0, e.nichtZugeordnet!!, 1.0)
        assertEquals(-54_405.0 / 158_063.0, e.nichtZugeordnetAnteil!!, 1e-9)
        assertEquals(1.0, e.zeilen.sumOf { it.anteil!! } + e.nichtZugeordnetAnteil!!, 1e-9)
        assertEquals(158_063.0 / 478_834.0, e.konzernMarge!!, 1e-9)
    }

    @Test(timeout = 20_000)
    fun microsoftSegmentsAddUp() {
        val b = reportOf("gewinn_microsoft")
        assertEquals(listOf("Productivity And Business Processes", "Intelligent Cloud", "More Personal Computing"), b.segGewinne.map { it.n })
        val e = SegmentQualitaet.topSegments(b)!!
        assertEquals(155_237_000_000.0, e.konzernGewinn, 1.0)
        assertNull(e.nichtZugeordnet)
        assertNull(e.nichtZugeordnetAnteil)
        assertEquals(83_879.0 / 155_237.0, e.zeilen[0].anteil!!, 1e-9)
        assertEquals(1.0, e.zeilen.sumOf { it.anteil!! }, 1e-9)
    }

    @Test(timeout = 20_000)
    fun attWithoutSubsegmentsAndCorporateAsDifference() {
        val b = reportOf("gewinn_att")
        // communication and Latin America; the sub-segments (further axis) and "Corporate And Other" are not rows
        assertEquals(2, b.segGewinne.size)
        assertEquals(27_927_000_000.0, b.segGewinne.first { it.n == "Communications" }.g, 1.0)
        assertEquals(145_000_000.0, b.segGewinne.first { it.n.startsWith("Latin America") }.g, 1.0)
        val e = SegmentQualitaet.topSegments(b)!!
        assertEquals(24_162_000_000.0, e.konzernGewinn, 1.0)
        assertEquals(24_162_000_000.0 - 28_072_000_000.0, e.nichtZugeordnet!!, 1.0)
    }

    @Test(timeout = 20_000)
    fun singleSegmentWithoutRow() {
        val b = reportOf("gewinn_netflix")
        assertEquals(13_326_603_000.0, b.gewinnGesamt!!, 1.0)
        assertEquals(1, b.segGewinne.size)
        assertNull(SegmentQualitaet.topSegments(b))
    }

    @Test(timeout = 20_000)
    fun oldEvaluationWithoutSegmentProfitsIsRecognizedAsOld() {
        val alt = SecBericht.Eintrag(bericht = SecBericht.Auswertung(form = "10-K", gesamt = 1.0))
        assertEquals(0, alt.bericht!!.format)
        assertFalse(Firmenberichte(object : app.tryfolio.market.FirmenAbruf {
            override suspend fun sec(url: String): String? = null
            override suspend fun secStream(url: String, lesen: (java.io.InputStream) -> Xbrl.Gelesen): Xbrl.Gelesen? = null
            override suspend fun fetchGleif(url: String): String? = null
        }, object : app.tryfolio.market.FirmenSpeicher {
            override fun readFrom(name: String): String? = null
            override fun writeOut(name: String, text: String) {}
        }, { 0L }).isFormatCurrent(alt))
        val neu = SecBericht.Eintrag(bericht = reportOf("gewinn_apple"))
        // saving and reading keeps the segment earnings
        val zurueck = SecBericht.readFrom(SecBericht.writeOut(SecBericht.Datei(mapOf("AAPL" to neu))))!!.werte.getValue("AAPL").bericht!!
        assertEquals(5, zurueck.segGewinne.size)
        assertEquals("USD", zurueck.gewinnWaehrung)
        assertEquals(SecBericht.FORMAT, zurueck.format)
    }

    // ------------------------------------------------------------ segments, edge cases

    @Test
    fun lossSegmentKeepsNegativeMarginAndShare() {
        val e = SegmentQualitaet.topSegments(
            listOf(SegmentGewinn("A", 100.0, 30.0), SegmentGewinn("B", 50.0, -10.0)), konzernGewinn = 15.0, konzernUmsatz = 150.0,
        )!!
        assertEquals(listOf("A", "B"), e.zeilen.map { it.name })
        assertEquals(-0.2, e.zeilen[1].marge!!, 1e-12)
        assertEquals(-10.0 / 15.0, e.zeilen[1].anteil!!, 1e-12)
        // share above 100 %: segment A brings more than the group earnings, the rest is shown as unallocated
        assertEquals(2.0, e.zeilen[0].anteil!!, 1e-12)
        assertEquals(-5.0, e.nichtZugeordnet!!, 1e-12)
        assertEquals(-5.0 / 15.0, e.nichtZugeordnetAnteil!!, 1e-12)
        assertEquals(0.1, e.konzernMarge!!, 1e-12)
    }

    @Test
    fun groupLossWithoutShares() {
        val e = SegmentQualitaet.topSegments(
            listOf(SegmentGewinn("A", 100.0, 30.0), SegmentGewinn("B", 50.0, 5.0)), konzernGewinn = -20.0, konzernUmsatz = 150.0,
        )!!
        assertNull(e.zeilen[0].anteil)
        assertNull(e.nichtZugeordnetAnteil)
        assertEquals(-55.0, e.nichtZugeordnet!!, 1e-12)
        assertEquals(0.3, e.zeilen[0].marge!!, 1e-12)
    }

    @Test
    fun singleSegmentNoGroupProfitOrInfinityNoResult() {
        assertNull(SegmentQualitaet.topSegments(listOf(SegmentGewinn("A", 100.0, 30.0)), 30.0, 100.0))
        assertNull(SegmentQualitaet.topSegments(listOf(SegmentGewinn("A", 100.0, 30.0), SegmentGewinn("B", 1.0, 1.0)), null, 100.0))
        assertNull(SegmentQualitaet.topSegments(listOf(SegmentGewinn("A", 100.0, 30.0), SegmentGewinn("B", 1.0, Double.NaN)), 31.0, 100.0))
        assertNull(SegmentQualitaet.topSegments(emptyList(), 1.0, 1.0))
    }

    @Test
    fun sumAddsUpWithinTolerance() {
        // difference 0.05 at 100 is below 0.1 %: no row
        val e = SegmentQualitaet.topSegments(listOf(SegmentGewinn("A", 10.0, 60.0), SegmentGewinn("B", 10.0, 40.05)), 100.0, 20.0)!!
        assertNull(e.nichtZugeordnet)
        // difference 0.5 at 100 is above it
        val f = SegmentQualitaet.topSegments(listOf(SegmentGewinn("A", 10.0, 60.0), SegmentGewinn("B", 10.0, 39.5)), 100.0, 20.0)!!
        assertEquals(0.5, f.nichtZugeordnet!!, 1e-12)
    }

    @Test
    fun segmentWithoutRevenueHasNoMargin() {
        val e = SegmentQualitaet.topSegments(listOf(SegmentGewinn("A", 0.0, 5.0), SegmentGewinn("B", 10.0, 5.0)), 10.0, 10.0)!!
        assertNull(e.zeilen.first { it.name == "A" }.marge)
        assertEquals(0.5, e.zeilen.first { it.name == "B" }.marge!!, 1e-12)
    }

    // ------------------------------------------------------------ Earnings quality

    @Test
    fun cashConversionAndAccrualsOverFiveYears() {
        val jahre = listOf(
            yearFor("2020-12-31", ni = 80.0, cf = 100.0, ta = 1000.0),
            yearFor("2021-12-31", ni = 100.0, cf = 90.0, ta = 1100.0),
            yearFor("2022-12-31", ni = 120.0, cf = 150.0, ta = 1200.0),
            yearFor("2023-12-31", ni = 100.0, cf = 100.0, ta = 1300.0),
            yearFor("2024-12-31", ni = 100.0, cf = 160.0, ta = 1400.0),
            yearFor("2025-12-31", ni = 150.0, cf = 130.0, ta = 1500.0),
        )
        val e = SegmentQualitaet.earningsQuality(jahre)!!
        // the last five years (2021 to 2025): cash flow 630, earnings 570
        assertEquals(5, e.conversionJahre)
        assertEquals("2021-12-31", e.conversionVon)
        assertEquals("2025-12-31", e.conversionBis)
        assertEquals(630.0 / 570.0, e.conversion!!, 1e-12)
        // accruals 2025: (150 - 130) divided by the average of the total assets 1400 and 1500
        assertEquals(20.0 / 1450.0, e.accruals!!, 1e-12)
        assertEquals("2025-12-31", e.accrualsEnde)
        assertEquals(5, e.jahre.size)
        assertEquals(90.0 / 100.0, e.jahre[0].conversion!!, 1e-12)
        assertEquals(10.0 / 1050.0, e.jahre[0].accruals!!, 1e-12)
    }

    @Test
    fun noConversionInLossYearNoAccrualsInMissingYear() {
        val jahre = listOf(
            yearFor("2022-12-31", ni = -50.0, cf = 20.0, ta = 500.0),
            // 2023 is missing: the total assets of 2022 must not serve as previous year of 2024
            yearFor("2024-12-31", ni = 40.0, cf = 60.0, ta = 600.0),
            yearFor("2025-12-31", ni = 40.0, cf = 60.0, ta = 700.0),
        )
        val e = SegmentQualitaet.earningsQuality(jahre)!!
        assertNull(e.jahre[0].conversion)
        assertNull(e.jahre[0].accruals)
        assertEquals(1.5, e.jahre[1].conversion!!, 1e-12)
        assertNull(e.jahre[1].accruals)
        assertEquals(-20.0 / 650.0, e.jahre[2].accruals!!, 1e-12)
        // sum over all three years: cash flow 140 divided by earnings 30
        assertEquals(140.0 / 30.0, e.conversion!!, 1e-12)
        assertEquals(3, e.conversionJahre)
        // without a single year with a usable value there is no result
        assertNull(SegmentQualitaet.earningsQuality(jahre.take(2).let { listOf(it[0], it[1].copy(nettogewinn = -1.0)) }))
    }

    @Test
    fun noResultWithoutAnyUsableValue() {
        assertNull(SegmentQualitaet.earningsQuality(emptyList()))
        assertNull(SegmentQualitaet.earningsQuality(listOf(yearFor("2024-12-31", ni = -5.0, cf = 5.0, ta = 100.0))))
        assertNull(SegmentQualitaet.earningsQuality(listOf(yearFor("2024-12-31", ni = 5.0, ta = 100.0))))
    }

    @Test
    fun onlyAccrualsWhenEarningsSumNotPositive() {
        val jahre = listOf(yearFor("2023-12-31", ni = 10.0, cf = 5.0, ta = 100.0), yearFor("2024-12-31", ni = -30.0, cf = 10.0, ta = 120.0))
        val e = SegmentQualitaet.earningsQuality(jahre)!!
        assertNull(e.conversion)
        assertEquals(-40.0 / 110.0, e.accruals!!, 1e-12)
    }

    // ------------------------------------------------------------ coverage

    @Test
    fun levelLimitsAreInclusive() {
        assertEquals(Stufe.GUT, SegmentQualitaet.levelOf(60.0, 100.0))
        assertEquals(Stufe.KNAPP, SegmentQualitaet.levelOf(60.01, 100.0))
        assertEquals(Stufe.KNAPP, SegmentQualitaet.levelOf(100.0, 100.0))
        assertEquals(Stufe.NICHT, SegmentQualitaet.levelOf(100.01, 100.0))
        assertEquals(Stufe.NICHT, SegmentQualitaet.levelOf(10.0, 0.0))
        assertEquals(Stufe.NICHT, SegmentQualitaet.levelOf(10.0, -5.0))
        assertEquals(Stufe.GUT, SegmentQualitaet.levelOf(0.6, 1.0))
    }

    @Test
    fun coverageSumsDividendsAndBuybacksOverYears() {
        val jahre = listOf(
            yearFor("2023-12-31", fcf = 100.0, div = 30.0, rueck = 20.0),
            yearFor("2024-12-31", fcf = 100.0, div = 40.0, rueck = 40.0),
            yearFor("2025-12-31", fcf = 200.0, div = 60.0),
        )
        val d = SegmentQualitaet.cashCoverage(jahre)!!
        assertEquals(3, d.jahre.size)
        assertEquals(0.5, d.jahre[0].quote!!, 1e-12)
        assertEquals(Stufe.GUT, d.jahre[0].stufe)
        assertEquals(0.8, d.jahre[1].quote!!, 1e-12)
        assertEquals(Stufe.KNAPP, d.jahre[1].stufe)
        assertEquals(0.3, d.jahre[2].quote!!, 1e-12)
        // sum 190 divided by 400
        assertEquals(190.0 / 400.0, d.quote!!, 1e-12)
        assertEquals(Stufe.GUT, d.stufe)
        assertTrue(d.mitRueckkauf)
    }

    @Test
    fun negativeFreeCashFlowIsNotCovered() {
        val d = SegmentQualitaet.cashCoverage(listOf(yearFor("2025-12-31", fcf = -10.0, div = 5.0)))!!
        assertNull(d.jahre[0].quote)
        assertEquals(Stufe.NICHT, d.jahre[0].stufe)
        assertNull(d.quote)
        assertEquals(Stufe.NICHT, d.stufe)
        assertFalse(d.mitRueckkauf)
        // sum of the years negative: also not covered although one year is good
        val e = SegmentQualitaet.cashCoverage(listOf(yearFor("2024-12-31", fcf = 100.0, div = 10.0), yearFor("2025-12-31", fcf = -200.0, div = 10.0)))!!
        assertEquals(Stufe.GUT, e.jahre[0].stufe)
        assertEquals(Stufe.NICHT, e.stufe)
        assertNull(e.quote)
    }

    @Test
    fun freeCashFlowFromCashFlowMinusCapexAndMissingYears() {
        val jahre = listOf(
            yearFor("2022-12-31", fcf = 50.0),
            yearFor("2023-12-31", cf = 150.0, capex = -50.0, div = 50.0),
            yearFor("2024-12-31", div = 10.0),
            yearFor("2025-12-31", fcf = 100.0, div = 100.0),
        )
        val d = SegmentQualitaet.cashCoverage(jahre)!!
        // 2022 without distribution and 2024 without free cash flow do not count
        assertEquals(listOf("2023-12-31", "2025-12-31"), d.jahre.map { it.ende })
        assertEquals(100.0, d.jahre[0].fcf, 1e-12)
        assertEquals(Stufe.KNAPP, d.jahre[1].stufe)
        assertEquals(150.0 / 200.0, d.quote!!, 1e-12)
        assertEquals(Stufe.KNAPP, d.stufe)
    }

    @Test
    fun noPayoutNoCoverageAndAtMostFiveYears() {
        assertNull(SegmentQualitaet.cashCoverage(emptyList()))
        assertNull(SegmentQualitaet.cashCoverage(listOf(yearFor("2025-12-31", fcf = 100.0, div = 0.0))))
        assertNull(SegmentQualitaet.cashCoverage(listOf(yearFor("2025-12-31", fcf = 100.0))))
        val sieben = (2019..2025).map { yearFor("$it-12-31", fcf = 100.0, div = 10.0) }
        assertEquals(listOf("2021-12-31", "2022-12-31", "2023-12-31", "2024-12-31", "2025-12-31"), SegmentQualitaet.cashCoverage(sieben)!!.jahre.map { it.ende })
    }

    // ------------------------------------------------------------ reading in the dividend

    @Test
    fun dividendFromProviderSumFirstThenCommonStock() {
        fun seriesOf(typ: String, vararg w: Pair<String, Double>) =
            """{"meta":{"type":["$typ"]},"$typ":[${w.joinToString(",") { """{"asOfDate":"${it.first}","currencyCode":"USD","reportedValue":{"raw":${it.second}}}""" }}]}"""
        val text = """{"timeseries":{"result":[""" + listOf(
            seriesOf("annualNetIncome", "2024-12-31" to 10.0, "2025-12-31" to 20.0),
            seriesOf("annualCashDividendsPaid", "2024-12-31" to -8208.0),
            seriesOf("annualCommonStockDividendPaid", "2024-12-31" to -8100.0, "2025-12-31" to -7000.0),
        ).joinToString(",") + "]}}"
        val j = Qualitaet.readFrom(text)
        assertEquals(8208.0, j[0].dividenden!!, 1e-9)
        // if the sum is missing, the value for common stock applies
        assertEquals(7000.0, j[1].dividenden!!, 1e-9)
        assertTrue("annualCashDividendsPaid" in Qualitaet.FELDER && "annualCommonStockDividendPaid" in Qualitaet.FELDER)
    }

    // ------------------------------------------------------------ report (PDF)

    private fun textsOf(d: ExportDaten, de: Boolean): List<String> =
        ExportBericht.reportOf(d, de).flatMap { s -> s.befehle.filterIsInstance<SeitenText>().map { it.text } }

    private fun reportData(branche: String = "Consumer Electronics", sektor: String = "Technology") = ExportDaten(
        symbol = "TST", name = "Testfirma", waehrung = "USD", kurs = 100.0, sektor = sektor, branche = branche,
        umsatzBericht = reportOf("gewinn_apple"), jahreWaehrung = "USD",
        jahre = listOf(
            yearFor("2024-12-31", ni = 100.0, cf = 150.0, ta = 1000.0, fcf = 100.0, div = 30.0, rueck = 40.0),
            yearFor("2025-12-31", ni = 120.0, cf = 130.0, ta = 1100.0, fcf = 100.0, div = 30.0, rueck = 90.0),
        ),
        dividende = DividendenUeberblick.Werte(1.0, 1.0, null, 30.0, null, null, listOf(2023 to 0.9, 2024 to 1.0)),
    )

    @Test(timeout = 60_000)
    fun reportShowsSegmentProfitQualityAndCoverage() {
        for (de in listOf(true, false)) {
            val t = textsOf(reportData(), de)
            fun tx(k: String, vararg w: String) = Qualitaet083Texte.text(de, k, *w)
            assertTrue(t.any { it.startsWith(tx("seg.titel")) })
            assertTrue(t.contains(tx("seg.nichtZugeordnet")))
            assertTrue(t.contains(tx("seg.konzern")))
            assertTrue(t.contains(tx("eq.titel")))
            assertTrue(t.contains(tx("eq.conv")))
            assertTrue(t.contains(tx("dk.label")))
            // 2025: distribution 120 with free cash flow 100, together with 2024 (190 to 200) tight
            assertTrue(t.contains(tx("dk.wert", if (de) "95 %" else "95%", tx("dk.stufe.KNAPP"))) || t.any { it.contains(tx("dk.stufe.KNAPP")) })
            assertTrue(t.contains(tx("dk.info")) || t.any { it.contains("Not investment advice") || it.contains("keine Anlageberatung") })
        }
    }

    @Test(timeout = 60_000)
    fun reportOmitsQualityAndCoverageForBanks() {
        val t = textsOf(reportData(branche = "Banks - Regional", sektor = "Financial Services"), true)
        assertFalse(t.contains(Qualitaet083Texte.text(true, "eq.titel")))
        assertFalse(t.contains(Qualitaet083Texte.text(true, "dk.label")))
        // segment earnings apply to every company with a report
        assertTrue(t.any { it.startsWith(Qualitaet083Texte.text(true, "seg.titel")) })
    }

    // ------------------------------------------------------------ Texts

    @Test
    fun germanAndEnglishTextsWithSameKeys() {
        assertEquals(Qualitaet083Texte.keyOf(true), Qualitaet083Texte.keyOf(false))
        assertTrue(Qualitaet083Texte.text(true, "dk.hint").contains("keine Anlageberatung"))
        assertTrue(Qualitaet083Texte.text(false, "dk.hint").contains("not investment advice"))
        assertEquals("63 %  knapp", Qualitaet083Texte.text(true, "dk.wert", "63 %", "knapp"))
        assertNotNull(Qualitaet083Texte.text(false, "seg.info").takeIf { it.isNotBlank() })
    }
}
