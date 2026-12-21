package app.tryfolio.engine

import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// MarketWatch (5.95): no automatic extraction. The page loads as original, text only after loading on tap.
class Fassung595MarketWatchTest {
    private val link = "https://www.marketwatch.com/story/beispiel-123"

    @Test
    fun marketWatchWithoutReaderMode() {
        assertTrue(Rss.lacksReaderMode(link))
        assertTrue(Rss.lacksReaderMode("https://news.google.com/rss/articles/abc", "MarketWatch"))
        assertFalse(Lesemodus.autoReaderMode(link))
        assertFalse(Lesemodus.autoReaderMode("https://news.google.com/rss/articles/abc", "MarketWatch"))
        // Since 0.84 the app reads only pages of the allowlist on its own
        assertFalse(Lesemodus.autoReaderMode("https://www.example.com/artikel"))
        assertTrue(Lesemodus.autoReaderMode("https://www.ecb.europa.eu/press/pr/date/2026/html/x.en.html"))
    }

    @Test
    fun textOnlyOnTapAfterLoading() {
        // While the page is loading: no button and no automatic reading
        assertEquals(Lesemodus.Knopf.KEINER, Lesemodus.readerButtonState(webAnsicht = true, adresse = true, original = true, geladen = false,
            text = false, automatisch = Lesemodus.autoReaderMode(link), laedt = false, liest = false, gelesen = false))
        // After loading: „Nur Text anzeigen“ (show text only), the tap reads from the loaded page
        assertEquals(Lesemodus.Knopf.NUR_TEXT, Lesemodus.readerButtonState(webAnsicht = true, adresse = true, original = true, geladen = true,
            text = false, automatisch = Lesemodus.autoReaderMode(link), laedt = false, liest = false, gelesen = false))
        assertTrue(Lesemodus.shouldReadFromPage(text = false, geladen = true))
    }
}
