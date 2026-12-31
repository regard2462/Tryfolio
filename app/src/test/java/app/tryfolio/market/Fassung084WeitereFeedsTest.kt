package app.tryfolio.market

import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenwahl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Further news feeds (RssQuellen): off by default, no duplicates, no GitHub hosts, no browser user agent, reading mode,
// peculiarities of the feeds.
class Fassung084WeitereFeedsTest {

    private fun createNew(deutsch: Boolean) = RssQuellen.allOf(deutsch)

    private fun host(adresse: String) = java.net.URI(adresse).host.orEmpty().lowercase()

    @Test
    fun newFeedsAreOffByDefault() {
        for (deutsch in listOf(true, false)) {
            val liste = createNew(deutsch)
            assertTrue(liste.size > 100)
            val aus = Rss.disabledSources("")
            assertTrue(liste.all { it.schluessel in aus })
            // An existing selection leaves them off too
            assertTrue(liste.all { it.schluessel in Rss.disabledSources("bbc,ezb") })
            for (q in liste) {
                assertEquals(q.schluessel, Rss.Art.RSS, q.art)
                assertTrue(q.schluessel, q.adresse.startsWith("https://") && Rss.isValidWalletAddress(q.adresse))
                assertTrue(q.schluessel, (q.gruppe.isNotBlank() || q.anbieter == Rss.Anbieter.BRIEFE) && q.name.isNotBlank() && q.kurz.isNotBlank())
                assertTrue(q.schluessel, q.sprache == "en" || q.sprache == "de" || q.sprache.isEmpty())
            }
        }
        // Switching on applies only to the chosen source
        val an = Rss.toggleKind("", "ft-home", true)
        assertFalse("ft-home" in Rss.disabledSources(an))
        assertTrue("ft-maerkte" in Rss.disabledSources(an))
        assertTrue("ft-home" in Rss.disabledSources(Rss.toggleKind(an, "ft-home", false)))
    }

    @Test
    fun noDuplicates() {
        for (deutsch in listOf(true, false)) {
            val alle = Rss.builtInSources(deutsch)
            assertEquals(alle.size, alle.map { it.schluessel }.toSet().size)
            assertEquals(alle.size, alle.map { it.adresse }.toSet().size)
        }
        // Existing feeds stay once
        val alle = Rss.builtInSources(true)
        for (s in listOf("derstandard", "aktionaer", "cbc", "cna", "hindustan-times", "boc", "sec-presse", "cftc-presse", "eia-presse", "doe", "nasdaq-maerkte", "reuters")) {
            assertEquals(s, 1, alle.count { it.schluessel == s })
        }
        assertTrue(RssQuellen.allOf(true).none { it.schluessel in setOf("derstandard", "aktionaer", "cbc", "cna", "hindustan-times", "boc", "doe", "nasdaq-maerkte", "reuters") })
    }

    @Test
    fun noGithubHostsAndNoBrowserUserAgent() {
        for (q in createNew(true) + createNew(false)) {
            assertFalse(q.schluessel, OhneGithub.isBlockedHost(host(q.adresse)))
            assertFalse(q.schluessel, q.browserKennung)
        }
        // The existing source with browser user agent stays unchanged
        assertTrue(Rss.builtInSources(true).first { it.schluessel == "nasdaq-maerkte" }.browserKennung)
        // Left out: Investing.com, Nasdaq stocks, Mining.com, Boerse Frankfurt and the sources from package 3
        val adressen = createNew(true).joinToString(" ") { it.adresse }
        assertFalse(adressen.contains("investing.com"))
        assertFalse(adressen.contains("mining.com"))
        assertFalse(adressen.contains("boerse-frankfurt"))
    }

    @Test
    fun googleFeedsLoadOnlyWithGoogleNewsConsent() {
        val google = createNew(true).filter { it.google }
        assertEquals(setOf("ap-wirtschaft", "barrons", "zacks", "kitco"), google.map { it.schluessel }.toSet())
        assertTrue(google.all { host(it.adresse) == "news.google.com" })
        assertEquals(Quellenrang.Q.GOOGLENEWS, Quellenwahl.sourceKeyForHost("news.google.com"))
        assertTrue(Quellenwahl.needsConsent(Quellenrang.Q.GOOGLENEWS))
    }

    @Test
    fun articlesOpenOriginalPageFirst() {
        val vorhanden = (Rss.builtInSources(true) - RssQuellen.allOf(true).toSet()).map { host(it.adresse).removePrefix("www.") }
        for (q in createNew(true)) {
            if (q.google || host(q.adresse) == "bsky.app" || q.anbieter == Rss.Anbieter.BRIEFE) continue
            // Hosts that an existing feed already uses keep its behaviour
            if (vorhanden.any { host(q.adresse).removePrefix("www.").endsWith(it) }) continue
            val h = host(q.adresse)
            val link = "https://$h/artikel/1"
            // Same hosts as existing feeds (bank of canada, bafin, europa) keep their behaviour
            if (Rss.isTextAllowed(link)) continue
            assertTrue(q.schluessel + " " + h, Rss.lacksReaderMode(link))
        }
        assertTrue(Rss.lacksReaderMode("https://news.google.com/rss/articles/abc", "Zacks"))
        assertTrue(Rss.lacksReaderMode("https://news.google.com/rss/articles/abc", "AP News"))
        // Since 0.84 all Google News hits read only on tap, even without names in a list
        assertTrue(Rss.lacksReaderMode("https://news.google.com/rss/articles/abc", "Apple Insider"))
    }

    @Test
    fun fullTextOnlyForAuthoritiesCentralBanksAndBlogs() {
        for (q in createNew(true).filter { it.volltext }) {
            assertTrue(q.schluessel, q.anbieter in setOf(Rss.Anbieter.BEHOERDEN, Rss.Anbieter.NOTENBANKEN, Rss.Anbieter.BRIEFE))
        }
        assertFalse(createNew(true).first { it.schluessel == "blog-zerohedge" }.volltext)
        assertFalse(createNew(true).first { it.schluessel == "blog-abnormal" }.volltext)
        assertFalse(createNew(true).first { it.schluessel == "fortune" }.volltext)
        // Press, broadcasters, portals and agencies get the short teaser
        assertTrue(Rss.isPublisherFeed(createNew(true).first { it.schluessel == "fortune" }))
        assertTrue(Rss.isPublisherFeed(createNew(true).first { it.schluessel == "dlf-wirtschaft" }))
    }

    @Test
    fun groupsFormASubcategory() {
        val q = createNew(true)
        assertEquals(1, Rss.sourceSubcategories(Rss.Anbieter.WELTPRESSE, q).count { it.gruppe == "ft" })
        assertEquals(4, Rss.filter(emptyList(), Rss.Anbieter.WELTPRESSE, q, "ft").size + q.count { it.gruppe == "ft" })
    }

    @Test
    fun blueskyPostsWithoutTitle() {
        val xml = """<rss><channel><item><description>Fed holds rates steady as inflation cools. More at https://reut.rs/4iv9RuX</description>
            <link>https://bsky.app/profile/reuters.com/post/3abc</link><pubDate>Mon, 02 Nov 2026 16:05:19 GMT</pubDate></item></channel></rss>"""
        val e = Rss.readFrom(xml, "Reuters", Rss.Kategorie.MAERKTE, schluessel = "reuters-bsky").single()
        assertEquals("Fed holds rates steady as inflation cools. More at", e.titel)
        assertEquals("https://reut.rs/4iv9RuX", e.link)
        assertFalse(e.titel.contains("…"))
        val lang = "x".repeat(10) + " " + "Wort ".repeat(60)
        assertEquals(lang.trim(), Rss.titleFromText(lang))
    }

    @Test
    fun adsAndOwnNameInTitle() {
        val xml = """<rss><channel><item><id>0</id><title>Anzeige</title><link>https://x.de/a</link></item>
            <item><id>7</id><title>FinancialJuice: Oel steigt</title><link>https://x.de/b</link></item></channel></rss>"""
        val l = Rss.readFrom(xml, "FinancialJuice", Rss.Kategorie.MAERKTE)
        assertEquals(listOf("Oel steigt"), l.map { it.titel })
    }

    @Test
    fun utf8DespiteLatin1Header() {
        val kopf = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><rss><channel><item><title>"
        val s = (kopf + "Gewinn über Plan, 5 €" + "</title></item></channel></rss>").toByteArray(Charsets.UTF_8)
        assertTrue(Rss.text(s).contains("Gewinn über Plan, 5 €"))
        val latin = (kopf + "Gewinn über Plan" + "</title></item></channel></rss>").toByteArray(Charsets.ISO_8859_1)
        assertTrue(Rss.text(latin).contains("Gewinn über Plan"))
        assertNotNull(Rss.text(latin))
    }
}
