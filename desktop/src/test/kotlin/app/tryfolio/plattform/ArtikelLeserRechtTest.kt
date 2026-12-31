package app.tryfolio.plattform

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Offline check for the desktop ArticleReader: only allow-list hosts and Wikipedia may be read out directly.
class ArtikelLeserRechtTest {

    @Test
    fun onlyAllowlistAndWikipediaAllowedOnDesktop() {
        assertTrue(Artikel.allowed("https://www.ecb.europa.eu/press/pr/date/2026/html/x.en.html"))
        assertTrue(Artikel.allowed("https://www.federalreserve.gov/newsevents/pressreleases/x.htm"))
        assertTrue(Artikel.allowed("https://de.wikipedia.org/wiki/Aktie", wikipedia = true))

        for (url in listOf(
            "https://www.spiegel.de/wirtschaft/a-1.html",
            "https://www.faz.net/aktuell/finanzen/a-1.html",
            "https://www.handelsblatt.com/finanzen/a-1.html",
            "https://www.theguardian.com/business/2026/nov/29/a",
            "https://www.derstandard.at/story/123",
            "https://news.google.com/rss/articles/CBMiTest",
        )) {
            assertFalse("gesperrt am Desktop: $url", Artikel.allowed(url))
            assertNull("kein Direktabruf am Desktop: $url", Artikel.readFrom(url, wikipedia = false))
        }
    }
}
