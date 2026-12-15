package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Recht: Anrisse von Verlagsfeeds sind sehr kurz (hoechstens Rss.ANRISS_PRESSE_MAX Zeichen, am Wortende), Behoerden, Blogs
// und Briefe behalten ihren Anriss. Gespeicherte Staende frueherer Versionen werden beim Lesen gekuerzt.
class Fassung084AnrissRechtTest {
    private fun eintrag(z: String, vararg quellen: String) =
        Rss.Eintrag("Titel", "https://example.com/a", 1L, z, "Verlag", "Verlag", setOf(Rss.Kategorie.MAERKTE), quellen.toSet())

    @Test fun langerAnrissWirdAmWortendeGekuerzt() {
        val lang = "Wort ".repeat(100)
        val k = Rss.anrissKurz(eintrag(lang))
        assertTrue(k.zusammenfassung.length <= Rss.ANRISS_PRESSE_MAX)
        assertTrue(k.zusammenfassungGekuerzt)
        assertTrue(k.zusammenfassung.endsWith("Wort"))
    }

    @Test fun kurzerAnrissBleibt() {
        val e = eintrag("Kurzer Satz.")
        assertEquals(e, Rss.anrissKurz(e))
        assertFalse(Rss.anrissKurz(e).zusammenfassungGekuerzt)
    }

    @Test fun nurVerlagsfeedsWerdenGekuerzt() {
        val alle = Rss.eingebaut(true)
        fun q(k: String) = alle.first { it.schluessel == k }
        for (k in listOf("ntv", "handelsblatt", "sz", "nyt", "derstandard", "aktionaer", "fn-adhoc", "cnbc-top", "marketwatch", "yahoo-maerkte", "bbc", "tagesschau-boerse")) assertTrue(k, Rss.verlagsfeed(q(k)))
        for (k in listOf("ezb", "fed", "bafin", "destatis", "blog-bu", "blog-damodaran", "brief-oaktree")) assertFalse(k, Rss.verlagsfeed(q(k)))
    }

    @Test fun gespeicherterStandWirdGekuerzt() {
        val lang = "Wort ".repeat(100)
        val liste = Rss.anrissKurzGespeichert(listOf(eintrag(lang, "ntv"), eintrag(lang, "ezb"), eintrag(lang)))
        assertTrue(liste[0].zusammenfassung.length <= Rss.ANRISS_PRESSE_MAX)
        assertEquals(lang.length, liste[1].zusammenfassung.length)
        assertEquals(lang.length, liste[2].zusammenfassung.length)
    }
}
