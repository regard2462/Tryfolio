package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Legal: teasers of publisher feeds are very short (at most Rss.ANRISS_PRESSE_MAX characters, at the end of a word), authorities, blogs
// and letters keep their teaser. Stored states of earlier versions are shortened when read.
class Fassung084AnrissRechtTest {
    private fun entryFor(z: String, vararg quellen: String) =
        Rss.Eintrag("Titel", "https://example.com/a", 1L, z, "Verlag", "Verlag", setOf(Rss.Kategorie.MAERKTE), quellen.toSet())

    @Test fun longTeaserIsCutAtWordEnd() {
        val lang = "Wort ".repeat(100)
        val k = Rss.shortenTeaser(entryFor(lang))
        assertTrue(k.zusammenfassung.length <= Rss.ANRISS_PRESSE_MAX)
        assertTrue(k.zusammenfassungGekuerzt)
        assertTrue(k.zusammenfassung.endsWith("Wort"))
    }

    @Test fun shortTeaserStays() {
        val e = entryFor("Kurzer Satz.")
        assertEquals(e, Rss.shortenTeaser(e))
        assertFalse(Rss.shortenTeaser(e).zusammenfassungGekuerzt)
    }

    @Test fun onlyPublisherFeedsAreShortened() {
        val alle = Rss.builtInSources(true)
        fun q(k: String) = alle.first { it.schluessel == k }
        for (k in listOf("ntv", "handelsblatt", "sz", "nyt", "derstandard", "aktionaer", "fn-adhoc", "cnbc-top", "marketwatch", "yahoo-maerkte", "bbc", "tagesschau-boerse")) assertTrue(k, Rss.isPublisherFeed(q(k)))
        for (k in listOf("ezb", "fed", "bafin", "destatis", "blog-bu", "blog-damodaran", "brief-oaktree")) assertFalse(k, Rss.isPublisherFeed(q(k)))
    }

    @Test fun storedStateIsShortened() {
        val lang = "Wort ".repeat(100)
        val liste = Rss.shortenStoredTeasers(listOf(entryFor(lang, "ntv"), entryFor(lang, "ezb"), entryFor(lang)))
        assertTrue(liste[0].zusammenfassung.length <= Rss.ANRISS_PRESSE_MAX)
        assertEquals(lang.length, liste[1].zusammenfassung.length)
        assertEquals(lang.length, liste[2].zusammenfassung.length)
    }
}
