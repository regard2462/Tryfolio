package app.tryfolio.engine

import app.tryfolio.ui.sourcesText
import org.junit.Assert.*
import org.junit.Test

class Fassung068LinksTest {
    // The app shows normal web pages itself
    @Test
    fun webPagesInApp() {
        assertTrue(AppLinkRegel.opensInApp("https://www.nasdaq.com/market-activity/dividends"))
        assertTrue(AppLinkRegel.opensInApp("https://www.destatis.de/DE/Presse/x.html?a=1"))
    }

    // Not a web link or file: external
    @Test
    fun noWebOrFile() {
        assertFalse(AppLinkRegel.opensInApp("tel:0123"))
        assertFalse(AppLinkRegel.opensInApp("https://example.org/bericht.PDF?x=1"))
        assertFalse(AppLinkRegel.opensInApp("https://github.com/a/b/releases/download/v1/x.apk"))
    }

    // Excluded calculators open externally
    @Test
    fun excludedHosts() {
        assertFalse(AppLinkRegel.opensInApp("https://github.com/a/b"))
        assertFalse(AppLinkRegel.opensInApp("https://buymeacoffee.com/x"))
        assertFalse(AppLinkRegel.opensInApp("https://x.com/search?q=a"))
    }

    // Sign-in and keys open externally
    @Test
    fun loginExternal() {
        assertFalse(AppLinkRegel.opensInApp("https://bsky.app/settings/app-passwords"))
        assertFalse(AppLinkRegel.opensInApp("https://finnhub.io/register"))
    }

    // One word before the colon becomes the label
    @Test
    fun sourceTextLabel() {
        assertEquals("Quelle  Nasdaq", sourcesText("Quelle: Nasdaq"))
        assertEquals("Sources  SEC, BaFin", sourcesText("Sources: SEC, BaFin"))
    }

    // Several words or no colon stay
    @Test
    fun sourceTextUnchanged() {
        assertEquals("Optionskette von Yahoo: Stand", sourcesText("Optionskette von Yahoo: Stand"))
        assertEquals("Kurz", sourcesText("Kurz"))
    }
}
