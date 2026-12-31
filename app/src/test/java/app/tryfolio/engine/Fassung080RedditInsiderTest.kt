package app.tryfolio.engine

import app.tryfolio.market.ArcticShiftApi
import app.tryfolio.market.InsiderEuropa
import app.tryfolio.market.MarFormular
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.80: Reddit posts via Arctic Shift (without own access) and insider transactions from Denmark via the OAM of
// Finanstilsynet. The responses are shortened; structure and values of the filing come from a real fetch of 14.11.2026.
class Fassung080RedditInsiderTest {
    private val tag = 86_400_000L

    @Test fun arcticUrlAndQuery() {
        assertEquals("Novo Nordisk", ArcticShiftApi.searchQuery("NOVO-B.CO", "Novo Nordisk A/S"))
        assertEquals("NVDA", ArcticShiftApi.searchQuery("NVDA", ""))
        val u = ArcticShiftApi.searchUrl("Aktien", "Novo Nordisk")
        assertTrue(u.startsWith("https://arctic-shift.photon-reddit.com/api/posts/search?subreddit=Aktien&query=Novo+Nordisk&after=30d&limit=100"))
    }

    @Test fun parsesArcticPosts() {
        val text = """{"data":[
            {"id":"1abc","title":"Novo Nordisk nach den Zahlen","selftext":"Was meint ihr?","subreddit":"Aktien","score":12,"num_comments":5,"created_utc":1794600000,"over_18":false,"stickied":false},
            {"id":"2def","title":"Angeheftet","subreddit":"Aktien","created_utc":1794600000,"stickied":true},
            {"id":"3ghi","title":"Nur fuer Erwachsene","subreddit":"stocks","created_utc":1794600000,"over_18":true},
            {"id":"4jkl","title":"Ohne Zeit","subreddit":"stocks","permalink":"/r/stocks/comments/4jkl/x/"}
        ]}"""
        val l = ArcticShiftApi.parsePosts(text)!!
        assertEquals(listOf("1abc", "4jkl"), l.map { it.id })
        assertEquals("https://www.reddit.com/comments/1abc", l[0].link)
        assertEquals("https://www.reddit.com/r/stocks/comments/4jkl/x/", l[1].link)
        assertEquals(1794600000_000L, l[0].zeit)
        assertEquals(12, l[0].punkte)
        assertEquals(4, ArcticShiftApi.rawPostCount(text))
        assertEquals(null, ArcticShiftApi.parsePosts("kein json"))
    }

    @Test fun dailySeriesAndChange() {
        val jetzt = 100 * tag
        fun b(id: String, vorTagen: Double) = RedditAuswertung.Beitrag(id, "t", "", "stocks", 0, 0, jetzt - (vorTagen * tag).toLong(), "")
        // three posts in the last week, one in the week before, one too old, one duplicate
        val liste = listOf(b("a", 0.5), b("b", 2.0), b("c", 6.5), b("d", 9.0), b("e", 40.0), b("a", 0.5))
        val reihe = RedditAuswertung.dailyMentionSeries(liste, jetzt)
        assertEquals(30, reihe.size)
        assertEquals(1, reihe[29])
        assertEquals(1, reihe[27])
        assertEquals(1, reihe[23])
        assertEquals(1, reihe[20])
        assertEquals(4, reihe.sum())
        assertEquals(200.0, RedditAuswertung.weeklyChange(reihe)!!, 1e-9)
        assertEquals(null, RedditAuswertung.weeklyChange(List(30) { 0 }))
    }

    @Test fun denmarkOamResponses() {
        val konfig = """{"goPublicVersion":"0.11.0","components":{"filters":[
            {"type":"dropdown","key":"IssuerFilter","title":"Issuer","options":[{"id":"DK-24256790","label":"NOVO NORDISK A/S"},{"id":"DK-10007127","label":"NOVOZYMES A/S"}]},
            {"type":"dropdown","key":"CategoryFilter","options":[{"id":"MANTRA","label":"Managers' transactions"}]}]}}"""
        val firmen = InsiderEuropa.parseDanishCompanies(konfig)
        assertEquals(listOf("DK-24256790" to "NOVO NORDISK A/S", "DK-10007127" to "NOVOZYMES A/S"), firmen)
        assertEquals("DK-24256790", firmen.first { InsiderEuropa.isSameCompany(it.second, "Novo Nordisk A/S") }.first)
        assertTrue(InsiderEuropa.danishSearchBody("DK-24256790", 2).contains("\"options\":[\"DK-24256790\"]"))
        assertTrue(InsiderEuropa.danishSearchBody("DK-24256790", 2).endsWith("\"page\":2}"))

        val treffer = """{"paging":{"page":1,"pageSize":25,"totalCount":166,"totalPages":7},"data":{"type":"table","rows":[
            {"id":"400001823","HeadlineColumn":"Novo Nordisk A/S: Trading in Novo Nordisk shares by board members, executives and associated persons","IssuerColumn":"NOVO NORDISK A/S","CategoryColumn":"Managers' transactions","PublicationDateColumn":"05-11-2026 16:03:34"},
            {"id":"300012512","IssuerColumn":"NOVO NORDISK A/S","PublicationDateColumn":"06-08-2026 09:18:15"}]}}"""
        assertEquals(
            listOf(Triple("400001823", "2026-11-05", "NOVO NORDISK A/S"), Triple("300012512", "2026-08-06", "NOVO NORDISK A/S")),
            InsiderEuropa.parseDanishList(treffer),
        )

        val detail = """{"heading":"Novo Nordisk A/S: Trading","sections":[{"heading":"Notification","elements":[
            {"type":"keyvalue","key":{"name":"Announcement ID"},"value":{"type":"text","value":"400001823"}},
            {"type":"keyvalue","key":{"name":"Document(s)"},"value":{"type":"link","title":"261105_PDMR trading_MartinHolstLange.pdf (English)","url":"https://saesappublicprd.blob.core.windows.net/stc-public-submissions/2026/11/x/documents/261105_PDMR trading_MartinHolstLange.pdf"}}]}]}"""
        assertEquals(
            listOf("https://saesappublicprd.blob.core.windows.net/stc-public-submissions/2026/11/x/documents/261105_PDMR%20trading_MartinHolstLange.pdf"),
            InsiderEuropa.parseDanishPdfLinks(detail),
        )
    }

    // structure of the Novo Nordisk filing (company announcement under Art. 19 MAR): values stand one line above their label,
    // the position next to „Reason for the notification“, the LEI next to „Name“ of the issuer.
    @Test fun novoNordiskFiling() {
        val z = listOf(
            "1\tDetails of the person discharging managerial responsibilities/person closely associated",
            "a)\tName of the Board member/Executive/Associated\tMartin Holst Lange",
            "Person",
            "\tExecutive Vice President, R&D and Chief",
            "2\tReason for the notification\tScientific Officer (CSO)",
            "a)\tPosition/status",
            "\tInitial notification",
            "b)\tInitial notification/Amendment",
            "3\tDetails of the issuer\tNovo Nordisk A/S",
            "a)\tName\t549300DAQ1CVT6CXN342",
            "b)\tLEI",
            "4\tDetails of the transaction(s)\tShares",
            "a)\tDescription of the financial instrument,",
            "\tNovo Nordisk B DK0062498333",
            "\ttype of instrument,\tSale of shares",
            "\tIdentification code",
            "b)\tNature of the transaction",
            "c)\tPrice(s) and volume(s)",
            "\tPrice(s)\tVolume(s)",
            "\tDKK 285.00\t12,000",
            "d)\tAggregated information\t12,000",
            "\t- Aggregated volume\tDKK 3,420,000.00",
            "\t- Price\t2026-11-04",
            "\tNasdaq Copenhagen",
            "e)\tDate of the transaction",
            "f)\tPlace of the transaction",
        )
        val g = MarFormular.readFrom(z, MarFormular.Meldung("DK-400001823", "https://x/a.pdf", "2026-11-05", "NOVO NORDISK A/S", "", "NOVO-B")).single()
        assertEquals("Martin Holst Lange", g.p)
        assertTrue(g.t.contains("Chief Scientific Officer"))
        assertEquals("V", g.art)
        assertEquals(12000.0, g.n, 1e-9)
        assertEquals(285.0, g.preis, 1e-9)
        assertEquals("DKK", g.w)
        assertEquals("DK0062498333", g.isin)
        assertEquals("2026-11-04", g.d)
        assertEquals("NOVO NORDISK A/S", g.e)
    }

    // older version of the form: label of the name wrapped over two lines, volume with a space („22 ,000“)
    @Test fun novoNordiskFilingWrappedLabel() {
        val z = listOf(
            "1 Details of the person discharging managerial responsibilities/person closely",
            "associated",
            "a) Name of the Board \tMartin Holst Lange",
            "member/Executive/Associated Person",
            "2 Reason for the notification",
            "a) Position/status\tExecutive Vice President, R&D and Chief",
            "\tScientific Officer (CSO)",
            "b) Initial notification/Amendment\tInitial notification",
            "3 Details of the issuer",
            "a) Name\tNovo Nordisk A/S",
            "b) LEI\t549300DAQ1CVT6CXN342",
            "4  Details of the transaction(s)",
            "a) Description of the financial instrument,\tShares",
            "type of instrument,",
            "Identification code\tNovo Nordisk B DK0062498333",
            "b) Nature of the transaction\tSale of shares (to cover tax on shares",
            "\ttransferred in accordance with Long Term",
            "\tIncentive programme)",
            "c) Price(s) and volume(s)\tPrice(s)\tVolume(s)",
            "\tDKK 319.80\t22 ,000",
            "d) Aggregated information",
            "• Aggregated volume\t22,000 shares",
            "• Price\tDKK 7,035,600",
            "e) Date of the transaction\t2026-02-09",
            "f) Place of the transaction\tNasdaq Copenhagen",
        )
        val g = MarFormular.readFrom(z, MarFormular.Meldung("DK-300003766", "https://x/b.pdf", "2026-02-10", "NOVO NORDISK A/S", "", "NOVO-B")).single()
        assertEquals("Martin Holst Lange", g.p)
        assertEquals("Executive Vice President, R&D and Chief Scientific Officer (CSO)", g.t)
        assertEquals(22000.0, g.n, 1e-9)
        // sale for taxes from an incentive program: other transaction without amount
        assertEquals("S", g.art)
        assertEquals("2026-02-09", g.d)
    }
}
