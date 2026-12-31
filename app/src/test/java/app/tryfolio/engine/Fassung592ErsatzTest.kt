package app.tryfolio.engine

import app.tryfolio.market.Politik
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Version 5.92: fallback sources (Senate mirror, CAPE, margin debt, supply chains, freight,
// rail, semiconductors, Hacker News, Mastodon), without network with short examples.
class Fassung592ErsatzTest {

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()

    // ------------------------------------------------------------ monthly series

    private fun monthsOf(bis: String, n: Int, wert: (Int) -> Double): List<Pair<Long, Double>> {
        val e = LocalDate.parse(bis)
        return (n - 1 downTo 0).map { i -> e.minusMonths(i.toLong()).toEpochDay() to wert(i) }
    }

    @Test fun yearComparisonAgainstPriorYearMonth() {
        // Today 97, a year ago 100, previous month 98
        val r = monthsOf("2026-09-01", 24) { i -> when (i) { 0 -> 97.0; 1 -> 98.0; 12 -> 100.0; else -> 99.0 } }
        val s = Ersatzquellen.yearComparison(Ersatzquellen.FRACHT, r)!!
        assertEquals(-3.0, s.jahr!!, 1e-9)
        assertEquals(Fruehwarnung.Ampel.ROT, s.ampel)
        assertEquals((97.0 / 98 - 1) * 100, s.vormonat!!, 1e-9)
        assertEquals(dayOf("2026-09-01"), s.stand)
        val gelb = Ersatzquellen.yearComparison(Ersatzquellen.BAHN, monthsOf("2026-09-01", 24) { i -> if (i == 0) 99.0 else 100.0 })!!
        assertEquals(Fruehwarnung.Ampel.GELB, gelb.ampel)
        val gruen = Ersatzquellen.yearComparison(Ersatzquellen.HALBLEITER, monthsOf("2026-09-01", 24) { i -> 200.0 - i })!!
        assertEquals(Fruehwarnung.Ampel.GRUEN, gruen.ampel)
        // Too short or without the month of the previous year
        assertNull(Ersatzquellen.yearComparison(Ersatzquellen.FRACHT, monthsOf("2026-09-01", 12) { 1.0 }))
    }

    @Test fun supplyChainsByStandardDeviations() {
        val r = monthsOf("2026-09-30", 24) { i -> if (i == 0) 1.28 else if (i == 12) 0.1 else 0.9 }
        val s = Ersatzquellen.supplyChainSignal(r)!!
        assertEquals(Fruehwarnung.Ampel.GELB, s.ampel)
        assertEquals(1.18, s.jahr!!, 1e-9)
        assertEquals(0.38, s.vormonat!!, 1e-9)
        assertEquals(Fruehwarnung.Ampel.ROT, Ersatzquellen.supplyChainSignal(monthsOf("2026-09-30", 3) { 1.6 })!!.ampel)
        assertEquals(Fruehwarnung.Ampel.GRUEN, Ersatzquellen.supplyChainSignal(monthsOf("2026-09-30", 3) { -0.4 })!!.ampel)
    }

    // Sheet as in the New York Fed file: date as text (missing from the numbers), value in column 1 from row 5.
    private fun gscpiSheet(n: Int, start: Int = 5): Map<Int, Map<Int, Double>> =
        (0 until n).associate { i -> start + i to mapOf(1 to i / 100.0) } + (1 to mapOf(3 to 7.0))

    @Test fun gscpiCountsMonthsFromJanuary1998() {
        val heute = LocalDate.parse("2026-10-28")
        // January 1998 to September 2026 are 345 months
        val r = Ersatzquellen.gscpiFromSheets(listOf(emptyMap(), gscpiSheet(345)), heute)
        assertEquals(345, r.size)
        assertEquals(dayOf("1998-01-31"), r.first().first)
        assertEquals(dayOf("2026-09-30"), r.last().first)
        assertEquals(3.44, r.last().second, 1e-9)
        // One month too many lies in the future, many too few are too old: then the file has a different structure
        assertTrue(Ersatzquellen.gscpiFromSheets(listOf(gscpiSheet(355)), heute).isEmpty())
        assertTrue(Ersatzquellen.gscpiFromSheets(listOf(gscpiSheet(330)), heute).isEmpty())
        // Gap
        val luecke = gscpiSheet(345) - 100
        assertTrue(Ersatzquellen.gscpiFromSheets(listOf(luecke), heute).isEmpty())
    }

    // ------------------------------------------------------------ CAPE and margin debt

    @Test fun capeFromShillerData() {
        // Months 1990.01 to 2026.10, CAPE rises from 10 to a good 40; plus header and footer rows without numbers
        val zeilen = HashMap<Int, Map<Int, Double>>()
        var z = 8
        for (j in 1990..2026) for (m in 1..12) {
            if (j == 2026 && m > 10) break
            val d = j + m / 100.0
            zeilen[z++] = mapOf(0 to d, 1 to 100.0, 12 to 10.0 + (z - 8) * 0.07)
        }
        zeilen[z] = mapOf(0 to 2026.11)
        val c = Ersatzquellen.capeFromSheets(listOf(mapOf(0 to mapOf(0 to 1.0)), zeilen))!!
        assertEquals(2026, c.jahr)
        assertEquals(10, c.monat)
        assertEquals(100.0, c.rang, 1e-9)
        assertEquals(dayOf("2026-10-01"), c.stand)
        val b = Blasen.cape(c)!!
        assertEquals(Blasen.CAPE, b.schluessel)
        assertEquals(Fruehwarnung.Ampel.ROT, b.ampel)
        assertEquals(Fruehwarnung.Ampel.GELB, Blasen.cape(c.copy(wert = 25.0))!!.ampel)
        assertEquals(Fruehwarnung.Ampel.GRUEN, Blasen.cape(c.copy(wert = 17.0))!!.ampel)
        // Too few months
        assertNull(Ersatzquellen.capeFromSheets(listOf(zeilen.entries.take(50).associate { it.key to it.value })))
    }

    @Test fun shillerLinkFromThePage() {
        val html = """<a href="//img1.wsimg.com/blobby/go/abc/downloads/def/ie_data.xls?ver=17&amp;x=1">Data</a> <a href="//img1.wsimg.com/x/Fig3-1.xls">"""
        assertEquals("https://img1.wsimg.com/blobby/go/abc/downloads/def/ie_data.xls?ver=17&x=1", Ersatzquellen.shillerLink(html))
        assertNull(Ersatzquellen.shillerLink("<html></html>"))
    }

    @Test fun marginDebtGrowthAgainstPreviousYear() {
        val r = listOf(dayOf("2025-04-01") to 506_422.0, dayOf("2025-07-01") to 566_101.0, dayOf("2026-01-01") to 622_199.0, dayOf("2026-04-01") to 742_321.0)
        val m = Ersatzquellen.margin(r)!!
        assertEquals((742_321.0 / 506_422 - 1) * 100, m.wachstum, 1e-9)
        assertEquals(742.321, m.milliarden, 1e-9)
        val b = Blasen.margin(m)!!
        assertEquals(Fruehwarnung.Ampel.ROT, b.ampel)
        assertEquals(Fruehwarnung.Ampel.GELB, Blasen.margin(m.copy(wachstum = 25.0))!!.ampel)
        assertEquals(Fruehwarnung.Ampel.GRUEN, Blasen.margin(m.copy(wachstum = 5.0))!!.ampel)
        assertNull(Ersatzquellen.margin(r.takeLast(2)))
        assertTrue(Blasen.MARGIN in Blasen.DAFUER && Blasen.CAPE in Blasen.DAFUER)
    }

    // ------------------------------------------------------------ Hacker News and Mastodon

    @Test fun searchNameAndHashtag() {
        assertEquals("Alphabet", Ersatzquellen.searchName("Alphabet Inc. Class A"))
        assertEquals("NVIDIA", Ersatzquellen.searchName("NVIDIA Corporation"))
        assertEquals("Micron Technology", Ersatzquellen.searchName("Micron Technology, Inc."))
        assertEquals("Siemens", Ersatzquellen.searchName("Siemens AG"))
        assertEquals("nvidia", Ersatzquellen.hashtag("NVIDIA Corporation"))
        assertNull(Ersatzquellen.hashtag("3M"))
    }

    @Test fun parsesHackerNewsAndMastodon() {
        val hn = """{"exhaustive":{"nbHits":true},"hits":[],"nbHits":42,"page":0}"""
        assertEquals(42, Ersatzquellen.hackerNewsHits(hn))
        assertNull(Ersatzquellen.hackerNewsHits("x"))
        val h = Ersatzquellen.hackerNews(42, 221)
        assertEquals(44.75, h.schnittVorher, 1e-9)
        assertEquals((42 / 44.75 - 1) * 100, h.veraenderung!!, 1e-9)
        assertNull(Ersatzquellen.hackerNews(0, 0).veraenderung)
        val m = """{"id":"6299","name":"nvidia","history":[{"day":"1793145600","accounts":"13","uses":"14"},{"day":"1793059200","accounts":"31","uses":"50"}]}"""
        val v = Ersatzquellen.mastodonHistory(m)
        assertEquals(listOf(50, 14), v.map { it.beitraege })
        assertEquals(1793059200L / 86_400, v.first().tag)
        assertTrue(Ersatzquellen.mastodonHistory("[]").isEmpty())
        assertTrue(Ersatzquellen.hackerNewsUrl("Micron Technology", 1L).contains("query=%22Micron+Technology%22"))
    }

    // ------------------------------------------------------------ hosts of the self-repair

    @Test fun newHostsHaveASource() {
        assertEquals("uswirtschaft", Quellenbuendel.sourceForHost("www.newyorkfed.org"))
        assertEquals("uswirtschaft", Quellenbuendel.sourceForHost("shillerdata.com"))
        assertEquals("uswirtschaft", Quellenbuendel.sourceForHost("img1.wsimg.com"))
        assertEquals("uswirtschaft", Quellenbuendel.sourceForHost("fred.stlouisfed.org"))
        assertEquals("erwaehnungen", Quellenbuendel.sourceForHost("hn.algolia.com"))
        assertEquals("erwaehnungen", Quellenbuendel.sourceForHost("mastodon.social"))
        assertEquals("github", Quellenbuendel.sourceForHost("api.github.com"))
        // No fetch by the app to mirrors and directories of GitHub
        assertNull(Quellenbuendel.sourceForHost("raw.githubusercontent.com"))
        assertNull(Quellenbuendel.sourceForHost("cdn.jsdelivr.net"))
        assertNull(Quellenbuendel.sourceForHost("unitedstates.github.io"))
    }
}
