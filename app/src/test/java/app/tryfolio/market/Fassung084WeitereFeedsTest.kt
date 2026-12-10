package app.tryfolio.market

import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenwahl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Weitere Nachrichtenfeeds (RssQuellen): ab Werk aus, keine Duplikate, keine GitHub-Hosts, keine Browser-Kennung, Lesemodus,
// Eigenheiten der Feeds.
class Fassung084WeitereFeedsTest {

    private fun neu(deutsch: Boolean) = RssQuellen.alle(deutsch)

    private fun host(adresse: String) = java.net.URI(adresse).host.orEmpty().lowercase()

    @Test
    fun neueFeedsSindAbWerkAus() {
        for (deutsch in listOf(true, false)) {
            val liste = neu(deutsch)
            assertTrue(liste.size > 100)
            val aus = Rss.ausgeschaltet("")
            assertTrue(liste.all { it.schluessel in aus })
            // Auch eine bestehende Auswahl laesst sie aus
            assertTrue(liste.all { it.schluessel in Rss.ausgeschaltet("bbc,ezb") })
            for (q in liste) {
                assertEquals(q.schluessel, Rss.Art.RSS, q.art)
                assertTrue(q.schluessel, q.adresse.startsWith("https://") && Rss.adresseGueltig(q.adresse))
                assertTrue(q.schluessel, (q.gruppe.isNotBlank() || q.anbieter == Rss.Anbieter.BRIEFE) && q.name.isNotBlank() && q.kurz.isNotBlank())
                assertTrue(q.schluessel, q.sprache == "en" || q.sprache == "de" || q.sprache.isEmpty())
            }
        }
        // Einschalten gilt nur fuer die gewaehlte Quelle
        val an = Rss.schalten("", "ft-home", true)
        assertFalse("ft-home" in Rss.ausgeschaltet(an))
        assertTrue("ft-maerkte" in Rss.ausgeschaltet(an))
        assertTrue("ft-home" in Rss.ausgeschaltet(Rss.schalten(an, "ft-home", false)))
    }

    @Test
    fun keineDuplikate() {
        for (deutsch in listOf(true, false)) {
            val alle = Rss.eingebaut(deutsch)
            assertEquals(alle.size, alle.map { it.schluessel }.toSet().size)
            assertEquals(alle.size, alle.map { it.adresse }.toSet().size)
        }
        // Vorhandene Feeds bleiben einmal
        val alle = Rss.eingebaut(true)
        for (s in listOf("derstandard", "aktionaer", "cbc", "cna", "hindustan-times", "boc", "sec-presse", "cftc-presse", "eia-presse", "doe", "nasdaq-maerkte", "reuters")) {
            assertEquals(s, 1, alle.count { it.schluessel == s })
        }
        assertTrue(RssQuellen.alle(true).none { it.schluessel in setOf("derstandard", "aktionaer", "cbc", "cna", "hindustan-times", "boc", "doe", "nasdaq-maerkte", "reuters") })
    }

    @Test
    fun keineGithubHostsUndKeineBrowserKennung() {
        for (q in neu(true) + neu(false)) {
            assertFalse(q.schluessel, OhneGithub.gesperrtHost(host(q.adresse)))
            assertFalse(q.schluessel, q.browserKennung)
        }
        // Die vorhandene Quelle mit Browser-Kennung bleibt unveraendert
        assertTrue(Rss.eingebaut(true).first { it.schluessel == "nasdaq-maerkte" }.browserKennung)
        // Ausgelassen: Investing.com, Nasdaq-Aktien, Mining.com, Boerse Frankfurt und die Quellen aus Paket 3
        val adressen = neu(true).joinToString(" ") { it.adresse }
        assertFalse(adressen.contains("investing.com"))
        assertFalse(adressen.contains("mining.com"))
        assertFalse(adressen.contains("boerse-frankfurt"))
    }

    @Test
    fun googleFeedsLadenNurMitZustimmungZuGoogleNews() {
        val google = neu(true).filter { it.google }
        assertEquals(setOf("ap-wirtschaft", "barrons", "zacks", "kitco"), google.map { it.schluessel }.toSet())
        assertTrue(google.all { host(it.adresse) == "news.google.com" })
        assertEquals(Quellenrang.Q.GOOGLENEWS, Quellenwahl.quelleZuHost("news.google.com"))
        assertTrue(Quellenwahl.zustimmungNoetig(Quellenrang.Q.GOOGLENEWS))
    }

    @Test
    fun artikelOeffnenZuerstDieOriginalseite() {
        val vorhanden = (Rss.eingebaut(true) - RssQuellen.alle(true).toSet()).map { host(it.adresse).removePrefix("www.") }
        for (q in neu(true)) {
            if (q.google || host(q.adresse) == "bsky.app" || q.anbieter == Rss.Anbieter.BRIEFE) continue
            // Rechner, die ein vorhandener Feed schon nutzt, behalten dessen Verhalten
            if (vorhanden.any { host(q.adresse).removePrefix("www.").endsWith(it) }) continue
            val h = host(q.adresse)
            val link = "https://$h/artikel/1"
            // Gleiche Rechner wie vorhandene Feeds (bank of canada, bafin, europa) behalten ihr Verhalten
            if (Rss.textErlaubt(link)) continue
            assertTrue(q.schluessel + " " + h, Rss.ohneLesemodus(link))
        }
        assertTrue(Rss.ohneLesemodus("https://news.google.com/rss/articles/abc", "Zacks"))
        assertTrue(Rss.ohneLesemodus("https://news.google.com/rss/articles/abc", "AP News"))
        // Seit 0.84 lesen alle Google-News-Treffer erst auf Tipp, auch ohne Namen in einer Liste
        assertTrue(Rss.ohneLesemodus("https://news.google.com/rss/articles/abc", "Apple Insider"))
    }

    @Test
    fun volltextNurBeiBehoerdenNotenbankenUndBlogs() {
        for (q in neu(true).filter { it.volltext }) {
            assertTrue(q.schluessel, q.anbieter in setOf(Rss.Anbieter.BEHOERDEN, Rss.Anbieter.NOTENBANKEN, Rss.Anbieter.BRIEFE))
        }
        assertFalse(neu(true).first { it.schluessel == "blog-zerohedge" }.volltext)
        assertFalse(neu(true).first { it.schluessel == "blog-abnormal" }.volltext)
        assertFalse(neu(true).first { it.schluessel == "fortune" }.volltext)
        // Presse, Sender, Portale und Agenturen bekommen den kurzen Anriss
        assertTrue(Rss.verlagsfeed(neu(true).first { it.schluessel == "fortune" }))
        assertTrue(Rss.verlagsfeed(neu(true).first { it.schluessel == "dlf-wirtschaft" }))
    }

    @Test
    fun gruppenBildenEineUnterkategorie() {
        val q = neu(true)
        assertEquals(1, Rss.unterkategorien(Rss.Anbieter.WELTPRESSE, q).count { it.gruppe == "ft" })
        assertEquals(4, Rss.filter(emptyList(), Rss.Anbieter.WELTPRESSE, q, "ft").size + q.count { it.gruppe == "ft" })
    }

    @Test
    fun blueskyBeitraegeOhneTitel() {
        val xml = """<rss><channel><item><description>Fed holds rates steady as inflation cools. More at https://reut.rs/4iv9RuX</description>
            <link>https://bsky.app/profile/reuters.com/post/3abc</link><pubDate>Mon, 02 Nov 2026 16:05:19 GMT</pubDate></item></channel></rss>"""
        val e = Rss.lesen(xml, "Reuters", Rss.Kategorie.MAERKTE, schluessel = "reuters-bsky").single()
        assertEquals("Fed holds rates steady as inflation cools. More at", e.titel)
        assertEquals("https://reut.rs/4iv9RuX", e.link)
        assertFalse(e.titel.contains("…"))
        val lang = "x".repeat(10) + " " + "Wort ".repeat(60)
        assertEquals(lang.trim(), Rss.titelAusText(lang))
    }

    @Test
    fun werbungUndEigenerNameImTitel() {
        val xml = """<rss><channel><item><id>0</id><title>Anzeige</title><link>https://x.de/a</link></item>
            <item><id>7</id><title>FinancialJuice: Oel steigt</title><link>https://x.de/b</link></item></channel></rss>"""
        val l = Rss.lesen(xml, "FinancialJuice", Rss.Kategorie.MAERKTE)
        assertEquals(listOf("Oel steigt"), l.map { it.titel })
    }

    @Test
    fun utf8TrotzLatin1Kopf() {
        val kopf = "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><rss><channel><item><title>"
        val s = (kopf + "Gewinn über Plan, 5 €" + "</title></item></channel></rss>").toByteArray(Charsets.UTF_8)
        assertTrue(Rss.text(s).contains("Gewinn über Plan, 5 €"))
        val latin = (kopf + "Gewinn über Plan" + "</title></item></channel></rss>").toByteArray(Charsets.ISO_8859_1)
        assertTrue(Rss.text(latin).contains("Gewinn über Plan"))
        assertNotNull(Rss.text(latin))
    }
}
