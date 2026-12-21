package app.tryfolio.desktop

import app.tryfolio.plattform.WebBaustein
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// MarketWatch on the computer: without an open window the app reads nothing; the text comes only from the article window.
class WebBausteinTest {
    @Test
    fun ohneFensterKeinText() {
        assertFalse(WebBaustein.artikelGeladen)
        assertNull(runBlocking { WebBaustein.artikelText() })
    }

    @Test
    fun marketWatchImFenster() {
        assertTrue(WebBaustein.noetig("https://www.marketwatch.com/story/beispiel-123"))
        assertFalse(WebBaustein.noetig("https://www.example.com/artikel"))
    }
}
