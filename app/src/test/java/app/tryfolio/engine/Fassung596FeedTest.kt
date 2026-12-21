package app.tryfolio.engine

import app.tryfolio.data.MITTEILUNG_ALLE
import app.tryfolio.data.MITTEILUNG_AUS
import app.tryfolio.data.MITTEILUNG_EIGENE
import app.tryfolio.data.MITTEILUNG_EIGENE_WICHTIGE
import app.tryfolio.data.MITTEILUNG_QUELLEN
import app.tryfolio.data.MITTEILUNG_WICHTIGE
import app.tryfolio.market.Rss
import org.junit.Assert.*
import org.junit.Test

// Tests for own news feeds (5.96): storage text, address check, sources, merging and notifications.
class Fassung596FeedTest {

    // Address is fine and is cleaned up to erwartet.
    private fun ok(eingabe: String, erwartet: String) {
        val a = EigenerFeed.addressFrom(eingabe)
        assertNull(a.fehler)
        assertEquals(erwartet, a.adresse)
    }

    // Address is rejected with this error.
    private fun fehler(eingabe: String, erwartet: EigenerFeed.Fehler) {
        val a = EigenerFeed.addressFrom(eingabe)
        assertNull(a.adresse)
        assertEquals(erwartet, a.fehler)
    }

    // Write storage text and read it back: order and fields stay, tab in the name becomes a space.
    @Test
    fun storageTextRoundTrip() {
        val feeds = listOf(
            EigenerFeed.Feed("f1", "Wirtschaft", listOf("ntv", "tagesschau-wirtschaft"), listOf(EigenerFeed.Zugang("Mein Blog", "https://beispiel.de/feed"))),
            EigenerFeed.Feed("f2", "Nur Zugaenge", zugaenge = listOf(EigenerFeed.Zugang("Zweiter Blog", "https://blog.beispiel.de/rss"))),
        )
        assertEquals(feeds, EigenerFeed.readFrom(EigenerFeed.text(feeds)))
        assertEquals("F\tf3\tA B\t1", EigenerFeed.text(listOf(EigenerFeed.Feed("f3", "A\tB"))))
        assertEquals(listOf(EigenerFeed.Feed("f3", "A B")), EigenerFeed.readFrom("F\tf3\tA B\n"))
    }

    // lesen forgives broken lines, Q before the first F, duplicate ID, empty name and invalid access data.
    @Test
    fun robustParsing() {
        assertEquals(emptyList<EigenerFeed.Feed>(), EigenerFeed.readFrom(""))
        val text = "Q\tntv\n" +                                     // before the first F, no effect
            "Muell\n" +                                             // unknown line
            "F\tf1\tWirtschaft\n" +
            "Q\tntv\n" +
            "Q\tsz\n" +
            "Q\tntv\n" +                                            // Duplicate is dropped
            "Z\tBlog\tftp://beispiel.de/feed\n" +                   // Scheme not allowed
            "Z\tMit Token\thttps://beispiel.de/feed?token=abc\n" +  // Credentials in the address
            "Z\tNur Titel\n" +                                      // broken line
            "Z\tGut\thttps://gut.de/feed\n" +
            "F\tf1\tZweite\n" +                                     // duplicate ID, the first wins
            "Q\tbbc\n" +                                            // belongs to the discarded second F
            "F\tf3\t\n" +                                           // empty name
            "F\t\tOhne Kennung\n"                                   // empty ID
        val erwartet = listOf(
            EigenerFeed.Feed("f1", "Wirtschaft", listOf("ntv", "sz"), listOf(EigenerFeed.Zugang("Gut", "https://gut.de/feed"))),
        )
        assertEquals(erwartet, EigenerFeed.readFrom(text))
    }

    // speichern replaces at the same position for the same ID, appends new ones at the end and limits the number.
    @Test
    fun savingReplacesAndLimits() {
        val f1 = EigenerFeed.Feed("f1", "Eins", listOf("ntv"))
        val f2 = EigenerFeed.Feed("f2", "Zwei", zugaenge = listOf(EigenerFeed.Zugang("Blog", "https://beispiel.de/feed")))
        val feeds = listOf(f1, f2)
        assertEquals(listOf(EigenerFeed.Feed("f1", "Eins neu", listOf("sz")), f2), EigenerFeed.persist(feeds, EigenerFeed.Feed("f1", "Eins neu", listOf("sz"))))
        val f3 = EigenerFeed.Feed("f3", "Drei", listOf("bbc"))
        assertEquals(listOf(f1, f2, f3), EigenerFeed.persist(feeds, f3))
        assertEquals(feeds, EigenerFeed.persist(feeds, EigenerFeed.Feed("f4", "Ohne Quelle")))
        val voll = (1..EigenerFeed.MAX_FEEDS).map { EigenerFeed.Feed("k$it", "Feed $it", listOf("ntv")) }
        assertEquals(voll, EigenerFeed.persist(voll, EigenerFeed.Feed("neu", "Zu viel", listOf("sz"))))
        assertEquals(listOf(f2), EigenerFeed.removeEntry(feeds, "f1"))
    }

    // newDeviceId appends sequence numbers until the ID is free.
    @Test
    fun newIdIsUnique() {
        val feeds = listOf(EigenerFeed.Feed("f1", "Eins"), EigenerFeed.Feed("f2", "Zwei"))
        assertEquals("f3", EigenerFeed.newDeviceId(feeds, 3L))
        val mitF3 = feeds + EigenerFeed.Feed("f3", "Drei")
        assertEquals("f3-2", EigenerFeed.newDeviceId(mitF3, 3L))
        assertEquals("f3-3", EigenerFeed.newDeviceId(mitF3 + EigenerFeed.Feed("f3-2", "Noch einer"), 3L))
    }

    // adresse cleans up valid inputs and rejects others with an error.
    @Test
    fun addressesOf() {
        ok("https://www.n-tv.de/wirtschaft/rss", "https://www.n-tv.de/wirtschaft/rss")
        ok("HTTPS://WWW.Tagesschau.DE/wirtschaft/index~rss2.xml#oben", "https://www.tagesschau.de/wirtschaft/index~rss2.xml")
        ok("www.n-tv.de/wirtschaft/rss", "https://www.n-tv.de/wirtschaft/rss")
        ok("beispiel.de:8080/feed", "https://beispiel.de:8080/feed")
        ok("https://beispiel.de/rss?kategorie=wirtschaft", "https://beispiel.de/rss?kategorie=wirtschaft")
        ok("https://bücher.de/feed", "https://bücher.de/feed")
        fehler("", EigenerFeed.Fehler.LEER)
        fehler("https://", EigenerFeed.Fehler.LEER)
        fehler("ftp://beispiel.de/feed", EigenerFeed.Fehler.SCHEMA)
        fehler("feed://beispiel.de/rss", EigenerFeed.Fehler.SCHEMA)
        fehler("javascript:alert(1)", EigenerFeed.Fehler.SCHEMA)
        fehler("file:///etc/passwd", EigenerFeed.Fehler.SCHEMA)
        fehler("https://nutzer:geheim@beispiel.de/feed", EigenerFeed.Fehler.ZUGANGSDATEN)
        fehler("https://beispiel.de/feed?token=abc", EigenerFeed.Fehler.ZUGANGSDATEN)
        fehler("https://beispiel.de/rss?ApiKey=1", EigenerFeed.Fehler.ZUGANGSDATEN)
        fehler("https://beispiel/feed", EigenerFeed.Fehler.UNGUELTIG)
        fehler("https://bei spiel.de/x", EigenerFeed.Fehler.UNGUELTIG)
        fehler("https://-a.de/x", EigenerFeed.Fehler.UNGUELTIG)
        fehler("https://beispiel.de:99999/x", EigenerFeed.Fehler.UNGUELTIG)
        fehler("https://beispiel.de./x", EigenerFeed.Fehler.UNGUELTIG)
    }

    // builtInFor recognizes built-in sources across scheme, www and slash.
    @Test
    fun builtInDetected() {
        val quellen = Rss.builtInSources(true)
        val ntv = EigenerFeed.builtInFor("http://n-tv.de/wirtschaft/rss/", quellen)
        assertNotNull(ntv)
        assertEquals("ntv", ntv!!.schluessel)
        assertNull(EigenerFeed.builtInFor("https://fremd.example.org/feed", quellen))
    }

    // quellen creates only one source per address; addresses of built-in sources stay single.
    @Test
    fun sourcesWithoutDuplicateUrl() {
        val vorhandene = listOf(Rss.Quelle("ntv", "n-tv", "https://www.n-tv.de/wirtschaft/rss", Rss.Kategorie.MAERKTE, Rss.Anbieter.PRESSE))
        val feeds = listOf(
            EigenerFeed.Feed("f1", "Eins", zugaenge = listOf(EigenerFeed.Zugang("Blog", "https://beispiel.de/feed"))),
            EigenerFeed.Feed("f2", "Zwei", zugaenge = listOf(EigenerFeed.Zugang("Dasselbe", "https://beispiel.de/feed"))),
            EigenerFeed.Feed("f3", "Drei", zugaenge = listOf(EigenerFeed.Zugang("N-TV direkt", "http://n-tv.de/wirtschaft/rss/"))),
        )
        val zugaenge = EigenerFeed.sourcesOf(feeds, vorhandene)
        assertEquals(1, zugaenge.size)
        val q = zugaenge.first()
        assertEquals("feed:https://beispiel.de/feed", q.schluessel)
        assertEquals("Blog", q.name)
        assertEquals(Rss.Kategorie.EIGENE, q.kategorie)
        assertEquals(Rss.Anbieter.EIGENE, q.anbieter)
        assertTrue(EigenerFeed.isCustomAccess(q))
        val alle = vorhandene + zugaenge
        assertEquals(setOf("feed:https://beispiel.de/feed"), EigenerFeed.keyOf(feeds[0], alle))
        assertEquals(setOf("feed:https://beispiel.de/feed"), EigenerFeed.keyOf(feeds[1], alle))
        assertEquals(setOf("ntv"), EigenerFeed.keyOf(feeds[2], alle))
    }

    // eintraege merges the reports of the chosen sources without duplicates and sorted by time.
    @Test
    fun mergeUnique() {
        val feed = EigenerFeed.Feed("f1", "Eins", listOf("ntv", "tagesschau-wirtschaft"), listOf(EigenerFeed.Zugang("Blog", "https://beispiel.de/feed")))
        val zins = Rss.Eintrag("Zinsentscheid", "https://www.n-tv.de/zins.html", 3000L, quellen = setOf("ntv"))
        val doppeltLink = Rss.Eintrag("Dieselbe Meldung", "https://www.n-tv.de/zins.html", 2900L, quellen = setOf("tagesschau-wirtschaft"))
        val oel = Rss.Eintrag("Ölpreis steigt", "https://beispiel.de/a", 2800L, quellen = setOf("feed:https://beispiel.de/feed"))
        val doppeltTitel = Rss.Eintrag("ölpreis steigt", "https://beispiel.de/b", 2750L, quellen = setOf("feed:https://beispiel.de/feed"))
        val fremd = Rss.Eintrag("Fremde Meldung", "https://www.bbc.co.uk/x", 3200L, quellen = setOf("bbc"))
        val ohneZeit = Rss.Eintrag("Ohne Zeitstempel", "https://www.tagesschau.de/x", 0L, quellen = setOf("tagesschau-wirtschaft"))
        val alle = listOf(fremd, zins, doppeltLink, oel, doppeltTitel, ohneZeit)
        // Newest first, duplicates once, without time at the end
        assertEquals(listOf(zins, oel, ohneZeit), EigenerFeed.listEntries(alle, feed, emptyList()))
    }

    // fehlend names chosen keys for which there is no source.
    @Test
    fun sourcesMissing() {
        val feed = EigenerFeed.Feed("f1", "Eins", listOf("ntv", "sz"))
        val quellen = listOf(Rss.Quelle("ntv", "n-tv", "https://www.n-tv.de/wirtschaft/rss", Rss.Kategorie.MAERKTE, Rss.Anbieter.PRESSE))
        assertEquals(listOf("sz"), EigenerFeed.missingSources(feed, quellen))
    }

    // feedTitle takes the title of the feed, not that of the image or the reports.
    @Test
    fun feedTitleRssAndAtom() {
        val rss = """<?xml version="1.0" encoding="UTF-8"?><rss version="2.0"><channel><title>A &amp; B</title><image><url>https://beispiel.de/logo.png</url><title>Logo</title></image><item><title>X</title></item></channel></rss>"""
        assertEquals("A & B", EigenerFeed.feedTitle(rss))
        val atom = """<?xml version="1.0" encoding="UTF-8"?><feed xmlns="http://www.w3.org/2005/Atom"><title type="text">Mein Blog</title><entry><title>Y</title></entry></feed>"""
        assertEquals("Mein Blog", EigenerFeed.feedTitle(atom))
        assertEquals("", EigenerFeed.feedTitle("""<rss version="2.0"><channel><item><title>X</title></item></channel></rss>"""))
    }

    // Extract of a real RSS feed from the test resources.
    @Test
    fun realRssExcerpt() {
        val bytes = javaClass.classLoader!!.getResourceAsStream("feeds/fed-press-auszug.xml")!!.readBytes()
        val xml = Rss.text(bytes)
        assertEquals("FRB: Press Release - All Releases", EigenerFeed.feedTitle(xml))
        val eintraege = Rss.readFrom(xml, "Fed", Rss.Kategorie.ZENTRALBANKEN, schluessel = "fed")
        assertEquals(3, eintraege.size)
        assertEquals("Federal Reserve Board announces approval of application by The Bank of Nova Scotia", eintraege[0].titel)
        assertEquals("https://www.federalreserve.gov/newsevents/pressreleases/orders20261029a.htm", eintraege[0].link)
        assertEquals(java.time.Instant.parse("2026-10-29T20:30:00Z").toEpochMilli(), eintraege[0].zeit)
        assertEquals("Federal Reserve issues FOMC statement", eintraege[1].titel)
        assertEquals(java.time.Instant.parse("2026-10-28T18:00:00Z").toEpochMilli(), eintraege[1].zeit)
    }

    // Extract of a real Atom feed from the test resources.
    @Test
    fun realAtomExcerpt() {
        val bytes = javaClass.classLoader!!.getResourceAsStream("feeds/usgs-atom-auszug.xml")!!.readBytes()
        val xml = Rss.text(bytes)
        assertEquals("USGS Significant Earthquakes, Past Month", EigenerFeed.feedTitle(xml))
        val eintraege = Rss.readFrom(xml, "USGS", Rss.Kategorie.EIGENE, schluessel = "feed:x")
        assertEquals(3, eintraege.size)
        assertEquals("M 6.4 - southeast of Easter Island", eintraege[0].titel)
        assertEquals("https://earthquake.usgs.gov/earthquakes/eventpage/us7000ttxz", eintraege[0].link)
        assertEquals(java.time.Instant.parse("2026-10-30T10:38:47.040Z").toEpochMilli(), eintraege[0].zeit)
        assertEquals("https://earthquake.usgs.gov/earthquakes/eventpage/us6000u4r9", eintraege[1].link)
    }

    // With Atom the alternate link counts, even if replies, edit and self links come first.
    @Test
    fun atomAlternateLinkBeforeComments() {
        val atom = """<?xml version="1.0" encoding="UTF-8"?><feed xmlns="http://www.w3.org/2005/Atom"><title>Beispielblog</title>""" +
            """<entry><title>Erster Beitrag</title>""" +
            """<link rel='replies' type='application/atom+xml' href='https://beispiel.blogspot.com/feeds/1/comments/default' title='Kommentare'/>""" +
            """<link rel='edit' type='application/atom+xml' href='https://www.blogger.com/feeds/1/posts/default/1'/>""" +
            """<link rel='self' type='application/atom+xml' href='https://www.blogger.com/feeds/1/posts/default/1'/>""" +
            """<link rel='alternate' type='text/html' href='https://beispiel.blogspot.com/2026/11/beitrag.html'/>""" +
            """</entry>""" +
            """<entry><title>Zweiter Beitrag</title><link href="https://example.org/a"/></entry>""" +
            """</feed>"""
        val eintraege = Rss.readFrom(atom, "Blog", Rss.Kategorie.EIGENE)
        assertEquals(2, eintraege.size)
        assertEquals("https://beispiel.blogspot.com/2026/11/beitrag.html", eintraege[0].link)
        assertEquals("https://example.org/a", eintraege[1].link)
    }

    // toNotify selects by level, the order of frisch stays.
    @Test
    fun notifyByLevel() {
        val feeds = listOf(
            EigenerFeed.Feed("f1", "Eins", zugaenge = listOf(EigenerFeed.Zugang("Blog", "https://eins.de/feed"))),
            EigenerFeed.Feed("f2", "Zwei", zugaenge = listOf(EigenerFeed.Zugang("Anderer Blog", "https://zwei.de/feed")), melden = false),
        )
        val quellen = listOf(
            Rss.Quelle("ntv", "n-tv", "https://www.n-tv.de/wirtschaft/rss", Rss.Kategorie.MAERKTE, Rss.Anbieter.PRESSE),
            Rss.Quelle("feed:https://eins.de/feed", "Blog", "https://eins.de/feed", Rss.Kategorie.EIGENE, Rss.Anbieter.EIGENE),
            Rss.Quelle("feed:https://zwei.de/feed", "Anderer Blog", "https://zwei.de/feed", Rss.Kategorie.EIGENE, Rss.Anbieter.EIGENE),
        )
        val wichtig = Rss.Eintrag("Wichtige Meldung", "https://www.n-tv.de/a", 100L, quellen = setOf("ntv"))
        val unwichtig = Rss.Eintrag("Ganz normale Meldung", "https://www.n-tv.de/b", 90L, quellen = setOf("ntv"))
        val eigener = Rss.Eintrag("Aus dem eigenen Feed", "https://eins.de/c", 80L, quellen = setOf("feed:https://eins.de/feed"))
        val ohneMeldung = Rss.Eintrag("Aus dem Feed ohne Mitteilungen", "https://zwei.de/d", 70L, quellen = setOf("feed:https://zwei.de/feed"))
        val fremd = Rss.Eintrag("Wichtige fremde Meldung", "https://www.bbc.co.uk/e", 60L, quellen = setOf("bbc"))
        val frisch = listOf(wichtig, unwichtig, eigener, ohneMeldung, fremd)
        val wichtige = setOf(wichtig.id, fremd.id)
        assertTrue(EigenerFeed.needsImportantSet(MITTEILUNG_WICHTIGE))
        assertTrue(EigenerFeed.needsImportantSet(MITTEILUNG_EIGENE_WICHTIGE))
        assertTrue(EigenerFeed.needsImportantSet("xyz"))
        assertFalse(EigenerFeed.needsImportantSet(MITTEILUNG_ALLE))
        assertFalse(EigenerFeed.needsImportantSet(MITTEILUNG_AUS))
        assertFalse(EigenerFeed.needsImportantSet(MITTEILUNG_EIGENE))
        assertFalse(EigenerFeed.needsImportantSet(MITTEILUNG_QUELLEN))
        assertEquals(emptyList<Rss.Eintrag>(), EigenerFeed.toNotify(frisch, MITTEILUNG_AUS, wichtige, feeds, quellen, emptySet()))
        assertEquals(frisch, EigenerFeed.toNotify(frisch, MITTEILUNG_ALLE, wichtige, feeds, quellen, emptySet()))
        assertEquals(listOf(wichtig, fremd), EigenerFeed.toNotify(frisch, MITTEILUNG_WICHTIGE, wichtige, feeds, quellen, emptySet()))
        assertEquals(listOf(eigener), EigenerFeed.toNotify(frisch, MITTEILUNG_EIGENE, wichtige, feeds, quellen, emptySet()))
        assertEquals(listOf(wichtig, eigener, fremd), EigenerFeed.toNotify(frisch, MITTEILUNG_EIGENE_WICHTIGE, wichtige, feeds, quellen, emptySet()))
        assertEquals(listOf(fremd), EigenerFeed.toNotify(frisch, MITTEILUNG_QUELLEN, wichtige, feeds, quellen, setOf("bbc")))
        assertEquals(listOf(wichtig, fremd), EigenerFeed.toNotify(frisch, "xyz", wichtige, feeds, quellen, emptySet()))
    }

    // meldeQuellen and notifySourcesText do not lose keys with a comma.
    @Test
    fun notifySourcesRoundTrip() {
        val text = EigenerFeed.notifySourcesText(listOf("ntv", "feed:https://beispiel.de/rss?a=1,2", "sz"))
        assertEquals("feed:https://beispiel.de/rss?a=1,2\nntv\nsz", text)
        assertEquals(setOf("ntv", "feed:https://beispiel.de/rss?a=1,2", "sz"), EigenerFeed.notifySources(text))
        assertEquals(setOf("ntv", "sz"), EigenerFeed.notifySources(" ntv \n\nsz\n"))
        assertEquals(emptySet<String>(), EigenerFeed.notifySources(""))
    }

    // The notify field is the fourth field in the F line, lines without the field count as melden = true.
    @Test
    fun notifyFieldInStorageText() {
        val stumm = EigenerFeed.Feed("f1", "Stumm", listOf("ntv"), melden = false)
        assertEquals("F\tf1\tStumm\t0\nQ\tntv", EigenerFeed.text(listOf(stumm)))
        assertEquals(listOf(stumm), EigenerFeed.readFrom(EigenerFeed.text(listOf(stumm))))
        assertEquals(listOf(EigenerFeed.Feed("k", "Name", listOf("ntv"))), EigenerFeed.readFrom("F\tk\tName\nQ\tntv\n"))
    }

    // Default of the notifications stays unchanged.
    @Test
    fun defaultUnchanged() {
        assertEquals(MITTEILUNG_WICHTIGE, app.tryfolio.data.Settings().newsMitteilung)
        assertEquals("", app.tryfolio.data.Settings().newsMeldeQuellen)
    }
}
