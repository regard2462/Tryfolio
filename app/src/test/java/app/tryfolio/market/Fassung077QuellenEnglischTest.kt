package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

// English-language sources 0.77: entry per source (name, https address, category, language), switched off until chosen,
// and one reading test per feed form with short, self-written examples.
class Fassung077QuellenEnglischTest {

    private val neu = Rss.ENGLISCH_NEU

    private fun sourcesOf(deutsch: Boolean) = Rss.builtInSources(deutsch).filter { it.schluessel in neu }

    @Test
    fun everyNewSourceIsFullyRegistered() {
        for (deutsch in listOf(true, false)) {
            val liste = sourcesOf(deutsch)
            assertEquals(neu.toSet(), liste.map { it.schluessel }.toSet())
            for (q in liste) {
                assertTrue(q.schluessel, q.name.isNotBlank())
                assertTrue(q.schluessel, q.kurz.isNotBlank())
                assertTrue(q.schluessel + " " + q.adresse, q.adresse.startsWith("https://") && Rss.isValidWalletAddress(q.adresse))
                assertTrue(q.schluessel, q.art == Rss.Art.RSS)
                // Providers with own subcategory per feed: press, central banks, authorities
                assertTrue(q.schluessel, q.anbieter in setOf(Rss.Anbieter.PRESSE, Rss.Anbieter.NOTENBANKEN, Rss.Anbieter.BEHOERDEN))
                assertEquals(q.schluessel, q.unter)
            }
        }
    }

    @Test
    fun keysAreUniqueAndCategoriesMatch() {
        val alle = Rss.builtInSources(true)
        assertEquals(alle.size, alle.map { it.schluessel }.toSet().size)
        assertEquals(alle.size, alle.map { it.adresse }.toSet().size)
        val k = sourcesOf(true).associate { it.schluessel to it.kategorie }
        assertEquals(Rss.Kategorie.ZENTRALBANKEN, k["boc"])
        assertEquals(Rss.Kategorie.ZENTRALBANKEN, k["ezb-blog"])
        assertEquals(Rss.Kategorie.ZENTRALBANKEN, k["fed-reden"])
        assertEquals(Rss.Kategorie.ROHSTOFFE_DEVISEN, k["eia-presse"])
        assertEquals(Rss.Kategorie.ROHSTOFFE_DEVISEN, k["doe"])
        assertEquals(Rss.Kategorie.KONJUNKTUR, k["cbc"])
        assertEquals(Rss.Anbieter.NOTENBANKEN, sourcesOf(true).first { it.schluessel == "boc" }.anbieter)
        assertEquals(Rss.Anbieter.BEHOERDEN, sourcesOf(true).first { it.schluessel == "doe" }.anbieter)
    }

    @Test
    fun newSourcesAreOffUntilChosen() {
        val aus = Rss.disabledSources("")
        for (s in neu) assertTrue(s, s in aus)
        // An existing selection does not grow silently: whoever switched something off before still sees the new ones off
        val alt = Rss.disabledSources("bbc,ezb")
        assertTrue(neu.all { it in alt })
        assertTrue("bbc" in alt && "ezb" in alt)
        // Switching on applies only to the chosen source
        val cbc = Rss.toggleKind("", "cbc", true)
        assertFalse("cbc" in Rss.disabledSources(cbc))
        assertTrue("cna" in Rss.disabledSources(cbc))
        assertTrue("cbc" in Rss.disabledSources(Rss.toggleKind(cbc, "cbc", false)))
    }

    // The headlines count as English (Wichtig.englisch), also where the feed only delivers a short title
    @Test
    fun englishLanguageFlag() {
        val beispiele = mapOf(
            "cbc" to ("Bank of Canada says rates will stay on hold" to "https://www.cbc.ca/news/business/x-1.1"),
            "cna" to ("Oil rises as the dollar falls" to "https://www.channelnewsasia.com/business/x-1"),
            "hindustan-times" to ("Sensex ends the week at a new high" to "https://www.hindustantimes.com/business/x.html"),
            "boc" to ("Governor speaks on the outlook for inflation" to "https://www.bankofcanada.ca/2026/11/x/"),
            "ezb-blog" to ("How the euro area is coping with the price shock" to "https://www.ecb.europa.eu/press/blog/x.en.html"),
            "fed-reden" to ("Governor on the labor market and the outlook" to "https://www.federalreserve.gov/newsevents/speech/x.htm"),
            "eia-presse" to ("EIA expects the winter fuel bill to rise" to "https://www.eia.gov/pressroom/releases/press1.php"),
            "doe" to ("Department announces a loan for the grid" to "https://www.energy.gov/articles/x"),
        )
        for ((s, t) in beispiele) {
            assertTrue(s, Wichtig.inEnglish(Rss.Eintrag(titel = t.first, link = t.second, zeit = 1L, quellen = setOf(s))))
        }
    }

    // RSS 2.0 with CDATA and US time zone (CBC, Hindustan Times, Fed): title, link, time, teaser without markup
    @Test
    fun readsRssWithTimeZoneAbbreviation() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?><rss version="2.0"><channel><title>Beispiel</title>
            <item><title><![CDATA[Rates stay on hold]]></title><link><![CDATA[https://example.org/a?cmp=rss]]></link>
            <description><![CDATA[<p>Short <b>summary</b> of the story.</p>]]></description>
            <pubDate>Wed, 11 Nov 2026 12:01:59 EST</pubDate></item></channel></rss>"""
        val e = Rss.readFrom(xml, "CBC News", Rss.Kategorie.KONJUNKTUR, schluessel = "cbc").single()
        assertEquals("Rates stay on hold", e.titel)
        assertEquals("https://example.org/a?cmp=rss", e.link)
        assertEquals(Instant.parse("2026-11-11T17:01:59Z").toEpochMilli(), e.zeit)
        assertEquals("Short summary of the story.", e.zusammenfassung)
        assertEquals("CBC News", e.quelle)
        assertEquals(setOf("cbc"), e.quellen)
    }

    // RSS with time only as dc:date (Bank of Canada)
    @Test
    fun readsRssWithDcDate() {
        val xml = """<rss version="2.0" xmlns:dc="http://purl.org/dc/elements/1.1/"><channel>
            <item><title>Policy rate announcement</title><link>https://example.org/2026/10/pr/</link>
            <description>The rate is set at a fixed level.</description><dc:date>2026-10-28T14:00:00+00:00</dc:date></item></channel></rss>"""
        val e = Rss.readFrom(xml, "Bank of Canada", Rss.Kategorie.ZENTRALBANKEN, schluessel = "boc").single()
        assertEquals(Instant.parse("2026-10-28T14:00:00Z").toEpochMilli(), e.zeit)
        assertEquals("The rate is set at a fixed level.", e.zusammenfassung)
    }

    // Relative links against the address of the feed (EIA), time zone as abbreviation EST
    @Test
    fun readsRelativeLinks() {
        val xml = """<rss version="2.0"><channel><item><title>Winter outlook</title><link>/pressroom/releases/press1.php</link>
            <description>Short text.</description><pubDate>Tue, 10 Nov 2026 12:00:00 EST</pubDate></item></channel></rss>"""
        val q = Rss.builtInSources(true).first { it.schluessel == "eia-presse" }
        val e = Rss.readFrom(xml, q.name, q.kategorie, schluessel = q.schluessel, basis = q.adresse).single()
        assertEquals("https://www.eia.gov/pressroom/releases/press1.php", e.link)
        assertEquals(Instant.parse("2026-11-10T17:00:00Z").toEpochMilli(), e.zeit)
    }

    // Double slash in the path (ECB blog) and title without teaser
    @Test
    fun readsDoubleSlash() {
        val xml = """<rss version="2.0"><channel><item><title>An example post</title>
            <link>https://www.ecb.europa.eu//press/blog/date/2026/html/post.en.html</link>
            <pubDate>Wed, 11 Nov 2026 11:00:00 +0100</pubDate></item></channel></rss>"""
        val e = Rss.readFrom(xml, "ECB Blog", Rss.Kategorie.ZENTRALBANKEN, schluessel = "ezb-blog").single()
        assertEquals("https://www.ecb.europa.eu/press/blog/date/2026/html/post.en.html", e.link)
        assertEquals("", e.zusammenfassung)
        assertEquals(Instant.parse("2026-11-11T10:00:00Z").toEpochMilli(), e.zeit)
    }

    // Long teaser is limited to 400 characters, markup removed
    @Test
    fun longTeaserIsKeptShort() {
        val lang = "word ".repeat(300)
        val xml = """<rss version="2.0"><channel><item><title>Long item</title><link>https://example.org/long</link>
            <description><![CDATA[<p>$lang</p>]]></description><pubDate>Wed, 11 Nov 2026 22:38:54 GMT</pubDate></item></channel></rss>"""
        val e = Rss.readFrom(xml, "CBC News", Rss.Kategorie.KONJUNKTUR, schluessel = "cbc").single()
        assertTrue(e.zusammenfassung.length <= 400)
        assertFalse(e.zusammenfassung.contains('<'))
    }

    @Test
    fun extrasAreFreeOfDuplicates() {
        val eingebaut = Rss.builtInSources(true)
        val zusatz = NachrichtenZusatz.QUELLEN.map { it.schluessel }
        assertEquals(zusatz.size, zusatz.toSet().size)
        assertEquals(eingebaut.size, eingebaut.map { it.schluessel }.toSet().size)
    }
}
