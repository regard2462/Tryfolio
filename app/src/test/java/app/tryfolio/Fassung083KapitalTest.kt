package app.tryfolio

import app.tryfolio.engine.ExportBericht
import app.tryfolio.engine.ExportDaten
import app.tryfolio.engine.Kapitalverwendung
import app.tryfolio.engine.Kapitalverwendung.Punkt
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.SeitenText
import app.tryfolio.i18n.Kapital083Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.83: capital allocation and debt maturities from the SEC annual reports. Fixed example figures (Apple, NVIDIA, AT&T from the
// companyfacts of 23.11.2026, shortened), calculations by hand.
class Fassung083KapitalTest {

    private fun flowOf(ende: String, wert: Double, konto: String, eingang: String, beginn: String = (ende.take(4).toInt() - 1).toString() + ende.drop(4)) =
        Punkt(beginn, ende, wert, "10-K", eingang, konto)

    private fun stateOf(ende: String, wert: Double, konto: String, eingang: String) = Punkt("", ende, wert, "10-K", eingang, konto)

    // Apple, fiscal years to 2024-09-28 and 2025-09-27 (billions as full numbers)
    private fun apple(): HashMap<String, List<Punkt>> {
        val a = "A"; val b = "B"
        fun f(n: String, w24: Double, w25: Double) = listOf(flowOf("2024-09-28", w24, a, "2025-10-31"), flowOf("2025-09-27", w25, b, "2026-10-30"))
        val m = HashMap<String, List<Punkt>>()
        m[Kapitalverwendung.AKTIEN] = listOf(
            flowOf("2023-09-30", 15_812_547_000.0, a, "2025-10-31"), flowOf("2024-09-28", 15_408_095_000.0, a, "2025-10-31"),
            flowOf("2024-09-28", 15_408_095_000.0, b, "2026-10-30"), flowOf("2025-09-27", 15_004_697_000.0, b, "2026-10-30"),
        )
        m["PaymentsForRepurchaseOfCommonStock"] = f("", 94_949e6, 90_711e6)
        m["ShareBasedCompensation"] = f("", 11_688e6, 12_863e6)
        m["RevenueFromContractWithCustomerExcludingAssessedTax"] = f("", 391_035e6, 416_161e6)
        m[Kapitalverwendung.BETRIEB] = f("", 118_254e6, 111_482e6)
        m["PaymentsToAcquirePropertyPlantAndEquipment"] = f("", 9_447e6, 12_715e6)
        m[Kapitalverwendung.KASSE] = listOf(stateOf("2025-09-27", 35_934e6, b, "2026-10-30"))
        m["MarketableSecuritiesCurrent"] = listOf(stateOf("2025-09-27", 18_763e6, b, "2026-10-30"))
        val p = "LongTermDebtMaturitiesRepaymentsOfPrincipal"
        val faellig = listOf(12_393e6, 10_078e6, 9_300e6, 5_235e6, 4_972e6)
        listOf("InNextTwelveMonths", "InYearTwo", "InYearThree", "InYearFour", "InYearFive").forEachIndexed { i, s -> m[p + s] = listOf(stateOf("2025-09-27", faellig[i], b, "2026-10-30")) }
        m[p + "AfterYearFive"] = listOf(stateOf("2025-09-27", 49_303e6, b, "2026-10-30"))
        return m
    }

    @Test fun appleComputesEveryItem() {
        val e = Kapitalverwendung.calculateIt(apple())!!
        val j = e.jahre.last()
        assertEquals("2025-09-27", j.ende)
        // 15.004.697 / 15.408.095 - 1 = -2,618 %
        assertEquals(-2.618, j.aktienPct!!, 0.001)
        assertEquals(15_004_697_000.0, j.aktien!!, 1.0)
        assertEquals(90_711e6, j.rueckkauf!!, 1.0)
        // 12.863 / 416.161 = 3,091 %
        assertEquals(3.091, j.verguetungAnteil!!, 0.001)
        // FCF = 111,482 - 12,715 = 98,767, after compensation 85,904
        assertEquals(98_767e6, j.fcf!!, 1.0)
        assertEquals(85_904e6, j.fcfNachVerguetung!!, 1.0)
        // two-year chain: (15,004,697 / 15,812,547) - 1 = -5.109 %, buybacks on average (94,949 + 90,711) / 2 = 92,830
        val s = e.satz!!
        assertEquals(2, s.jahreAktien)
        assertEquals(-5.109, s.aktienPct!!, 0.001)
        assertEquals(92_830e6, s.rueckkaufSchnitt!!, 1.0)
    }

    @Test fun appleMaturitiesAndCoverage() {
        val f = Kapitalverwendung.calculateIt(apple())!!.faelligkeit!!
        assertEquals("2025-09-27", f.ende)
        assertEquals(listOf(12_393e6, 10_078e6, 9_300e6, 5_235e6, 4_972e6), f.jahre)
        assertEquals(41_978e6, f.summe, 1.0)
        assertEquals(49_303e6, f.danach!!, 1.0)
        // Cash 35,934 + 18,763 = 54,697, FCF 98,767 -> funds 153,464, due in 2 years 22,471 -> 6.830
        assertEquals(54_697e6, f.kasse!!, 1.0)
        assertEquals(22_471e6, f.faellig2, 1.0)
        assertEquals(153_464e6 / 22_471e6, f.deckung!!, 1e-9)
    }

    // NVIDIA: stock split 10:1 in June 2024. The filing of February 2024 states 2,494 / 2,507 / 2,535 million, that of February 2025
    // 24,804 / 24,940 / 25,070 million. A comparison across the filings would give almost +900 %.
    @Test fun stockSplitDoesNotCountAsChange() {
        val n = listOf(
            flowOf("2022-01-30", 2_535e6, "M24", "2024-02-21"), flowOf("2023-01-29", 2_507e6, "M24", "2024-02-21"), flowOf("2024-01-28", 2_494e6, "M24", "2024-02-21"),
            flowOf("2023-01-29", 25_070e6, "M25", "2025-02-26"), flowOf("2024-01-28", 24_940e6, "M25", "2025-02-26"), flowOf("2025-01-26", 24_804e6, "M25", "2025-02-26"),
        )
        val k = Kapitalverwendung.shareCountChain(n)!!
        assertEquals(3, k.jahre)
        assertEquals(listOf("2025-01-26", "2024-01-28", "2023-01-29", "2022-01-30"), k.enden)
        // Steps: 24,804/24,940, 24,940/25,070 (filing 2025), 2,507/2,535 (filing 2024)
        assertEquals(24_804.0 / 24_940.0, k.faktor.getValue("2025-01-26"), 1e-12)
        assertEquals(24_940.0 / 25_070.0, k.faktor.getValue("2024-01-28"), 1e-12)
        assertEquals(2_507.0 / 2_535.0, k.faktor.getValue("2023-01-29"), 1e-12)
        // 0,994547 * 0,994814 * 0,988955 = 0,97844 -> -2,16 %
        assertEquals(-2.156, (k.gesamt - 1.0) * 100.0, 0.005)
        // 2022 on the post-split basis: 25,070 / (2,507 / 2,535) = 25,350
        assertEquals(25_350e6, k.wert.getValue("2022-01-30"), 1e6)
        assertTrue(k.gesamt > 0.9 && k.gesamt < 1.0)
    }

    @Test fun gapYearBreaksChain() {
        // 2025 and 2024 in one filing, 2023 missing, 2022 alone
        val n = listOf(
            flowOf("2024-01-28", 100.0, "X", "2025-03-01"), flowOf("2025-01-26", 90.0, "X", "2025-03-01"),
            flowOf("2022-01-30", 120.0, "Y", "2023-03-01"),
        )
        val k = Kapitalverwendung.shareCountChain(n)!!
        assertEquals(1, k.jahre)
        assertEquals(-10.0, (k.gesamt - 1.0) * 100.0, 1e-9)
        // a chain with only one step gives no sentence on the share count
        val r = hashMapOf(Kapitalverwendung.AKTIEN to n)
        assertNull(Kapitalverwendung.calculateIt(r)!!.satz)
    }

    @Test fun noBuybacksNoSentencePart() {
        val r = apple()
        r.remove("PaymentsForRepurchaseOfCommonStock")
        val e = Kapitalverwendung.calculateIt(r)!!
        assertNull(e.jahre.last().rueckkauf)
        assertNull(e.satz!!.rueckkaufSchnitt)
        assertNotNull(e.satz!!.aktienPct)
        assertEquals("Aktienzahl in 2 Jahren −5 %", Kapital083Texte.sentenceOrRate(true, e.satz!!, { "−5 %" }, { "x" }))
        // reported zeros: no average above zero
        r["PaymentsForRepurchaseOfCommonStock"] = listOf(
            flowOf("2024-09-28", 0.0, "A", "2025-10-31"), flowOf("2025-09-27", 0.0, "B", "2026-10-30"),
        )
        assertNull(Kapitalverwendung.calculateIt(r)!!.satz!!.rueckkaufSchnitt)
        assertEquals(0.0, Kapitalverwendung.calculateIt(r)!!.jahre.last().rueckkauf!!, 0.0)
    }

    @Test fun buybacksOnlyWithoutShareChain() {
        val r = hashMapOf(
            "PaymentsForRepurchaseOfCommonStock" to listOf(
                flowOf("2023-12-31", 10e9, "A", "2024-02-01"), flowOf("2024-12-31", 14e9, "B", "2025-02-01"), flowOf("2025-12-31", 12e9, "C", "2026-02-01"),
            ),
        )
        val s = Kapitalverwendung.calculateIt(r)!!.satz!!
        assertNull(s.aktienPct)
        assertEquals(3, s.jahreRueck)
        assertEquals(12e9, s.rueckkaufSchnitt!!, 1.0)
        assertEquals("Rückkäufe 12 je Jahr in 3 Jahren", Kapital083Texte.sentenceOrRate(true, s, { it.toString() }, { "12" }))
    }

    @Test fun oldConceptIsNotChosen() {
        // Revenue: the old concept ends in 2018, the new one runs on
        val r = hashMapOf(
            "Revenues" to listOf(flowOf("2018-09-29", 265e9, "O", "2018-11-05")),
            "RevenueFromContractWithCustomerExcludingAssessedTax" to listOf(flowOf("2025-09-27", 416e9, "N", "2026-10-30")),
            "ShareBasedCompensation" to listOf(flowOf("2025-09-27", 12.8e9, "N", "2026-10-30")),
        )
        val j = Kapitalverwendung.calculateIt(r)!!.jahre.last()
        assertEquals(12.8 / 416.0 * 100.0, j.verguetungAnteil!!, 1e-9)
    }

    @Test fun fallbackConceptsForCompensationAndInvestment() {
        // AT&T: compensation only as expense, capital expenditure as ProductiveAssets, free cash flow 40,284 - 20,842
        val r = hashMapOf(
            "AllocatedShareBasedCompensationExpense" to listOf(flowOf("2025-12-31", 536e6, "T", "2026-02-09")),
            Kapitalverwendung.BETRIEB to listOf(flowOf("2025-12-31", 40_284e6, "T", "2026-02-09")),
            "PaymentsToAcquireProductiveAssets" to listOf(flowOf("2025-12-31", 20_842e6, "T", "2026-02-09")),
            "Revenues" to listOf(flowOf("2025-12-31", 125_648e6, "T", "2026-02-09")),
        )
        val j = Kapitalverwendung.calculateIt(r)!!.jahre.last()
        assertEquals(19_442e6, j.fcf!!, 1.0)
        assertEquals(18_906e6, j.fcfNachVerguetung!!, 1.0)
        assertEquals(536.0 / 125_648.0 * 100.0, j.verguetungAnteil!!, 1e-9)
    }

    @Test fun maturityEdgeCases() {
        val p = "LongTermDebtMaturitiesRepaymentsOfPrincipal"
        val namen = listOf("InNextTwelveMonths", "InYearTwo", "InYearThree", "InYearFour", "InYearFive")
        fun sentenceOrRate(w: List<Double?>, konto: String = "K") = HashMap<String, List<Punkt>>().also { m ->
            namen.forEachIndexed { i, n -> w[i]?.let { v -> m[p + n] = listOf(stateOf("2025-12-31", v, konto, "2026-02-09")) } }
            m[Kapitalverwendung.BETRIEB] = listOf(flowOf("2025-12-31", 10e9, "K", "2026-02-09"))
            m["PaymentsToAcquirePropertyPlantAndEquipment"] = listOf(flowOf("2025-12-31", 4e9, "K", "2026-02-09"))
            m[Kapitalverwendung.KASSE] = listOf(stateOf("2025-12-31", 2e9, "K", "2026-02-09"))
        }
        // complete
        val f = Kapitalverwendung.calculateIt(sentenceOrRate(listOf(1e9, 2e9, 3e9, 4e9, 5e9)))!!.faelligkeit!!
        // Funds 2 + 6 = 8, due 3 -> 2.667
        assertEquals(8e9 / 3e9, f.deckung!!, 1e-9)
        // a missing item is not a zero: no maturities
        assertNull(Kapitalverwendung.calculateIt(sentenceOrRate(listOf(1e9, null, 3e9, 4e9, 5e9)))!!.faelligkeit)
        // nothing due in two years: no coverage, the sum of the five years stays
        val n = Kapitalverwendung.calculateIt(sentenceOrRate(listOf(0.0, 0.0, 3e9, 4e9, 5e9)))!!.faelligkeit!!
        assertNull(n.deckung)
        assertEquals(0.0, n.faellig2, 0.0)
        assertEquals(12e9, n.summe, 1.0)
        // no debt: everything null
        assertNull(Kapitalverwendung.calculateIt(sentenceOrRate(listOf(0.0, 0.0, 0.0, 0.0, 0.0)))!!.faelligkeit)
        // Items from different filings do not count as one set
        val gemischt = sentenceOrRate(listOf(1e9, 2e9, 3e9, 4e9, 5e9))
        gemischt[p + "InYearThree"] = listOf(stateOf("2025-12-31", 3e9, "ANDERE", "2026-02-09"))
        assertNull(Kapitalverwendung.calculateIt(gemischt)!!.faelligkeit)
    }

    @Test fun negativeFreeCashFlowAndTightCash() {
        val p = "LongTermDebtMaturitiesRepaymentsOfPrincipal"
        val m = HashMap<String, List<Punkt>>()
        listOf("InNextTwelveMonths", "InYearTwo", "InYearThree", "InYearFour", "InYearFive").forEach { m[p + it] = listOf(stateOf("2025-12-31", 5e9, "K", "2026-02-09")) }
        m[Kapitalverwendung.BETRIEB] = listOf(flowOf("2025-12-31", 1e9, "K", "2026-02-09"))
        m["PaymentsToAcquirePropertyPlantAndEquipment"] = listOf(flowOf("2025-12-31", 6e9, "K", "2026-02-09"))
        m[Kapitalverwendung.KASSE] = listOf(stateOf("2025-12-31", 3e9, "K", "2026-02-09"))
        val e = Kapitalverwendung.calculateIt(m)!!
        assertEquals(-5e9, e.jahre.last().fcf!!, 1.0)
        // Cash 3 plus FCF -5 = -2: coverage 0, never negative
        assertEquals(0.0, e.faelligkeit!!.deckung!!, 0.0)
        // Cash 12 plus -5 = 7 against 10: 0.7
        m[Kapitalverwendung.KASSE] = listOf(stateOf("2025-12-31", 12e9, "K", "2026-02-09"))
        assertEquals(0.7, Kapitalverwendung.calculateIt(m)!!.faelligkeit!!.deckung!!, 1e-9)
    }

    @Test fun shortTermInvestmentsOnlyWithReferenceDate() {
        val m = HashMap(apple())
        // Investments are reported but missing at the reference date: cash unknown, no coverage, maturities stay
        m["MarketableSecuritiesCurrent"] = listOf(stateOf("2024-09-28", 35_228e6, "A", "2025-10-31"))
        val f = Kapitalverwendung.calculateIt(m)!!.faelligkeit!!
        assertNull(f.kasse)
        assertNull(f.deckung)
        assertEquals(41_978e6, f.summe, 1.0)
        // old investments (years back) do not count as mandatory
        m["MarketableSecuritiesCurrent"] = listOf(stateOf("2014-09-27", 1e9, "Z", "2015-10-31"))
        assertEquals(35_934e6, Kapitalverwendung.calculateIt(m)!!.faelligkeit!!.kasse!!, 1.0)
    }

    @Test fun outdatedMaturitiesAreDropped() {
        val m = HashMap(apple())
        // The annual statement of the maturities lies one year before the last fiscal year
        val p = "LongTermDebtMaturitiesRepaymentsOfPrincipal"
        listOf("InNextTwelveMonths", "InYearTwo", "InYearThree", "InYearFour", "InYearFive").forEach { m[p + it] = listOf(stateOf("2024-09-28", 1e9, "A", "2025-10-31")) }
        assertNull(Kapitalverwendung.calculateIt(m)!!.faelligkeit)
    }

    @Test fun negativeEquityDoesNoHarm() {
        // Equity is not an input of the calculation: even with high buybacks and negative equity all lines compute
        val m = apple()
        m["StockholdersEquity"] = listOf(stateOf("2025-09-27", -5_000e6, "B", "2026-10-30"))
        val e = Kapitalverwendung.calculateIt(m)!!
        assertNotNull(e.jahre.last().fcfNachVerguetung)
        assertNotNull(e.faelligkeit!!.deckung)
    }

    @Test fun noDataNoResult() {
        assertNull(Kapitalverwendung.calculateIt(emptyMap()))
        assertNull(Kapitalverwendung.readFrom("kein json"))
        assertNull(Kapitalverwendung.readFrom("""{"facts":{"dei":{}}}"""))
    }

    @Test fun parsingTakesOnlyAnnualReports() {
        val text = """{"facts":{"us-gaap":{"ShareBasedCompensation":{"units":{"USD":[
            {"start":"2024-10-01","end":"2025-09-27","val":12863000000,"accn":"B","fy":2025,"fp":"FY","form":"10-K","filed":"2025-10-31"},
            {"start":"2025-06-29","end":"2025-09-27","val":3000000000,"accn":"C","fy":2025,"fp":"Q3","form":"10-Q","filed":"2025-08-01"}]}}}}}"""
        val r = Kapitalverwendung.readFrom(text)!!
        assertEquals(1, r.getValue("ShareBasedCompensation").size)
        assertEquals(12_863e6, r.getValue("ShareBasedCompensation")[0].wert, 1.0)
    }

    // ---- Display: reconciliation with the page's free cash flow, banks

    @Test fun matchesThePage() {
        val e = Kapitalverwendung.calculateIt(apple())!!
        // Page states 98,800 (0.03 % deviation): stays
        val ok = Kapitalverwendung.displayOf(e, false) { 98_800e6 }!!
        assertNotNull(ok.jahre.last().fcfNachVerguetung)
        assertNotNull(ok.faelligkeit!!.deckung)
        // Page states 80,000 (23 %): lines with free cash flow are dropped, share count and compensation stay
        val weg = Kapitalverwendung.displayOf(e, false) { 80_000e6 }!!
        assertNull(weg.jahre.last().fcfNachVerguetung)
        assertNull(weg.faelligkeit!!.deckung)
        assertNotNull(weg.jahre.last().verguetungAnteil)
        // exactly five percent still counts
        assertTrue(Kapitalverwendung.isFcfConsistent(105.0, 100.0))
        assertFalse(Kapitalverwendung.isFcfConsistent(105.1, 100.0))
        assertTrue(Kapitalverwendung.isFcfConsistent(1.0, null))
    }

    @Test fun underwriterBanks() {
        val e = Kapitalverwendung.displayOf(Kapitalverwendung.calculateIt(apple())!!, true) { null }!!
        assertNull(e.jahre.last().fcf)
        assertNull(e.faelligkeit!!.deckung)
        assertNull(e.faelligkeit!!.kasse)
        assertNotNull(e.jahre.last().aktienPct)
    }

    // ---- Texts

    @Test fun textsAreConsistent() {
        assertEquals(Kapital083Texte.keyOf(true), Kapital083Texte.keyOf(false))
        for (de in listOf(true, false)) Kapital083Texte.keyOf(de).forEach { k ->
            val t = Kapital083Texte.text(de, k, "a", "b", "c")
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains("{0}") || t.contains("{1}") || t.contains("{2}"))
        }
        val s = Kapitalverwendung.Satz(5, -8.0, 5, 12e9)
        assertEquals("Aktienzahl in 5 Jahren −8 %, Rückkäufe 12 Mrd. $ je Jahr", Kapital083Texte.sentenceOrRate(true, s, { "−8 %" }, { "12 Mrd. $" }))
        assertEquals("Share count −8% over 5 years, buybacks 12 bn $ a year", Kapital083Texte.sentenceOrRate(false, s, { "−8%" }, { "12 bn $" }))
        assertNull(Kapital083Texte.sentenceOrRate(true, Kapitalverwendung.Satz(0, null, 0, null), { "" }, { "" }))
    }

    // ---- Report, chapter balance sheet

    private fun daten(k: Kapitalverwendung.Ergebnis?, jahre: List<Qualitaet.Jahr> = emptyList(), w: String = "USD") = ExportDaten(
        symbol = "TST", name = "Test", stand = "23.11.2026 00:00 (UTC)", sektor = "Technologie", branche = "Hardware", land = "USA", waehrung = w,
        jahre = jahre, kapital = k,
    )

    private fun textsOf(d: ExportDaten, de: Boolean): List<String> =
        ExportBericht.reportOf(d, de).flatMap { s -> s.befehle.filterIsInstance<SeitenText>().map { it.text } }

    @Test fun reportWithCapitalHasRows() {
        val k = Kapitalverwendung.calculateIt(apple())!!
        for (de in listOf(true, false)) {
            val t = textsOf(daten(k), de)
            assertTrue("Titel $de", t.any { it == Kapital083Texte.text(de, "p.titel") })
            assertTrue("Satz $de", t.any { it.contains(if (de) "Aktienzahl in 2 Jahren" else "Share count") })
            assertTrue("Verguetung $de", t.any { it == Kapital083Texte.text(de, "p.verg") })
            assertTrue("Faelligkeit $de", t.any { it == Kapital083Texte.text(de, "p.faellig") })
            assertTrue("Deckung $de", t.any { it == Kapital083Texte.text(de, "p.faellig.deckung") })
            assertTrue("Quelle $de", t.any { it.startsWith(Kapital083Texte.text(de, "p.quelle", "").take(12)) })
        }
    }

    @Test fun reportWithoutCapitalHasNoRows() {
        val t = textsOf(daten(null, listOf(Qualitaet.Jahr(ende = "2025-09-27", umsatz = 1e9, nettogewinn = 1e8))), true)
        assertFalse(t.any { it == Kapital083Texte.text(true, "p.titel") || it == Kapital083Texte.text(true, "p.faellig") })
    }

    @Test fun nonDollarReportHasNoCapital() {
        val d = daten(Kapitalverwendung.calculateIt(apple())!!, w = "EUR")
        assertFalse(textsOf(d, true).any { it == Kapital083Texte.text(true, "p.titel") })
    }
}
