package app.tryfolio.engine

import app.tryfolio.i18n.Nachrichten0812Texte
import app.tryfolio.market.MarketApi
import app.tryfolio.market.NewsRepository
import app.tryfolio.market.Prognose
import app.tryfolio.market.PromoMuster
import app.tryfolio.market.Rss
import app.tryfolio.market.Wichtig
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

// Nachrichten und Berichte (0.88): Auto-Discovery eigener Feeds, Promo-Muster, Frische-Regel, Deutung der Bewegungen im
// Rueckblick, Prognosemaerkte je Wert, Morgenbericht und Wochenvorschau, Bot-Pruefung, Werbesperre, Stufenansicht.
class NachrichtenNeuTest {

    // ---------------------------------------------------------------- Auto-Discovery

    private val SEITE = """<html><head>
        <link rel="stylesheet" href="/a.css">
        <link rel="alternate" type="application/rss+xml" title="Feed" href="/blog/feed.xml">
        <link href='https://feeds.example.org/zweiter' type='application/atom+xml' rel='alternate'>
        <link rel="alternate" type="text/html" href="/de/">
        <link rel="ALTERNATE" type="application/rss+xml" href="//cdn.example.net/extern.xml">
        <link rel="alternate" type="application/rss+xml" href="http://fremd.example.com/unsicher.xml">
        </head><body>Text</body></html>"""

    @Test
    fun discoveryLiestVerweiseUndHaengtDieFestenPfadeAn() {
        val k = EigenerFeed.kandidaten("https://www.example.com/blog/", SEITE)
        assertEquals("https://www.example.com/blog/feed.xml", k[0])
        assertEquals("https://feeds.example.org/zweiter", k[1])
        assertEquals("https://cdn.example.net/extern.xml", k[2])
        // Anderer Rechner nur mit https, das Verweis-Ziel mit http fehlt
        assertFalse(k.any { it.startsWith("http://fremd") })
        // Danach feste Pfade auf dem Rechner der Seite, hoechstens sechs
        assertEquals(EigenerFeed.MAX_KANDIDATEN, k.size)
        assertEquals("https://www.example.com/feed/", k[3])
        assertEquals(k.size, k.map { it.lowercase() }.toSet().size)
    }

    @Test
    fun discoveryOhneVerweiseNutztNurFestePfade() {
        val k = EigenerFeed.kandidaten("https://blog.example.com", "<html><body>nichts</body></html>")
        // /feed/ und /feed sind dieselbe Adresse (ohne Schraegstrich am Ende), sie zaehlen einmal
        assertEquals(5, k.size)
        assertTrue(k.all { it.startsWith("https://blog.example.com/") })
        assertEquals("https://blog.example.com/feed/", k.first())
    }

    @Test
    fun discoveryLaesstUngueltigesWeg() {
        assertTrue(EigenerFeed.kandidaten("javascript:alert(1)", SEITE).isEmpty())
        // Zugangsdaten im Verweis: Adresse wird verworfen
        val html = """<link rel="alternate" type="application/rss+xml" href="https://u:p@example.com/feed">"""
        assertTrue(EigenerFeed.kandidaten("https://example.com", html).none { it.contains("@") })
        // Verweis auf die Seite selbst zaehlt nicht doppelt
        val selbst = """<link rel="alternate" type="application/rss+xml" href="https://example.com/">"""
        assertTrue(EigenerFeed.kandidaten("https://www.example.com/", selbst).none { it == "https://example.com/" })
    }

    @Test
    fun relativeAdressenWerdenAufgeloest() {
        assertEquals("https://x.de/a/b.xml", EigenerFeed.aufgeloest("https://x.de/a/seite", "b.xml"))
        assertEquals("https://x.de/b.xml", EigenerFeed.aufgeloest("https://x.de/a/seite", "/b.xml"))
        assertEquals("https://y.de/c.xml", EigenerFeed.aufgeloest("https://x.de/a", "//y.de/c.xml"))
        assertNull(EigenerFeed.aufgeloest("https://x.de", "mailto:a@b.de"))
    }

    @Test
    fun seiteUndSperreWerdenErkannt() {
        assertTrue(EigenerFeed.istSeite("<!DOCTYPE html><html>"))
        assertTrue(EigenerFeed.istSeite("﻿  <HTML lang=de>"))
        assertFalse(EigenerFeed.istSeite("<?xml version=\"1.0\"?><rss></rss>"))
        for (c in listOf(401, 403, 429)) assertTrue(EigenerFeed.abgewiesen(c))
        for (c in listOf(200, 404, 500)) assertFalse(EigenerFeed.abgewiesen(c))
    }

    private fun antwort(code: Int, typ: String, text: String) = Interceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x")
            .body(text.toResponseBody(typ.toMediaType())).build()
    }

    private val FEED = """<?xml version="1.0"?><rss version="2.0"><channel><title>Mein Blog</title>
        <item><title>Eins</title><link>https://blog.example.com/1</link></item>
        <item><title>Zwei</title><link>https://blog.example.com/2</link></item></channel></rss>"""

    @Test
    fun discoveryAblaufOffline() = runBlocking {
        val besucht = ArrayList<String>()
        val api = MarketApi(Interceptor { chain ->
            val url = chain.request().url.toString()
            besucht += url
            when (url) {
                "https://blog.example.com/" -> antwort(200, "text/html", """<html><head><link rel="alternate" type="application/rss+xml" href="/abo.xml"></head></html>""").intercept(chain)
                "https://blog.example.com/abo.xml" -> antwort(404, "text/html", "weg").intercept(chain)
                "https://blog.example.com/feed/" -> antwort(200, "application/rss+xml", FEED).intercept(chain)
                else -> antwort(404, "text/html", "weg").intercept(chain)
            }
        })
        val p = NewsRepository(api).pruefenFeed("https://blog.example.com/")
        assertTrue(p.feed)
        assertEquals("https://blog.example.com/feed/", p.adresse)
        assertEquals(2, p.anzahl)
        assertEquals("Mein Blog", p.titel)
        // Erst die Eingabe, dann der Verweis (404 stoppt nicht), dann der erste feste Pfad
        assertEquals(listOf("https://blog.example.com/", "https://blog.example.com/abo.xml", "https://blog.example.com/feed/"), besucht)
    }

    @Test
    fun discoveryHaeltBeiSperreAn() = runBlocking {
        val besucht = ArrayList<String>()
        val api = MarketApi(Interceptor { chain ->
            val url = chain.request().url.toString()
            besucht += url
            if (url == "https://gesperrt.example.com/") antwort(403, "text/html", "<html>Zugriff verweigert</html>").intercept(chain)
            else antwort(200, "application/rss+xml", FEED).intercept(chain)
        })
        val p = NewsRepository(api).pruefenFeed("https://gesperrt.example.com/")
        assertFalse(p.feed)
        assertEquals(403, p.status)
        // Nur die Eingabe wird abgerufen, kein Kandidat (die Leitung darf dieselbe Adresse selbst wiederholen)
        assertEquals(setOf("https://gesperrt.example.com/"), besucht.toSet())
    }

    @Test
    fun eingabeIstSchonDerFeed() = runBlocking {
        val api = MarketApi(Interceptor { chain -> antwort(200, "application/xml", FEED).intercept(chain) })
        val p = NewsRepository(api).pruefenFeed("https://blog.example.com/rss")
        assertTrue(p.feed)
        assertNull(p.adresse)
    }

    // ---------------------------------------------------------------- Promo-Muster

    private fun e(titel: String, herausgeber: String = "") = Rss.Eintrag(titel, "https://x.example/$titel", 0L, herausgeber = herausgeber, quelle = herausgeber)

    @Test
    fun promoMusterTreffenVerbraucherthemenListenUndRenditespiele() {
        assertEquals(PromoMuster.Gruppe.VERBRAUCHER, PromoMuster.treffer("Social Security benefits: when to claim"))
        assertEquals(PromoMuster.Gruppe.VERBRAUCHER, PromoMuster.treffer("Rentenanpassung 2027: So viel Rente gibt es"))
        assertEquals(PromoMuster.Gruppe.VERBRAUCHER, PromoMuster.treffer("Kreditkarten-Vergleich: die besten Angebote"))
        assertEquals(PromoMuster.Gruppe.RENDITEVERSPRECHEN, PromoMuster.treffer("If you had invested $1,000 in Nvidia ten years ago"))
        assertEquals(PromoMuster.Gruppe.LISTE, PromoMuster.treffer("5 dividend stocks for your portfolio"))
        assertEquals(PromoMuster.Gruppe.LISTE, PromoMuster.treffer("Billionaire fund manager buys this stock"))
        assertEquals(PromoMuster.Gruppe.KAUFDRUCK, PromoMuster.treffer("This chip stock is a no-brainer"))
        assertTrue(Wichtig.promo(e("Roth IRA conversion: what to know", "Motley Fool")))
    }

    @Test
    fun promoMusterLassenEchteMeldungenStehen() {
        // Diese echten Meldungen gelten nie als Promo
        for (t in listOf("Rentenmarkt: Anleihen geben nach", "Rentenfonds ziehen Milliarden an", "CEO retires after 20 years at Siemens",
            "UnitedHealth cuts Medicare Advantage outlook", "Visa and Mastercard reach settlement over credit card fees", "Nvidia invested $5 billion in Intel")) {
            assertNull(t, PromoMuster.treffer(t))
        }
    }

    @Test
    fun leitmedienPruefenNurDieVerbrauchergruppe() {
        assertNull(PromoMuster.treffer("This chip stock is a no-brainer", "Bloomberg"))
        assertNull(PromoMuster.treffer("5 stocks that rose after the Fed", "Reuters"))
        assertEquals(PromoMuster.Gruppe.VERBRAUCHER, PromoMuster.treffer("Best savings accounts this week", "Reuters"))
        assertTrue(PromoMuster.leitmedium("www.ft.com"))
        assertFalse(PromoMuster.leitmedium("fool.com"))
        // Die bestehenden Regeln bleiben auch fuer Leitmedien: Kursziel, Sport
        assertEquals("Ratgeber", Wichtig.ausgeschlossen(e("Analyst hebt Kursziel auf 200 Dollar", "Reuters")))
        assertEquals("Unterhaltung", Wichtig.ausgeschlossen(e("Bayern München gewinnt gegen Borussia Dortmund", "Reuters")))
    }

    // ---------------------------------------------------------------- Frische-Regel

    private val NY = ZoneId.of("America/New_York")
    private fun ms(z: ZonedDateTime) = z.toInstant().toEpochMilli()
    private fun ny(j: Int, m: Int, t: Int, h: Int, min: Int = 0) = ms(ZonedDateTime.of(j, m, t, h, min, 0, 0, NY))

    @Test
    fun frischeRegelSechzehnStunden() {
        val kurs = ny(2026, 12, 9, 16, 0) // Mittwoch, Schluss
        assertTrue(BewegungenStand.aktuell(kurs, kurs + 15 * 3_600_000L))
        assertTrue(BewegungenStand.aktuell(kurs, kurs + BewegungenStand.AKTUELL_MS))
        assertFalse(BewegungenStand.aktuell(kurs, kurs + BewegungenStand.AKTUELL_MS + 60_000L))
        // Mittwochskurs am Freitag: nicht mehr, auch kein Uebertrag
        assertFalse(BewegungenStand.aktuell(kurs, ny(2026, 12, 11, 8, 30)))
        // Kein Kurs oder Kurs aus der Zukunft
        assertFalse(BewegungenStand.aktuell(0L, kurs))
        assertFalse(BewegungenStand.aktuell(kurs + 10 * 60_000L, kurs))
        assertTrue(BewegungenStand.aktuell(kurs + 2 * 60_000L, kurs))
    }

    @Test
    fun frischeRegelWochenendeUebertrag() {
        val freitag = ny(2026, 12, 11, 16, 0)
        assertTrue(BewegungenStand.aktuell(freitag, ny(2026, 12, 12, 12, 0)))
        assertTrue(BewegungenStand.aktuell(freitag, ny(2026, 12, 13, 18, 0)))
        // Montag bis 4 Uhr New Yorker Zeit, danach nicht mehr
        assertTrue(BewegungenStand.aktuell(freitag, ny(2026, 12, 14, 3, 59)))
        assertFalse(BewegungenStand.aktuell(freitag, ny(2026, 12, 14, 4, 0)))
        // Donnerstagskurs am Sonntag gilt nicht
        assertFalse(BewegungenStand.aktuell(ny(2026, 12, 10, 16, 0), ny(2026, 12, 13, 12, 0)))
    }

    @Test
    fun frischeRegelAmFeiertagsMontagBleibtDerAeussereRahmen() {
        // aktuell sagt nur, ob die Bewegung die von jetzt ist; die Listen nutzen weiter frisch (fuenf Tage), damit sie am Feiertag nicht leer sind
        val freitag = ny(2026, 1, 16, 16, 0)
        val montagFeiertag = ny(2026, 1, 19, 10, 0)
        assertFalse(BewegungenStand.aktuell(freitag, montagFeiertag))
        assertTrue(montagFeiertag - freitag <= BewegungenStand.MAX_ALTER_MS)
    }

    // ---------------------------------------------------------------- Deutung der Bewegungen

    @Test
    fun sigmaBrauchtGenugDatenUndSchwankung() {
        // 40 Tage mit abwechselnd +1 % und -1 %: Streuung 1 %
        val davor = List(40) { if (it % 2 == 0) 0.01 else -0.01 }
        assertEquals(3.0, BewegungsDeutung.sigma(3.0, davor)!!, 1e-9)
        assertEquals(3.0, BewegungsDeutung.sigma(-3.0, davor)!!, 1e-9)
        assertNull(BewegungsDeutung.sigma(3.0, davor.take(19)))
        assertEquals(2.0, BewegungsDeutung.sigma(2.0, davor.take(20))!!, 1e-9)
        assertNull(BewegungsDeutung.sigma(3.0, List(40) { 0.0 }))
        assertNull(BewegungsDeutung.sigma(Double.NaN, davor))
    }

    @Test
    fun sigmaNutztNurDieLetztenSechzigTage() {
        val alt = List(100) { if (it % 2 == 0) 0.10 else -0.10 }
        val neu = List(60) { if (it % 2 == 0) 0.01 else -0.01 }
        assertEquals(5.0, BewegungsDeutung.sigma(5.0, alt + neu)!!, 1e-9)
    }

    @Test
    fun veraenderungenAusSchluessen() {
        val v = BewegungsDeutung.veraenderungen(listOf(100.0, 110.0, 0.0, 121.0, 133.1))
        assertEquals(2, v.size)
        assertEquals(0.1, v[0], 1e-9)
        assertEquals(0.1, v[1], 1e-9)
    }

    @Test
    fun artDerNachricht() {
        assertEquals(BewegungsDeutung.Art.ANALYST, BewegungsDeutung.art("Morgan Stanley downgrades Tesla to Underweight"))
        assertEquals(BewegungsDeutung.Art.ANALYST, BewegungsDeutung.art("Analyst hebt Kursziel für SAP"))
        assertEquals(BewegungsDeutung.Art.AUSBLICK, BewegungsDeutung.art("Nike raises full-year outlook"))
        assertEquals(BewegungsDeutung.Art.ZAHLEN, BewegungsDeutung.art("Apple beats quarterly earnings estimates"))
        assertEquals(BewegungsDeutung.Art.UEBERNAHME, BewegungsDeutung.art("Chevron agrees to acquire Hess"))
        assertEquals(BewegungsDeutung.Art.REGULIERUNG, BewegungsDeutung.art("EU opens antitrust probe into Microsoft"))
        assertEquals(BewegungsDeutung.Art.KAPITAL, BewegungsDeutung.art("Intel announces share buyback"))
        assertEquals(BewegungsDeutung.Art.PRODUKT, BewegungsDeutung.art("Samsung unveils new foldable phone"))
        assertEquals(BewegungsDeutung.Art.AUFTRAG, BewegungsDeutung.art("Rheinmetall erhält Auftrag der Bundeswehr"))
        assertNull(BewegungsDeutung.art("Wetter bleibt mild"))
        assertEquals(BewegungsDeutung.Art.ZAHLEN, BewegungsDeutung.artAus("ZAHLEN"))
        assertNull(BewegungsDeutung.artAus("gibtsnicht"))
        assertNull(BewegungsDeutung.artAus(null))
    }

    @Test
    fun rueckblickBewegungMitSigmaUndArt() {
        val pos = listOf(
            Tagesrueckblick.Position("AAPL", "Apple", 10_000.0, 500.0, listOf("Apple"), kursZeit = 1L),
            Tagesrueckblick.Position("X", "Alt AG", 5_000.0, 400.0, listOf("Alt"), kursZeit = 1L),
        )
        val jetzt = 1_000_000_000_000L
        val r = Tagesrueckblick.erstellen(
            tag = 20_000L, jetzt = jetzt, markt = emptyList(), positionen = pos, nachrichten = emptyList(),
            sigmen = mapOf("AAPL" to 3.4),
        )
        assertEquals(3.4, r.bewegungen.first { it.symbol == "AAPL" }.sigma!!, 1e-9)
        assertNull(r.bewegungen.first { it.symbol == "X" }.sigma)
        // Vorlaeufig zaehlt nur ein aktueller Kurs: kursZeit 1 ist uralt, beide fallen heraus
        val v = Tagesrueckblick.erstellen(
            tag = 20_000L, jetzt = jetzt, markt = emptyList(), positionen = pos, nachrichten = emptyList(), vorlaeufig = true,
        )
        assertTrue(v.bewegungen.isEmpty())
        // Mit frischem Kurs bleibt die Bewegung
        val frisch = pos.map { it.copy(kursZeit = jetzt - 3_600_000L) }
        assertEquals(2, Tagesrueckblick.erstellen(20_000L, jetzt, emptyList(), frisch, emptyList(), vorlaeufig = true).bewegungen.size)
    }

    // ---------------------------------------------------------------- Prognosemaerkte je Wert

    @Test
    fun prognoseWertOrdnetNachNameUndKuerzelZu() {
        assertTrue(PrognoseWert.passt("Will Nvidia be the largest company by December?", "NVDA", "NVIDIA Corporation"))
        assertTrue(PrognoseWert.passt("NVDA above \$200 on Friday?", "NVDA", "NVIDIA Corporation"))
        assertTrue(PrognoseWert.passt("Will \$NVDA beat earnings?", "NVDA", "NVIDIA Corporation"))
        assertFalse(PrognoseWert.passt("Will Intel close above 30?", "NVDA", "NVIDIA Corporation"))
        // Ganzes Wort: Apple, nicht Pineapple
        assertTrue(PrognoseWert.passt("Apple announces new iPhone?", "AAPL", "Apple Inc."))
        assertFalse(PrognoseWert.passt("Pineapple prices rise?", "AAPL", "Apple Inc."))
        // Kurzes Kuerzel allein genuegt nicht, ein Alltagsname allein auch nicht
        assertFalse(PrognoseWert.passt("Will it rain on Monday ON?", "ON", "ON Semiconductor"))
        assertFalse(PrognoseWert.passt("Target date for the deal?", "TGT", "Target Corporation"))
        assertTrue(PrognoseWert.passt("Will \$TGT report higher sales?", "TGT", "Target Corporation"))
        assertEquals("SAP", PrognoseWert.kuerzel("SAP.DE"))
        assertEquals(listOf("nvidia", "NVDA"), PrognoseWert.suchbegriffe("NVDA", "NVIDIA Corporation"))
    }

    private fun ereignis(id: String, titel: String, volumen: Double, chance: Double = 0.4, quelle: Prognose.Quelle = Prognose.Quelle.POLYMARKET): Prognose.Ereignis {
        val m = Prognose.Markt(quelle, id, titel, titel, listOf(Prognose.Seite("Yes", chance, chance, chance), Prognose.Seite("No", 1 - chance, 1 - chance, 1 - chance)), null, volumen, 0L, true)
        return Prognose.Ereignis(quelle, id, titel, "", "", "", "", volumen, 0.0, 0L, listOf(m), "")
    }

    @Test
    fun prognoseWertWaehltNurPassendeWichtigeMaerkte() {
        val alle = listOf(
            ereignis("1", "Will Nvidia hit \$5T market cap in 2026?", 900_000.0),
            ereignis("2", "Nvidia earnings: beat or miss?", 120_000.0),
            ereignis("3", "Nvidia vs Intel in sports?", 10_000.0),
            ereignis("4", "Will Intel close higher?", 800_000.0),
            ereignis("5", "Will Nvidia be decided?", 700_000.0, chance = 0.99),
            ereignis("6", "Nvidia on Kalshi", 900_000.0, quelle = Prognose.Quelle.KALSHI),
        )
        val w = PrognoseWert.waehlen(alle, "NVDA", "NVIDIA Corporation", System.currentTimeMillis())
        assertEquals(listOf("1", "2"), w.map { it.id })
    }

    // ---------------------------------------------------------------- Morgenbericht und Wochenvorschau

    private fun zeit(t: LocalDate, h: Int, m: Int = 0) = ZonedDateTime.of(t, java.time.LocalTime.of(h, m), ZoneId.of("Europe/Berlin"))

    @Test
    fun morgenberichtFaelligNurWerktagsImFensterEinmal() {
        val mi = LocalDate.of(2026, 12, 9)
        val keine = MorgenBericht.zuletzt("")
        assertTrue(MorgenBericht.morgenFaellig(zeit(mi, 8), keine))
        assertTrue(MorgenBericht.morgenFaellig(zeit(mi, 11, 59), keine))
        assertFalse(MorgenBericht.morgenFaellig(zeit(mi, 7, 59), keine))
        assertFalse(MorgenBericht.morgenFaellig(zeit(mi, 12), keine))
        assertFalse(MorgenBericht.morgenFaellig(zeit(LocalDate.of(2026, 12, 12), 9), keine))
        assertFalse(MorgenBericht.morgenFaellig(zeit(LocalDate.of(2026, 12, 13), 9), keine))
        val gemeldet = MorgenBericht.zuletzt(MorgenBericht.Zuletzt(mi.toEpochDay(), 0L).text())
        assertFalse(MorgenBericht.morgenFaellig(zeit(mi, 9), gemeldet))
        assertTrue(MorgenBericht.morgenFaellig(zeit(mi.plusDays(1), 9), gemeldet))
    }

    @Test
    fun wochenvorschauMontagsEinmalJeWoche() {
        val mo = LocalDate.of(2026, 12, 14)
        val keine = MorgenBericht.zuletzt("kaputt;;=")
        assertTrue(MorgenBericht.wocheFaellig(zeit(mo, 8), keine))
        assertFalse(MorgenBericht.wocheFaellig(zeit(mo, 18), keine))
        assertFalse(MorgenBericht.wocheFaellig(zeit(mo.plusDays(1), 9), keine))
        assertFalse(MorgenBericht.wocheFaellig(zeit(mo, 9), MorgenBericht.Zuletzt(0L, mo.toEpochDay())))
        assertEquals(5, MorgenBericht.wochentage(mo).size)
        assertEquals(mo.plusDays(4), MorgenBericht.wochentage(mo).last())
    }

    @Test
    fun berichtZeilenNurMitInhalt() {
        val tr = { k: String, w: List<String> -> Nachrichten0812Texte.text(true, k, *w.toTypedArray()) }
        assertTrue(MorgenBericht.zeilenMorgen(emptyList(), emptyList(), { "x" }, tr).isEmpty())
        val z = MorgenBericht.zeilenMorgen(
            listOf(MorgenBericht.Futures("S&P 500", 0.4), MorgenBericht.Futures("Nasdaq 100", -0.2)),
            listOf(AbendBericht.Termin.Makro(TradeCalendar.MakroArt.FED), AbendBericht.Termin.Zahlen("AAPL", "Apple")),
            { "p" + it }, tr,
        )
        assertEquals("Futures: S&P 500 p0.4, Nasdaq 100 p-0.2", z[0])
        assertEquals("Heute: Fed-Zinsentscheid, Zahlen von Apple", z[1])
        val tage = listOf(LocalDate.of(2026, 12, 14) to emptyList<AbendBericht.Termin>(), LocalDate.of(2026, 12, 15) to listOf<AbendBericht.Termin>(AbendBericht.Termin.Makro(TradeCalendar.MakroArt.CPI)))
        val w = MorgenBericht.zeilenWoche(tage, { it.dayOfWeek.name.take(2) }, tr)
        assertEquals(listOf("TU: US-Inflation"), w)
    }

    // ---------------------------------------------------------------- Bot-Pruefung, Werbesperre, Stufen

    @Test
    fun botPruefungWirdNurErkannt() {
        assertTrue(Lesemodus.botPruefung(listOf(Lesemodus.BOT_MARKER)))
        assertFalse(Lesemodus.botPruefung(listOf("Ein ganz normaler Absatz.")))
        assertFalse(Lesemodus.botPruefung(emptyList()))
        assertTrue(Lesemodus.botSeite("Just a moment...", "Checking your browser before accessing"))
        assertTrue(Lesemodus.botSeite("Access Denied", "x"))
        // Ein langer Artikel mit einem dieser Woerter im Titel gilt nicht
        assertFalse(Lesemodus.botSeite("Security check at airports", "a".repeat(5000)))
        assertFalse(Lesemodus.botSeite("Fed hebt Zinsen", "kurz"))
    }

    @Test
    fun werbesperreSperrtNurWerbeHostsUndUnterseiten() {
        assertTrue(LeserWerbeSperre.gesperrt("doubleclick.net"))
        assertTrue(LeserWerbeSperre.gesperrt("securepubads.g.doubleclick.net"))
        assertTrue(LeserWerbeSperre.gesperrt("CDN.Taboola.com."))
        assertFalse(LeserWerbeSperre.gesperrt("www.reuters.com"))
        assertFalse(LeserWerbeSperre.gesperrt("notdoubleclick.net"))
        assertFalse(LeserWerbeSperre.gesperrt(null))
        LeserWerbeSperre.aktiv = false
        try { assertFalse(LeserWerbeSperre.sperrtAnfrage("doubleclick.net")) } finally { LeserWerbeSperre.aktiv = true }
        assertTrue(LeserWerbeSperre.sperrtAnfrage("doubleclick.net"))
    }

    @Test
    fun stufenansichtOrdnetNachRang() {
        val q = Rss.eingebaut(false)
        val g = QuellenStufe.gruppiert(q)
        assertTrue(g.isNotEmpty())
        assertEquals(g.map { it.first }, g.map { it.first }.sortedBy { it.ordinal })
        assertEquals(q.size, g.sumOf { it.second.size })
        assertEquals(QuellenStufe.Stufe.AMTLICH, QuellenStufe.von(q.first { it.anbieter == Rss.Anbieter.NOTENBANKEN }))
        assertEquals(QuellenStufe.Stufe.ANALYSEN, QuellenStufe.von(q.first { it.schluessel == "blog-damodaran" }))
    }

    // ---------------------------------------------------------------- Themen und Texte

    @Test
    fun themaBanken() {
        assertTrue(NewsThemen.Thema.BANKEN in NewsThemen.themen("US banks face higher capital requirements"))
        assertTrue(NewsThemen.Thema.BANKEN in NewsThemen.themen("Banken warnen vor Kreditausfällen, Bankenaufsicht prüft Eigenkapitalquote"))
        assertFalse(NewsThemen.Thema.BANKEN in NewsThemen.themen("World Bank cuts growth forecast"))
        assertFalse(NewsThemen.Thema.BANKEN in NewsThemen.themen("Central banks hold rates"))
    }

    @Test
    fun beideSprachenHabenDieselbenSchluesselUndPlatzhalter() {
        assertEquals(Nachrichten0812Texte.schluessel(true), Nachrichten0812Texte.schluessel(false))
        for (k in Nachrichten0812Texte.schluessel(true)) {
            val de = Nachrichten0812Texte.text(true, k, "@1@", "@2@")
            val en = Nachrichten0812Texte.text(false, k, "@1@", "@2@")
            assertTrue(k, de.isNotBlank() && en.isNotBlank())
            assertFalse(k, de.contains("{0}") || en.contains("{0}") || de.contains("{1}") || en.contains("{1}"))
            // Gleiche Platzhalter in beiden Sprachen
            assertEquals(k, de.contains("@1@"), en.contains("@1@"))
            assertEquals(k, de.contains("@2@"), en.contains("@2@"))
        }
        for (a in BewegungsDeutung.Art.values()) assertTrue(Nachrichten0812Texte.text(true, "bew.art." + a.name.lowercase()).isNotBlank())
        for (s in QuellenStufe.Stufe.values()) assertTrue(Nachrichten0812Texte.text(false, "stufe." + s.name.lowercase()).isNotBlank())
        assertNotNull(Nachrichten0812Texte.text(true, "bot.meldung"))
    }
}
