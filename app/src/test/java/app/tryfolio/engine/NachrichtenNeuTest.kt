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

// News and reports (0.88): auto-discovery of own feeds, promo patterns, freshness rule, interpretation of the moves in the
// review, prediction markets per security, morning report and week preview, bot check, ad block, stage view.
class NachrichtenNeuTest {

    // ---------------------------------------------------------------- Auto-discovery

    private val SEITE = """<html><head>
        <link rel="stylesheet" href="/a.css">
        <link rel="alternate" type="application/rss+xml" title="Feed" href="/blog/feed.xml">
        <link href='https://feeds.example.org/zweiter' type='application/atom+xml' rel='alternate'>
        <link rel="alternate" type="text/html" href="/de/">
        <link rel="ALTERNATE" type="application/rss+xml" href="//cdn.example.net/extern.xml">
        <link rel="alternate" type="application/rss+xml" href="http://fremd.example.com/unsicher.xml">
        </head><body>Text</body></html>"""

    @Test
    fun discoveryReadsLinksAndAppendsFixedPaths() {
        val k = EigenerFeed.candidatesFor("https://www.example.com/blog/", SEITE)
        assertEquals("https://www.example.com/blog/feed.xml", k[0])
        assertEquals("https://feeds.example.org/zweiter", k[1])
        assertEquals("https://cdn.example.net/extern.xml", k[2])
        // Other host only with https, the link target with http is missing
        assertFalse(k.any { it.startsWith("http://fremd") })
        // Then fixed paths on the page's host, at most six
        assertEquals(EigenerFeed.MAX_KANDIDATEN, k.size)
        assertEquals("https://www.example.com/feed/", k[3])
        assertEquals(k.size, k.map { it.lowercase() }.toSet().size)
    }

    @Test
    fun discoveryWithoutLinksUsesOnlyFixedPaths() {
        val k = EigenerFeed.candidatesFor("https://blog.example.com", "<html><body>nichts</body></html>")
        // /feed/ and /feed are the same address (without trailing slash), they count once
        assertEquals(5, k.size)
        assertTrue(k.all { it.startsWith("https://blog.example.com/") })
        assertEquals("https://blog.example.com/feed/", k.first())
    }

    @Test
    fun discoveryOmitsInvalid() {
        assertTrue(EigenerFeed.candidatesFor("javascript:alert(1)", SEITE).isEmpty())
        // Credentials in the link: address is discarded
        val html = """<link rel="alternate" type="application/rss+xml" href="https://u:p@example.com/feed">"""
        assertTrue(EigenerFeed.candidatesFor("https://example.com", html).none { it.contains("@") })
        // A link to the page itself does not count twice
        val selbst = """<link rel="alternate" type="application/rss+xml" href="https://example.com/">"""
        assertTrue(EigenerFeed.candidatesFor("https://www.example.com/", selbst).none { it == "https://example.com/" })
    }

    @Test
    fun relativeUrlsAreResolved() {
        assertEquals("https://x.de/a/b.xml", EigenerFeed.resolvedUrl("https://x.de/a/seite", "b.xml"))
        assertEquals("https://x.de/b.xml", EigenerFeed.resolvedUrl("https://x.de/a/seite", "/b.xml"))
        assertEquals("https://y.de/c.xml", EigenerFeed.resolvedUrl("https://x.de/a", "//y.de/c.xml"))
        assertNull(EigenerFeed.resolvedUrl("https://x.de", "mailto:a@b.de"))
    }

    @Test
    fun pageAndBlockAreDetected() {
        assertTrue(EigenerFeed.isWebPage("<!DOCTYPE html><html>"))
        assertTrue(EigenerFeed.isWebPage("﻿  <HTML lang=de>"))
        assertFalse(EigenerFeed.isWebPage("<?xml version=\"1.0\"?><rss></rss>"))
        for (c in listOf(401, 403, 429)) assertTrue(EigenerFeed.isAccessDenied(c))
        for (c in listOf(200, 404, 500)) assertFalse(EigenerFeed.isAccessDenied(c))
    }

    private fun answerFor(code: Int, typ: String, text: String) = Interceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x")
            .body(text.toResponseBody(typ.toMediaType())).build()
    }

    private val FEED = """<?xml version="1.0"?><rss version="2.0"><channel><title>Mein Blog</title>
        <item><title>Eins</title><link>https://blog.example.com/1</link></item>
        <item><title>Zwei</title><link>https://blog.example.com/2</link></item></channel></rss>"""

    @Test
    fun discoveryFlowOffline() = runBlocking {
        val besucht = ArrayList<String>()
        val api = MarketApi(Interceptor { chain ->
            val url = chain.request().url.toString()
            besucht += url
            when (url) {
                "https://blog.example.com/" -> answerFor(200, "text/html", """<html><head><link rel="alternate" type="application/rss+xml" href="/abo.xml"></head></html>""").intercept(chain)
                "https://blog.example.com/abo.xml" -> answerFor(404, "text/html", "weg").intercept(chain)
                "https://blog.example.com/feed/" -> answerFor(200, "application/rss+xml", FEED).intercept(chain)
                else -> answerFor(404, "text/html", "weg").intercept(chain)
            }
        })
        val p = NewsRepository(api).checkFeed("https://blog.example.com/")
        assertTrue(p.feed)
        assertEquals("https://blog.example.com/feed/", p.adresse)
        assertEquals(2, p.anzahl)
        assertEquals("Mein Blog", p.titel)
        // First the input, then the link (404 does not stop), then the first fixed path
        assertEquals(listOf("https://blog.example.com/", "https://blog.example.com/abo.xml", "https://blog.example.com/feed/"), besucht)
    }

    @Test
    fun discoveryStopsOnBlock() = runBlocking {
        val besucht = ArrayList<String>()
        val api = MarketApi(Interceptor { chain ->
            val url = chain.request().url.toString()
            besucht += url
            if (url == "https://gesperrt.example.com/") answerFor(403, "text/html", "<html>Zugriff verweigert</html>").intercept(chain)
            else answerFor(200, "application/rss+xml", FEED).intercept(chain)
        })
        val p = NewsRepository(api).checkFeed("https://gesperrt.example.com/")
        assertFalse(p.feed)
        assertEquals(403, p.status)
        // Only the input is fetched, no candidate (the connection may repeat the same address itself)
        assertEquals(setOf("https://gesperrt.example.com/"), besucht.toSet())
    }

    @Test
    fun inputIsAlreadyTheFeed() = runBlocking {
        val api = MarketApi(Interceptor { chain -> answerFor(200, "application/xml", FEED).intercept(chain) })
        val p = NewsRepository(api).checkFeed("https://blog.example.com/rss")
        assertTrue(p.feed)
        assertNull(p.adresse)
    }

    // ---------------------------------------------------------------- Promo patterns

    private fun e(titel: String, herausgeber: String = "") = Rss.Eintrag(titel, "https://x.example/$titel", 0L, herausgeber = herausgeber, quelle = herausgeber)

    @Test
    fun promoPatternsMatchConsumerTopicsListsAndReturnGames() {
        assertEquals(PromoMuster.Gruppe.VERBRAUCHER, PromoMuster.matchFor("Social Security benefits: when to claim"))
        assertEquals(PromoMuster.Gruppe.VERBRAUCHER, PromoMuster.matchFor("Rentenanpassung 2027: So viel Rente gibt es"))
        assertEquals(PromoMuster.Gruppe.VERBRAUCHER, PromoMuster.matchFor("Kreditkarten-Vergleich: die besten Angebote"))
        assertEquals(PromoMuster.Gruppe.RENDITEVERSPRECHEN, PromoMuster.matchFor("If you had invested $1,000 in Nvidia ten years ago"))
        assertEquals(PromoMuster.Gruppe.LISTE, PromoMuster.matchFor("5 dividend stocks for your portfolio"))
        assertEquals(PromoMuster.Gruppe.LISTE, PromoMuster.matchFor("Billionaire fund manager buys this stock"))
        assertEquals(PromoMuster.Gruppe.KAUFDRUCK, PromoMuster.matchFor("This chip stock is a no-brainer"))
        assertTrue(Wichtig.isPromoNews(e("Roth IRA conversion: what to know", "Motley Fool")))
    }

    @Test
    fun promoPatternsKeepRealNews() {
        // These real items never count as promo
        for (t in listOf("Rentenmarkt: Anleihen geben nach", "Rentenfonds ziehen Milliarden an", "CEO retires after 20 years at Siemens",
            "UnitedHealth cuts Medicare Advantage outlook", "Visa and Mastercard reach settlement over credit card fees", "Nvidia invested $5 billion in Intel")) {
            assertNull(t, PromoMuster.matchFor(t))
        }
    }

    @Test
    fun leadingMediaCheckOnlyConsumerGroup() {
        assertNull(PromoMuster.matchFor("This chip stock is a no-brainer", "Bloomberg"))
        assertNull(PromoMuster.matchFor("5 stocks that rose after the Fed", "Reuters"))
        assertEquals(PromoMuster.Gruppe.VERBRAUCHER, PromoMuster.matchFor("Best savings accounts this week", "Reuters"))
        assertTrue(PromoMuster.isLeadingMedium("www.ft.com"))
        assertFalse(PromoMuster.isLeadingMedium("fool.com"))
        // The existing rules remain for leading media too: price target, sport
        assertEquals("Ratgeber", Wichtig.isExcludedTerm(e("Analyst hebt Kursziel auf 200 Dollar", "Reuters")))
        assertEquals("Unterhaltung", Wichtig.isExcludedTerm(e("Bayern München gewinnt gegen Borussia Dortmund", "Reuters")))
    }

    // ---------------------------------------------------------------- Freshness rule

    private val NY = ZoneId.of("America/New_York")
    private fun ms(z: ZonedDateTime) = z.toInstant().toEpochMilli()
    private fun ny(j: Int, m: Int, t: Int, h: Int, min: Int = 0) = ms(ZonedDateTime.of(j, m, t, h, min, 0, 0, NY))

    @Test
    fun freshnessRuleSixteenHours() {
        val kurs = ny(2026, 12, 9, 16, 0) // Wednesday, close
        assertTrue(BewegungenStand.currentOne(kurs, kurs + 15 * 3_600_000L))
        assertTrue(BewegungenStand.currentOne(kurs, kurs + BewegungenStand.AKTUELL_MS))
        assertFalse(BewegungenStand.currentOne(kurs, kurs + BewegungenStand.AKTUELL_MS + 60_000L))
        // Wednesday price on Friday: not any more, no carry-over either
        assertFalse(BewegungenStand.currentOne(kurs, ny(2026, 12, 11, 8, 30)))
        // No price or price from the future
        assertFalse(BewegungenStand.currentOne(0L, kurs))
        assertFalse(BewegungenStand.currentOne(kurs + 10 * 60_000L, kurs))
        assertTrue(BewegungenStand.currentOne(kurs + 2 * 60_000L, kurs))
    }

    @Test
    fun freshnessRuleWeekendCarryover() {
        val freitag = ny(2026, 12, 11, 16, 0)
        assertTrue(BewegungenStand.currentOne(freitag, ny(2026, 12, 12, 12, 0)))
        assertTrue(BewegungenStand.currentOne(freitag, ny(2026, 12, 13, 18, 0)))
        // Monday until 4 a.m. New York time, not after that
        assertTrue(BewegungenStand.currentOne(freitag, ny(2026, 12, 14, 3, 59)))
        assertFalse(BewegungenStand.currentOne(freitag, ny(2026, 12, 14, 4, 0)))
        // Thursday price on Sunday does not apply
        assertFalse(BewegungenStand.currentOne(ny(2026, 12, 10, 16, 0), ny(2026, 12, 13, 12, 0)))
    }

    @Test
    fun freshnessRuleKeepsOuterFrameOnHolidayMonday() {
        // aktuell only says whether the move is the one of now; the lists keep using frisch (five days) so they are not empty on holidays
        val freitag = ny(2026, 1, 16, 16, 0)
        val montagFeiertag = ny(2026, 1, 19, 10, 0)
        assertFalse(BewegungenStand.currentOne(freitag, montagFeiertag))
        assertTrue(montagFeiertag - freitag <= BewegungenStand.MAX_ALTER_MS)
    }

    // ---------------------------------------------------------------- Interpretation of the moves

    @Test
    fun sigmaNeedsEnoughDataAndVolatility() {
        // 40 days with alternating +1 % and -1 %: standard deviation 1 %
        val davor = List(40) { if (it % 2 == 0) 0.01 else -0.01 }
        assertEquals(3.0, BewegungsDeutung.sigma(3.0, davor)!!, 1e-9)
        assertEquals(3.0, BewegungsDeutung.sigma(-3.0, davor)!!, 1e-9)
        assertNull(BewegungsDeutung.sigma(3.0, davor.take(19)))
        assertEquals(2.0, BewegungsDeutung.sigma(2.0, davor.take(20))!!, 1e-9)
        assertNull(BewegungsDeutung.sigma(3.0, List(40) { 0.0 }))
        assertNull(BewegungsDeutung.sigma(Double.NaN, davor))
    }

    @Test
    fun sigmaUsesOnlyLastSixtyDays() {
        val alt = List(100) { if (it % 2 == 0) 0.10 else -0.10 }
        val neu = List(60) { if (it % 2 == 0) 0.01 else -0.01 }
        assertEquals(5.0, BewegungsDeutung.sigma(5.0, alt + neu)!!, 1e-9)
    }

    @Test
    fun changesFromCloses() {
        val v = BewegungsDeutung.percentChanges(listOf(100.0, 110.0, 0.0, 121.0, 133.1))
        assertEquals(2, v.size)
        assertEquals(0.1, v[0], 1e-9)
        assertEquals(0.1, v[1], 1e-9)
    }

    @Test
    fun kindOfTheNews() {
        assertEquals(BewegungsDeutung.Art.ANALYST, BewegungsDeutung.kindFor("Morgan Stanley downgrades Tesla to Underweight"))
        assertEquals(BewegungsDeutung.Art.ANALYST, BewegungsDeutung.kindFor("Analyst hebt Kursziel für SAP"))
        assertEquals(BewegungsDeutung.Art.AUSBLICK, BewegungsDeutung.kindFor("Nike raises full-year outlook"))
        assertEquals(BewegungsDeutung.Art.ZAHLEN, BewegungsDeutung.kindFor("Apple beats quarterly earnings estimates"))
        assertEquals(BewegungsDeutung.Art.UEBERNAHME, BewegungsDeutung.kindFor("Chevron agrees to acquire Hess"))
        assertEquals(BewegungsDeutung.Art.REGULIERUNG, BewegungsDeutung.kindFor("EU opens antitrust probe into Microsoft"))
        assertEquals(BewegungsDeutung.Art.KAPITAL, BewegungsDeutung.kindFor("Intel announces share buyback"))
        assertEquals(BewegungsDeutung.Art.PRODUKT, BewegungsDeutung.kindFor("Samsung unveils new foldable phone"))
        assertEquals(BewegungsDeutung.Art.AUFTRAG, BewegungsDeutung.kindFor("Rheinmetall erhält Auftrag der Bundeswehr"))
        assertNull(BewegungsDeutung.kindFor("Wetter bleibt mild"))
        assertEquals(BewegungsDeutung.Art.ZAHLEN, BewegungsDeutung.kindFrom("ZAHLEN"))
        assertNull(BewegungsDeutung.kindFrom("gibtsnicht"))
        assertNull(BewegungsDeutung.kindFrom(null))
    }

    @Test
    fun reviewMoveWithSigmaAndKind() {
        val pos = listOf(
            Tagesrueckblick.Position("AAPL", "Apple", 10_000.0, 500.0, listOf("Apple"), kursZeit = 1L),
            Tagesrueckblick.Position("X", "Alt AG", 5_000.0, 400.0, listOf("Alt"), kursZeit = 1L),
        )
        val jetzt = 1_000_000_000_000L
        val r = Tagesrueckblick.buildOverview(
            tag = 20_000L, jetzt = jetzt, markt = emptyList(), positionen = pos, nachrichten = emptyList(),
            sigmen = mapOf("AAPL" to 3.4),
        )
        assertEquals(3.4, r.bewegungen.first { it.symbol == "AAPL" }.sigma!!, 1e-9)
        assertNull(r.bewegungen.first { it.symbol == "X" }.sigma)
        // Provisionally only a current price counts: kursZeit 1 is ancient, both drop out
        val v = Tagesrueckblick.buildOverview(
            tag = 20_000L, jetzt = jetzt, markt = emptyList(), positionen = pos, nachrichten = emptyList(), vorlaeufig = true,
        )
        assertTrue(v.bewegungen.isEmpty())
        // With a fresh price the move stays
        val frisch = pos.map { it.copy(kursZeit = jetzt - 3_600_000L) }
        assertEquals(2, Tagesrueckblick.buildOverview(20_000L, jetzt, emptyList(), frisch, emptyList(), vorlaeufig = true).bewegungen.size)
    }

    // ---------------------------------------------------------------- Prediction markets per security

    @Test
    fun predictionStockMatchedByNameAndTicker() {
        assertTrue(PrognoseWert.fitsTo("Will Nvidia be the largest company by December?", "NVDA", "NVIDIA Corporation"))
        assertTrue(PrognoseWert.fitsTo("NVDA above \$200 on Friday?", "NVDA", "NVIDIA Corporation"))
        assertTrue(PrognoseWert.fitsTo("Will \$NVDA beat earnings?", "NVDA", "NVIDIA Corporation"))
        assertFalse(PrognoseWert.fitsTo("Will Intel close above 30?", "NVDA", "NVIDIA Corporation"))
        // Whole word: Apple, not Pineapple
        assertTrue(PrognoseWert.fitsTo("Apple announces new iPhone?", "AAPL", "Apple Inc."))
        assertFalse(PrognoseWert.fitsTo("Pineapple prices rise?", "AAPL", "Apple Inc."))
        // A short ticker alone is not enough, neither is an everyday name alone
        assertFalse(PrognoseWert.fitsTo("Will it rain on Monday ON?", "ON", "ON Semiconductor"))
        assertFalse(PrognoseWert.fitsTo("Target date for the deal?", "TGT", "Target Corporation"))
        assertTrue(PrognoseWert.fitsTo("Will \$TGT report higher sales?", "TGT", "Target Corporation"))
        assertEquals("SAP", PrognoseWert.tickerOf("SAP.DE"))
        assertEquals(listOf("nvidia", "NVDA"), PrognoseWert.searchTerms("NVDA", "NVIDIA Corporation"))
    }

    private fun eventOf(id: String, titel: String, volumen: Double, chance: Double = 0.4, quelle: Prognose.Quelle = Prognose.Quelle.POLYMARKET): Prognose.Ereignis {
        val m = Prognose.Markt(quelle, id, titel, titel, listOf(Prognose.Seite("Yes", chance, chance, chance), Prognose.Seite("No", 1 - chance, 1 - chance, 1 - chance)), null, volumen, 0L, true)
        return Prognose.Ereignis(quelle, id, titel, "", "", "", "", volumen, 0.0, 0L, listOf(m), "")
    }

    @Test
    fun predictionStockPicksOnlyMatchingImportantMarkets() {
        val alle = listOf(
            eventOf("1", "Will Nvidia hit \$5T market cap in 2026?", 900_000.0),
            eventOf("2", "Nvidia earnings: beat or miss?", 120_000.0),
            eventOf("3", "Nvidia vs Intel in sports?", 10_000.0),
            eventOf("4", "Will Intel close higher?", 800_000.0),
            eventOf("5", "Will Nvidia be decided?", 700_000.0, chance = 0.99),
            eventOf("6", "Nvidia on Kalshi", 900_000.0, quelle = Prognose.Quelle.KALSHI),
        )
        val w = PrognoseWert.pickFrom(alle, "NVDA", "NVIDIA Corporation", System.currentTimeMillis())
        assertEquals(listOf("1", "2"), w.map { it.id })
    }

    // ---------------------------------------------------------------- Morning report and week preview

    private fun timeOf(t: LocalDate, h: Int, m: Int = 0) = ZonedDateTime.of(t, java.time.LocalTime.of(h, m), ZoneId.of("Europe/Berlin"))

    @Test
    fun morningReportDueOnlyOnWorkdaysOnce() {
        val mi = LocalDate.of(2026, 12, 9)
        val keine = MorgenBericht.zuletzt("")
        assertTrue(MorgenBericht.isMorningReportDue(timeOf(mi, 8), keine))
        assertTrue(MorgenBericht.isMorningReportDue(timeOf(mi, 11, 59), keine))
        assertFalse(MorgenBericht.isMorningReportDue(timeOf(mi, 7, 59), keine))
        assertFalse(MorgenBericht.isMorningReportDue(timeOf(mi, 12), keine))
        assertFalse(MorgenBericht.isMorningReportDue(timeOf(LocalDate.of(2026, 12, 12), 9), keine))
        assertFalse(MorgenBericht.isMorningReportDue(timeOf(LocalDate.of(2026, 12, 13), 9), keine))
        val gemeldet = MorgenBericht.zuletzt(MorgenBericht.Zuletzt(mi.toEpochDay(), 0L).text())
        assertFalse(MorgenBericht.isMorningReportDue(timeOf(mi, 9), gemeldet))
        assertTrue(MorgenBericht.isMorningReportDue(timeOf(mi.plusDays(1), 9), gemeldet))
    }

    @Test
    fun weeklyPreviewMondaysOncePerWeek() {
        val mo = LocalDate.of(2026, 12, 14)
        val keine = MorgenBericht.zuletzt("kaputt;;=")
        assertTrue(MorgenBericht.isWeeklyReportDue(timeOf(mo, 8), keine))
        assertFalse(MorgenBericht.isWeeklyReportDue(timeOf(mo, 18), keine))
        assertFalse(MorgenBericht.isWeeklyReportDue(timeOf(mo.plusDays(1), 9), keine))
        assertFalse(MorgenBericht.isWeeklyReportDue(timeOf(mo, 9), MorgenBericht.Zuletzt(0L, mo.toEpochDay())))
        assertEquals(5, MorgenBericht.weekdaysFrom(mo).size)
        assertEquals(mo.plusDays(4), MorgenBericht.weekdaysFrom(mo).last())
    }

    @Test
    fun reportRowsOnlyWithContent() {
        val tr = { k: String, w: List<String> -> Nachrichten0812Texte.text(true, k, *w.toTypedArray()) }
        assertTrue(MorgenBericht.morningLines(emptyList(), emptyList(), { "x" }, tr).isEmpty())
        val z = MorgenBericht.morningLines(
            listOf(MorgenBericht.Futures("S&P 500", 0.4), MorgenBericht.Futures("Nasdaq 100", -0.2)),
            listOf(AbendBericht.Termin.Makro(TradeCalendar.MakroArt.FED), AbendBericht.Termin.Zahlen("AAPL", "Apple")),
            { "p" + it }, tr,
        )
        assertEquals("Futures: S&P 500 p0.4, Nasdaq 100 p-0.2", z[0])
        assertEquals("Heute: Fed-Zinsentscheid, Zahlen von Apple", z[1])
        val tage = listOf(LocalDate.of(2026, 12, 14) to emptyList<AbendBericht.Termin>(), LocalDate.of(2026, 12, 15) to listOf<AbendBericht.Termin>(AbendBericht.Termin.Makro(TradeCalendar.MakroArt.CPI)))
        val w = MorgenBericht.weekLines(tage, { it.dayOfWeek.name.take(2) }, tr)
        assertEquals(listOf("TU: US-Inflation"), w)
    }

    // ---------------------------------------------------------------- Bot check, ad block, stages

    @Test
    fun botCheckIsOnlyDetected() {
        assertTrue(Lesemodus.isBotCheck(listOf(Lesemodus.BOT_MARKER)))
        assertFalse(Lesemodus.isBotCheck(listOf("Ein ganz normaler Absatz.")))
        assertFalse(Lesemodus.isBotCheck(emptyList()))
        assertTrue(Lesemodus.isBotPage("Just a moment...", "Checking your browser before accessing"))
        assertTrue(Lesemodus.isBotPage("Access Denied", "x"))
        // A long article with one of these words in the title does not count
        assertFalse(Lesemodus.isBotPage("Security check at airports", "a".repeat(5000)))
        assertFalse(Lesemodus.isBotPage("Fed hebt Zinsen", "kurz"))
    }

    @Test
    fun adBlockerBlocksOnlyAdHostsAndSubpages() {
        assertTrue(LeserWerbeSperre.isBlocked("doubleclick.net"))
        assertTrue(LeserWerbeSperre.isBlocked("securepubads.g.doubleclick.net"))
        assertTrue(LeserWerbeSperre.isBlocked("CDN.Taboola.com."))
        assertFalse(LeserWerbeSperre.isBlocked("www.reuters.com"))
        assertFalse(LeserWerbeSperre.isBlocked("notdoubleclick.net"))
        assertFalse(LeserWerbeSperre.isBlocked(null))
        LeserWerbeSperre.aktiv = false
        try { assertFalse(LeserWerbeSperre.blocksRequest("doubleclick.net")) } finally { LeserWerbeSperre.aktiv = true }
        assertTrue(LeserWerbeSperre.blocksRequest("doubleclick.net"))
    }

    @Test
    fun ratingViewOrdersByRank() {
        val q = Rss.builtInSources(false)
        val g = QuellenStufe.isGrouped(q)
        assertTrue(g.isNotEmpty())
        assertEquals(g.map { it.first }, g.map { it.first }.sortedBy { it.ordinal })
        assertEquals(q.size, g.sumOf { it.second.size })
        assertEquals(QuellenStufe.Stufe.AMTLICH, QuellenStufe.von(q.first { it.anbieter == Rss.Anbieter.NOTENBANKEN }))
        assertEquals(QuellenStufe.Stufe.ANALYSEN, QuellenStufe.von(q.first { it.schluessel == "blog-damodaran" }))
    }

    // ---------------------------------------------------------------- Topics and texts

    @Test
    fun banksTopic() {
        assertTrue(NewsThemen.Thema.BANKEN in NewsThemen.topicsOf("US banks face higher capital requirements"))
        assertTrue(NewsThemen.Thema.BANKEN in NewsThemen.topicsOf("Banken warnen vor Kreditausfällen, Bankenaufsicht prüft Eigenkapitalquote"))
        assertFalse(NewsThemen.Thema.BANKEN in NewsThemen.topicsOf("World Bank cuts growth forecast"))
        assertFalse(NewsThemen.Thema.BANKEN in NewsThemen.topicsOf("Central banks hold rates"))
    }

    @Test
    fun bothLanguagesHaveSameKeysAndPlaceholders() {
        assertEquals(Nachrichten0812Texte.keyOf(true), Nachrichten0812Texte.keyOf(false))
        for (k in Nachrichten0812Texte.keyOf(true)) {
            val de = Nachrichten0812Texte.text(true, k, "@1@", "@2@")
            val en = Nachrichten0812Texte.text(false, k, "@1@", "@2@")
            assertTrue(k, de.isNotBlank() && en.isNotBlank())
            assertFalse(k, de.contains("{0}") || en.contains("{0}") || de.contains("{1}") || en.contains("{1}"))
            // Same placeholders in both languages
            assertEquals(k, de.contains("@1@"), en.contains("@1@"))
            assertEquals(k, de.contains("@2@"), en.contains("@2@"))
        }
        for (a in BewegungsDeutung.Art.values()) assertTrue(Nachrichten0812Texte.text(true, "bew.art." + a.name.lowercase()).isNotBlank())
        for (s in QuellenStufe.Stufe.values()) assertTrue(Nachrichten0812Texte.text(false, "stufe." + s.name.lowercase()).isNotBlank())
        assertNotNull(Nachrichten0812Texte.text(true, "bot.meldung"))
    }
}
