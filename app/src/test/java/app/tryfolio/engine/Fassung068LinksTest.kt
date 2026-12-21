package app.tryfolio.engine

import app.tryfolio.ui.quellenText
import org.junit.Assert.*
import org.junit.Test

class Fassung068LinksTest {
    // The app shows normal web pages itself
    @Test
    fun webseitenImApp() {
        assertTrue(AppLinkRegel.imApp("https://www.nasdaq.com/market-activity/dividends"))
        assertTrue(AppLinkRegel.imApp("https://www.destatis.de/DE/Presse/x.html?a=1"))
    }

    // Not a web link or file: external
    @Test
    fun keinWebOderDatei() {
        assertFalse(AppLinkRegel.imApp("tel:0123"))
        assertFalse(AppLinkRegel.imApp("https://example.org/bericht.PDF?x=1"))
        assertFalse(AppLinkRegel.imApp("https://github.com/a/b/releases/download/v1/x.apk"))
    }

    // Excluded calculators open externally
    @Test
    fun ausgenommeneRechner() {
        assertFalse(AppLinkRegel.imApp("https://github.com/a/b"))
        assertFalse(AppLinkRegel.imApp("https://buymeacoffee.com/x"))
        assertFalse(AppLinkRegel.imApp("https://x.com/search?q=a"))
    }

    // Sign-in and keys open externally
    @Test
    fun anmeldungExtern() {
        assertFalse(AppLinkRegel.imApp("https://bsky.app/settings/app-passwords"))
        assertFalse(AppLinkRegel.imApp("https://finnhub.io/register"))
    }

    // One word before the colon becomes the label
    @Test
    fun quellenTextBeschriftung() {
        assertEquals("Quelle  Nasdaq", quellenText("Quelle: Nasdaq"))
        assertEquals("Sources  SEC, BaFin", quellenText("Sources: SEC, BaFin"))
    }

    // Several words or no colon stay
    @Test
    fun quellenTextUnveraendert() {
        assertEquals("Optionskette von Yahoo: Stand", quellenText("Optionskette von Yahoo: Stand"))
        assertEquals("Kurz", quellenText("Kurz"))
    }
}
