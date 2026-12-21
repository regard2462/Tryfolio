package app.tryfolio.market

import app.tryfolio.data.Account
import app.tryfolio.data.Backup
import app.tryfolio.data.Settings
import app.tryfolio.engine.EigenerFeed
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Own feeds (0.86): check address, save, rename, remove, take along with the backup, show only title, shortened
// teaser and link, pause per host. All feeds and addresses are invented.
class Fassung0112EigeneFeedsTest {

    private val adresse = "https://beispiel-feed.test/rss.xml"

    private fun feed(vararg z: EigenerFeed.Zugang) = EigenerFeed.Feed("f1", "Meine Feeds", emptyList(), z.toList(), true)

    private fun accessSource(url: String) =
        EigenerFeed.sourcesOf(listOf(feed(EigenerFeed.Zugang("Beispiel", url))), emptyList()).single()

    // A post with a long teaser and full text, as some feeds deliver it
    private val langerText = "Dies ist ein erfundener Absatz mit vielen Woertern. ".repeat(30)

    private val rssLang = """<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:content="http://purl.org/rss/1.0/modules/content/"><channel><title>Beispiel Feed</title>
<item><title>Erste Meldung</title><link>https://beispiel-feed.test/a1</link><pubDate>Tue, 01 Dec 2026 08:00:00 GMT</pubDate>
<description>$langerText</description><content:encoded><![CDATA[<p>$langerText</p><p>Zweiter Absatz $langerText</p>]]></content:encoded></item>
</channel></rss>"""

    private val atomLang = """<?xml version="1.0" encoding="utf-8"?>
<feed xmlns="http://www.w3.org/2005/Atom"><title>Beispiel Atom</title>
<entry><title>Atom Meldung</title><link rel="alternate" href="https://beispiel-feed.test/b1"/><updated>2026-12-01T08:00:00Z</updated>
<summary>$langerText</summary><content type="html">&lt;p&gt;$langerText&lt;/p&gt;</content></entry></feed>"""

    // ------------------------------------------------------------------ Checking the address

    @Test
    fun urlIsCleanedAndErrorsAreTerse() {
        assertEquals("https://beispiel-feed.test/rss.xml", EigenerFeed.addressFrom("  beispiel-feed.test/rss.xml ").adresse)
        assertEquals("https://beispiel-feed.test/rss.xml", EigenerFeed.addressFrom("HTTPS://Beispiel-Feed.test/rss.xml#oben").adresse)
        assertEquals(EigenerFeed.Fehler.LEER, EigenerFeed.addressFrom("https://").fehler)
        assertEquals(EigenerFeed.Fehler.SCHEMA, EigenerFeed.addressFrom("javascript:alert(1)").fehler)
        assertEquals(EigenerFeed.Fehler.ZUGANGSDATEN, EigenerFeed.addressFrom("https://name:geheim@beispiel-feed.test/rss").fehler)
        assertEquals(EigenerFeed.Fehler.ZUGANGSDATEN, EigenerFeed.addressFrom("https://beispiel-feed.test/rss?token=abc").fehler)
        assertEquals(EigenerFeed.Fehler.UNGUELTIG, EigenerFeed.addressFrom("https://kein host.test").fehler)
        assertEquals(EigenerFeed.Fehler.UNGUELTIG, EigenerFeed.addressFrom("https://einwort").fehler)
    }

    @Test
    fun emptyFeedIsStillAFeed() {
        val leerRss = """<?xml version="1.0"?><rss version="2.0"><channel><title>Leer</title></channel></rss>"""
        val leerAtom = "﻿<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!-- Kommentar -->\n<feed xmlns=\"http://www.w3.org/2005/Atom\"><title>Leer</title></feed>"
        val rdf = """<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><channel/></rdf:RDF>"""
        assertTrue(EigenerFeed.isFeedText(leerRss))
        assertTrue(EigenerFeed.isFeedText(leerAtom))
        assertTrue(EigenerFeed.isFeedText(rdf))
        assertTrue(EigenerFeed.isFeedText(rssLang))
        assertFalse(EigenerFeed.isFeedText("<!DOCTYPE html><html><head><title>Seite</title></head><body>Hallo</body></html>"))
        assertFalse(EigenerFeed.isFeedText("{\"feed\": []}"))
        assertFalse(EigenerFeed.isFeedText(""))
        assertEquals("Leer", EigenerFeed.feedTitle(leerRss))
        assertTrue(Rss.readFrom(leerRss, "", Rss.Kategorie.EIGENE, basis = adresse).isEmpty())
    }

    // ------------------------------------------------------------------ Save, rename, remove

    @Test
    fun addRenameRemoveAndSave() {
        var feeds = emptyList<EigenerFeed.Feed>()
        var f = EigenerFeed.withAccess(EigenerFeed.Feed("f1", "Meine Feeds"), EigenerFeed.Zugang("Beispiel", adresse))
        // The same address only once
        f = EigenerFeed.withAccess(f, EigenerFeed.Zugang("Doppelt", adresse))
        assertEquals(1, f.zugaenge.size)
        feeds = EigenerFeed.persist(feeds, f)
        assertEquals(1, feeds.size)

        val neu = EigenerFeed.renamedAccess(f.zugaenge.single(), "  Mein\tNeuer\nName  ")
        assertEquals("Mein Neuer Name", neu.titel)
        assertEquals(adresse, neu.adresse)
        assertEquals(EigenerFeed.MAX_ZUGANG_NAME, EigenerFeed.renamedAccess(neu, "x".repeat(300)).titel.length)
        assertEquals("", EigenerFeed.renamedAccess(neu, "   ").titel)

        feeds = EigenerFeed.persist(feeds, f.copy(zugaenge = listOf(neu)))
        assertEquals("Mein Neuer Name", feeds.single().zugaenge.single().titel)

        // Storage text and back
        val gelesen = EigenerFeed.readFrom(EigenerFeed.text(feeds))
        assertEquals(feeds, gelesen)

        // The access method becomes its own source with the new name
        val q = EigenerFeed.sourcesOf(gelesen, emptyList()).single()
        assertEquals("Mein Neuer Name", q.name)
        assertEquals(Rss.Anbieter.EIGENE, q.anbieter)

        // Removing: without access method and without source the feed is not valid, the feed itself goes via entfernen
        assertFalse(EigenerFeed.validated(f.copy(zugaenge = emptyList())))
        assertTrue(EigenerFeed.removeEntry(feeds, "f1").isEmpty())
    }

    @Test
    fun damagedRowsAndInvalidUrlsDroppedOnRead() {
        val text = "F\tf1\tName\t1\nZ\tOk\t$adresse\nZ\tBose\tjavascript:alert(1)\nZ\tZugang\thttps://u:p@beispiel-feed.test/x\nZ\tnur zwei"
        val f = EigenerFeed.readFrom(text).single()
        assertEquals(listOf(adresse), f.zugaenge.map { it.adresse })
    }

    // ------------------------------------------------------------------ Backup

    @Test
    fun backupIncludesFeedsAndRechecksThemOnRestore() {
        val f = EigenerFeed.withAccess(EigenerFeed.Feed("f1", "Meine Feeds"), EigenerFeed.Zugang("Beispiel", adresse))
        val text = EigenerFeed.text(listOf(f))
        val s = Settings(newsFeedKategorien = text)
        val p = (Backup.parse(Backup.export(Account(), s, 1L)) as Backup.Outcome.Ok).payload.settings
        assertEquals(text, p.newsFeeds)
        assertEquals(listOf(f), EigenerFeed.readFrom(p.newsFeeds))

        // A modified file with a disallowed address loses it when read
        val bose = text + "\nZ\tBose\tftp://beispiel-feed.test/x"
        assertEquals(listOf(f), EigenerFeed.readFrom(bose))
        // Older files without the field stay readable and leave the feeds empty
        val alt = "{\"app\":\"tryfolio\",\"format\":2,\"account\":{\"cash\":5.0},\"settings\":{\"land\":\"AT\"}}"
        assertEquals("", (Backup.parse(alt) as Backup.Outcome.Ok).payload.settings.newsFeeds)
    }

    // ------------------------------------------------------------------ Only title, shortened teaser and link

    @Test
    fun ownFeedsShowOnlyTitleShortTeaserAndLink() {
        for (xml in listOf(rssLang, atomLang)) {
            val q = accessSource(adresse)
            // Even with full-text reading requested, the whole post never comes from the feed
            val roh = Rss.readFrom(xml, q.name, q.kategorie, schluessel = q.schluessel, basis = q.adresse, volltext = true)
            val e = FeedAnzeige.processedFeed(q, roh).single()
            assertTrue(e.titel.isNotBlank())
            assertTrue(e.link.startsWith("https://beispiel-feed.test/"))
            assertTrue(e.absaetze.isEmpty())
            assertTrue(e.zusammenfassung.length <= Rss.ANRISS_PRESSE_MAX)
            assertTrue(e.zusammenfassung.isNotBlank())
            assertTrue(e.zusammenfassungGekuerzt)
        }
    }

    @Test
    fun shortTeaserStaysUnchanged() {
        val kurz = """<rss version="2.0"><channel><item><title>Kurz</title><link>https://beispiel-feed.test/k</link><description>Ein kurzer Satz.</description></item></channel></rss>"""
        val q = accessSource(adresse)
        val e = FeedAnzeige.processedFeed(q, Rss.readFrom(kurz, q.name, q.kategorie, basis = q.adresse)).single()
        assertEquals("Ein kurzer Satz.", e.zusammenfassung)
        assertFalse(e.zusammenfassungGekuerzt)
    }

    @Test
    fun ordinaryFeedsStayUntouched() {
        val q = Rss.Quelle("x", "X", "https://beispiel-feed.test/x", Rss.Kategorie.MAERKTE, Rss.Anbieter.PORTALE)
        val liste = Rss.readFrom(rssLang, "X", Rss.Kategorie.MAERKTE, basis = q.adresse)
        assertEquals(liste, FeedAnzeige.processedFeed(q, liste))
        assertEquals(0L, FeedAnzeige.pauseMillisFor(q))
    }

    // ------------------------------------------------------------------ Pause per host

    @Test
    fun ownFeedsPausePerHost() {
        assertEquals(FeedAnzeige.EIGENE_ABSTAND_MS, FeedAnzeige.pauseMillisFor(accessSource(adresse)))
        assertEquals("beispiel-feed.test", HostPause.host("HTTPS://Beispiel-Feed.test:8443/a/b?x=1#y"))
    }

    @Test
    fun requestsToSameHostKeepTheSpacing() = runBlocking {
        var jetzt = 1_000_000L
        val pause = HostPause { jetzt }
        // Three requests at once: immediately, after three and after six seconds
        assertEquals(0L, pause.reserveSlot("rss.arxiv.org", 3_000L))
        assertEquals(3_000L, pause.reserveSlot("rss.arxiv.org", 3_000L))
        assertEquals(6_000L, pause.reserveSlot("rss.arxiv.org", 3_000L))
        // Another host does not wait
        assertEquals(0L, pause.reserveSlot("beispiel-feed.test", 2_000L))
        // After the waiting time the host is free again
        jetzt += 20_000L
        assertEquals(0L, pause.reserveSlot("rss.arxiv.org", 3_000L))
        assertEquals(3_000L, pause.reserveSlot("rss.arxiv.org", 3_000L))
        // Without interval no pause
        assertEquals(0L, pause.reserveSlot("rss.arxiv.org", 0L))
        Unit
    }

    @Test
    fun hostRestsAfterAFailure() = runBlocking {
        var jetzt = 5_000_000L
        val pause = HostPause { jetzt }
        assertFalse(pause.isResting("beispiel-feed.test"))
        pause.recordFailure("beispiel-feed.test")
        assertTrue(pause.isResting("beispiel-feed.test"))
        assertFalse(pause.isResting("rss.arxiv.org"))
        jetzt += HostPause.RUHE_MIN * 60_000L + 1L
        assertFalse(pause.isResting("beispiel-feed.test"))
        Unit
    }

    @Test
    fun checkWithoutEntriesStaysAFeed() {
        val p = NewsRepository.Pruefung(true, 0, "Leer", feed = true)
        assertTrue(p.feed)
        assertEquals(0, p.anzahl)
        // Without a declaration: feed, if entries are there
        assertTrue(NewsRepository.Pruefung(true, 3, "T").feed)
        assertFalse(NewsRepository.Pruefung(true, 0, "").feed)
    }
}
