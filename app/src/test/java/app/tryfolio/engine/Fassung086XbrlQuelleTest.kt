package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Historie078.Art
import app.tryfolio.engine.Historie078.Basis
import app.tryfolio.engine.Historie078.Fakt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 0.86: version of the XBRL values (first or last reported), change of the revenue concept 2018, source per value, IFRS (ifrs-full) and
// the history of the valuation band on a weekly grid. All numbers and companies are made up.
class Fassung086XbrlQuelleTest {

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()
    private fun ms(s: String) = dayOf(s) * 86_400_000L

    // ------------------------------------------------------------ helpers for companyfacts and companyconcept

    private fun entryFor(start: String?, end: String, v: Double, filed: String, form: String, accn: String, fp: String = "FY") =
        "{" + (if (start != null) "\"start\":\"$start\"," else "") + "\"end\":\"$end\",\"val\":$v,\"accn\":\"$accn\",\"fy\":2020,\"fp\":\"$fp\",\"form\":\"$form\",\"filed\":\"$filed\"}"

    private fun xbrlConcept(einheit: String, vararg e: String) = "\"units\":{\"$einheit\":[${e.joinToString(",")}]}"

    private fun concept(einheit: String, vararg e: String) = "{" + xbrlConcept(einheit, *e) + "}"

    private fun parseCompanyFacts(namensraum: String, begriffe: Map<String, String>, name: String = "Testfirma AG") =
        "{\"entityName\":\"$name\",\"facts\":{\"$namensraum\":{" + begriffe.entries.joinToString(",") { "\"${it.key}\":{${it.value}}" } + "}}}"

    // ------------------------------------------------------------ version: first vs. last

    @Test fun perTakesFirstOrLastReported() {
        data class E(val k: String, val v: Double, val t: Long)
        val l = listOf(E("a", 100.0, 10), E("a", 105.0, 30), E("b", 7.0, 5))
        val zuerst = XbrlFassung.je(l, XbrlFassung.Regel.ZUERST, { it.k }) { it.t }
        val zuletzt = XbrlFassung.je(l, XbrlFassung.Regel.ZULETZT, { it.k }) { it.t }
        assertEquals(100.0, zuerst.getValue("a").v, 0.0)
        assertEquals(105.0, zuletzt.getValue("a").v, 0.0)
        assertEquals(7.0, zuerst.getValue("b").v, 0.0)
        // Same filing date: ZUERST keeps the first, ZULETZT takes the later one in the list
        val gleich = listOf(E("a", 1.0, 10), E("a", 2.0, 10))
        assertEquals(1.0, XbrlFassung.je(gleich, XbrlFassung.Regel.ZUERST, { it.k }) { it.t }.getValue("a").v, 0.0)
        assertEquals(2.0, XbrlFassung.je(gleich, XbrlFassung.Regel.ZULETZT, { it.k }) { it.t }.getValue("a").v, 0.0)
    }

    @Test fun fillingKeepsFirstPriorityAndFillsGaps() {
        val neu = mapOf(2018 to "n18", 2019 to "n19")
        val alt = mapOf(2016 to "a16", 2017 to "a17", 2018 to "a18")
        val m = XbrlFassung.mergeByPriority(neu, alt)
        assertEquals(listOf(2018, 2019, 2016, 2017), m.keys.toList())
        assertEquals("n18", m[2018])
        assertEquals("a16", m[2016])
    }

    @Test fun reviewTakesFirstReportedValueHistoryTheLast() {
        // The same fiscal year 2019: 100 in the 10-K 2019, corrected to 105 as comparative value in the 10-K 2020
        val liste = arrayOf(
            entryFor("2019-01-01", "2019-12-31", 100.0, "2020-02-10", "10-K", "A1"),
            entryFor("2020-01-01", "2020-12-31", 120.0, "2021-02-10", "10-K", "A2"),
            entryFor("2019-01-01", "2019-12-31", 105.0, "2021-02-10", "10-K", "A2"),
        )
        val text = parseCompanyFacts("us-gaap", mapOf("Revenues" to xbrlConcept("USD", *liste)))
        val (name, abschluesse) = FinderRueckblick.statementsFromFacts(text)!!
        assertEquals("Testfirma AG", name)
        val a2019 = abschluesse.first { it.ende == "2019-12-31" }
        assertEquals(100.0, a2019.felder.getValue(FinderRueckblick.Feld.UMSATZ).wert, 0.0)
        assertEquals(dayOf("2020-02-10"), a2019.felder.getValue(FinderRueckblick.Feld.UMSATZ).bekannt)
        // The valuation history reads the same filing with the last reported value
        val f = Historie078.parseFacts(concept("USD", *liste), "USD")
        assertEquals(105.0, f.first { it.ende == dayOf("2019-12-31") }.wert, 0.0)
        assertEquals("A2", f.first { it.ende == dayOf("2019-12-31") }.accn)
        assertEquals("10-K", f.first { it.ende == dayOf("2019-12-31") }.form)
        assertEquals(XbrlFassung.Regel.ZUERST, FinderRueckblick.FASSUNG)
        assertEquals(XbrlFassung.Regel.ZULETZT, Historie078.FASSUNG)
    }

    // ------------------------------------------------------------ change of the revenue concept 2018

    private fun yearFor(v: Double, j: Int, filed: String, accn: String) = Fakt(dayOf("$j-01-01"), dayOf("$j-12-31"), v, dayOf(filed), "10-K", "FY", accn)
    private fun ytd(v: Double, j: Int, bis: String, filed: String, accn: String) = Fakt(dayOf("$j-01-01"), dayOf("$j-$bis"), v, dayOf(filed), "10-Q", "Q", accn)

    private val alterBegriff = listOf(
        yearFor(900.0, 2016, "2017-02-20", "B16"), yearFor(1000.0, 2017, "2018-02-20", "B17"),
        ytd(230.0, 2017, "03-31", "2017-05-01", "Q117"), ytd(480.0, 2017, "06-30", "2017-08-01", "Q217"), ytd(740.0, 2017, "09-30", "2017-11-01", "Q317"),
    )

    // New concept from 2018: the prior year 2017 is only there as an annual value (1020, restated in the 10-K 2018), the 2017 quarters are missing
    private val neuerBegriff = listOf(
        yearFor(1020.0, 2017, "2019-02-20", "N17"), yearFor(1200.0, 2018, "2019-02-20", "N18"),
        ytd(290.0, 2018, "03-31", "2018-05-01", "Q118"), ytd(600.0, 2018, "06-30", "2018-08-01", "Q218"), ytd(920.0, 2018, "09-30", "2018-11-01", "Q318"),
    )

    @Test fun revenueSeriesSpansConceptChangeWithoutGap() {
        // Old way: TTM per concept, then mixed. At the three quarter ends of 2018 the prior-year quarter is missing in the new concept.
        val altWeg = Historie078.joinTogether(Historie078.ttm(neuerBegriff), Historie078.ttm(alterBegriff)).map { it.tag }
        assertFalse(dayOf("2018-03-31") in altWeg)
        assertFalse(dayOf("2018-09-30") in altWeg)
        // New way: first the facts of both concepts together (new concept takes precedence), then the TTM
        val ttm = Historie078.ttm(Historie078.mergeFacts(neuerBegriff, alterBegriff))
        val je = ttm.associate { it.tag to it.wert }
        // One point per period end, no double counting
        assertEquals(ttm.size, ttm.map { it.tag }.distinct().size)
        // Year 2017 is in both concepts: the new one (1020) applies, not the sum
        assertEquals(1020.0, je.getValue(dayOf("2017-12-31")), 1e-9)
        // 2018 up to 31.3.: year 2017 plus quarter 2018 minus quarter 2017 (old concept)
        assertEquals(1020.0 + 290.0 - 230.0, je.getValue(dayOf("2018-03-31")), 1e-9)
        assertEquals(1020.0 + 600.0 - 480.0, je.getValue(dayOf("2018-06-30")), 1e-9)
        assertEquals(1020.0 + 920.0 - 740.0, je.getValue(dayOf("2018-09-30")), 1e-9)
        assertEquals(1200.0, je.getValue(dayOf("2018-12-31")), 1e-9)
        // Gapless: all five period ends from end of 2017 to end of 2018
        for (e in listOf("2017-12-31", "2018-03-31", "2018-06-30", "2018-09-30", "2018-12-31")) assertTrue(e, dayOf(e) in je)
    }

    @Test fun capitalAllocationFillsRevenueGapsFromOldConcept() {
        fun p(beginn: String, ende: String, w: Double, konto: String, eingang: String) = Kapitalverwendung.Punkt(beginn, ende, w, "10-K", eingang, konto)
        val m = HashMap<String, List<Kapitalverwendung.Punkt>>()
        m["SalesRevenueNet"] = listOf(
            p("2016-01-01", "2016-12-31", 1000.0, "S16", "2017-02-01"), p("2017-01-01", "2017-12-31", 1100.0, "S17", "2018-02-01"),
        )
        m["Revenues"] = listOf(p("2018-01-01", "2018-12-31", 1300.0, "R18", "2019-02-01"), p("2019-01-01", "2019-12-31", 1400.0, "R19", "2020-02-01"))
        m["ShareBasedCompensation"] = listOf(
            p("2016-01-01", "2016-12-31", 50.0, "S16", "2017-02-01"), p("2017-01-01", "2017-12-31", 55.0, "S17", "2018-02-01"),
            p("2018-01-01", "2018-12-31", 65.0, "R18", "2019-02-01"), p("2019-01-01", "2019-12-31", 70.0, "R19", "2020-02-01"),
        )
        m[Kapitalverwendung.BETRIEB] = listOf(
            p("2016-01-01", "2016-12-31", 200.0, "S16", "2017-02-01"), p("2017-01-01", "2017-12-31", 210.0, "S17", "2018-02-01"),
            p("2018-01-01", "2018-12-31", 220.0, "R18", "2019-02-01"), p("2019-01-01", "2019-12-31", 230.0, "R19", "2020-02-01"),
        )
        val e = Kapitalverwendung.calculateIt(m)!!
        val j2016 = e.jahre.first { it.ende == "2016-12-31" }
        // 50 / 1000 = 5 %: the old concept supplies the year the new one does not have
        assertEquals(5.0, j2016.verguetungAnteil!!, 1e-9)
        assertEquals(5.0, e.jahre.first { it.ende == "2019-12-31" }.verguetungAnteil!!, 1e-9)
        assertEquals("S16", j2016.quellen.getValue("umsatz").accn)
    }

    // ------------------------------------------------------------ source per value

    @Test fun sourceNamesPeriodAndBuildsLink() {
        fun q(start: String?, ende: String) = FaktQuelle("10-Q", start?.let { dayOf(it) }, dayOf(ende), dayOf("2026-10-31"), "0000320193-26-000123")
        assertEquals(FaktQuelle.Periode.QUARTAL, q("2026-07-01", "2026-09-30").periode)
        assertEquals(FaktQuelle.Periode.HALBJAHR, q("2026-01-01", "2026-06-30").periode)
        assertEquals(FaktQuelle.Periode.NEUN_MONATE, q("2026-01-01", "2026-09-30").periode)
        assertEquals(FaktQuelle.Periode.JAHR, q("2025-10-01", "2026-09-30").periode)
        assertEquals(FaktQuelle.Periode.STICHTAG, q(null, "2026-09-30").periode)
        assertEquals("https://www.sec.gov/Archives/edgar/data/320193/000032019326000123/0000320193-26-000123-index.htm", q(null, "2026-09-30").addressFrom("0000320193"))
        assertNull(q(null, "2026-09-30").addressFrom(""))
        assertNull(FaktQuelle("10-K", null, 1L, 1L, "").addressFrom("1"))
    }

    // ------------------------------------------------------------ accounting standard

    @Test fun accountingByNamespaceNotByForm() {
        val us = parseCompanyFacts("us-gaap", mapOf("Assets" to xbrlConcept("USD", entryFor(null, "2025-12-31", 5.0, "2026-02-01", "20-F", "X1"))))
        // A 20-F report can follow US-GAAP: the namespace decides
        assertEquals(Rechnungslegung.Standard.US_GAAP, Rechnungslegung.statementsFromFacts(us))
        val ifrs = parseCompanyFacts("ifrs-full", mapOf("Assets" to xbrlConcept("EUR", entryFor(null, "2025-12-31", 5.0, "2026-02-01", "20-F", "X1"))))
        assertEquals(Rechnungslegung.Standard.IFRS, Rechnungslegung.statementsFromFacts(ifrs))
        assertEquals(Rechnungslegung.Standard.UNBEKANNT, Rechnungslegung.statementsFromFacts("{\"facts\":{\"dei\":{}}}"))
        assertEquals(Rechnungslegung.Standard.UNBEKANNT, Rechnungslegung.statementsFromFacts("kein json"))
        assertEquals(Rechnungslegung.Standard.IFRS, Rechnungslegung.standardFromProbes(false, true))
        assertEquals(Rechnungslegung.Standard.US_GAAP, Rechnungslegung.standardFromProbes(true, false))
        assertEquals(Rechnungslegung.Standard.UNBEKANNT, Rechnungslegung.standardFromProbes(false, false))
        assertTrue(Rechnungslegung.isMixedStandards(listOf(Rechnungslegung.Standard.US_GAAP, Rechnungslegung.Standard.IFRS, Rechnungslegung.Standard.UNBEKANNT)))
        assertFalse(Rechnungslegung.isMixedStandards(listOf(Rechnungslegung.Standard.IFRS, Rechnungslegung.Standard.UNBEKANNT)))
    }

    // ------------------------------------------------------------ ifrs-full in the three readers

    private fun ifrsFacts(waehrung: String): String {
        fun fy(j: Int, v: Double, filed: String, accn: String) = entryFor("$j-01-01", "$j-12-31", v, filed, "20-F", accn)
        return parseCompanyFacts(
            "ifrs-full",
            mapOf(
                "Revenue" to xbrlConcept(waehrung, fy(2023, 25_000.0, "2024-02-20", "I23"), fy(2024, 28_000.0, "2025-02-20", "I24")),
                "ProfitLoss" to xbrlConcept(waehrung, fy(2023, 6_000.0, "2024-02-20", "I23"), fy(2024, 7_000.0, "2025-02-20", "I24")),
                "CashFlowsFromUsedInOperatingActivities" to xbrlConcept(waehrung, fy(2023, 8_000.0, "2024-02-20", "I23"), fy(2024, 9_000.0, "2025-02-20", "I24")),
                "PurchaseOfPropertyPlantAndEquipmentClassifiedAsInvestingActivities" to xbrlConcept(waehrung, fy(2023, 2_000.0, "2024-02-20", "I23"), fy(2024, 2_500.0, "2025-02-20", "I24")),
                "PaymentsToAcquireOrRedeemEntitysShares" to xbrlConcept(waehrung, fy(2023, 1_000.0, "2024-02-20", "I23"), fy(2024, 1_200.0, "2025-02-20", "I24")),
                "AdjustmentsForSharebasedPayments" to xbrlConcept(waehrung, fy(2023, 300.0, "2024-02-20", "I23"), fy(2024, 350.0, "2025-02-20", "I24")),
                "AdjustedWeightedAverageShares" to xbrlConcept("shares", fy(2023, 400e6, "2025-02-20", "I24"), fy(2024, 396e6, "2025-02-20", "I24")),
                "DilutedEarningsLossPerShare" to xbrlConcept("$waehrung/shares", fy(2023, 15.0, "2024-02-20", "I23"), fy(2024, 17.7, "2025-02-20", "I24")),
            ),
        )
    }

    @Test fun capitalAllocationReadsIfrsInReportingCurrency() {
        val g = Kapitalverwendung.parseWithDefaults(ifrsFacts("EUR"))!!
        assertEquals(Rechnungslegung.Standard.IFRS, g.standard)
        assertEquals("EUR", g.waehrung)
        val e = Kapitalverwendung.calculateIt(g, "0000937966")!!
        assertEquals("EUR", e.waehrung)
        assertEquals("0000937966", e.cik)
        val j = e.jahre.last()
        assertEquals("2024-12-31", j.ende)
        // 9000 minus 2500
        assertEquals(6_500.0, j.fcf!!, 1e-9)
        // 396 / 400 - 1 = -1 %
        assertEquals(-1.0, j.aktienPct!!, 1e-6)
        assertEquals(1_200.0, j.rueckkauf!!, 1e-9)
        assertEquals(350.0 / 28_000.0 * 100.0, j.verguetungAnteil!!, 1e-9)
        // Form 20-F and filing are attached to the numbers
        val q = j.quellen.getValue("betrieb")
        assertEquals("20-F", q.form)
        assertEquals("I24", q.accn)
        assertEquals(FaktQuelle.Periode.JAHR, q.periode)
        assertTrue(q.addressFrom(e.cik)!!.endsWith("/I24/I24-index.htm"))
        // IFRS has no repayments by year
        assertNull(e.faelligkeit)
    }

    @Test fun capitalAllocationUsGaapStaysInDollarsFrom10K() {
        val text = parseCompanyFacts(
            "us-gaap",
            mapOf(
                "NetCashProvidedByUsedInOperatingActivities" to xbrlConcept(
                    "USD", entryFor("2023-01-01", "2023-12-31", 100.0, "2024-02-01", "10-K", "U23"), entryFor("2024-01-01", "2024-12-31", 120.0, "2025-02-01", "10-K", "U24"),
                ),
                "PaymentsToAcquirePropertyPlantAndEquipment" to xbrlConcept(
                    "USD", entryFor("2023-01-01", "2023-12-31", 10.0, "2024-02-01", "10-K", "U23"), entryFor("2024-01-01", "2024-12-31", 12.0, "2025-02-01", "10-K", "U24"),
                ),
            ),
        )
        val g = Kapitalverwendung.parseWithDefaults(text)!!
        assertEquals(Rechnungslegung.Standard.US_GAAP, g.standard)
        assertEquals("USD", g.waehrung)
        assertEquals(108.0, Kapitalverwendung.calculateIt(g)!!.jahre.last().fcf!!, 1e-9)
        // Annual reports only: a 10-Q value does not count
        val nurQuartal = parseCompanyFacts("us-gaap", mapOf("NetCashProvidedByUsedInOperatingActivities" to xbrlConcept("USD", entryFor("2024-01-01", "2024-03-31", 5.0, "2024-05-01", "10-Q", "Q1"))))
        assertNull(Kapitalverwendung.parseWithDefaults(nurQuartal))
    }

    @Test fun reviewReadsIfrsInDollarsNotEuros() {
        val dollar = FinderRueckblick.statementsFromFacts(ifrsFacts("USD"))!!.second
        assertEquals(setOf("2023-12-31", "2024-12-31"), dollar.map { it.ende }.toSet())
        val a = dollar.first { it.ende == "2024-12-31" }
        assertEquals(28_000.0, a.felder.getValue(FinderRueckblick.Feld.UMSATZ).wert, 0.0)
        assertEquals(7_000.0, a.felder.getValue(FinderRueckblick.Feld.NETTOGEWINN).wert, 0.0)
        assertEquals(9_000.0, a.felder.getValue(FinderRueckblick.Feld.CASHFLOW).wert, 0.0)
        assertEquals(17.7, a.felder.getValue(FinderRueckblick.Feld.EPS).wert, 1e-9)
        // Euro figures against dollar prices would give wrong ratios: they stay out
        assertTrue(FinderRueckblick.statementsFromFacts(ifrsFacts("EUR"))!!.second.isEmpty())
    }

    @Test fun valuationSeriesReadsIfrsAndReportsStandardAndSource() {
        val aufrufe = ArrayList<String>()
        fun fy(j: Int, v: Double, filed: String) = Fakt(dayOf("$j-01-01"), dayOf("$j-12-31"), v, dayOf(filed), "20-F", "FY", "ACC$j")
        val lesen: suspend (String, String, String?) -> List<Fakt> = { ns, begriff, _ ->
            aufrufe += "$ns/$begriff"
            if (ns != "ifrs-full") emptyList()
            else when (begriff) {
                "DilutedEarningsLossPerShare" -> listOf(fy(2022, 4.0, "2023-02-15"), fy(2023, 5.0, "2024-02-15"))
                "Revenue" -> listOf(fy(2022, 900.0, "2023-02-15"), fy(2023, 1000.0, "2024-02-15"))
                else -> emptyList()
            }
        }
        val e = runBlocking { Historie078.buildSecHistory(lesen, emptyList()) }!!
        assertEquals(Rechnungslegung.Standard.IFRS, e.standard)
        // US-GAAP is asked first, then IFRS
        assertTrue(aufrufe.indexOf("us-gaap/EarningsPerShareDiluted") in 0 until aufrufe.indexOf("ifrs-full/DilutedEarningsLossPerShare"))
        assertEquals(2, e.basen.size)
        assertEquals(5.0, e.basen.last().eps!!, 0.0)
        assertEquals(1000.0, e.basen.last().umsatz!!, 0.0)
        assertEquals(dayOf("2024-02-15"), e.basen.last().bekannt)
        assertEquals("20-F", e.quellen.getValue("eps").form)
        assertEquals("ACC2023", e.quellen.getValue("eps").accn)
        // No data in either namespace: null
        assertNull(runBlocking { Historie078.buildSecHistory({ _, _, _ -> emptyList() }, emptyList()) })
    }

    @Test fun valuationSeriesPrefersUsGaapOverIfrs() {
        fun fy(j: Int, v: Double) = Fakt(dayOf("$j-01-01"), dayOf("$j-12-31"), v, dayOf("${j + 1}-02-10"), "10-K", "FY", "G$j")
        val lesen: suspend (String, String, String?) -> List<Fakt> = { ns, begriff, _ ->
            if (ns == "us-gaap" && begriff == "EarningsPerShareDiluted") listOf(fy(2023, 3.0)) else emptyList()
        }
        val e = runBlocking { Historie078.buildSecHistory(lesen, emptyList()) }!!
        assertEquals(Rechnungslegung.Standard.US_GAAP, e.standard)
        assertNotNull(e.quellen["eps"])
    }

    // ------------------------------------------------------------ weekly grid, rolling, outliers

    // Ten quarters 31.3.2021 to 30.6.2023, EPS 5, on 31.3.2022 only 1.6 (special write-down); known 30 days after the end
    private val enden = listOf("2021-03-31", "2021-06-30", "2021-09-30", "2021-12-31", "2022-03-31", "2022-06-30", "2022-09-30", "2022-12-31", "2023-03-31", "2023-06-30")
    private val basen = enden.map { e -> Basis(dayOf(e), if (e == "2022-03-31") 1.6 else 5.0, null, null, null, null, null, null, dayOf(e) + 30) }
    private val ausreisserTag = dayOf("2022-03-31")

    private fun pricesOf(): List<Candle> {
        var t = dayOf("2021-01-01")
        val bis = dayOf("2023-12-31")
        val aus = ArrayList<Candle>()
        while (t <= bis) { aus += Candle(t * 86_400_000L, 100.0, 100.0, 100.0, 100.0); t++ }
        return aus
    }

    @Test fun gridAppliesOnlyFromPublicationDay() {
        val k = pricesOf()
        assertEquals(dayOf("2021-03-31"), Historie078.basisOn(basen, dayOf("2021-05-01"))!!.tag)
        // On 30.4.2021 the basis of 31.3. is not yet known (known from 30.4.), before that none applies
        assertNull(Historie078.basisOn(basen, dayOf("2021-04-29")))
        assertEquals(dayOf("2021-03-31"), Historie078.basisOn(basen, dayOf("2021-04-30"))!!.tag)
        assertEquals(dayOf("2021-03-31"), Historie078.basisOn(basen, dayOf("2021-07-29"))!!.tag)
        assertEquals(dayOf("2021-06-30"), Historie078.basisOn(basen, dayOf("2021-07-30"))!!.tag)
        val r = Historie078.returnGrid(Art.KGV, basen, k, 1.0)
        assertTrue(r.size > 100)
        // Weekly spacing
        assertTrue(r.zipWithNext().all { (a, b) -> b.tag - a.tag == 7L })
        // Without look-ahead: no point before the first filing date
        assertTrue(r.first().tag >= dayOf("2021-04-30"))
        // Earnings 5 at price 100: P/E 20, in the weeks of the special write-down 62.5
        assertEquals(20.0, r.first().wert, 1e-9)
        assertEquals(62.5, r.filter { it.stichtag == ausreisserTag }.map { it.wert }.distinct().single(), 1e-9)
        // The last point is the last trading day
        assertEquals(dayOf("2023-12-31"), r.last().tag)
    }

    @Test fun lastGridPointTakesNewestBasisDespiteFilingDelay() {
        val k = pricesOf()
        // Newest basis of 15.12.2023 without a filing date: the reporting lag would make it valid only in 2024, the last point uses it anyway
        val neu = basen + Basis(dayOf("2023-12-15"), 10.0, null, null, null, null, null, null)
        val r = Historie078.returnGrid(Art.KGV, neu, k, 1.0)
        assertEquals(dayOf("2023-12-15"), r.last().stichtag)
        assertEquals(10.0, r.last().wert, 1e-9)
        // One week before, the basis of 30.6.2023 still applies
        assertEquals(dayOf("2023-06-30"), r[r.size - 2].stichtag)
    }

    @Test fun excludedDatesStayWithoutPoint() {
        val k = pricesOf()
        val voll = Historie078.returnGrid(Art.KGV, basen, k, 1.0)
        val ohne = Historie078.returnGrid(Art.KGV, basen, k, 1.0, setOf(ausreisserTag))
        assertTrue(voll.any { it.stichtag == ausreisserTag })
        assertTrue(ohne.none { it.stichtag == ausreisserTag })
        assertEquals(voll.count { it.stichtag != ausreisserTag }, ohne.size)
    }

    @Test fun outliersAreFoundAndRangeExcludesThem() {
        val k = pricesOf()
        val reihe = Historie078.seriesOf(Art.KGV, basen, k, 1.0)
        val a = Historie078.outliers(reihe)
        assertEquals(listOf(ausreisserTag), a.map { it.tag })
        // Too few reference dates: no statement
        assertTrue(Historie078.outliers(reihe.take(5)).isEmpty())
        val mit = Historie078.historyOf(Art.KGV, basen, k, 1.0, 100.0, 20.0)!!
        val ohne = Historie078.historyOf(Art.KGV, basen, k, 1.0, 100.0, 20.0, setOf(ausreisserTag))!!
        assertEquals(62.5, mit.spanne!!.max, 1e-9)
        assertEquals(20.0, ohne.spanne!!.max, 1e-9)
        assertEquals(20.0, ohne.spanne!!.median, 1e-9)
        assertEquals(mit.spanne!!.n - 1, ohne.spanne!!.n)
        assertEquals(listOf(ausreisserTag), ohne.ausgeblendet)
        assertTrue(mit.ausgeblendet.isEmpty())
        // Conspicuous reference dates stay in the list even when hidden (to show them again)
        assertEquals(listOf(ausreisserTag), ohne.auffaellig.map { it.tag })
    }

    @Test fun rollingSmoothsWeeklySeries() {
        val k = pricesOf()
        val r = Historie078.returnGrid(Art.KGV, basen, k, 1.0)
        val roll = Historie078.rollingLoadings(r)
        assertTrue(roll.size <= r.size && roll.size >= r.size - Historie078.ROLLEND_PUNKTE)
        assertTrue(roll.maxOf { it.wert } < r.maxOf { it.wert })
        // A constant series stays constant
        val flach = (0 until 40).map { Historie078.RasterPunkt(it * 7L, 20.0, 1L) }
        assertTrue(Historie078.rollingLoadings(flach).all { kotlin.math.abs(it.wert - 20.0) < 1e-9 })
        // Mean of the last 26: a jump at the end counts with 1/26
        val sprung = flach + Historie078.RasterPunkt(40 * 7L, 46.0, 1L)
        assertEquals(20.0 + 26.0 / 26.0, Historie078.rollingLoadings(sprung).last().wert, 1e-9)
    }

    @Test fun hidingLatestDateMakesTodayUsePrevious() {
        val k = pricesOf()
        val juengst = basen.last().tag
        val v = Historie078.historyOf(Art.KGV, basen, k, 1.0, 100.0, 20.0, setOf(juengst))!!
        // The reference date before it has earnings 5 (P/E 20), today stays 20 and comes from it
        assertEquals(20.0, v.spanne!!.heute, 1e-9)
        val b = basen.dropLast(1) + Basis(juengst, 2.0, null, null, null, null, null, null, juengst + 30)
        val alle = Historie078.historyOf(Art.KGV, b, k, 1.0, 100.0, 50.0)!!
        val ohne = Historie078.historyOf(Art.KGV, b, k, 1.0, 100.0, 50.0, setOf(juengst))!!
        assertEquals(50.0, alle.spanne!!.heute, 1e-9)
        assertEquals(20.0, ohne.spanne!!.heute, 1e-9)
    }
}
