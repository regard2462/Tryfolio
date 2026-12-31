package app.tryfolio.engine

import app.tryfolio.engine.NachrichtArt.Art
import app.tryfolio.market.Rss
import app.tryfolio.market.Wichtig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class Fassung077NachrichtenListeTest {
    private val heute = LocalDate.of(2026, 11, 11)
    private val jetzt = heute.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun beforeThat(tage: Int) = jetzt - tage * 86_400_000L

    @Test
    fun archiveUrlsCoverThirtyDaysInFourSegments() {
        val a = NachrichtenListe.archiveUrls(Art.ANALYST, false, heute)
        assertEquals(4, a.size)
        assertTrue(a[0].contains("when%3A7d"))
        assertTrue(a[1].contains("after%3A2026-10-28") && a[1].contains("before%3A2026-11-04"))
        assertTrue(a[3].contains("after%3A2026-10-12") && a[3].contains("before%3A2026-10-20"))
        assertTrue(a.all { it.startsWith("https://news.google.com/rss/search?q=") && it.contains("ceid=US:en") })
        assertTrue(NachrichtenListe.archiveUrls(Art.ANALYST, true, heute).all { it.contains("ceid=DE:de") })
    }

    @Test
    fun kindsWithoutReloadHaveNoUrls() {
        assertTrue(NachrichtenListe.archiveUrls(Art.SEKTOR, true, heute).isEmpty())
        assertEquals(setOf(Art.ZAHLEN, Art.ANALYST, Art.UEBERNAHME, Art.KAPITAL), NachrichtenListe.ARCHIV_ARTEN)
        for (art in NachrichtenListe.ARCHIV_ARTEN) for (d in listOf(true, false)) assertEquals(4, NachrichtenListe.archiveUrls(art, d, heute).size)
    }

    @Test
    fun archiveEntriesKeepOnlyKindAndThirtyDays() {
        val m = listOf(
            LaenderZusatz.Meldung("Morgan Stanley upgrades Nvidia to overweight", "https://a/1", beforeThat(3), "Reuters"),
            LaenderZusatz.Meldung("Morgan Stanley upgrades Nvidia to overweight", "https://a/1", beforeThat(3), "Reuters"),
            LaenderZusatz.Meldung("Analyst hebt Kursziel für SAP", "https://a/2", beforeThat(20), "Handelsblatt"),
            LaenderZusatz.Meldung("Firma kauft Konkurrenten, Übernahme perfekt", "https://a/3", beforeThat(5), "dpa"),
            LaenderZusatz.Meldung("Upgrades Tesla stock after rally", "https://a/4", beforeThat(45), "CNBC"),
            LaenderZusatz.Meldung("Downgrade for Intel", "https://a/5", 0L, "CNBC"),
        )
        val e = NachrichtenListe.archiveEntries(m, Art.ANALYST, jetzt)
        assertEquals(listOf("https://a/1", "https://a/2"), e.map { it.link })
        assertEquals("Reuters", e[0].herausgeber)
        assertEquals(listOf("https://a/3"), NachrichtenListe.archiveEntries(m, Art.UEBERNAHME, jetzt).map { it.link })
    }

    @Test
    fun portfolioListNamesHoldingsAndMixesInPerAsset() {
        fun r(t: String, l: String, z: Long) = Rss.Eintrag(titel = t, link = l, zeit = z)
        val begriffe = Wichtig.portfolioSearchTerms(listOf("Apple Inc."), listOf("AAPL"))
        val alle = listOf(
            r("Apple unveils new chip", "https://x/1", beforeThat(1)),
            r("Oil prices fall again", "https://x/2", beforeThat(1)),
        )
        val jeWert = listOf(r("Apple supplier raises output", "https://x/3", beforeThat(0)), r("Apple unveils new chip", "https://x/1", beforeThat(1)))
        val l = NachrichtenListe.portfolioNewsList(alle, jeWert, begriffe, jetzt)
        assertEquals(listOf("https://x/3", "https://x/1"), l.map { it.link })
        assertTrue(NachrichtenListe.affectsPortfolio("Apple unveils new chip", begriffe))
        assertFalse(NachrichtenListe.affectsPortfolio("Oil prices fall again", begriffe))
        assertTrue(NachrichtenListe.portfolioNewsList(alle, emptyList(), emptyList(), jetzt).isEmpty())
    }

    @Test
    fun portfolioTabSitsNextToTopStories() {
        assertEquals(Rss.Anbieter.WICHTIG.ordinal + 1, Rss.Anbieter.DEPOT.ordinal)
    }
}
