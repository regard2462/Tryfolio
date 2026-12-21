package app.tryfolio.engine

import app.tryfolio.i18n.News084Texte
import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung084NewsFaltungTest {

    private fun entryFor(
        titel: String,
        link: String,
        zeit: Long,
        quelle: String = "Reuters",
        zusammenfassung: String = "",
    ) = Rss.Eintrag(
        titel = titel,
        link = link,
        zeit = zeit,
        quelle = quelle,
        herausgeber = quelle,
        zusammenfassung = zusammenfassung,
        quellen = setOf(quelle.lowercase()),
    )

    @Test
    fun tokensNormalizeUmlautsStopWordsAndPossessive() {
        val t1 = NewsFaltung084.titleTokens("Fed's Powell senkt Zinsen wegen schwacher Konjunktur in der EU")
        assertTrue("fed" in t1)
        assertTrue("powell" in t1)
        assertTrue("senkt" in t1)
        assertTrue("zinsen" in t1)
        assertTrue("eu" in t1)
        assertFalse("der" in t1)
        assertFalse("in" in t1)
        assertFalse("wegen" in t1)

        val t2 = NewsFaltung084.titleTokens("Zinserhöhung für US-Banken über 25 Basispunkte")
        assertTrue("zinserhoehung" in t2)
        assertTrue("us" in t2)
        assertTrue("banken" in t2)
        assertTrue("25" in t2)
        assertTrue("basispunkte" in t2)
        assertFalse("fuer" in t2)
        assertFalse("ueber" in t2)
    }

    @Test
    fun foldsSimilarHeadlinesWithin48Hours() {
        val t0 = 1_760_000_000_000L
        val a = entryFor(
            "ECB cuts interest rates by 25 basis points amid slowing inflation",
            "https://www.ecb.europa.eu/press/pr/1",
            t0,
            quelle = "ECB",
            zusammenfassung = "Official release.",
        )
        val b = entryFor(
            "ECB cuts interest rates by 25 basis points as inflation slows",
            "https://www.cnbc.com/2026/ecb-cuts",
            t0 - 2 * 3_600_000L,
            quelle = "CNBC",
        )
        val c = entryFor(
            "ECB cuts interest rates by 25 basis points",
            "https://feeds.bbci.co.uk/news/ecb-cuts",
            t0 - 5 * 3_600_000L,
            quelle = "BBC News",
        )
        val fremd = entryFor(
            "Apple unveils new chip generation for data centers",
            "https://www.cnbc.com/2026/apple-chip",
            t0 - 1 * 3_600_000L,
            quelle = "CNBC",
        )

        val ergebnis = NewsFaltung084.foldDuplicates(listOf(a, fremd, b, c))
        assertEquals(2, ergebnis.size)
        assertEquals(a.link, ergebnis[0].haupt.link)
        assertEquals(listOf(b.link, c.link), ergebnis[0].weitere.map { it.link })
        assertEquals(fremd.link, ergebnis[1].haupt.link)
        assertTrue(ergebnis[1].weitere.isEmpty())
    }

    @Test
    fun foldsGermanDuplicatesPreferringDirectLink() {
        val t0 = 1_760_000_000_000L
        val google = entryFor(
            "EZB senkt Leitzins um 25 Basispunkte wegen schwacher Konjunktur",
            "https://news.google.com/rss/articles/abc123",
            t0,
            quelle = "Google News",
        )
        val direkt = entryFor(
            "EZB senkt Leitzins um 25 Basispunkte",
            "https://www.tagesschau.de/wirtschaft/ezb-leitzins-100.html",
            t0 - 15 * 60_000L,
            quelle = "tagesschau.de",
        )

        val ergebnis = NewsFaltung084.foldDuplicates(listOf(google, direkt))
        assertEquals(1, ergebnis.size)
        assertEquals(direkt.link, ergebnis[0].haupt.link)
        assertEquals(listOf(google.link), ergebnis[0].weitere.map { it.link })
    }

    @Test
    fun respectsTimeWindowAndMinimumSharedWords() {
        val t0 = 1_760_000_000_000L
        val neu = entryFor(
            "Federal Reserve holds benchmark rate steady at September meeting",
            "https://www.federalreserve.gov/a",
            t0,
        )
        val zuAlt = entryFor(
            "Federal Reserve holds benchmark rate steady at September meeting",
            "https://www.cnbc.com/b",
            t0 - 49L * 3_600_000L,
        )
        assertFalse(NewsFaltung084.isSimilar(neu, zuAlt))
        assertEquals(2, NewsFaltung084.foldDuplicates(listOf(neu, zuAlt)).size)

        // only 2 common meaningful words: do not fold
        val kurzA = entryFor("Oil prices", "https://a.example/1", t0, quelle = "Reuters")
        val kurzB = entryFor("Oil prices", "https://b.example/2", t0, quelle = "CNBC")
        assertFalse(NewsFaltung084.isSimilar(kurzA, kurzB))
        assertEquals(2, NewsFaltung084.foldDuplicates(listOf(kurzA, kurzB)).size)
    }

    @Test
    fun doesNotFoldTemplateHeadlinesOfDifferentCompanies() {
        val t0 = 1_760_000_000_000L
        val bestBuy = entryFor(
            "Best Buy Q3 27 Earnings Conference Call At 8:00 AM ET",
            "https://www.nasdaq.com/articles/best-buy-q3",
            t0,
            quelle = "Nasdaq",
        )
        val autodeskGleicheQuelle = entryFor(
            "Autodesk Q3 27 Earnings Conference Call At 5:00 PM ET",
            "https://www.nasdaq.com/articles/autodesk-q3",
            t0 - 10 * 60_000L,
            quelle = "Nasdaq",
        )
        val autodeskAndereQuelle = autodeskGleicheQuelle.copy(
            link = "https://www.benzinga.com/autodesk-q3",
            quelle = "Benzinga",
            herausgeber = "Benzinga",
        )
        assertFalse(NewsFaltung084.isSimilar(bestBuy, autodeskGleicheQuelle))
        assertFalse(NewsFaltung084.isSimilar(bestBuy, autodeskAndereQuelle))
        assertEquals(2, NewsFaltung084.foldDuplicates(listOf(bestBuy, autodeskGleicheQuelle)).size)
        assertEquals(2, NewsFaltung084.foldDuplicates(listOf(bestBuy, autodeskAndereQuelle)).size)

        val workday = entryFor(
            "Workday Q3 27 Earnings Conference Call",
            "https://www.nasdaq.com/articles/workday-q3",
            t0,
            quelle = "Nasdaq",
        )
        val dell = entryFor(
            "Dell Technologies Q3 27 Earnings Conference Call",
            "https://www.benzinga.com/dell-q3",
            t0 - 5 * 60_000L,
            quelle = "Benzinga",
        )
        assertFalse(NewsFaltung084.isSimilar(workday, dell))
        assertEquals(2, NewsFaltung084.foldDuplicates(listOf(workday, dell)).size)

        val nvdaTarget = entryFor(
            "Nvidia Price Target Raised to $150 at Goldman Sachs",
            "https://www.cnbc.com/nvda-pt",
            t0,
            quelle = "CNBC",
        )
        val amdTarget = entryFor(
            "AMD Price Target Raised to $180 at Goldman Sachs",
            "https://www.reuters.com/amd-pt",
            t0,
            quelle = "Reuters",
        )
        assertFalse(NewsFaltung084.isSimilar(nvdaTarget, amdTarget))
    }

    @Test
    fun foldsAcrossSourcesNotWithinOne() {
        val t0 = 1_760_000_000_000L
        val nasdaq1 = entryFor(
            "Nvidia beats Q3 earnings estimates as data center revenue surges",
            "https://www.nasdaq.com/articles/nvda-1",
            t0,
            quelle = "Nasdaq",
        )
        val nasdaq2 = entryFor(
            "Nvidia beats Q3 earnings estimates on surging data center revenue",
            "https://www.nasdaq.com/articles/nvda-2",
            t0 - 15 * 60_000L,
            quelle = "nasdaq",
        )
        assertFalse(NewsFaltung084.isSimilar(nasdaq1, nasdaq2))
        assertEquals(2, NewsFaltung084.foldDuplicates(listOf(nasdaq1, nasdaq2)).size)

        val cnbc = entryFor(
            "Nvidia beats Q3 earnings estimates on surging data center revenue",
            "https://www.cnbc.com/2026/nvda-earnings",
            t0 - 20 * 60_000L,
            quelle = "CNBC",
        )
        assertTrue(NewsFaltung084.isSimilar(nasdaq1, cnbc))
        val gefaltet = NewsFaltung084.foldDuplicates(listOf(nasdaq1, cnbc))
        assertEquals(1, gefaltet.size)
        assertEquals(nasdaq1.link, gefaltet[0].haupt.link)
        assertEquals(listOf(cnbc.link), gefaltet[0].weitere.map { it.link })
    }

    @Test
    fun textsCompleteAndInStyle() {
        assertEquals(News084Texte.keyOf(true), News084Texte.keyOf(false))
        assertEquals("+1 weitere Quelle", News084Texte.moreSourcesText(true, 1, false))
        assertEquals("+3 weitere Quellen", News084Texte.moreSourcesText(true, 3, false))
        assertEquals("+1 more source", News084Texte.moreSourcesText(false, 1, false))
        assertEquals("+3 more sources", News084Texte.moreSourcesText(false, 3, false))
        assertTrue(News084Texte.moreSourcesText(true, 2, true).isNotBlank())
        assertTrue(News084Texte.moreSourcesText(false, 2, true).isNotBlank())

        for (de in listOf(true, false)) {
            for (k in News084Texte.keyOf(de)) {
                val txt = News084Texte.text(de, k, "2")
                assertFalse("Kein Gedankenstrich in $k", txt.contains('\u2014') || txt.contains('\u2013'))
                assertFalse("Kein Semikolon in $k", txt.contains(';'))
            }
        }
    }

    @Test
    fun newAuthorityFeedsAreValidAndOffByDefault() {
        val de = Rss.builtInSources(true)
        val en = Rss.builtInSources(false)
        assertEquals(de.size, de.map { it.schluessel }.toSet().size)
        assertEquals(de.size, de.map { it.adresse }.toSet().size)
        assertEquals(de.map { it.schluessel }, en.map { it.schluessel })

        val neu = de.filter { it.schluessel in Rss.BEHOERDEN_084 }
        assertEquals(Rss.BEHOERDEN_084.size, neu.size)
        for (q in neu) {
            assertEquals(q.schluessel, Rss.Anbieter.BEHOERDEN, q.anbieter)
            assertEquals(q.schluessel, "en", q.sprache)
            assertTrue(q.schluessel, q.adresse.startsWith("https://") && Rss.isValidWalletAddress(q.adresse))
            assertTrue(q.schluessel, q.schluessel in Rss.STANDARD_AUS)
        }

        val aus = Rss.disabledSources("")
        assertTrue(Rss.BEHOERDEN_084.all { it in aus })
        val secAn = Rss.toggleKind("", "sec-presse", true)
        assertFalse("sec-presse" in Rss.disabledSources(secAn))
        assertTrue("cftc-presse" in Rss.disabledSources(secAn))
    }
}
