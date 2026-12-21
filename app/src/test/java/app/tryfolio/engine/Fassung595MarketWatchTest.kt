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
    fun marketWatchOhneLesemodus() {
        assertTrue(Rss.ohneLesemodus(link))
        assertTrue(Rss.ohneLesemodus("https://news.google.com/rss/articles/abc", "MarketWatch"))
        assertFalse(Lesemodus.automatisch(link))
        assertFalse(Lesemodus.automatisch("https://news.google.com/rss/articles/abc", "MarketWatch"))
        // Since 0.84 the app reads only pages of the allowlist on its own
        assertFalse(Lesemodus.automatisch("https://www.example.com/artikel"))
        assertTrue(Lesemodus.automatisch("https://www.ecb.europa.eu/press/pr/date/2026/html/x.en.html"))
    }

    @Test
    fun textErstNachDemLadenAufTipp() {
        // While the page is loading: no button and no automatic reading
        assertEquals(Lesemodus.Knopf.KEINER, Lesemodus.knopf(webAnsicht = true, adresse = true, original = true, geladen = false,
            text = false, automatisch = Lesemodus.automatisch(link), laedt = false, liest = false, gelesen = false))
        // After loading: „Nur Text anzeigen“ (show text only), the tap reads from the loaded page
        assertEquals(Lesemodus.Knopf.NUR_TEXT, Lesemodus.knopf(webAnsicht = true, adresse = true, original = true, geladen = true,
            text = false, automatisch = Lesemodus.automatisch(link), laedt = false, liest = false, gelesen = false))
        assertTrue(Lesemodus.ausSeiteLesen(text = false, geladen = true))
    }
}
