package app.tryfolio.engine

import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// reading mode 0.84: automatic only for the positive list (official bodies, central banks), press and unknown hosts only on
// tap, SPIEGEL, manager magazin, 11Freunde and FAZ only as headline with link.
class Fassung084LesemodusTest {

    private fun readerButtonState(link: String, quelle: String = "", geladen: Boolean) = Lesemodus.readerButtonState(
        webAnsicht = true, adresse = true, original = true, geladen = geladen, text = false,
        automatisch = Lesemodus.autoReaderMode(link, quelle), laedt = false, liest = false, gelesen = false,
        erlaubt = !Rss.isHeadlineOnly(link, quelle) && !Rss.isReaderModeBlocked(link, quelle),
    )

    @Test
    fun pressHostOnlyOnTap() {
        for (link in listOf(
            "https://www.handelsblatt.com/finanzen/x/1.html", "https://www.tagesschau.de/wirtschaft/x.html",
            "https://www.nytimes.com/2026/11/28/business/x.html", "https://www.bbc.com/news/business-1", "https://www.sueddeutsche.de/wirtschaft/x",
            "https://www.cnbc.com/2026/11/28/x.html", "https://finance.yahoo.com/news/x.html", "https://www.welt.de/wirtschaft/x",
        )) {
            assertTrue(link, Rss.lacksReaderMode(link))
            assertFalse(link, Lesemodus.autoReaderMode(link))
            // page loads, no button; after loading „Nur Text anzeigen“ (show text only), reading happens only on tap
            assertEquals(link, Lesemodus.Knopf.KEINER, readerButtonState(link, geladen = false))
            assertEquals(link, Lesemodus.Knopf.NUR_TEXT, readerButtonState(link, geladen = true))
        }
    }

    @Test
    fun googleNewsHitsOnlyOnTap() {
        val g = "https://news.google.com/rss/articles/CBMiabc"
        for (q in listOf("WELT", "Handelsblatt", "tagesschau.de", "Apple Insider", "WELT  Google News")) {
            assertTrue(q, Rss.lacksReaderMode(g, q))
            assertFalse(q, Lesemodus.autoReaderMode(g, q))
            assertEquals(q, Lesemodus.Knopf.NUR_TEXT, readerButtonState(g, q, geladen = true))
        }
    }

    @Test
    fun centralBankAndAuthorityAutomatically() {
        for (link in listOf(
            "https://www.ecb.europa.eu/press/pr/date/2026/html/x.en.html", "https://www.federalreserve.gov/newsevents/pressreleases/x.htm",
            "https://www.bundesbank.de/de/presse/x", "https://www.snb.ch/de/publications/x", "https://www.bankofengland.co.uk/news/x",
            "https://www.destatis.de/DE/Presse/x.html", "https://ec.europa.eu/commission/presscorner/detail/de/x", "https://www.bis.org/review/r1.htm",
            "https://apps.bea.gov/news/x", "https://www.eia.gov/todayinenergy/detail.php?id=1", "https://de.wikipedia.org/wiki/X",
        )) {
            assertFalse(link, Rss.lacksReaderMode(link))
            assertTrue(link, Lesemodus.autoReaderMode(link))
        }
        // hosts that only look like it do not count
        assertFalse(Lesemodus.autoReaderMode("https://notecb.europa.eu.example.com/x"))
        assertFalse(Lesemodus.autoReaderMode("https://ecb.europa.eu.example.com/x"))
    }

    @Test
    fun allHostsWithInstantTextAreAutomatic() {
        for (link in listOf("https://www.ecb.europa.eu/x", "https://www.federalreserve.gov/x", "https://www.snb.ch/x", "https://www.bankofengland.co.uk/x",
            "https://www.destatis.de/x", "https://ec.europa.eu/x", "https://commission.europa.eu/x", "https://apps.bea.gov/x", "https://www.bis.org/x", "https://www.eia.gov/x")) {
            assertTrue(link, Rss.isTextAllowed(link))
            assertTrue(link, Rss.isAutoReadable(link))
        }
    }

    @Test
    fun spiegelAndFazNotAtAll() {
        for (link in listOf(
            "https://www.spiegel.de/wirtschaft/x-a-1.html", "https://www.manager-magazin.de/finanzen/x-a-1.html",
            "https://www.11freunde.de/artikel/x", "https://www.faz.net/aktuell/finanzen/x-1.html", "https://m.faz.net/x",
        )) {
            assertTrue(link, Rss.isHeadlineOnly(link))
            assertFalse(link, Lesemodus.autoReaderMode(link))
            // no button, not even „Originalseite anzeigen“ or „Nur Text anzeigen“
            assertEquals(link, Lesemodus.Knopf.KEINER, readerButtonState(link, geladen = true))
            assertEquals(link, Lesemodus.Knopf.KEINER, readerButtonState(link, geladen = false))
        }
        // the same names in Google News, also as „Herausgeber · Feed“
        val g = "https://news.google.com/rss/articles/CBMiabc"
        for (n in listOf("DER SPIEGEL", "SPIEGEL", "manager magazin", "FAZ", "F.A.Z.", "Frankfurter Allgemeine", "FAZ.NET", "DER SPIEGEL  Google News", "faz.net  Yahoo Finance")) {
            assertTrue(n, Rss.isHeadlineOnly(g, n))
            assertFalse(n, Lesemodus.autoReaderMode(g, n))
            assertEquals(n, Lesemodus.Knopf.KEINER, readerButtonState(g, n, geladen = true))
        }
        // other titles with a similar name stay at „nur auf Tipp“ (only on tap)
        for (n in listOf("Tagesspiegel", "Fazit Verlag", "Westfalenpost", "WELT", "Handelsblatt")) assertFalse(n, Rss.isHeadlineOnly(g, n))
        assertFalse(Rss.isHeadlineOnly("https://www.tagesspiegel.de/wirtschaft/x"))
        assertFalse(Rss.isHeadlineOnly("https://www.example.com/spiegel.de/x"))
    }

    @Test
    fun spiegelWithoutTeaserInListAndStoredState() {
        val xml = """<rss><channel>
            <item><title>SPIEGEL Titel</title><link>https://www.spiegel.de/wirtschaft/a-1.html</link><description>Ein Anriss, der nicht erscheinen darf.</description><pubDate>Sat, 28 Nov 2026 09:00:00 GMT</pubDate></item>
            <item><title>Tagesschau Titel</title><link>https://www.tagesschau.de/wirtschaft/b.html</link><description>Ein Anriss der Tagesschau.</description><pubDate>Sat, 28 Nov 2026 09:00:00 GMT</pubDate></item>
            </channel></rss>"""
        val spiegel = Rss.readFrom(xml, "DER SPIEGEL", Rss.Kategorie.KONJUNKTUR)
        assertEquals(2, spiegel.size)
        assertEquals("", spiegel[0].zusammenfassung)
        // the teaser of the second news item is dropped here only because the feed was read as SPIEGEL; with its own source it stays
        val ts = Rss.readFrom(xml, "tagesschau.de", Rss.Kategorie.KONJUNKTUR)
        assertEquals("", ts[0].zusammenfassung)
        assertEquals("Ein Anriss der Tagesschau.", ts[1].zusammenfassung)
        // merging and old stored state
        val alt = Rss.Eintrag("a", "https://www.faz.net/x-1.html", 1L, zusammenfassung = "alt", zusammenfassungGekuerzt = true, quelle = "FAZ", absaetze = listOf("Text"))
        assertEquals("", Rss.joinTogether(listOf(listOf(alt)), 2L).single().zusammenfassung)
        assertEquals("", Rss.shortenStoredTeasers(listOf(alt)).single().zusammenfassung)
        assertTrue(Rss.shortenStoredTeasers(listOf(alt)).single().absaetze.isEmpty())
        val google = Rss.Eintrag("g", "https://news.google.com/rss/articles/x", 1L, zusammenfassung = "alt", herausgeber = "DER SPIEGEL", quelle = "Google News")
        assertEquals("", Rss.stripTeaser(google).zusammenfassung)
        // other sources keep their teaser
        val tagesschau = Rss.Eintrag("t", "https://www.tagesschau.de/x", 1L, zusammenfassung = "Anriss", quelle = "tagesschau.de")
        assertEquals("Anriss", Rss.stripTeaser(tagesschau).zusammenfassung)
    }

    @Test
    fun ownFeedAndUnknownHostOnlyOnTap() {
        val q = Rss.eigene("Mein Feed", "https://feeds.example.org/rss.xml")
        val link = "https://www.example.org/artikel/1"
        assertEquals(Rss.Anbieter.EIGENE, q.anbieter)
        assertTrue(Rss.lacksReaderMode(link, q.name))
        assertFalse(Lesemodus.autoReaderMode(link, q.name))
        assertFalse(Rss.isHeadlineOnly(link, q.name))
        assertFalse(Rss.isReaderModeBlocked(link, q.name))
        assertEquals(Lesemodus.Knopf.NUR_TEXT, readerButtonState(link, q.name, geladen = true))
        // unknown host without source
        assertTrue(Rss.lacksReaderMode("https://irgendeine-zeitung.example/x"))
    }
}
