package app.tryfolio.plattform

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Offline-Pruefung fuer den Desktop-ArtikelLeser: nur Positivlisten-Hosts und Wikipedia duerfen direkt ausgelesen werden.
class ArtikelLeserRechtTest {

    @Test
    fun nurPositivlisteUndWikipediaSindAmDesktopErlaubt() {
        assertTrue(Artikel.erlaubt("https://www.ecb.europa.eu/press/pr/date/2026/html/x.en.html"))
        assertTrue(Artikel.erlaubt("https://www.federalreserve.gov/newsevents/pressreleases/x.htm"))
        assertTrue(Artikel.erlaubt("https://de.wikipedia.org/wiki/Aktie", wikipedia = true))

        for (url in listOf(
            "https://www.spiegel.de/wirtschaft/a-1.html",
            "https://www.faz.net/aktuell/finanzen/a-1.html",
            "https://www.handelsblatt.com/finanzen/a-1.html",
            "https://www.theguardian.com/business/2026/nov/29/a",
            "https://www.derstandard.at/story/123",
            "https://news.google.com/rss/articles/CBMiTest",
        )) {
            assertFalse("gesperrt am Desktop: $url", Artikel.erlaubt(url))
            assertNull("kein Direktabruf am Desktop: $url", Artikel.lesen(url, wikipedia = false))
        }
    }
}
