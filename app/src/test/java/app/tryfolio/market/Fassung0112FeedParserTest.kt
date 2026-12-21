package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Small invented feeds in the form of the providers arXiv, Wall Street Journal and CNBC: the reader reads title, link, teaser and
// time, with arXiv only title and link to the abstract page remain.
class Fassung0112FeedParserTest {

    private val arxiv = """<?xml version='1.0' encoding='UTF-8'?>
<rss xmlns:arxiv="http://arxiv.org/schemas/atom" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:atom="http://www.w3.org/2005/Atom" version="2.0">
  <channel>
    <title>physics.optics updates on arXiv.org</title>
    <link>http://rss.arxiv.org/rss/physics.optics</link>
    <item>
      <title>Erfundene Messung der Phasenlage in Glasfasern</title>
      <link>https://arxiv.org/abs/2699.00001</link>
      <description>arXiv:2699.00001v1 Announce Type: new
Abstract: Dieser erfundene Abstract beschreibt eine Messung und enthaelt viele weitere Woerter, die nicht angezeigt werden duerfen.</description>
      <guid isPermaLink="false">oai:arXiv.org:2699.00001v1</guid>
      <category>physics.optics</category>
      <pubDate>Tue, 01 Dec 2026 00:00:00 -0500</pubDate>
      <arxiv:announce_type>new</arxiv:announce_type>
      <dc:creator>Erika Beispiel, Max Muster</dc:creator>
    </item>
    <item>
      <title>Zweiter erfundener Beitrag zu Wellenleitern</title>
      <link>https://arxiv.org/abs/2699.00002</link>
      <description>arXiv:2699.00002v2 Announce Type: replace
Abstract: Noch ein erfundener Abstract.</description>
      <pubDate>Tue, 01 Dec 2026 00:00:00 -0500</pubDate>
    </item>
  </channel>
</rss>"""

    private val wsj = """<?xml version="1.0" encoding="UTF-8"?>
<rss xmlns:content="http://purl.org/rss/1.0/modules/content/" xmlns:media="http://search.yahoo.com/mrss/" xmlns:dc="http://purl.org/dc/elements/1.1/" version="2.0">
<channel>
<title>Beispiel Journal: Markets</title>
<link>https://beispiel-journal.test/finance</link>
<item>
<guid isPermaLink="false">erfunden-1</guid>
<title>Aktien starten ruhig in den Dezember</title>
<description>Ein erfundener Teaser in einem Satz.</description>
<link>https://beispiel-journal.test/articles/aktien-ruhig</link>
<pubDate>Tue, 01 Dec 2026 08:46:18 GMT</pubDate>
<media:content url="https://beispiel-journal.test/bild.jpg" medium="image"/>
<dc:creator>Erfundene Redaktion</dc:creator>
</item>
<item>
<guid isPermaLink="false">erfunden-2</guid>
<title>Anleihen geben nach</title>
<description>Zweiter erfundener Teaser.</description>
<link>https://beispiel-journal.test/articles/anleihen</link>
<pubDate>Tue, 01 Dec 2026 07:00:00 GMT</pubDate>
</item>
</channel></rss>"""

    private val cnbc = """<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:dc="http://purl.org/dc/elements/1.1/"><channel><title>Beispiel Sender Finance</title>
<item><link>https://beispiel-sender.test/2026/12/01/ergebnisse.html</link><guid isPermaLink="false">108000001</guid>
<title>Erfundene Zahlen uebertreffen die Erwartung</title><description>Der erfundene Konzern meldet mehr Umsatz als erwartet.</description>
<pubDate>Tue, 01 Dec 2026 04:27 GMT</pubDate></item>
</channel></rss>"""

    private fun quelle(schluessel: String, anbieter: Rss.Anbieter = Rss.Anbieter.TECHNIK) =
        Rss.Quelle(schluessel, schluessel, "https://beispiel-feed.test/$schluessel", Rss.Kategorie.UNTERNEHMEN, anbieter)

    @Test
    fun arxivReadsOnlyTitleAndAbstractLink() {
        val q = quelle("arxiv-optics")
        assertTrue(FeedAnzeige.isTitleOnly(q))
        assertEquals(FeedAnzeige.ARXIV_ABSTAND_MS, FeedAnzeige.pauseMillisFor(q))
        val roh = Rss.readFrom(arxiv, q.name, q.kategorie, schluessel = q.schluessel, basis = q.adresse)
        assertEquals(2, roh.size)
        // Before trimming, the abstract is in the teaser
        assertTrue(roh[0].zusammenfassung.contains("Abstract"))
        val liste = FeedAnzeige.processedFeed(q, roh)
        assertEquals(listOf("Erfundene Messung der Phasenlage in Glasfasern", "Zweiter erfundener Beitrag zu Wellenleitern"), liste.map { it.titel })
        assertEquals(listOf("https://arxiv.org/abs/2699.00001", "https://arxiv.org/abs/2699.00002"), liste.map { it.link })
        assertTrue(liste.all { it.zusammenfassung.isEmpty() && !it.zusammenfassungGekuerzt && it.absaetze.isEmpty() })
        assertTrue(liste.all { it.zeit > 0L })
    }

    @Test
    fun arxivPausesThreeSecondsPerHost() {
        assertEquals(3_000L, FeedAnzeige.ARXIV_ABSTAND_MS)
        assertEquals("rss.arxiv.org", HostPause.host("https://rss.arxiv.org/rss/eess.SP"))
        assertFalse(FeedAnzeige.isTitleOnly(quelle("wsj-maerkte")))
        assertEquals(0L, FeedAnzeige.pauseMillisFor(quelle("wsj-maerkte", Rss.Anbieter.WELTPRESSE)))
    }

    @Test
    fun wsjReadsTitleTeaserLinkAndTime() {
        val liste = Rss.readFrom(wsj, "Beispiel Journal", Rss.Kategorie.MAERKTE, schluessel = "wsj-maerkte", basis = "https://feeds.beispiel-journal.test/rss")
        assertEquals(2, liste.size)
        val e = liste[0]
        assertEquals("Aktien starten ruhig in den Dezember", e.titel)
        assertEquals("https://beispiel-journal.test/articles/aktien-ruhig", e.link)
        assertEquals("Ein erfundener Teaser in einem Satz.", e.zusammenfassung)
        assertTrue(e.zeit > liste[1].zeit)
        assertEquals(setOf("wsj-maerkte"), e.quellen)
        // Without full text from the feed
        assertTrue(e.absaetze.isEmpty())
    }

    @Test
    fun cnbcReadsShortTimeWithoutSeconds() {
        val liste = Rss.readFrom(cnbc, "CNBC", Rss.Kategorie.UNTERNEHMEN, schluessel = "cnbc-top", basis = "https://beispiel-sender.test/rss")
        assertEquals(1, liste.size)
        val e = liste.single()
        assertEquals("Erfundene Zahlen uebertreffen die Erwartung", e.titel)
        assertEquals("https://beispiel-sender.test/2026/12/01/ergebnisse.html", e.link)
        assertTrue(e.zusammenfassung.startsWith("Der erfundene Konzern"))
        assertTrue(e.zeit > 0L)
    }
}
