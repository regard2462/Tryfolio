package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.BranchenPeer.Kennzahl
import app.tryfolio.engine.Historie078.Art
import app.tryfolio.engine.Historie078.Basis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 0.87: sector comparison from SEC frames. Median, percentiles, rank, frames parser, ticker list, sector, table of peer companies and the
// switch for outliers in the company's own history. All numbers and companies are made up, no network.
class Fassung087BranchenPeerTest {

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()

    // ------------------------------------------------------------ median and percentiles

    @Test fun medianOddAndEvenCount() {
        assertEquals(3.0, BranchenPeer.median(listOf(5.0, 1.0, 3.0))!!, 1e-12)
        assertEquals(2.5, BranchenPeer.median(listOf(4.0, 1.0, 3.0, 2.0))!!, 1e-12)
        assertEquals(7.0, BranchenPeer.median(listOf(7.0))!!, 1e-12)
    }

    @Test fun medianDropsMissingAndInfiniteValues() {
        assertEquals(2.0, BranchenPeer.median(listOf(null, 1.0, Double.NaN, 3.0, Double.POSITIVE_INFINITY, 2.0))!!, 1e-12)
        assertNull(BranchenPeer.median(emptyList()))
        assertNull(BranchenPeer.median(listOf(null, null)))
    }

    @Test fun medianWithMinimumCount() {
        assertNull(BranchenPeer.median(listOf(1.0, 3.0), mindest = 3))
        assertEquals(2.0, BranchenPeer.median(listOf(1.0, 2.0, 9.0), mindest = 3)!!, 1e-12)
    }

    @Test fun percentilesAreLinearlyInterpolated() {
        val l = (1..9).map { it.toDouble() }
        assertEquals(3.0, BranchenPeer.percentileOf(l, 0.25)!!, 1e-12)
        assertEquals(5.0, BranchenPeer.percentileOf(l, 0.5)!!, 1e-12)
        assertEquals(7.0, BranchenPeer.percentileOf(l, 0.75)!!, 1e-12)
        // Between two values: 25 percent of four values lies at position 0.75
        assertEquals(1.75, BranchenPeer.percentileOf(listOf(1.0, 2.0, 3.0, 4.0), 0.25)!!, 1e-12)
        assertEquals(1.0, BranchenPeer.percentileOf(l, -1.0)!!, 1e-12)
        assertEquals(9.0, BranchenPeer.percentileOf(l, 2.0)!!, 1e-12)
        assertNull(BranchenPeer.percentileOf(emptyList(), 0.5))
    }

    @Test fun distributionNeedsAtLeastEightValues() {
        assertNull(BranchenPeer.distributionOf((1..7).map { it.toDouble() }))
        val v = BranchenPeer.distributionOf((1..9).map { it.toDouble() })!!
        assertEquals(9, v.n)
        assertEquals(3.0, v.p25, 1e-12)
        assertEquals(5.0, v.median, 1e-12)
        assertEquals(7.0, v.p75, 1e-12)
        assertEquals(1.0, v.min, 0.0)
        assertEquals(9.0, v.max, 0.0)
        assertNotNull(BranchenPeer.distributionOf(listOf(1.0, 2.0, 3.0), mindest = 3))
    }

    // ------------------------------------------------------------ rank

    @Test fun rankWhenLowerIsBetter() {
        val peers = (1..10).map { it * 2.0 } // 2 to 20
        val r = BranchenPeer.rankOf(peers, 5.0, hoeherBesser = false)!!
        // Two companies (2 and 4) are lower, so place 3 of 11
        assertEquals(3, r.platz)
        assertEquals(11, r.von)
        assertEquals(1, BranchenPeer.rankOf(peers, 1.0, false)!!.platz)
        assertEquals(11, BranchenPeer.rankOf(peers, 99.0, false)!!.platz)
    }

    @Test fun rankWhenHigherIsBetter() {
        val peers = (1..10).map { it * 2.0 }
        assertEquals(1, BranchenPeer.rankOf(peers, 25.0, hoeherBesser = true)!!.platz)
        assertEquals(11, BranchenPeer.rankOf(peers, 1.0, hoeherBesser = true)!!.platz)
        assertEquals(4, BranchenPeer.rankOf(peers, 15.0, hoeherBesser = true)!!.platz)
    }

    @Test fun equalValuesShareTheBetterRank() {
        val peers = listOf(10.0, 10.0, 10.0, 20.0, 20.0, 30.0, 30.0, 40.0)
        assertEquals(1, BranchenPeer.rankOf(peers, 10.0, false)!!.platz)
        assertEquals(4, BranchenPeer.rankOf(peers, 20.0, false)!!.platz)
    }

    @Test fun rankWithoutEnoughPeersOrOwnValue() {
        assertNull(BranchenPeer.rankOf(listOf(1.0, 2.0, 3.0), 2.0, false))
        assertNotNull(BranchenPeer.rankOf(listOf(1.0, 2.0, 3.0), 2.0, false, mindest = 3))
        assertNull(BranchenPeer.rankOf((1..10).map { it.toDouble() }, Double.NaN, false))
        // Missing values of the peer companies are not counted
        val r = BranchenPeer.rankOf((1..10).map { it.toDouble() } + listOf(null, null), 5.5, false)!!
        assertEquals(6, r.platz)
        assertEquals(11, r.von)
    }

    @Test fun shareBehindCountsThePeers() {
        assertEquals(100.0, BranchenPeer.Rang(1, 11).anteilDahinter, 1e-9)
        assertEquals(0.0, BranchenPeer.Rang(11, 11).anteilDahinter, 1e-9)
        assertEquals(50.0, BranchenPeer.Rang(6, 11).anteilDahinter, 1e-9)
    }

    @Test fun validPlausibilityLimits() {
        assertTrue(BranchenPeer.validated(Kennzahl.KGV, 25.0))
        assertFalse(BranchenPeer.validated(Kennzahl.KGV, -3.0))
        assertFalse(BranchenPeer.validated(Kennzahl.KGV, Historie078.upperCap(Art.KGV) + 1))
        assertFalse(BranchenPeer.validated(Kennzahl.KBV, 0.0))
        assertTrue(BranchenPeer.validated(Kennzahl.ROE, -40.0))
        assertFalse(BranchenPeer.validated(Kennzahl.WACHSTUM, 50_000.0))
        assertFalse(BranchenPeer.validated(Kennzahl.ROE, null))
    }

    // ------------------------------------------------------------ frames parser

    private val frames = """
        {"taxonomy":"us-gaap","tag":"Revenues","ccp":"CY2025","uom":"USD","label":"Revenues","pts":4,"data":[
          {"accn":"a1","cik":320193,"entityName":"ALPHA INC","loc":"US-CA","start":"2025-01-01","end":"2025-12-31","val":1000},
          {"accn":"a2","cik":789019,"entityName":"BETA CORP","loc":"US-WA","start":"2024-07-01","end":"2025-06-30","val":2500.5},
          {"accn":"a3","cik":320193,"entityName":"ALPHA INC","loc":"US-CA","start":"2025-01-01","end":"2026-01-31","val":1100},
          {"accn":"a4","cik":"x","entityName":"KAPUTT","val":5},
          {"accn":"a5","cik":42,"entityName":"OHNE WERT","end":"2025-12-31"}
        ]}
    """.trimIndent()

    @Test fun framesParserReadsLatestEntryPerCompany() {
        val l = BranchenPeer.parseFrames(frames)
        assertEquals(2, l.size)
        val alpha = l.first { it.cik == 320193L }
        assertEquals(1100.0, alpha.wert, 0.0)
        assertEquals(dayOf("2026-01-31"), alpha.ende)
        assertEquals(2500.5, BranchenPeer.cardOf(l)[789019L]!!, 0.0)
    }

    @Test fun framesParserOnGarbageOrEmpty() {
        assertTrue(BranchenPeer.parseFrames("").isEmpty())
        assertTrue(BranchenPeer.parseFrames("<html>403</html>").isEmpty())
        assertTrue(BranchenPeer.parseFrames("""{"data":[]}""").isEmpty())
        assertTrue(BranchenPeer.parseFrames("""{"pts":0}""").isEmpty())
    }

    @Test fun framesUrlsAndPeriods() {
        assertEquals(
            "https://data.sec.gov/api/xbrl/frames/us-gaap/EarningsPerShareDiluted/USD-per-shares/CY2025.json",
            BranchenPeer.framesUrl("us-gaap", "EarningsPerShareDiluted", "USD-per-shares", BranchenPeer.annualPeriod(2025)),
        )
        assertEquals("CY2025Q4I", BranchenPeer.instantPeriod(2025))
        assertEquals(2025, BranchenPeer.frameYear(LocalDate.of(2026, 12, 7)))
        assertEquals(2024, BranchenPeer.frameYear(LocalDate.of(2025, 1, 2)))
    }

    // ------------------------------------------------------------ ticker, sector, sector list

    private val kuerzel = """{"0":{"cik_str":1045810,"ticker":"NVDA","title":"NVIDIA CORP"},"1":{"cik_str":320193,"ticker":"AAPL","title":"Apple Inc."},""" +
        """"2":{"cik_str":1067983,"ticker":"BRK-B","title":"BERKSHIRE"},"3":{"cik_str":1067983,"ticker":"BRK-A","title":"BERKSHIRE"}}"""

    @Test fun tickerListKeepsOrderAndTakesFirstPerCompany() {
        val l = BranchenPeer.parseTickerList(kuerzel)
        assertEquals(listOf(1045810L to "NVDA", 320193L to "AAPL", 1067983L to "BRK-B"), l)
        val alle = BranchenPeer.parseTickerList(kuerzel, nurStamm = false)
        assertEquals(4, alle.size)
        assertEquals(320193L, BranchenPeer.cikForTicker(alle, "aapl"))
        assertEquals(1067983L, BranchenPeer.cikForTicker(alle, "BRK.B"))
        assertEquals(1067983L, BranchenPeer.cikForTicker(alle, "BRK-A"))
        assertNull(BranchenPeer.cikForTicker(alle, "SAP.DE"))
    }

    @Test fun preferredAndWarrantsAreNoCommonTicker() {
        for (k in listOf("SMCIP", "AIMDW", "HPE-PC", "PBI-PB", "XYZ-WS", "ABCDU", "ABC-RT")) assertTrue(k, BranchenPeer.isSecondaryTicker(k))
        for (k in listOf("AAPL", "BRK-B", "BF-B", "SMCI", "CREAY", "TSM", "PAR", "NATL", "P")) assertFalse(k, BranchenPeer.isSecondaryTicker(k))
        val text = """{"0":{"cik_str":1,"ticker":"SMCIP","title":"x"},"1":{"cik_str":1,"ticker":"SMCI","title":"x"},"2":{"cik_str":2,"ticker":"HPE-PC","title":"y"}}"""
        // Per company the primary ticker, companies with only a secondary ticker are missing
        assertEquals(listOf(1L to "SMCI"), BranchenPeer.parseTickerList(text))
        assertEquals(3, BranchenPeer.parseTickerList(text, nurStamm = false).size)
    }

    @Test fun industryFromTheFilingList() {
        val b = BranchenPeer.parseIndustry("""{"cik":"0000320193","sic":"3571","sicDescription":"Electronic Computers","name":"Apple Inc."}""")!!
        assertEquals("3571", b.sic)
        assertEquals("Electronic Computers", b.beschreibung)
        assertNull(BranchenPeer.parseIndustry("""{"sic":"","sicDescription":""}"""))
        assertNull(BranchenPeer.parseIndustry("""{"name":"x"}"""))
        assertNull(BranchenPeer.parseIndustry("keine Antwort"))
    }

    @Test fun industryPageReadsTheIds() {
        val atom = """<feed><entry><content><company-info><cik>0000861289</cik><name>A</name><sic>3571</sic></company-info></content></entry>
            <entry><content><company-info><cik>0000352869</cik><name>B</name><sic>3571</sic></company-info></content></entry></feed>"""
        assertEquals(listOf(861289L, 352869L), BranchenPeer.parseIndustryPage(atom))
        assertTrue(BranchenPeer.parseIndustryPage("").isEmpty())
        assertTrue(BranchenPeer.industryListUrl("3571", 100).contains("SIC=3571") && BranchenPeer.industryListUrl("3571", 100).contains("start=100"))
    }

    @Test fun yearCandidatesAndCoverage() {
        assertEquals(listOf(2025, 2024), BranchenPeer.yearCandidates(LocalDate.of(2026, 12, 7)))
        // In January the previous year is hardly reported yet: the year only applies from half of the peer companies (and eight values) on
        assertFalse(BranchenPeer.isCoverageSufficient(12, 100))
        assertFalse(BranchenPeer.isCoverageSufficient(7, 10))
        assertTrue(BranchenPeer.isCoverageSufficient(50, 100))
        assertTrue(BranchenPeer.isCoverageSufficient(9, 12))
        assertFalse(BranchenPeer.isCoverageSufficient(0, 0))
    }

    @Test fun sicCodeLevelsAndDisplay() {
        assertEquals(listOf("3571"), BranchenPeer.sicCodes("3571"))
        assertEquals((3570..3579).map { it.toString() }, BranchenPeer.sicCodes("357"))
        assertEquals(100, BranchenPeer.sicCodes("35").size)
        assertEquals("3500", BranchenPeer.sicCodes("35").first())
        assertEquals("3599", BranchenPeer.sicCodes("35").last())
        assertEquals("0100", BranchenPeer.sicCodes("01").first())
        assertTrue(BranchenPeer.sicCodes("").isEmpty())
        assertTrue(BranchenPeer.sicCodes("12345").isEmpty())
        assertTrue(BranchenPeer.sicCodes("35a").isEmpty())
        assertEquals(listOf("3571", "357", "35"), BranchenPeer.sicLevels("3571"))
        assertEquals("357x", BranchenPeer.sicDisplay("357"))
        assertEquals("3571", BranchenPeer.sicDisplay("3571"))
        assertEquals("35xx", BranchenPeer.sicDisplay("35"))
    }

    @Test fun peerListHasCompanyFirstAndAtMostLimit() {
        val alle = (1L..2000L).map { it to "T$it" }
        val l = BranchenPeer.peerList((1L..2000L).toList(), alle, 250L)
        assertEquals(250L, l.first().first)
        assertEquals(BranchenPeer.MAX_PEERS + 1, l.size)
        assertEquals(1L, l[1].first)
        // Companies of the sector without a ticker today drop out
        val klein = BranchenPeer.peerList(listOf(1L, 2L, 5000L), alle, 1L)
        assertEquals(listOf(1L, 2L), klein.map { it.first })
    }

    // ------------------------------------------------------------ Table

    private fun inputFor() = BranchenPeer.Eingabe(
        gewinn = mapOf(1L to 100.0, 2L to -10.0, 3L to 30.0),
        cashflow = mapOf(1L to 200.0, 2L to 50.0, 3L to -5.0),
        eigenkapital = mapOf(1L to 500.0, 2L to 100.0, 3L to 0.0),
        umsatz = mapOf(1L to 1100.0, 2L to 400.0, 3L to 300.0),
        umsatzVorjahr = mapOf(1L to 1000.0, 2L to 500.0),
        marktwert = mapOf(1L to 2000.0, 2L to 800.0, 3L to 300.0),
    )

    @Test fun rowsComputeMultiplesReturnAndGrowth() {
        val z = BranchenPeer.linesFor(inputFor(), listOf(1L, 2L, 3L, 4L))
        assertEquals(4, z.size)
        val a = z[0]
        assertEquals(20.0, a.valueFor(Kennzahl.KGV)!!, 1e-9)
        assertEquals(2000.0 / 1100.0, a.valueFor(Kennzahl.KUV)!!, 1e-9)
        assertEquals(10.0, a.valueFor(Kennzahl.KCV)!!, 1e-9)
        assertEquals(4.0, a.valueFor(Kennzahl.KBV)!!, 1e-9)
        assertEquals(20.0, a.valueFor(Kennzahl.ROE)!!, 1e-9)
        assertEquals(10.0, a.valueFor(Kennzahl.WACHSTUM)!!, 1e-9)
    }

    @Test fun peIsMarketCapOverNetIncomeWithoutPrice() {
        // Company 3: 300 divided by 30. EPS from frames would be too high after a stock split following that year, the market value is not
        val z = BranchenPeer.linesFor(inputFor(), listOf(3L))
        assertEquals(10.0, z[0].valueFor(Kennzahl.KGV)!!, 1e-9)
        // Without market value there are no multiples, return and growth remain
        val ohne = BranchenPeer.linesFor(BranchenPeer.Eingabe(mapOf(1L to 100.0), emptyMap(), mapOf(1L to 500.0), mapOf(1L to 1100.0), mapOf(1L to 1000.0), emptyMap()), listOf(1L))[0]
        assertNull(ohne.valueFor(Kennzahl.KGV))
        assertNull(ohne.valueFor(Kennzahl.KBV))
        assertEquals(20.0, ohne.valueFor(Kennzahl.ROE)!!, 1e-9)
        assertEquals(10.0, ohne.valueFor(Kennzahl.WACHSTUM)!!, 1e-9)
    }

    @Test fun lossAndNegativeDenominatorsGiveNoMultiple() {
        val z = BranchenPeer.linesFor(inputFor(), listOf(2L, 3L, 4L))
        // Company 2: loss, no P/E, but P/S, P/CF, P/B and a negative return on equity
        assertNull(z[0].valueFor(Kennzahl.KGV))
        assertNotNull(z[0].valueFor(Kennzahl.KUV))
        assertEquals(-10.0, z[0].valueFor(Kennzahl.ROE)!!, 1e-9)
        assertEquals(-20.0, z[0].valueFor(Kennzahl.WACHSTUM)!!, 1e-9)
        // Company 3: negative cash flow and zero equity, prior-year revenue is missing
        assertNull(z[1].valueFor(Kennzahl.KCV))
        assertNull(z[1].valueFor(Kennzahl.KBV))
        assertNull(z[1].valueFor(Kennzahl.ROE))
        assertNull(z[1].valueFor(Kennzahl.WACHSTUM))
        // Company 4: no data at all
        assertTrue(z[2].werte.all { it == null })
        assertEquals(Kennzahl.entries.size, z[2].werte.size)
    }

    @Test fun tableSurvivesStorageText() {
        val t = BranchenPeer.Tabelle("3571", "Electronic Computers | Test; mehr", 2025, BranchenPeer.linesFor(inputFor(), listOf(1L, 2L, 3L)))
        val text = BranchenPeer.serializePeerTable(t)
        assertFalse(text.contains('\n'))
        val l = BranchenPeer.parsePeerTable(text)!!
        assertEquals("3571", l.sic)
        assertEquals(2025, l.jahr)
        assertEquals(3, l.zeilen.size)
        assertEquals(20.0, l.zeilen[0].valueFor(Kennzahl.KGV)!!, 1e-3)
        assertNull(l.zeilen[1].valueFor(Kennzahl.KGV))
        assertNull(BranchenPeer.parsePeerTable("v2|3571|2025|x|"))
        assertNull(BranchenPeer.parsePeerTable("Muell"))
    }

    // ------------------------------------------------------------ Evaluation

    private fun tableOf(): BranchenPeer.Tabelle {
        // Ten peer companies with P/E 10 to 19, ROE 5 to 14, P/B 1 to 10, growth 0 to 9, plus company 99 itself
        val peers = (0 until 10).map { i ->
            BranchenPeer.Zeile(
                100L + i,
                listOf(10.0 + i, 1.0, 5.0, 1.0 + i, 5.0 + i, i.toDouble()),
            )
        }
        val eigen = BranchenPeer.Zeile(99L, listOf(12.5, 2.0, 5.0, 3.5, 12.0, 4.5))
        return BranchenPeer.Tabelle("3571", "Electronic Computers", 2025, listOf(eigen) + peers)
    }

    @Test fun evaluationExcludesCompanyFromDistribution() {
        val e = BranchenPeer.evaluate(tableOf(), 99L)!!
        assertEquals(10, e.anzahl)
        val kgv = e.verteilungen[Kennzahl.KGV]!!
        assertEquals(10, kgv.n)
        assertEquals(14.5, kgv.median, 1e-9)
        assertEquals(12.25, kgv.p25, 1e-9)
        assertEquals(16.75, kgv.p75, 1e-9)
        assertEquals(12.5, e.eigene[Kennzahl.KGV]!!, 0.0)
    }

    @Test fun evaluationRanksOnlyCoreMetrics() {
        val e = BranchenPeer.evaluate(tableOf(), 99L)!!
        // P/E 12.5: two companies (10, 11, 12) are lower, three companies: 10, 11, 12, so place 4 of 11
        assertEquals(4, e.raenge[Kennzahl.KGV]!!.platz)
        assertEquals(11, e.raenge[Kennzahl.KGV]!!.von)
        // ROE 12: higher is better, 13 and 14 are better, so place 3
        assertEquals(3, e.raenge[Kennzahl.ROE]!!.platz)
        // P/B 3.5, lower is better: 1, 2, 3 are lower, so place 4
        assertEquals(4, e.raenge[Kennzahl.KBV]!!.platz)
        // Growth 4.5: 5 to 9 are better, so place 6
        assertEquals(6, e.raenge[Kennzahl.WACHSTUM]!!.platz)
        assertFalse(e.raenge.containsKey(Kennzahl.KUV))
        assertFalse(e.raenge.containsKey(Kennzahl.KCV))
    }

    @Test fun evaluationWithoutOwnRowHasNoRanks() {
        val e = BranchenPeer.evaluate(tableOf(), 12345L)!!
        assertTrue(e.raenge.isEmpty())
        assertTrue(e.eigene.isEmpty())
        assertEquals(11, e.anzahl)
    }

    @Test fun evaluationWithoutEnoughPeersGivesNothing() {
        val klein = BranchenPeer.Tabelle("3571", "x", 2025, tableOf().zeilen.take(5))
        assertNull(BranchenPeer.evaluate(klein, 99L))
        // If a metric is missing for most companies, only that metric is missing
        val luecke = BranchenPeer.Tabelle("3571", "x", 2025, tableOf().zeilen.mapIndexed { i, z -> if (i > 3) BranchenPeer.Zeile(z.cik, z.werte.mapIndexed { j, w -> if (j == Kennzahl.ROE.ordinal) null else w }) else z })
        val e = BranchenPeer.evaluate(luecke, 99L)!!
        assertFalse(e.verteilungen.containsKey(Kennzahl.ROE))
        assertTrue(e.verteilungen.containsKey(Kennzahl.KGV))
    }

    // ------------------------------------------------------------ outliers in the own history

    private fun pricesOf(von: String, bis: String, wert: Double = 100.0): List<Candle> {
        var t = dayOf(von)
        val ende = dayOf(bis)
        val aus = ArrayList<Candle>()
        while (t <= ende) { aus += Candle(t * 86_400_000L, wert, wert, wert, wert); t++ }
        return aus
    }

    // Quarters with EPS 5 (P/E 20), the quarter in March 2022 with 1 (P/E 100)
    private fun basisWithOutlier(): List<Basis> =
        (2018..2023).flatMap { j -> listOf("03-31", "06-30", "09-30", "12-31").map { md ->
            val t = dayOf("$j-$md")
            Basis(t, if (j == 2022 && md == "03-31") 1.0 else 5.0, null, null, null, null, null, null, t + 30)
        } }

    @Test fun outlierToggleRemovesAllUnusualReports() {
        val b = basisWithOutlier()
        val k = pricesOf("2018-01-01", "2023-12-31")
        val v = Historie078.historyOf(Art.KGV, b, k, 1.0, 100.0, 20.0)!!
        assertEquals(1, v.auffaellig.size)
        assertEquals(dayOf("2022-03-31"), v.auffaellig[0].tag)
        assertFalse(Historie078.areOutliersHidden(v.auffaellig, emptySet()))
        val aus = Historie078.toggleOutliers(v.auffaellig, emptySet(), an = true)
        assertEquals(setOf(dayOf("2022-03-31")), aus)
        assertTrue(Historie078.areOutliersHidden(v.auffaellig, aus))
        // Without the outlier there are fewer grid points, and the maximum is no longer the P/E 100
        val ohne = Historie078.historyOf(Art.KGV, b, k, 1.0, 100.0, 20.0, aus)!!
        assertTrue(ohne.raster.size < v.raster.size)
        assertEquals(100.0, v.spanne!!.max, 1e-9)
        assertEquals(20.0, ohne.spanne!!.max, 1e-9)
        assertEquals(listOf(dayOf("2022-03-31")), ohne.ausgeblendet)
    }

    @Test fun outlierToggleKeepsSelectedAndSwitchesBack() {
        val auff = listOf(Historie078.Punkt(10L, 90.0), Historie078.Punkt(20L, 80.0))
        // One report was already hidden individually, plus an unrelated day
        val schon = setOf(10L, 777L)
        val an = Historie078.toggleOutliers(auff, schon, true)
        assertEquals(setOf(10L, 20L, 777L), an)
        assertTrue(Historie078.areOutliersHidden(auff, an))
        val aus = Historie078.toggleOutliers(auff, an, false)
        assertEquals(setOf(777L), aus)
        assertFalse(Historie078.areOutliersHidden(auff, aus))
        // Without conspicuous reports there is nothing to toggle
        assertFalse(Historie078.areOutliersHidden(emptyList(), setOf(1L)))
        assertEquals(setOf(1L), Historie078.toggleOutliers(emptyList(), setOf(1L), true))
    }

    @Test fun rangeMedianStaysMiddleWithoutOutliers() {
        val b = basisWithOutlier()
        val k = pricesOf("2018-01-01", "2023-12-31")
        val ohne = Historie078.historyOf(Art.KGV, b, k, 1.0, 100.0, 20.0, setOf(dayOf("2022-03-31")))!!
        assertEquals(20.0, ohne.spanne!!.median, 1e-9)
        assertEquals(20.0, ohne.spanne!!.unten, 1e-9)
        assertEquals(20.0, ohne.spanne!!.oben, 1e-9)
    }
}
