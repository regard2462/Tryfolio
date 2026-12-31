package app.tryfolio.engine

import app.tryfolio.market.Rss
import org.junit.Assert.*
import org.junit.Test

// Button of the reader mode in the news view (5.95): which state shows which button; which address is an
// interstitial page of Google.
class Fassung595LesemodusTest {

    @Test
    fun noButtonWithoutWebView() {
        assertEquals(Lesemodus.Knopf.KEINER,
            Lesemodus.readerButtonState(webAnsicht = false, adresse = true, original = true, geladen = true, text = false, automatisch = true, laedt = true, liest = false, gelesen = false))
    }

    @Test
    fun noButtonWithoutUrl() {
        assertEquals(Lesemodus.Knopf.KEINER,
            Lesemodus.readerButtonState(webAnsicht = true, adresse = false, original = true, geladen = true, text = true, automatisch = true, laedt = false, liest = false, gelesen = false))
    }

    @Test
    fun noButtonWhileOriginalLoadsWithoutReaderMode() {
        // lacksReaderMode: neither read automatically nor loading true
        assertEquals(Lesemodus.Knopf.KEINER,
            Lesemodus.readerButtonState(webAnsicht = true, adresse = true, original = true, geladen = false, text = false, automatisch = false, laedt = false, liest = false, gelesen = false))
    }

    @Test
    fun textOnlyAfterLoadingWithoutReaderMode() {
        assertEquals(Lesemodus.Knopf.NUR_TEXT,
            Lesemodus.readerButtonState(webAnsicht = true, adresse = true, original = true, geladen = true, text = false, automatisch = false, laedt = false, liest = false, gelesen = false))
    }

    @Test
    fun automaticReadingLoadsBeforeLoadEnds() {
        assertEquals(Lesemodus.Knopf.LAEDT,
            Lesemodus.readerButtonState(webAnsicht = true, adresse = true, original = true, geladen = false, text = false, automatisch = true, laedt = true, liest = false, gelesen = false))
    }

    @Test
    fun textOnlyForTextBeforeLoadEnds() {
        assertEquals(Lesemodus.Knopf.NUR_TEXT,
            Lesemodus.readerButtonState(webAnsicht = true, adresse = true, original = true, geladen = false, text = true, automatisch = true, laedt = true, liest = false, gelesen = false))
    }

    @Test
    fun extractionOnTapLoads() {
        assertEquals(Lesemodus.Knopf.LAEDT,
            Lesemodus.readerButtonState(webAnsicht = true, adresse = true, original = true, geladen = true, text = false, automatisch = false, laedt = false, liest = true, gelesen = false))
    }

    @Test
    fun originalViewAfterEmptyExtraction() {
        assertEquals(Lesemodus.Knopf.ORIGINAL,
            Lesemodus.readerButtonState(webAnsicht = true, adresse = true, original = false, geladen = true, text = false, automatisch = true, laedt = false, liest = false, gelesen = true))
    }

    @Test
    fun noButtonInTextViewDuringAutoLoad() {
        assertEquals(Lesemodus.Knopf.KEINER,
            Lesemodus.readerButtonState(webAnsicht = true, adresse = true, original = false, geladen = false, text = false, automatisch = true, laedt = true, liest = false, gelesen = false))
    }

    @Test
    fun readFromPageOnlyWithoutTextAndLoaded() {
        assertTrue(Lesemodus.shouldReadFromPage(text = false, geladen = true))
        assertFalse(Lesemodus.shouldReadFromPage(text = true, geladen = true))
        assertFalse(Lesemodus.shouldReadFromPage(text = false, geladen = false))
        assertFalse(Lesemodus.shouldReadFromPage(text = true, geladen = false))
    }

    @Test
    fun handelsblattWithoutReaderMode() {
        // Rss.lacksReaderMode: never read automatically, only on tap from the loaded page
        assertTrue(Rss.lacksReaderMode("https://www.handelsblatt.com/x.html", ""))
        val automatisch = !Rss.lacksReaderMode("https://www.handelsblatt.com/x.html", "")
        assertFalse(automatisch)
        assertEquals(Lesemodus.Knopf.KEINER,
            Lesemodus.readerButtonState(webAnsicht = true, adresse = true, original = true, geladen = false, text = false, automatisch = automatisch, laedt = false, liest = false, gelesen = false))
        assertEquals(Lesemodus.Knopf.NUR_TEXT,
            Lesemodus.readerButtonState(webAnsicht = true, adresse = true, original = true, geladen = true, text = false, automatisch = automatisch, laedt = false, liest = false, gelesen = false))
    }

    @Test
    fun googleInterstitialDetected() {
        assertTrue(Lesemodus.isInterstitial("https://news.google.com/rss/articles/CBMi0KGKh?oc=5"))
        assertTrue(Lesemodus.isInterstitial("https://consent.google.com/?continue=https%3A%2F%2Fwww.zeit.de"))
        // Upper/lower case and port do not change the host
        assertTrue(Lesemodus.isInterstitial("https://NEWS.GOOGLE.COM:443/x"))
    }

    @Test
    fun notAGoogleInterstitial() {
        assertFalse(Lesemodus.isInterstitial("https://www.handelsblatt.com/politik/x.html"))
        assertFalse(Lesemodus.isInterstitial("https://google.com/search?q=Zeitung"))
        assertFalse(Lesemodus.isInterstitial("https://news.google.com.example.org/artikel"))
        assertFalse(Lesemodus.isInterstitial(null))
        assertFalse(Lesemodus.isInterstitial(""))
        // Without scheme there is no host
        assertFalse(Lesemodus.isInterstitial("news.google.com/rss/articles/CBMi?oc=5"))
    }
}
