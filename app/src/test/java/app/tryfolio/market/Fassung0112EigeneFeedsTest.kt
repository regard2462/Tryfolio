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

// Eigene Feeds (0.86): Adresse pruefen, speichern, umbenennen, entfernen, mit der Sicherung mitnehmen, nur Titel, gekuerzter
// Anriss und Link zeigen, Pause je Host. Alle Feeds und Adressen sind erfunden.
class Fassung0112EigeneFeedsTest {

    private val adresse = "https://beispiel-feed.test/rss.xml"

    private fun feed(vararg z: EigenerFeed.Zugang) = EigenerFeed.Feed("f1", "Meine Feeds", emptyList(), z.toList(), true)

    private fun zugangQuelle(url: String) =
        EigenerFeed.quellen(listOf(feed(EigenerFeed.Zugang("Beispiel", url))), emptyList()).single()

    // Ein Beitrag mit langem Anriss und ganzem Text, wie ihn mancher Feed liefert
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

    // ------------------------------------------------------------------ Pruefung der Adresse

    @Test
    fun adresseWirdBereinigtUndFehlerSindKnapp() {
        assertEquals("https://beispiel-feed.test/rss.xml", EigenerFeed.adresse("  beispiel-feed.test/rss.xml ").adresse)
        assertEquals("https://beispiel-feed.test/rss.xml", EigenerFeed.adresse("HTTPS://Beispiel-Feed.test/rss.xml#oben").adresse)
        assertEquals(EigenerFeed.Fehler.LEER, EigenerFeed.adresse("https://").fehler)
        assertEquals(EigenerFeed.Fehler.SCHEMA, EigenerFeed.adresse("javascript:alert(1)").fehler)
        assertEquals(EigenerFeed.Fehler.ZUGANGSDATEN, EigenerFeed.adresse("https://name:geheim@beispiel-feed.test/rss").fehler)
        assertEquals(EigenerFeed.Fehler.ZUGANGSDATEN, EigenerFeed.adresse("https://beispiel-feed.test/rss?token=abc").fehler)
        assertEquals(EigenerFeed.Fehler.UNGUELTIG, EigenerFeed.adresse("https://kein host.test").fehler)
        assertEquals(EigenerFeed.Fehler.UNGUELTIG, EigenerFeed.adresse("https://einwort").fehler)
    }

    @Test
    fun einLeererFeedIstTrotzdemEinFeed() {
        val leerRss = """<?xml version="1.0"?><rss version="2.0"><channel><title>Leer</title></channel></rss>"""
        val leerAtom = "﻿<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!-- Kommentar -->\n<feed xmlns=\"http://www.w3.org/2005/Atom\"><title>Leer</title></feed>"
        val rdf = """<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><channel/></rdf:RDF>"""
        assertTrue(EigenerFeed.istFeedText(leerRss))
        assertTrue(EigenerFeed.istFeedText(leerAtom))
        assertTrue(EigenerFeed.istFeedText(rdf))
        assertTrue(EigenerFeed.istFeedText(rssLang))
        assertFalse(EigenerFeed.istFeedText("<!DOCTYPE html><html><head><title>Seite</title></head><body>Hallo</body></html>"))
        assertFalse(EigenerFeed.istFeedText("{\"feed\": []}"))
        assertFalse(EigenerFeed.istFeedText(""))
        assertEquals("Leer", EigenerFeed.feedTitel(leerRss))
        assertTrue(Rss.lesen(leerRss, "", Rss.Kategorie.EIGENE, basis = adresse).isEmpty())
    }

    // ------------------------------------------------------------------ Speichern, umbenennen, entfernen

    @Test
    fun hinzufuegenUmbenennenEntfernenUndSpeichern() {
        var feeds = emptyList<EigenerFeed.Feed>()
        var f = EigenerFeed.mitZugang(EigenerFeed.Feed("f1", "Meine Feeds"), EigenerFeed.Zugang("Beispiel", adresse))
        // Dieselbe Adresse nur einmal
        f = EigenerFeed.mitZugang(f, EigenerFeed.Zugang("Doppelt", adresse))
        assertEquals(1, f.zugaenge.size)
        feeds = EigenerFeed.speichern(feeds, f)
        assertEquals(1, feeds.size)

        val neu = EigenerFeed.umbenannt(f.zugaenge.single(), "  Mein\tNeuer\nName  ")
        assertEquals("Mein Neuer Name", neu.titel)
        assertEquals(adresse, neu.adresse)
        assertEquals(EigenerFeed.MAX_ZUGANG_NAME, EigenerFeed.umbenannt(neu, "x".repeat(300)).titel.length)
        assertEquals("", EigenerFeed.umbenannt(neu, "   ").titel)

        feeds = EigenerFeed.speichern(feeds, f.copy(zugaenge = listOf(neu)))
        assertEquals("Mein Neuer Name", feeds.single().zugaenge.single().titel)

        // Speichertext und zurueck
        val gelesen = EigenerFeed.lesen(EigenerFeed.text(feeds))
        assertEquals(feeds, gelesen)

        // Der Zugang wird eine eigene Quelle mit dem neuen Namen
        val q = EigenerFeed.quellen(gelesen, emptyList()).single()
        assertEquals("Mein Neuer Name", q.name)
        assertEquals(Rss.Anbieter.EIGENE, q.anbieter)

        // Entfernen: ohne Zugang und ohne Quelle ist der Feed nicht gueltig, der Feed selbst geht ueber entfernen
        assertFalse(EigenerFeed.gueltig(f.copy(zugaenge = emptyList())))
        assertTrue(EigenerFeed.entfernen(feeds, "f1").isEmpty())
    }

    @Test
    fun beschaedigteZeilenUndUngueltigeAdressenFallenBeimLesenWeg() {
        val text = "F\tf1\tName\t1\nZ\tOk\t$adresse\nZ\tBose\tjavascript:alert(1)\nZ\tZugang\thttps://u:p@beispiel-feed.test/x\nZ\tnur zwei"
        val f = EigenerFeed.lesen(text).single()
        assertEquals(listOf(adresse), f.zugaenge.map { it.adresse })
    }

    // ------------------------------------------------------------------ Sicherung

    @Test
    fun dieSicherungNimmtDieFeedsMitUndPruefetSieBeimEinlesenNeu() {
        val f = EigenerFeed.mitZugang(EigenerFeed.Feed("f1", "Meine Feeds"), EigenerFeed.Zugang("Beispiel", adresse))
        val text = EigenerFeed.text(listOf(f))
        val s = Settings(newsFeedKategorien = text)
        val p = (Backup.parse(Backup.export(Account(), s, 1L)) as Backup.Outcome.Ok).payload.settings
        assertEquals(text, p.newsFeeds)
        assertEquals(listOf(f), EigenerFeed.lesen(p.newsFeeds))

        // Eine veraenderte Datei mit unzulaessiger Adresse verliert sie beim Einlesen
        val bose = text + "\nZ\tBose\tftp://beispiel-feed.test/x"
        assertEquals(listOf(f), EigenerFeed.lesen(bose))
        // Aeltere Dateien ohne das Feld bleiben lesbar und lassen die Feeds leer
        val alt = "{\"app\":\"tryfolio\",\"format\":2,\"account\":{\"cash\":5.0},\"settings\":{\"land\":\"AT\"}}"
        assertEquals("", (Backup.parse(alt) as Backup.Outcome.Ok).payload.settings.newsFeeds)
    }

    // ------------------------------------------------------------------ Nur Titel, gekuerzter Anriss und Link

    @Test
    fun eigeneFeedsZeigenNurTitelGekuerztenAnrissUndLink() {
        for (xml in listOf(rssLang, atomLang)) {
            val q = zugangQuelle(adresse)
            // Auch mit angeforderter Volltextlesung kommt aus dem Feed nie der ganze Beitrag
            val roh = Rss.lesen(xml, q.name, q.kategorie, schluessel = q.schluessel, basis = q.adresse, volltext = true)
            val e = FeedAnzeige.bearbeitet(q, roh).single()
            assertTrue(e.titel.isNotBlank())
            assertTrue(e.link.startsWith("https://beispiel-feed.test/"))
            assertTrue(e.absaetze.isEmpty())
            assertTrue(e.zusammenfassung.length <= Rss.ANRISS_PRESSE_MAX)
            assertTrue(e.zusammenfassung.isNotBlank())
            assertTrue(e.zusammenfassungGekuerzt)
        }
    }

    @Test
    fun einKurzerAnrissBleibtUnveraendert() {
        val kurz = """<rss version="2.0"><channel><item><title>Kurz</title><link>https://beispiel-feed.test/k</link><description>Ein kurzer Satz.</description></item></channel></rss>"""
        val q = zugangQuelle(adresse)
        val e = FeedAnzeige.bearbeitet(q, Rss.lesen(kurz, q.name, q.kategorie, basis = q.adresse)).single()
        assertEquals("Ein kurzer Satz.", e.zusammenfassung)
        assertFalse(e.zusammenfassungGekuerzt)
    }

    @Test
    fun feedsOhneBesonderheitBleibenUnberuehrt() {
        val q = Rss.Quelle("x", "X", "https://beispiel-feed.test/x", Rss.Kategorie.MAERKTE, Rss.Anbieter.PORTALE)
        val liste = Rss.lesen(rssLang, "X", Rss.Kategorie.MAERKTE, basis = q.adresse)
        assertEquals(liste, FeedAnzeige.bearbeitet(q, liste))
        assertEquals(0L, FeedAnzeige.pauseMs(q))
    }

    // ------------------------------------------------------------------ Pause je Host

    @Test
    fun dieEigenenFeedsPausierenJeHost() {
        assertEquals(FeedAnzeige.EIGENE_ABSTAND_MS, FeedAnzeige.pauseMs(zugangQuelle(adresse)))
        assertEquals("beispiel-feed.test", HostPause.host("HTTPS://Beispiel-Feed.test:8443/a/b?x=1#y"))
    }

    @Test
    fun anfragenAnDenselbenHostHaltenDenAbstandEin() = runBlocking {
        var jetzt = 1_000_000L
        val pause = HostPause { jetzt }
        // Drei Anfragen zugleich: sofort, nach drei und nach sechs Sekunden
        assertEquals(0L, pause.reservieren("rss.arxiv.org", 3_000L))
        assertEquals(3_000L, pause.reservieren("rss.arxiv.org", 3_000L))
        assertEquals(6_000L, pause.reservieren("rss.arxiv.org", 3_000L))
        // Ein anderer Host wartet nicht
        assertEquals(0L, pause.reservieren("beispiel-feed.test", 2_000L))
        // Nach Ablauf der Wartezeit ist der Host wieder frei
        jetzt += 20_000L
        assertEquals(0L, pause.reservieren("rss.arxiv.org", 3_000L))
        assertEquals(3_000L, pause.reservieren("rss.arxiv.org", 3_000L))
        // Ohne Abstand keine Pause
        assertEquals(0L, pause.reservieren("rss.arxiv.org", 0L))
        Unit
    }

    @Test
    fun nachEinemFehlschlagRuhtDerHostEineWeile() = runBlocking {
        var jetzt = 5_000_000L
        val pause = HostPause { jetzt }
        assertFalse(pause.ruht("beispiel-feed.test"))
        pause.fehlgeschlagen("beispiel-feed.test")
        assertTrue(pause.ruht("beispiel-feed.test"))
        assertFalse(pause.ruht("rss.arxiv.org"))
        jetzt += HostPause.RUHE_MIN * 60_000L + 1L
        assertFalse(pause.ruht("beispiel-feed.test"))
        Unit
    }

    @Test
    fun einePruefungOhneEintraegeBleibtEinFeed() {
        val p = NewsRepository.Pruefung(true, 0, "Leer", feed = true)
        assertTrue(p.feed)
        assertEquals(0, p.anzahl)
        // Ohne Angabe gilt: Feed, wenn Eintraege da sind
        assertTrue(NewsRepository.Pruefung(true, 3, "T").feed)
        assertFalse(NewsRepository.Pruefung(true, 0, "").feed)
    }
}
