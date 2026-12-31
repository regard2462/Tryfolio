package app.tryfolio.engine

import app.tryfolio.i18n.Runde10cTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// round 10, part c: connection watchdog, status of remembered prices, yield from payments, names and characters, steps without duplicates,
// price-to-book, dividend of the list, due quarters, shareholding chain.
class Fassung081Runde10cTest {

    @Test fun textsHaveBothLanguagesAndNoDashes() {
        assertEquals(Runde10cTexte.keyOf(true), Runde10cTexte.keyOf(false))
        for (k in Runde10cTexte.keyOf(true)) for (de in listOf(true, false)) {
            val t = Runde10cTexte.text(de, k)
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k: Gedankenstrich", t.contains("–") || t.contains("—"))
            assertFalse("$k: Signale", t.contains("Signale"))
            assertFalse("$k: Semikolon", t.contains(";"))
        }
        assertEquals("Letzter gemerkter Kurs 363,10 $, Stand 17:54.", Runde10cTexte.text(true, "tk.letzter", "363,10 $", "Stand 17:54"))
    }

    @Test fun singleDeadHostTriggersNoOutage() {
        val w = Runde10c.Waechter()
        for (i in 0 until 10) w.recordFailure(1_000L + i, "query1.finance.yahoo.com")
        assertFalse(w.withoutNetwork(2_000L))
        assertFalse(w.shouldBlock(2_000L))
    }

    @Test fun offlineFailsFastAndOneProbeGetsThrough() {
        val w = Runde10c.Waechter()
        w.recordFailure(1_000L, "a.example")
        w.recordFailure(1_100L, "b.example")
        assertFalse(w.withoutNetwork(1_200L))
        w.recordFailure(1_200L, "c.example")
        assertTrue(w.withoutNetwork(1_300L))
        // right afterwards fetches fail immediately
        assertTrue(w.shouldBlock(1_300L))
        assertTrue(w.shouldBlock(3_000L))
        // after five seconds one may pass as a probe, the others keep failing
        assertFalse(w.shouldBlock(6_300L))
        assertTrue(w.shouldBlock(6_400L))
        // if the probe gets through, the network is back
        w.answerFor(6_500L)
        assertFalse(w.withoutNetwork(6_600L))
        assertFalse(w.shouldBlock(6_600L))
    }

    @Test fun failedProbeBlocksAgainForFiveSeconds() {
        val w = Runde10c.Waechter()
        w.recordFailure(1_000L, "a"); w.recordFailure(1_001L, "b"); w.recordFailure(1_002L, "c")
        assertFalse(w.shouldBlock(7_000L))
        w.recordFailure(7_500L, "a")
        assertTrue(w.shouldBlock(8_000L))
        assertFalse(w.shouldBlock(12_600L))
    }

    @Test fun oldErrorsExpire() {
        val w = Runde10c.Waechter()
        w.recordFailure(1_000L, "a"); w.recordFailure(1_001L, "b"); w.recordFailure(1_002L, "c")
        assertTrue(w.withoutNetwork(2_000L))
        assertFalse(w.withoutNetwork(70_000L))
    }

    @Test fun homePageDateNamesOldestCachedPrice() {
        val alt = mapOf("A" to 500L, "B" to 300L, "C" to 900L)
        assertEquals(300L, Runde10c.oldestAsOf(listOf("A", "B", "C"), { it == "C" }, { alt[it] }))
        assertNull(Runde10c.oldestAsOf(listOf("A", "B"), { true }, { alt[it] }))
        assertNull(Runde10c.oldestAsOf(listOf("X"), { false }, { null }))
    }

    @Test fun yieldFromPaymentsForEtfWithoutYieldInQuote() {
        assertEquals(3.0, Runde10c.yieldFromPayments(1.2, 40.0)!!, 1e-9)
        assertNull(Runde10c.yieldFromPayments(0.0, 40.0))
        assertNull(Runde10c.yieldFromPayments(1.0, 0.0))
        assertFalse(Runde10c.hasDividendYield(mapOf("yield" to 0.0)))
        assertTrue(Runde10c.hasDividendYield(mapOf("trailingAnnualDividendYield" to 0.03)))
        assertFalse(Runde10c.hasDividendYield(null))
    }

    @Test fun listDividendDoesNotJumpToWrongSourceFigure() {
        // same numbers: yield of the source
        assertEquals(4.0, Runde10c.consistentDividendShare(0.041, 4.0)!!, 1e-9)
        // wrong source number far above the payments: the smaller value
        assertEquals(4.1, Runde10c.consistentDividendShare(0.041, 11.7)!!, 1e-9)
        // dividend in local currency against dollar price: the ready-made yield stays
        assertEquals(8.09, Runde10c.consistentDividendShare(0.5366, 8.09)!!, 1e-9)
        assertEquals(3.2, Runde10c.consistentDividendShare(0.032, null)!!, 1e-9)
        assertNull(Runde10c.consistentDividendShare(null, null))
        assertNull(Runde10c.consistentDividendShare(194.39, null))
    }

    @Test fun priceToBookOutsideUsFitsPeAndReturn() {
        // HDFC Bank: P/B 10.42 with P/E 16.88 and 11.0 % return on equity, computed 1.86
        assertEquals(1.8568, Runde10c.consistentPb(10.42, 16.88, 11.0, "IN"), 1e-3)
        // consistent number stays
        assertEquals(1.9, Runde10c.consistentPb(1.9, 16.88, 11.0, "IN"), 1e-9)
        // US stocks and missing numbers remain untouched
        assertEquals(10.42, Runde10c.consistentPb(10.42, 16.88, 11.0, "US"), 1e-9)
        assertEquals(10.42, Runde10c.consistentPb(10.42, 0.0, 11.0, "IN"), 1e-9)
        assertEquals(10.42, Runde10c.consistentPb(10.42, 16.88, 0.0, "IN"), 1e-9)
    }

    @Test fun trendNamesWithoutTickerMonthAndLegalForm() {
        assertEquals("Gold", Runde10c.yahooShortName("Gold Dec 26 (GC=F)"))
        assertEquals("Silver", Runde10c.yahooShortName("Silver Dec 26 (SI=F)"))
        assertEquals("TJX Companies", Runde10c.yahooShortName("The TJX Companies, Inc."))
        assertEquals("lululemon athletica", Runde10c.yahooShortName("lululemon athletica inc."))
        assertEquals("UnitedHealth Group", Runde10c.yahooShortName("UnitedHealth Group Incorporated"))
        assertEquals("Apple", Runde10c.yahooShortName("Apple"))
    }

    @Test fun utilitiesAndInsurersGetDifferentIcons() {
        val m = Initialen.makeUnique(listOf("Versorger", "Versicherungen", "Banken"))
        assertNotEquals(m["Versorger"], m["Versicherungen"])
        assertEquals(m.values.size, m.values.toSet().size)
    }

    @Test fun sameStockOnTwoVenuesListedOnceInRatings() {
        val jetzt = 1_800_000_000_000L
        val u = listOf(Analystenbilanz.Urteil("Haus A", jetzt - 86_400_000L, "Buy", "Hold", "up", 185.0, 170.0))
        val andere = listOf(Analystenbilanz.Urteil("Haus B", jetzt - 2 * 86_400_000L, "Sell", "Hold", "down", 90.0, 100.0))
        val karte = mapOf("NVD.DE" to u, "NVDA" to u, "KO" to andere)
        val g = AnalystenStufen.bundle(karte, jetzt, 30, gleich = { _, _ -> false }, bekannt = { it != "NVD.DE" })
        assertEquals(listOf("NVDA", "KO"), g.map { it.symbol })
        assertEquals(1 to 1, AnalystenStufen.upDownCounts(g))
        // the same with a known family
        val g2 = AnalystenStufen.bundle(karte, jetzt, 30, gleich = { a, b -> setOf(a, b) == setOf("NVD.DE", "NVDA") }, bekannt = { it != "NVD.DE" })
        assertEquals(listOf("NVDA", "KO"), g2.map { it.symbol })
    }

    @Test fun searchedStockStaysAsEmptyRowOnlyWithFocus() {
        val jetzt = 1_800_000_000_000L
        val g = AnalystenStufen.bundle(mapOf("AAPL" to emptyList()), jetzt, 7, null, emptyList())
        assertTrue(g.isEmpty())
        val mit = AnalystenStufen.bundle(mapOf("AAPL" to emptyList()), jetzt, 7, null, listOf("AAPL"))
        assertEquals(1, mit.size)
    }

    @Test fun dueQuarterAndCountOfOlderFilings() {
        val jetzt = java.time.LocalDate.of(2026, 11, 18).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val r = Runde10c.dueQuarters(listOf("2026-06-30", "2026-06-30", "2026-09-30", null), jetzt)
        assertNotNull(r)
        assertEquals("Q3 2026", r!!.first)
        assertEquals(2, r.second)
        // before the deadline expires Q2 is the latest due quarter
        val vorFrist = java.time.LocalDate.of(2026, 11, 10).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        assertNull(Runde10c.dueQuarters(listOf("2026-06-30"), vorFrist))
        assertNull(Runde10c.dueQuarters(listOf("2026-09-30"), jetzt))
    }

    @Test fun sameStoryInTwoLanguagesIsADuplicate() {
        val en = "Voyager 1 Is Back Online After Thruster Switch"
        val de = "Voyager 1 meldet sich nach Wechsel der Schubdüsen zurück"
        assertEquals("en", Durchbrueche.detectLanguage(en))
        assertEquals("de", Durchbrueche.detectLanguage(de))
        assertTrue(Durchbrueche.isSameStory(en, de))
        // different story: only one common word
        assertFalse(Durchbrueche.isSameStory(en, "Starship wird von den Greifarmen des Turms gefangen, Voyager erwähnt"))
        // same language applies to isSimilar() alone, not the names
        assertFalse(Durchbrueche.isSameStory(en, "Voyager 1 Gets New Software From The Team"))
        // year numbers are not names
        assertFalse(Durchbrueche.namesOf("Tesla 2026 plan").contains("2026"))
    }

    @Test fun ownershipChainCountsEachStockOnlyOnce() {
        data class B(val symbol: String, val name: String, val wert: Double)
        val liste = listOf(
            B("TMUS", "Deutsche Telekom AG", 151.0), B("TMUS", "T-Mobile Global Zwischenholding GmbH", 144.0),
            B("TMUS", "Deutsche Telekom Holding B.V.", 128.0), B("TMUS", "Marcelo Claure", 1.0), B("TMUS", "Srini Gopalan", 0.5),
        )
        val r = Runde9a.cleanedChain(liste, { it.symbol }, { it.name }, { it.wert })
        assertEquals(151.0 + 1.0 + 0.5, r.sumOf { it.wert }, 1e-9)
    }
}
