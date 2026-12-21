package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Live blogs on wars (0.89): assignment of conflicts, ZDF interface, time and text. Sample data written ourselves, in the format of the responses.
class LiveblogTest {

    @Test
    fun conflictsAreMappedToBlogs() {
        assertEquals(Liveblog.Thema.UKRAINE, Liveblog.topicOf("konflikt-Government of Russia (Soviet Union)|Government of Ukraine"))
        assertEquals(Liveblog.Thema.UKRAINE, Liveblog.topicOf("wiki-Russo-Ukrainian war"))
        assertEquals(Liveblog.Thema.NAHOST, Liveblog.topicOf("konflikt-Government of Israel|Hamas, Palestinian Mujahideen Movement, PIJ, PRC"))
        assertEquals(Liveblog.Thema.NAHOST, Liveblog.topicOf("konflikt-Government of Iran|Government of Israel"))
        assertEquals(Liveblog.Thema.NAHOST, Liveblog.topicOf("wiki-Krieg in Israel und Gaza seit 2023"))
        assertEquals(Liveblog.Thema.NAHOST, Liveblog.topicOf("konflikt-Government of Israel|Hezbollah"))
        // Uprising in Balochistan, other wars and topics of the situation have no blog
        assertNull(Liveblog.topicOf("konflikt-Government of Iran|Jaish al-Adl"))
        assertNull(Liveblog.topicOf("konflikt-Government of Mali|JNIM"))
        assertNull(Liveblog.topicOf("lage-GEOPOLITIK"))
    }

    @Test
    fun idFromTheBlogPage() {
        val seite = "<html><script>var u='https://liveblog.zdf.de/api/channels/AbC_12-xYz/blogitems/';</script></html>"
        assertEquals("AbC_12-xYz", Liveblog.zdfChannel(seite))
        assertNull(Liveblog.zdfChannel("<html>nichts</html>"))
        assertEquals("https://liveblog.zdf.de/api/channels/K1/blogitems/", Liveblog.zdfUrl("K1"))
    }

    private val quelle = Liveblog.zdfSource(Liveblog.Thema.UKRAINE)

    private fun answerFor(): String {
        fun e(t: String, s: String, id: Int, text: String) =
            """{"guid":"g$id","id":$id,"title":"$t","start":"$s","sharing_url":"//liveblog.zdf.de/blog/$id/","text":"$text","is_pinned":false}"""
        val liste = listOf(
            e("Eins", "2026-12-10T10:00:00Z", 1, "<p>Erster Satz.</p>"),
            e("Sechs", "2026-12-10T15:00:00Z", 6, "<p>Danach &amp; mehr.</p>"),
            e("Drei", "2026-12-10T12:00:00Z", 3, "<p>Drei</p>"),
            e("", "2026-12-10T23:00:00Z", 9, "<p>Ohne Titel</p>"),
            e("Vier", "2026-12-10T13:00:00Z", 4, "<p>Vier</p>"),
            e("Zwei", "2026-12-10T11:00:00Z", 2, "<p>Zwei</p>"),
            e("Fuenf", "2026-12-10T14:30:00Z", 5, "<p>Fuenf</p>"),
        )
        return """{"next":null,"remaining_pages":3,"results":[${liste.joinToString(",")}]}"""
    }

    @Test
    fun zdfEntriesNewestFirstAtMostFiveWithoutTeaser() {
        val l = Liveblog.parseZdf(answerFor(), quelle, false)
        assertEquals(listOf("Sechs", "Fuenf", "Vier", "Drei", "Zwei"), l.map { it.titel })
        assertEquals("https://liveblog.zdf.de/blog/6/", l[0].link)
        assertTrue(l.all { it.anriss.isEmpty() && it.uhr.isEmpty() })
        assertEquals(Liveblog.iso("2026-12-10T15:00:00Z"), l[0].zeit)
    }

    @Test
    fun zdfTeaserOnlyOnRequest() {
        val l = Liveblog.parseZdf(answerFor(), quelle, true)
        assertEquals("Danach & mehr.", l[0].anriss)
    }

    @Test
    fun brokenZdfResponseIsEmpty() {
        assertTrue(Liveblog.parseZdf("<html>Fehler</html>", quelle, false).isEmpty())
        assertTrue(Liveblog.parseZdf("""{"results":"nein"}""", quelle, false).isEmpty())
    }

    @Test
    fun timesAsIso() {
        assertEquals(1796943301000L, Liveblog.iso("2026-12-10T22:55:01Z"))
        assertEquals(1796935608000L, Liveblog.iso("2026-12-10T20:46:48.000Z"))
        // Offset is subtracted
        assertEquals(1796943301000L, Liveblog.iso("2026-12-10T23:55:01+01:00"))
        assertEquals(0L, Liveblog.iso("1970-01-01T00:00:00Z"))
        assertEquals(1709208000000L, Liveblog.iso("2024-02-29T12:00:00Z"))
        assertNull(Liveblog.iso("gestern"))
    }

    @Test
    fun htmlBecomesText() {
        assertEquals("Größe & \"Zitat\" 5 €. Zweiter Absatz.", Liveblog.textFromHtml("<p>Gr&ouml;&szlig;e &amp; &quot;Zitat&quot; 5&nbsp;&#8364;.</p>\r\n<p>Zweiter  Absatz.</p>"))
        assertEquals("a b", Liveblog.textFromHtml("a<br/>b"))
        assertEquals("a–b", Liveblog.textFromHtml("a&#x2013;b"))
    }

    @Test
    fun teaserUpTo140Characters() {
        val satz = "Das ist ein Satz mit etwas Inhalt zur Lage."
        // Several sentences: as many whole ones as fit
        val lang = (1..10).joinToString(" ") { satz }
        val a = Liveblog.teaserText(lang)
        assertTrue(a.length <= Liveblog.ANRISS_ZEICHEN)
        assertTrue(a.endsWith("."))
        assertEquals(3, a.split(". ").size)
        // Short text stays whole, the headline at the start is not repeated
        assertEquals("Kurz.", Liveblog.teaserText("Titel Kurz.", "Titel"))
        // A single long sentence is cut at the last word
        val ein = (1..60).joinToString(" ") { "wort$it" }
        val b = Liveblog.teaserText(ein)
        assertTrue(b.length <= Liveblog.ANRISS_ZEICHEN)
        assertTrue(b.endsWith("…"))
        assertTrue(ein.startsWith(b.removeSuffix("…")))
        assertTrue(!b.removeSuffix("…").endsWith(" "))
    }

    @Test
    fun invisibleCharactersAreDropped() {
        assertEquals("Brjansk Drohne", Liveblog.tidyUp("Brjansk‌  ⁠Drohne"))
    }

    // All conflicts of the bundled UCDP data: only the pairs of the two permanent blogs have an assignment, all other wars none.
    // This way a chance keyword hit is noticed immediately.
    @Test
    fun allConflictPairsOfDataMapped() {
        val datei = listOf("src/main/assets/globus/konflikte.json", "../app/src/main/assets/globus/konflikte.json").map { java.io.File(it) }.first { it.exists() }
        val stand = Konflikte.readFrom(datei.readText())!!
        val paare = stand.nachLand.values.flatten().map { it.seiteA to it.seiteB }.distinct()
        assertTrue(paare.size >= 60)
        val nahost = setOf(
            "Government of Israel|Hamas, Palestinian Mujahideen Movement, PIJ, PRC", "Government of Iran|Government of Israel",
            "Government of Israel|Government of Yemen (North Yemen)", "Government of United Kingdom, Government of United States of America|Government of Yemen (North Yemen)",
            "Government of Israel|Government of Syria", "Government of Israel|Hezbollah",
            "Government of Yemen (North Yemen)|Forces of the Presidential Leadership Council", "Government of Yemen (North Yemen)|STC",
        )
        val ukraine = setOf("Government of Russia (Soviet Union)|Government of Ukraine")
        for ((a, b) in paare) {
            val schluessel = "$a|$b"
            val erwartet = when (schluessel) { in nahost -> Liveblog.Thema.NAHOST; in ukraine -> Liveblog.Thema.UKRAINE; else -> null }
            assertEquals(schluessel, erwartet, Liveblog.topicOf("konflikt-$schluessel"))
        }
        assertEquals(nahost + ukraine, paare.map { "${it.first}|${it.second}" }.filter { Liveblog.topicOf("konflikt-$it") != null }.toSet())
    }

    @Test
    fun warsWithoutBlogHaveNoMapping() {
        for (n in listOf("Sudanese civil war (2023–present)", "Krieg im Sudan seit 2023", "M23 campaign (2022–present)", "Myanmar civil war (2021–present)", "Haitian crisis (2018–present)",
            "Insurgency in Balochistan", "Kashmir conflict", "Cambodian–Thai border conflict", "Mali War", "Somali Civil War", "Tigray War", "Bürgerkrieg in Syrien")) {
            assertNull(n, Liveblog.topicOf("wiki-$n"))
        }
        assertEquals(Liveblog.Thema.NAHOST, Liveblog.topicOf("wiki-Red Sea crisis"))
        assertEquals(Liveblog.Thema.NAHOST, Liveblog.topicOf("wiki-Houthi–Saudi Arabian conflict"))
        assertEquals(Liveblog.Thema.NAHOST, Liveblog.topicOf("wiki-Israel–Hezbollah conflict (2023–present)"))
        assertEquals(Liveblog.Thema.UKRAINE, Liveblog.topicOf("wiki-Russischer Überfall auf die Ukraine"))
    }

    private val guardianFeed = """<?xml version="1.0"?><rss version="2.0"><channel>
        <item><title>Ein gewoehnlicher Artikel</title><link>https://www.theguardian.com/world/2026/dec/10/artikel</link><pubDate>Thu, 10 Dec 2026 16:40:00 GMT</pubDate></item>
        <item><title>Ukraine live blog</title><link>https://www.theguardian.com/world/live/2026/dec/10/ukraine-blog</link><pubDate>Thu, 10 Dec 2026 16:23:31 GMT</pubDate></item>
        <item><title>Aelterer Blog</title><link>https://www.theguardian.com/world/live/2026/dec/09/aelter</link><pubDate>Wed, 09 Dec 2026 17:10:54 GMT</pubDate></item>
        <item><title>Uralter Blog</title><link>https://www.theguardian.com/world/live/2026/oct/07/uralt</link><pubDate>Wed, 07 Oct 2026 10:00:00 GMT</pubDate></item>
        </channel></rss>"""

    @Test
    fun guardianBlogsOfLastTwoDaysNewestFirst() {
        val jetzt = Liveblog.iso("2026-12-11T10:00:00Z")!!
        val l = Liveblog.parseGuardian(guardianFeed, jetzt)
        assertEquals(listOf("Ukraine live blog", "Aelterer Blog"), l.map { it.titel })
        assertEquals("https://www.theguardian.com/world/live/2026/dec/10/ukraine-blog", l[0].link)
        // Two days later none is current any more
        assertTrue(Liveblog.parseGuardian(guardianFeed, Liveblog.iso("2026-12-14T10:00:00Z")!!).isEmpty())
        assertTrue(Liveblog.parseGuardian("<html>kaputt</html>", jetzt).isEmpty())
    }

    @Test
    fun guardianFeedsMergedWithoutDuplicatesAtMostTwo() {
        val jetzt = Liveblog.iso("2026-12-11T10:00:00Z")!!
        val a = Liveblog.parseGuardian(guardianFeed, jetzt)
        val b = Liveblog.parseGuardian(guardianFeed, jetzt)
        val z = Liveblog.mergeGuardian(listOf(a, b))
        assertEquals(2, z.size)
        assertEquals(2, z.map { it.link }.toSet().size)
        assertEquals(listOf("guardian-ukraine", "guardian-nahost"), listOf(Liveblog.Thema.UKRAINE, Liveblog.Thema.NAHOST).map { Liveblog.guardianSource(it).id })
        assertEquals(2, Liveblog.guardianSource(Liveblog.Thema.NAHOST).let { 1 + it.weitere.size })
    }

    @Test
    fun fixedLinksWithoutFetch() {
        val nzz = Liveblog.linkEntries(Liveblog.nzzSource()).single()
        assertEquals("https://www.nzz.ch/international/ukraine-krieg-aktuelle-news-und-entwicklungen-im-live-ticker-ld.10021245", nzz.link)
        assertEquals("Ukraine-Krieg: Aktuelle News und Entwicklungen im Live-Ticker", nzz.titel)
        assertEquals(0L, nzz.zeit)
        val aj = Liveblog.linkEntries(Liveblog.aljazeeraLink(Liveblog.Thema.NAHOST)).single()
        assertEquals("https://www.aljazeera.com/news/liveblog", aj.link)
        assertEquals("liveblog.aj", aj.titel)
        assertEquals(Liveblog.ART_LINK, Liveblog.aljazeeraLink(Liveblog.Thema.UKRAINE).art)
    }

    @Test
    fun onlyBlogLinksAreRowsAtTileEnd() {
        assertTrue(Liveblog.isLinkSource(Liveblog.nzzSource()))
        assertTrue(Liveblog.isLinkSource(Liveblog.cnbcLink()))
        assertTrue(Liveblog.isLinkSource(Liveblog.guardianSource(Liveblog.Thema.NAHOST)))
        assertTrue(Liveblog.isLinkSource(Liveblog.aljazeeraLink(Liveblog.Thema.NAHOST)))
        // Sources with a timeline (time, headline) get a source header with a timeline
        assertTrue(!Liveblog.isLinkSource(Liveblog.zdfSource(Liveblog.Thema.NAHOST)))
        assertTrue(!Liveblog.isLinkSource(Liveblog.ntvMarketSource()))
    }

    @Test
    fun marketIdsAndRateDay() {
        assertEquals(Liveblog.Thema.BOERSE, Liveblog.topicOf("lage-ZINSEN"))
        assertEquals(Liveblog.Thema.BOERSE, Liveblog.topicOf("lage-KONJUNKTUR"))
        assertEquals(Liveblog.Thema.BOERSE, Liveblog.topicOf("boerse-bewegungen"))
        assertEquals(Liveblog.Thema.ZINSTAG, Liveblog.topicOf("boerse-kalender"))
        // The remaining topics of the situation have no blog
        for (k in listOf("lage-GEOPOLITIK", "lage-ROHSTOFFE", "lage-KLIMA", "lage-TECHNIK")) assertNull(k, Liveblog.topicOf(k))
    }

    private val businessFeed = """<?xml version="1.0"?><rss version="2.0"><channel>
        <item><title>Business live: FTSE 100 and pound</title><link>https://www.theguardian.com/business/live/2026/dec/11/uk-gdp-markets-live</link><pubDate>Fri, 11 Dec 2026 08:00:00 GMT</pubDate></item>
        <item><title>Fed live: rate decision</title><link>https://www.theguardian.com/business/live/2026/dec/10/federal-reserve-rate-decision-live-updates</link><pubDate>Thu, 10 Dec 2026 19:00:00 GMT</pubDate></item>
        <item><title>Politics live</title><link>https://www.theguardian.com/politics/live/2026/dec/11/uk-politics-live</link><pubDate>Fri, 11 Dec 2026 09:00:00 GMT</pubDate></item>
        <item><title>Ein Artikel</title><link>https://www.theguardian.com/business/2026/dec/11/artikel</link><pubDate>Fri, 11 Dec 2026 09:30:00 GMT</pubDate></item>
        </channel></rss>"""

    @Test
    fun guardianMarketOnlyBusinessBlogsFedBlogFirst() {
        val jetzt = Liveblog.iso("2026-12-11T10:00:00Z")!!
        val tag = Liveblog.guardianMarketSource(Liveblog.Thema.BOERSE)
        val l = Liveblog.parseGuardian(businessFeed, jetzt, Regex(tag.muster))
        assertEquals(listOf("Business live: FTSE 100 and pound", "Fed live: rate decision"), l.map { it.titel })
        // On interest rate day the blog on the meeting comes before the daily blog
        val zins = Liveblog.guardianMarketSource(Liveblog.Thema.ZINSTAG)
        val z = Liveblog.mergeGuardian(listOf(Liveblog.parseGuardian(businessFeed, jetzt, Regex(zins.muster))), Regex(zins.bevorzugt))
        assertEquals(listOf("Fed live: rate decision", "Business live: FTSE 100 and pound"), z.map { it.titel })
        assertEquals(3, 1 + zins.weitere.size)
        assertTrue(tag.sofort && !zins.sofort)
        assertTrue(zins.weitere.none { "theguardian.com/business/live" in it })
    }

    @Test
    fun cnbcOnlyAsFixedLink() {
        val v = Liveblog.linkEntries(Liveblog.cnbcLink()).single()
        assertEquals("https://www.cnbc.com/markets/", v.link)
        assertEquals("liveblog.cnbc", v.titel)
    }

    @Test
    fun tariffsAreInEconomySearch() {
        val s = ThemaNachrichten.situationOf(Lagebild.Thema.KONJUNKTUR)!!
        for (w in listOf("Zölle", "Strafzölle", "Zollstreit", "Handelskrieg")) assertTrue(w, w in s.de)
        for (w in listOf("tariff", "tariffs", "\"trade war\"")) assertTrue(w, w in s.en)
    }

    @Test
    fun ntvMarketDayFromFeed() {
        val rss = """<?xml version="1.0"?><rss version="2.0"><channel>
            <item><title>Der Börsen-Tag: K+S sichert sich EIB-Kredit</title><link>https://www.n-tv.de/wirtschaft/der_boersen_tag/K-S-id1.html</link><pubDate>Fri, 11 Dec 2026 11:45:10 +0100</pubDate></item>
            <item><title>Der Börsen-Tag: Ölpreise fallen kräftig</title><link>https://www.n-tv.de/wirtschaft/der_boersen_tag/Oel-id2.html</link><pubDate>Fri, 11 Dec 2026 11:23:54 +0100</pubDate></item>
            <item><title>Ohne Datum</title><link>https://www.n-tv.de/x.html</link></item>
            </channel></rss>"""
        val l = Liveblog.parseNtvMarkets(rss)
        assertEquals(listOf("K+S sichert sich EIB-Kredit", "Ölpreise fallen kräftig"), l.map { it.titel })
        assertEquals(Liveblog.iso("2026-12-11T10:45:10Z"), l[0].zeit)
        assertEquals("https://www.n-tv.de/wirtschaft/der_boersen_tag/Oel-id2.html", l[1].link)
        assertTrue(Liveblog.parseNtvMarkets("<html></html>").isEmpty())
    }

    @Test
    fun economySearchUrlStaysShortAndEncoded() {
        val s = ThemaNachrichten.situationOf(Lagebild.Thema.KONJUNKTUR)!!
        for ((teil, deutsch) in listOf(s.de to true, s.en to false)) {
            val url = app.tryfolio.market.Rss.googleNewsSearchUrl(ThemaNachrichten.buildRequest(teil, ThemaNachrichten.TAGE_THEMA), deutsch)
            assertTrue(url.length < 600)
            // Spaces and quotes are encoded, nothing raw in the address
            assertTrue(url.none { it == ' ' || it == '"' })
        }
        assertTrue(app.tryfolio.market.Rss.googleNewsSearchUrl(ThemaNachrichten.buildRequest(s.en, 7), false).contains("%22trade+war%22"))
    }
}
