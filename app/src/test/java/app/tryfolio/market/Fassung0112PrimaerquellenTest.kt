package app.tryfolio.market

import app.tryfolio.engine.EreignisLink
import app.tryfolio.i18n.PrimaerTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Keyword search in the SEC filings and company website from Wikidata (0.86). All responses are invented.
class Fassung0112PrimaerquellenTest {

    private val enc: (String) -> String = { it.replace("\"", "%22").replace(" ", "+") }

    private fun matchFor(id: String, form: String, datum: String, beschreibung: String? = null, extra: String = ""): String {
        val adsh = id.substringBefore(':')
        val desc = beschreibung?.let { ""","file_description":"$it"""" }.orEmpty()
        return """{"_id":"$id","_source":{"form":"$form","file_date":"$datum","adsh":"$adsh"$desc}$extra}"""
    }

    private fun answerFor(gesamt: Int, vararg hits: String) = """{"took":3,"hits":{"total":{"value":$gesamt,"relation":"eq"},"hits":[${hits.joinToString(",")}]}}"""

    @Test
    fun searchUrlWithTenDigitCikAndPeriod() {
        val a = Primaerquellen.searchUrl("1234567", "supply chain", "2021-12-01", "2026-12-01", enc)
        assertEquals(
            "https://efts.sec.gov/LATEST/search-index?q=%22supply+chain%22&ciks=0001234567&dateRange=custom&startdt=2021-12-01&enddt=2026-12-01", a,
        )
    }

    @Test
    fun noUrlWithoutCikOrKeyword() {
        assertNull(Primaerquellen.searchUrl(null, "x", "2021-01-01", "2026-01-01", enc))
        assertNull(Primaerquellen.searchUrl("abc", "x", "2021-01-01", "2026-01-01", enc))
        assertNull(Primaerquellen.searchUrl("12345678901", "x", "2021-01-01", "2026-01-01", enc))
        assertNull(Primaerquellen.searchUrl("1234567", "  \"\"  ", "2021-01-01", "2026-01-01", enc))
    }

    @Test
    fun keywordWithoutQuotesAndWhitespace() {
        assertEquals("share buyback", Primaerquellen.toSearchKeyword("  \"share   buyback\"  "))
        assertEquals(Primaerquellen.MAX_STICHWORT, Primaerquellen.toSearchKeyword("a".repeat(300)).length)
    }

    @Test
    fun webInterfaceWithSameParameters() {
        val w = Primaerquellen.secSearchWebUrl("0001234567", "tariff", "2021-12-01", "2026-12-01", enc)
        assertEquals("https://www.sec.gov/edgar/search/#/q=%22tariff%22&dateRange=custom&ciks=0001234567&startdt=2021-12-01&enddt=2026-12-01", w)
        assertTrue(Primaerquellen.secSearchWebUrl("1234567", "", "2021-12-01", "2026-12-01", enc)!!.startsWith("https://www.sec.gov/edgar/search/#/dateRange=custom"))
    }

    @Test
    fun hitWithFormDateTitleAndUrl() {
        val s = Primaerquellen.matchFor(
            answerFor(
                2,
                matchFor("0001234567-25-000010:bsp-20241231.htm", "10-K", "2025-02-14", "Annual report"),
                matchFor("0001234567-26-000005:ex99-1.htm", "8-K", "2026-05-02", "Press release"),
            ),
            "1234567",
        )
        assertNotNull(s)
        assertEquals(2, s!!.gesamt)
        // newest first
        assertEquals(listOf("8-K", "10-K"), s.treffer.map { it.formular })
        val t = s.treffer[1]
        assertEquals("2025-02-14", t.datum)
        assertEquals("Annual report", t.titel)
        assertEquals("https://www.sec.gov/Archives/edgar/data/1234567/000123456725000010/bsp-20241231.htm", t.adresse)
        assertEquals("", t.ausschnitt)
    }

    @Test
    fun fileNameShownWithoutDescription() {
        val s = Primaerquellen.matchFor(answerFor(1, matchFor("0001234567-25-000010:bsp-20241231.htm", "10-Q", "2025-02-14")), "1234567")!!
        assertEquals("bsp-20241231.htm", s.treffer[0].titel)
    }

    @Test
    fun snippetOnlyWhenResponseProvidesIt() {
        val mit = matchFor("0001234567-25-000010:a.htm", "8-K", "2025-02-14", extra = ""","highlight":{"text":["... the <em>tariff</em>  costs rose ..."]}""")
        val s = Primaerquellen.matchFor(answerFor(1, mit), "1234567")!!
        assertEquals("... the tariff costs rose ...", s.treffer[0].ausschnitt)
    }

    @Test
    fun emptyResponseGivesEmptyList() {
        val s = Primaerquellen.matchFor(answerFor(0), "1234567")
        assertNotNull(s)
        assertTrue(s!!.treffer.isEmpty())
        assertEquals(0, s.gesamt)
    }

    @Test
    fun changedFormStaysSilentlyEmpty() {
        assertNull(Primaerquellen.matchFor("""{"results":[{"form":"10-K"}]}""", "1234567"))
        assertNull(Primaerquellen.matchFor("""{"hits":{"hits":{"a":1}}}""", "1234567"))
        assertNull(Primaerquellen.matchFor("""{"hits":[]}""", "1234567"))
        assertNull(Primaerquellen.matchFor("<html>Zugriff verweigert</html>", "1234567"))
        assertNull(Primaerquellen.matchFor("", "1234567"))
        // Entries in a different form are dropped individually, the list stays empty
        val s = Primaerquellen.matchFor("""{"hits":{"hits":[1,"x",{"_id":"a"},{"_source":{"form":"8-K"}}]}}""", "1234567")
        assertNotNull(s)
        assertTrue(s!!.treffer.isEmpty())
    }

    @Test
    fun unsafeAccessionOrFileNameGivesNoLink() {
        assertNull(Primaerquellen.fileUrlFromPage("1234567", "../../x", "a.htm"))
        assertNull(Primaerquellen.fileUrlFromPage("1234567", "0001234567-25-000010", "../a.htm"))
        assertNull(Primaerquellen.fileUrlFromPage("1234567", "0001234567-25-000010", "a b.htm"))
        assertNull(Primaerquellen.fileUrlFromPage("x", "0001234567-25-000010", "a.htm"))
        val s = Primaerquellen.matchFor(answerFor(1, matchFor("0001234567-25-000010:..%2Fa.htm", "8-K", "2025-02-14")), "1234567")!!
        assertTrue(s.treffer.isEmpty())
    }

    @Test
    fun duplicateFilingsAndLongLists() {
        val viele = (1..60).map { i -> matchFor("0001234567-25-%06d:d.htm".format(i), "8-K", "2025-01-%02d".format(1 + i % 28)) }
        val s = Primaerquellen.matchFor(answerFor(500, *viele.toTypedArray(), viele[0]), "1234567")!!
        assertEquals(Primaerquellen.MAX_TREFFER, s.treffer.size)
        assertEquals(500, s.gesamt)
        assertEquals(s.treffer.size, s.treffer.map { it.adresse }.toSet().size)
    }

    // ---------------------------------------------------------------- Website from Wikidata (P856)

    private fun p856(url: String, rang: String = "normal", quali: String = "") =
        """{"mainsnak":{"datavalue":{"value":"$url"}},"rank":"$rang"$quali}"""

    private fun entryFor(vararg seiten: String) =
        """{"entities":{"Q99":{"claims":{"P571":[{"mainsnak":{"datavalue":{"value":{"time":"+1990-01-01T00:00:00Z"}}}}],"P856":[${seiten.joinToString(",")}]}}}}"""

    @Test
    fun wikidataWebsitePrefersGeneralPreferredUrl() {
        val r = FirmaWikidata.firstCompanyMatch(
            entryFor(
                p856("https://www.beispiel-firma.de/", quali = ""","qualifiers":{"P407":[{}]}"""),
                p856("https://www.beispiel-firma.com/", rang = "preferred"),
                p856("https://alt.beispiel-firma.com/", rang = "deprecated"),
            ),
            listOf("Q99"),
        )
        assertEquals("https://www.beispiel-firma.com/", r!!.website)
    }

    @Test
    fun wikidataWebsiteWithoutUsableValueStaysEmpty() {
        val r = FirmaWikidata.firstCompanyMatch(entryFor(p856("ftp://beispiel-firma.com/"), p856("https://x.example/", rang = "deprecated")), listOf("Q99"))
        assertEquals("", r!!.website)
        assertTrue(EreignisLink.links(null, null, null, r.website.ifBlank { null }).isEmpty())
    }

    @Test
    fun wikidataWebsiteReplacesMissingSourceAsCompanySite() {
        val l = EreignisLink.links(null, null, "1234567", "http://www.beispiel-firma.com")
        assertEquals(listOf(EreignisLink.Art.FIRMA, EreignisLink.Art.SEC), l.map { it.art })
        assertEquals("https://www.beispiel-firma.com", l[0].adresse)
        assertEquals("beispiel-firma.com", l[0].host)
    }

    @Test
    fun uniqueIrUrlFromWikidataShownAsInvestorRelations() {
        for (a in listOf("https://investor.beispiel-firma.com/", "https://ir.beispiel-firma.com", "https://www.beispiel-firma.com/investors", "https://www.beispiel-firma.com/Investor-Relations/home")) {
            assertEquals(a, EreignisLink.Art.IR, EreignisLink.links(null, null, null, a).single().art)
        }
        for (a in listOf("https://www.beispiel-firma.com/", "https://www.beispiel-firma.com/de/ueber-uns", "https://www.beispiel-firma.com/irland")) {
            assertEquals(a, EreignisLink.Art.FIRMA, EreignisLink.links(null, null, null, a).single().art)
        }
    }

    @Test
    fun companySourceTakesPrecedenceOverWikidata() {
        val l = EreignisLink.links("https://investor.quelle.example/", "https://www.quelle.example/", null, "https://investor.wiki.example/")
        assertEquals("investor.quelle.example", l.single().host)
        // Company page of the source, IR address from Wikidata: the IR address wins
        val m = EreignisLink.links(null, "https://www.quelle.example/", null, "https://investor.wiki.example/")
        assertEquals(EreignisLink.Art.IR, m.single().art)
        assertEquals("investor.wiki.example", m.single().host)
        // outdated IR host from Wikidata does not count as IR
        assertFalse(EreignisLink.links(null, null, null, "https://phx.corporate-ir.net/").any { it.art == EreignisLink.Art.IR })
    }

    @Test
    fun primarySourceTextsBilingualWithSameKeys() {
        assertEquals(PrimaerTexte.keyOf(true), PrimaerTexte.keyOf(false))
        assertTrue(PrimaerTexte.t("pq.zeile").isNotEmpty())
        assertEquals("12 Treffer insgesamt, 10 stehen hier", PrimaerTexte.text(true, "pq.gesamt", "12", "10"))
    }
}
