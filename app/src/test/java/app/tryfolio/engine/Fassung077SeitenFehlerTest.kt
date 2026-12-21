package app.tryfolio.engine

import app.tryfolio.engine.SeitenFehler.Art
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung077SeitenFehlerTest {
    @Test
    fun statusIsMappedToKind() {
        for (s in listOf(401, 403, 451, 400, 406)) assertEquals(s.toString(), Art.ABGELEHNT, SeitenFehler.kindFor(s))
        assertEquals(Art.WEG, SeitenFehler.kindFor(404))
        assertEquals(Art.WEG, SeitenFehler.kindFor(410))
        assertEquals(Art.ZU_OFT, SeitenFehler.kindFor(429))
        assertEquals(Art.NICHT_ERREICHBAR, SeitenFehler.kindFor(500))
        assertEquals(Art.NICHT_ERREICHBAR, SeitenFehler.kindFor(503))
        assertEquals(Art.LADEFEHLER, SeitenFehler.kindFor(0))
    }

    @Test
    fun successAndRedirectAreNoError() {
        for (s in listOf(200, 204, 301, 304, 399, 600, -1)) assertNull(s.toString(), SeitenFehler.kindFor(s))
        assertFalse(SeitenFehler.reportIt(200, "https://www.example.org/a"))
        assertFalse(SeitenFehler.reportIt(302, "https://www.example.org/a"))
    }

    @Test
    fun newspaperPageAlwaysReports() {
        assertTrue(SeitenFehler.reportIt(403, "https://www.example.org/artikel"))
        assertTrue(SeitenFehler.reportIt(503, "https://www.example.org/artikel"))
        assertTrue(SeitenFehler.reportIt(0, "https://www.example.org/artikel"))
        assertTrue(SeitenFehler.reportIt(403, null))
    }

    @Test
    fun interstitialPagesReportOnlyLoadErrors() {
        assertFalse(SeitenFehler.reportIt(403, "https://news.google.com/rss/articles/CBMi"))
        assertFalse(SeitenFehler.reportIt(429, "https://consent.google.com/m?continue=https://news.google.com"))
        assertTrue(SeitenFehler.reportIt(0, "https://news.google.com/rss/articles/CBMi"))
    }

    @Test
    fun vpnLineOnlyFor403() {
        assertTrue(SeitenFehler.showsVpnLine(403))
        for (s in listOf(401, 404, 429, 451, 503, 0)) assertFalse(SeitenFehler.showsVpnLine(s))
    }
}
