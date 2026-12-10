package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Liveblogs zu Kriegen (0.89): Zuordnung der Konflikte, ZDF-Schnittstelle, Zeit und Text. Beispieldaten selbst geschrieben, im Format der Antworten.
class LiveblogTest {

    @Test
    fun konflikteWerdenDenBlogsZugeordnet() {
        assertEquals(Liveblog.Thema.UKRAINE, Liveblog.thema("konflikt-Government of Russia (Soviet Union)|Government of Ukraine"))
        assertEquals(Liveblog.Thema.UKRAINE, Liveblog.thema("wiki-Russo-Ukrainian war"))
        assertEquals(Liveblog.Thema.NAHOST, Liveblog.thema("konflikt-Government of Israel|Hamas, Palestinian Mujahideen Movement, PIJ, PRC"))
        assertEquals(Liveblog.Thema.NAHOST, Liveblog.thema("konflikt-Government of Iran|Government of Israel"))
        assertEquals(Liveblog.Thema.NAHOST, Liveblog.thema("wiki-Krieg in Israel und Gaza seit 2023"))
        assertEquals(Liveblog.Thema.NAHOST, Liveblog.thema("konflikt-Government of Israel|Hezbollah"))
        // Aufstand in Belutschistan, andere Kriege und Themen der Lage haben keinen Blog
        assertNull(Liveblog.thema("konflikt-Government of Iran|Jaish al-Adl"))
        assertNull(Liveblog.thema("konflikt-Government of Mali|JNIM"))
        assertNull(Liveblog.thema("lage-GEOPOLITIK"))
    }

    @Test
    fun kennungAusDerBlogseite() {
        val seite = "<html><script>var u='https://liveblog.zdf.de/api/channels/AbC_12-xYz/blogitems/';</script></html>"
        assertEquals("AbC_12-xYz", Liveblog.zdfKanal(seite))
        assertNull(Liveblog.zdfKanal("<html>nichts</html>"))
        assertEquals("https://liveblog.zdf.de/api/channels/K1/blogitems/", Liveblog.zdfAdresse("K1"))
    }

    private val quelle = Liveblog.zdf(Liveblog.Thema.UKRAINE)

    private fun antwort(): String {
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
    fun zdfEintraegeNeuesteZuerstHoechstensFuenfOhneAnriss() {
        val l = Liveblog.zdfLesen(antwort(), quelle, false)
        assertEquals(listOf("Sechs", "Fuenf", "Vier", "Drei", "Zwei"), l.map { it.titel })
        assertEquals("https://liveblog.zdf.de/blog/6/", l[0].link)
        assertTrue(l.all { it.anriss.isEmpty() && it.uhr.isEmpty() })
        assertEquals(Liveblog.iso("2026-12-10T15:00:00Z"), l[0].zeit)
    }

    @Test
    fun zdfAnrissNurWennGewuenscht() {
        val l = Liveblog.zdfLesen(antwort(), quelle, true)
        assertEquals("Danach & mehr.", l[0].anriss)
    }

    @Test
    fun zdfKaputteAntwortIstLeer() {
        assertTrue(Liveblog.zdfLesen("<html>Fehler</html>", quelle, false).isEmpty())
        assertTrue(Liveblog.zdfLesen("""{"results":"nein"}""", quelle, false).isEmpty())
    }

    @Test
    fun zeitenAlsIso() {
        assertEquals(1796943301000L, Liveblog.iso("2026-12-10T22:55:01Z"))
        assertEquals(1796935608000L, Liveblog.iso("2026-12-10T20:46:48.000Z"))
        // Versatz wird abgezogen
        assertEquals(1796943301000L, Liveblog.iso("2026-12-10T23:55:01+01:00"))
        assertEquals(0L, Liveblog.iso("1970-01-01T00:00:00Z"))
        assertEquals(1709208000000L, Liveblog.iso("2024-02-29T12:00:00Z"))
        assertNull(Liveblog.iso("gestern"))
    }

    @Test
    fun htmlWirdZuText() {
        assertEquals("Größe & \"Zitat\" 5 €. Zweiter Absatz.", Liveblog.htmlText("<p>Gr&ouml;&szlig;e &amp; &quot;Zitat&quot; 5&nbsp;&#8364;.</p>\r\n<p>Zweiter  Absatz.</p>"))
        assertEquals("a b", Liveblog.htmlText("a<br/>b"))
        assertEquals("a–b", Liveblog.htmlText("a&#x2013;b"))
    }

    @Test
    fun anrissBisHundertvierzigZeichen() {
        val satz = "Das ist ein Satz mit etwas Inhalt zur Lage."
        // Mehrere Saetze: so viele ganze wie passen
        val lang = (1..10).joinToString(" ") { satz }
        val a = Liveblog.anriss(lang)
        assertTrue(a.length <= Liveblog.ANRISS_ZEICHEN)
        assertTrue(a.endsWith("."))
        assertEquals(3, a.split(". ").size)
        // Kurzer Text bleibt ganz, die Ueberschrift am Anfang wird nicht wiederholt
        assertEquals("Kurz.", Liveblog.anriss("Titel Kurz.", "Titel"))
        // Ein einziger langer Satz wird am letzten Wort geschnitten
        val ein = (1..60).joinToString(" ") { "wort$it" }
        val b = Liveblog.anriss(ein)
        assertTrue(b.length <= Liveblog.ANRISS_ZEICHEN)
        assertTrue(b.endsWith("…"))
        assertTrue(ein.startsWith(b.removeSuffix("…")))
        assertTrue(!b.removeSuffix("…").endsWith(" "))
    }

    @Test
    fun unsichtbareZeichenFallenWeg() {
        assertEquals("Brjansk Drohne", Liveblog.bereinigen("Brjansk‌  ⁠Drohne"))
    }

    // Alle Konflikte der gebuendelten UCDP-Daten: nur die Paare der beiden Dauerblogs haben eine Zuordnung, alle anderen Kriege keine.
    // So faellt ein Zufallstreffer der Stichworte sofort auf.
    @Test
    fun alleKonfliktPaareDerDatenZugeordnet() {
        val datei = listOf("src/main/assets/globus/konflikte.json", "../app/src/main/assets/globus/konflikte.json").map { java.io.File(it) }.first { it.exists() }
        val stand = Konflikte.lesen(datei.readText())!!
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
            assertEquals(schluessel, erwartet, Liveblog.thema("konflikt-$schluessel"))
        }
        assertEquals(nahost + ukraine, paare.map { "${it.first}|${it.second}" }.filter { Liveblog.thema("konflikt-$it") != null }.toSet())
    }

    @Test
    fun wikiNamenDerKriegeOhneBlogHabenKeineZuordnung() {
        for (n in listOf("Sudanese civil war (2023–present)", "Krieg im Sudan seit 2023", "M23 campaign (2022–present)", "Myanmar civil war (2021–present)", "Haitian crisis (2018–present)",
            "Insurgency in Balochistan", "Kashmir conflict", "Cambodian–Thai border conflict", "Mali War", "Somali Civil War", "Tigray War", "Bürgerkrieg in Syrien")) {
            assertNull(n, Liveblog.thema("wiki-$n"))
        }
        assertEquals(Liveblog.Thema.NAHOST, Liveblog.thema("wiki-Red Sea crisis"))
        assertEquals(Liveblog.Thema.NAHOST, Liveblog.thema("wiki-Houthi–Saudi Arabian conflict"))
        assertEquals(Liveblog.Thema.NAHOST, Liveblog.thema("wiki-Israel–Hezbollah conflict (2023–present)"))
        assertEquals(Liveblog.Thema.UKRAINE, Liveblog.thema("wiki-Russischer Überfall auf die Ukraine"))
    }

    private val guardianFeed = """<?xml version="1.0"?><rss version="2.0"><channel>
        <item><title>Ein gewoehnlicher Artikel</title><link>https://www.theguardian.com/world/2026/dec/10/artikel</link><pubDate>Thu, 10 Dec 2026 16:40:00 GMT</pubDate></item>
        <item><title>Ukraine live blog</title><link>https://www.theguardian.com/world/live/2026/dec/10/ukraine-blog</link><pubDate>Thu, 10 Dec 2026 16:23:31 GMT</pubDate></item>
        <item><title>Aelterer Blog</title><link>https://www.theguardian.com/world/live/2026/dec/09/aelter</link><pubDate>Wed, 09 Dec 2026 17:10:54 GMT</pubDate></item>
        <item><title>Uralter Blog</title><link>https://www.theguardian.com/world/live/2026/oct/07/uralt</link><pubDate>Wed, 07 Oct 2026 10:00:00 GMT</pubDate></item>
        </channel></rss>"""

    @Test
    fun guardianBlogsDerLetztenZweiTageNeuesteZuerst() {
        val jetzt = Liveblog.iso("2026-12-11T10:00:00Z")!!
        val l = Liveblog.guardianLesen(guardianFeed, jetzt)
        assertEquals(listOf("Ukraine live blog", "Aelterer Blog"), l.map { it.titel })
        assertEquals("https://www.theguardian.com/world/live/2026/dec/10/ukraine-blog", l[0].link)
        // Zwei Tage spaeter ist keiner mehr aktuell
        assertTrue(Liveblog.guardianLesen(guardianFeed, Liveblog.iso("2026-12-14T10:00:00Z")!!).isEmpty())
        assertTrue(Liveblog.guardianLesen("<html>kaputt</html>", jetzt).isEmpty())
    }

    @Test
    fun guardianFeedsZusammenOhneDoppelteHoechstensZwei() {
        val jetzt = Liveblog.iso("2026-12-11T10:00:00Z")!!
        val a = Liveblog.guardianLesen(guardianFeed, jetzt)
        val b = Liveblog.guardianLesen(guardianFeed, jetzt)
        val z = Liveblog.guardianZusammen(listOf(a, b))
        assertEquals(2, z.size)
        assertEquals(2, z.map { it.link }.toSet().size)
        assertEquals(listOf("guardian-ukraine", "guardian-nahost"), listOf(Liveblog.Thema.UKRAINE, Liveblog.Thema.NAHOST).map { Liveblog.guardian(it).id })
        assertEquals(2, Liveblog.guardian(Liveblog.Thema.NAHOST).let { 1 + it.weitere.size })
    }

    @Test
    fun festeVerweiseOhneAbruf() {
        val nzz = Liveblog.verweis(Liveblog.nzz()).single()
        assertEquals("https://www.nzz.ch/international/ukraine-krieg-aktuelle-news-und-entwicklungen-im-live-ticker-ld.10021245", nzz.link)
        assertEquals("Ukraine-Krieg: Aktuelle News und Entwicklungen im Live-Ticker", nzz.titel)
        assertEquals(0L, nzz.zeit)
        val aj = Liveblog.verweis(Liveblog.aljazeeraLink(Liveblog.Thema.NAHOST)).single()
        assertEquals("https://www.aljazeera.com/news/liveblog", aj.link)
        assertEquals("liveblog.aj", aj.titel)
        assertEquals(Liveblog.ART_LINK, Liveblog.aljazeeraLink(Liveblog.Thema.UKRAINE).art)
    }

    @Test
    fun nurBlogVerweiseStehenAlsZeilenAmEndeDerKachel() {
        assertTrue(Liveblog.istVerweis(Liveblog.nzz()))
        assertTrue(Liveblog.istVerweis(Liveblog.cnbcLink()))
        assertTrue(Liveblog.istVerweis(Liveblog.guardian(Liveblog.Thema.NAHOST)))
        assertTrue(Liveblog.istVerweis(Liveblog.aljazeeraLink(Liveblog.Thema.NAHOST)))
        // Quellen mit Verlauf (Uhrzeit, Ueberschrift) bekommen einen Quellenkopf mit Zeitleiste
        assertTrue(!Liveblog.istVerweis(Liveblog.zdf(Liveblog.Thema.NAHOST)))
        assertTrue(!Liveblog.istVerweis(Liveblog.ntvBoerse()))
    }

    @Test
    fun boerseKennungenUndZinstag() {
        assertEquals(Liveblog.Thema.BOERSE, Liveblog.thema("lage-ZINSEN"))
        assertEquals(Liveblog.Thema.BOERSE, Liveblog.thema("lage-KONJUNKTUR"))
        assertEquals(Liveblog.Thema.BOERSE, Liveblog.thema("boerse-bewegungen"))
        assertEquals(Liveblog.Thema.ZINSTAG, Liveblog.thema("boerse-kalender"))
        // Die uebrigen Themen der Lage haben keinen Blog
        for (k in listOf("lage-GEOPOLITIK", "lage-ROHSTOFFE", "lage-KLIMA", "lage-TECHNIK")) assertNull(k, Liveblog.thema(k))
    }

    private val businessFeed = """<?xml version="1.0"?><rss version="2.0"><channel>
        <item><title>Business live: FTSE 100 and pound</title><link>https://www.theguardian.com/business/live/2026/dec/11/uk-gdp-markets-live</link><pubDate>Fri, 11 Dec 2026 08:00:00 GMT</pubDate></item>
        <item><title>Fed live: rate decision</title><link>https://www.theguardian.com/business/live/2026/dec/10/federal-reserve-rate-decision-live-updates</link><pubDate>Thu, 10 Dec 2026 19:00:00 GMT</pubDate></item>
        <item><title>Politics live</title><link>https://www.theguardian.com/politics/live/2026/dec/11/uk-politics-live</link><pubDate>Fri, 11 Dec 2026 09:00:00 GMT</pubDate></item>
        <item><title>Ein Artikel</title><link>https://www.theguardian.com/business/2026/dec/11/artikel</link><pubDate>Fri, 11 Dec 2026 09:30:00 GMT</pubDate></item>
        </channel></rss>"""

    @Test
    fun guardianBoerseNurBusinessBlogsFedBlogVorn() {
        val jetzt = Liveblog.iso("2026-12-11T10:00:00Z")!!
        val tag = Liveblog.guardianBoerse(Liveblog.Thema.BOERSE)
        val l = Liveblog.guardianLesen(businessFeed, jetzt, Regex(tag.muster))
        assertEquals(listOf("Business live: FTSE 100 and pound", "Fed live: rate decision"), l.map { it.titel })
        // Am Zinstag steht der Blog zur Sitzung vor dem Tagesblog
        val zins = Liveblog.guardianBoerse(Liveblog.Thema.ZINSTAG)
        val z = Liveblog.guardianZusammen(listOf(Liveblog.guardianLesen(businessFeed, jetzt, Regex(zins.muster))), Regex(zins.bevorzugt))
        assertEquals(listOf("Fed live: rate decision", "Business live: FTSE 100 and pound"), z.map { it.titel })
        assertEquals(3, 1 + zins.weitere.size)
        assertTrue(tag.sofort && !zins.sofort)
        assertTrue(zins.weitere.none { "theguardian.com/business/live" in it })
    }

    @Test
    fun cnbcNurAlsFesterVerweis() {
        val v = Liveblog.verweis(Liveblog.cnbcLink()).single()
        assertEquals("https://www.cnbc.com/markets/", v.link)
        assertEquals("liveblog.cnbc", v.titel)
    }

    @Test
    fun zoelleStehenInDerSucheNachKonjunktur() {
        val s = ThemaNachrichten.lage(Lagebild.Thema.KONJUNKTUR)!!
        for (w in listOf("Zölle", "Strafzölle", "Zollstreit", "Handelskrieg")) assertTrue(w, w in s.de)
        for (w in listOf("tariff", "tariffs", "\"trade war\"")) assertTrue(w, w in s.en)
    }

    @Test
    fun ntvBoersenTagAusDemFeed() {
        val rss = """<?xml version="1.0"?><rss version="2.0"><channel>
            <item><title>Der Börsen-Tag: K+S sichert sich EIB-Kredit</title><link>https://www.n-tv.de/wirtschaft/der_boersen_tag/K-S-id1.html</link><pubDate>Fri, 11 Dec 2026 11:45:10 +0100</pubDate></item>
            <item><title>Der Börsen-Tag: Ölpreise fallen kräftig</title><link>https://www.n-tv.de/wirtschaft/der_boersen_tag/Oel-id2.html</link><pubDate>Fri, 11 Dec 2026 11:23:54 +0100</pubDate></item>
            <item><title>Ohne Datum</title><link>https://www.n-tv.de/x.html</link></item>
            </channel></rss>"""
        val l = Liveblog.ntvBoerseLesen(rss)
        assertEquals(listOf("K+S sichert sich EIB-Kredit", "Ölpreise fallen kräftig"), l.map { it.titel })
        assertEquals(Liveblog.iso("2026-12-11T10:45:10Z"), l[0].zeit)
        assertEquals("https://www.n-tv.de/wirtschaft/der_boersen_tag/Oel-id2.html", l[1].link)
        assertTrue(Liveblog.ntvBoerseLesen("<html></html>").isEmpty())
    }

    @Test
    fun suchadresseDerKonjunkturBleibtKurzUndKodiert() {
        val s = ThemaNachrichten.lage(Lagebild.Thema.KONJUNKTUR)!!
        for ((teil, deutsch) in listOf(s.de to true, s.en to false)) {
            val url = app.tryfolio.market.Rss.googleSuche(ThemaNachrichten.anfrage(teil, ThemaNachrichten.TAGE_THEMA), deutsch)
            assertTrue(url.length < 600)
            // Leerzeichen und Anfuehrungszeichen sind kodiert, nichts Rohes in der Adresse
            assertTrue(url.none { it == ' ' || it == '"' })
        }
        assertTrue(app.tryfolio.market.Rss.googleSuche(ThemaNachrichten.anfrage(s.en, 7), false).contains("%22trade+war%22"))
    }
}
