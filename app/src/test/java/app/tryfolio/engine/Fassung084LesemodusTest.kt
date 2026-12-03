package app.tryfolio.engine

import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Lesemodus 0.84: automatisch nur bei der Positivliste (amtliche Stellen, Notenbanken), Presse und unbekannte Rechner erst auf
// Tipp, SPIEGEL, manager magazin, 11Freunde und FAZ nur als Schlagzeile mit Link.
class Fassung084LesemodusTest {

    private fun knopf(link: String, quelle: String = "", geladen: Boolean) = Lesemodus.knopf(
        webAnsicht = true, adresse = true, original = true, geladen = geladen, text = false,
        automatisch = Lesemodus.automatisch(link, quelle), laedt = false, liest = false, gelesen = false,
        erlaubt = !Rss.nurSchlagzeile(link, quelle) && !Rss.keinLesemodus(link, quelle),
    )

    @Test
    fun presseHostNurAufTipp() {
        for (link in listOf(
            "https://www.handelsblatt.com/finanzen/x/1.html", "https://www.tagesschau.de/wirtschaft/x.html",
            "https://www.nytimes.com/2026/11/28/business/x.html", "https://www.bbc.com/news/business-1", "https://www.sueddeutsche.de/wirtschaft/x",
            "https://www.cnbc.com/2026/11/28/x.html", "https://finance.yahoo.com/news/x.html", "https://www.welt.de/wirtschaft/x",
        )) {
            assertTrue(link, Rss.ohneLesemodus(link))
            assertFalse(link, Lesemodus.automatisch(link))
            // Seite laedt, kein Knopf; nach dem Laden „Nur Text anzeigen“, gelesen wird erst auf Tipp
            assertEquals(link, Lesemodus.Knopf.KEINER, knopf(link, geladen = false))
            assertEquals(link, Lesemodus.Knopf.NUR_TEXT, knopf(link, geladen = true))
        }
    }

    @Test
    fun googleNewsTrefferNurAufTipp() {
        val g = "https://news.google.com/rss/articles/CBMiabc"
        for (q in listOf("WELT", "Handelsblatt", "tagesschau.de", "Apple Insider", "WELT · Google News")) {
            assertTrue(q, Rss.ohneLesemodus(g, q))
            assertFalse(q, Lesemodus.automatisch(g, q))
            assertEquals(q, Lesemodus.Knopf.NUR_TEXT, knopf(g, q, geladen = true))
        }
    }

    @Test
    fun notenbankUndBehoerdeAutomatisch() {
        for (link in listOf(
            "https://www.ecb.europa.eu/press/pr/date/2026/html/x.en.html", "https://www.federalreserve.gov/newsevents/pressreleases/x.htm",
            "https://www.bundesbank.de/de/presse/x", "https://www.snb.ch/de/publications/x", "https://www.bankofengland.co.uk/news/x",
            "https://www.destatis.de/DE/Presse/x.html", "https://ec.europa.eu/commission/presscorner/detail/de/x", "https://www.bis.org/review/r1.htm",
            "https://apps.bea.gov/news/x", "https://www.eia.gov/todayinenergy/detail.php?id=1", "https://de.wikipedia.org/wiki/X",
        )) {
            assertFalse(link, Rss.ohneLesemodus(link))
            assertTrue(link, Lesemodus.automatisch(link))
        }
        // Rechner, die nur so aussehen, zaehlen nicht
        assertFalse(Lesemodus.automatisch("https://notecb.europa.eu.example.com/x"))
        assertFalse(Lesemodus.automatisch("https://ecb.europa.eu.example.com/x"))
    }

    @Test
    fun alleRechnerMitSofortTextSindAuchAutomatisch() {
        for (link in listOf("https://www.ecb.europa.eu/x", "https://www.federalreserve.gov/x", "https://www.snb.ch/x", "https://www.bankofengland.co.uk/x",
            "https://www.destatis.de/x", "https://ec.europa.eu/x", "https://commission.europa.eu/x", "https://apps.bea.gov/x", "https://www.bis.org/x", "https://www.eia.gov/x")) {
            assertTrue(link, Rss.textErlaubt(link))
            assertTrue(link, Rss.automatischLesen(link))
        }
    }

    @Test
    fun spiegelUndFazGarNicht() {
        for (link in listOf(
            "https://www.spiegel.de/wirtschaft/x-a-1.html", "https://www.manager-magazin.de/finanzen/x-a-1.html",
            "https://www.11freunde.de/artikel/x", "https://www.faz.net/aktuell/finanzen/x-1.html", "https://m.faz.net/x",
        )) {
            assertTrue(link, Rss.nurSchlagzeile(link))
            assertFalse(link, Lesemodus.automatisch(link))
            // Kein Knopf, auch nicht „Originalseite anzeigen“ oder „Nur Text anzeigen“
            assertEquals(link, Lesemodus.Knopf.KEINER, knopf(link, geladen = true))
            assertEquals(link, Lesemodus.Knopf.KEINER, knopf(link, geladen = false))
        }
        // Dieselben Namen bei Google News, auch als „Herausgeber · Feed“
        val g = "https://news.google.com/rss/articles/CBMiabc"
        for (n in listOf("DER SPIEGEL", "SPIEGEL", "manager magazin", "FAZ", "F.A.Z.", "Frankfurter Allgemeine", "FAZ.NET", "DER SPIEGEL · Google News", "faz.net · Yahoo Finance")) {
            assertTrue(n, Rss.nurSchlagzeile(g, n))
            assertFalse(n, Lesemodus.automatisch(g, n))
            assertEquals(n, Lesemodus.Knopf.KEINER, knopf(g, n, geladen = true))
        }
        // Andere Titel mit aehnlichem Namen bleiben bei „nur auf Tipp“
        for (n in listOf("Tagesspiegel", "Fazit Verlag", "Westfalenpost", "WELT", "Handelsblatt")) assertFalse(n, Rss.nurSchlagzeile(g, n))
        assertFalse(Rss.nurSchlagzeile("https://www.tagesspiegel.de/wirtschaft/x"))
        assertFalse(Rss.nurSchlagzeile("https://www.example.com/spiegel.de/x"))
    }

    @Test
    fun spiegelOhneAnrissInListeUndGespeichertemStand() {
        val xml = """<rss><channel>
            <item><title>SPIEGEL Titel</title><link>https://www.spiegel.de/wirtschaft/a-1.html</link><description>Ein Anriss, der nicht erscheinen darf.</description><pubDate>Sat, 28 Nov 2026 09:00:00 GMT</pubDate></item>
            <item><title>Tagesschau Titel</title><link>https://www.tagesschau.de/wirtschaft/b.html</link><description>Ein Anriss der Tagesschau.</description><pubDate>Sat, 28 Nov 2026 09:00:00 GMT</pubDate></item>
            </channel></rss>"""
        val spiegel = Rss.lesen(xml, "DER SPIEGEL", Rss.Kategorie.KONJUNKTUR)
        assertEquals(2, spiegel.size)
        assertEquals("", spiegel[0].zusammenfassung)
        // Der Anriss der zweiten Meldung entfaellt hier nur, weil der Feed als SPIEGEL gelesen wurde; mit eigener Quelle bleibt er
        val ts = Rss.lesen(xml, "tagesschau.de", Rss.Kategorie.KONJUNKTUR)
        assertEquals("", ts[0].zusammenfassung)
        assertEquals("Ein Anriss der Tagesschau.", ts[1].zusammenfassung)
        // Zusammenfuehren und alter gespeicherter Stand
        val alt = Rss.Eintrag("a", "https://www.faz.net/x-1.html", 1L, zusammenfassung = "alt", zusammenfassungGekuerzt = true, quelle = "FAZ", absaetze = listOf("Text"))
        assertEquals("", Rss.zusammen(listOf(listOf(alt)), 2L).single().zusammenfassung)
        assertEquals("", Rss.anrissKurzGespeichert(listOf(alt)).single().zusammenfassung)
        assertTrue(Rss.anrissKurzGespeichert(listOf(alt)).single().absaetze.isEmpty())
        val google = Rss.Eintrag("g", "https://news.google.com/rss/articles/x", 1L, zusammenfassung = "alt", herausgeber = "DER SPIEGEL", quelle = "Google News")
        assertEquals("", Rss.ohneAnriss(google).zusammenfassung)
        // Andere Quellen behalten ihren Anriss
        val tagesschau = Rss.Eintrag("t", "https://www.tagesschau.de/x", 1L, zusammenfassung = "Anriss", quelle = "tagesschau.de")
        assertEquals("Anriss", Rss.ohneAnriss(tagesschau).zusammenfassung)
    }

    @Test
    fun eigenerFeedUndUnbekannterHostNurAufTipp() {
        val q = Rss.eigene("Mein Feed", "https://feeds.example.org/rss.xml")
        val link = "https://www.example.org/artikel/1"
        assertEquals(Rss.Anbieter.EIGENE, q.anbieter)
        assertTrue(Rss.ohneLesemodus(link, q.name))
        assertFalse(Lesemodus.automatisch(link, q.name))
        assertFalse(Rss.nurSchlagzeile(link, q.name))
        assertFalse(Rss.keinLesemodus(link, q.name))
        assertEquals(Lesemodus.Knopf.NUR_TEXT, knopf(link, q.name, geladen = true))
        // Unbekannter Host ohne Quelle
        assertTrue(Rss.ohneLesemodus("https://irgendeine-zeitung.example/x"))
    }
}
