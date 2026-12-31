package app.tryfolio.market

import app.tryfolio.data.Lang
import app.tryfolio.data.Settings
import app.tryfolio.engine.EigenerFeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.78: language per news source and the switch „Nur englische Quellen“ (only English sources).
class Fassung078SpracheTest {

    private fun allOf(deutsch: Boolean) = Rss.builtInSources(deutsch) + Rss.keyedSources("g", "f", "a")

    private fun host(q: Rss.Quelle) = java.net.URI(q.adresse).host.orEmpty().lowercase()

    // German-language publishers whose address does not end in .de or .at (cash.ch is a Swiss portal).
    private val deutschOhneLandesendung = setOf("handelsblatt.com", "cash.ch", "faz.net", "nzz.ch", "srf.ch", "finma.ch")

    private val deutscheSchluessel = setOf(
        "tagesschau-boerse", "tagesschau-wirtschaft", "ntv", "handelsblatt", "sz", "fn-adhoc", "derstandard", "aktionaer",
        "destatis", "bafin", "bafin-massnahmen", "blog-ifo", "blog-iw", "blog-diw", "blog-makronom", "blog-kommer", "cash-ch",
    ) + RssQuellen.allOf(false).filter { it.sprache == "de" }.map { it.schluessel } +
        RssQuellenKrieg.sourcesOf().filter { it.sprache == "de" }.map { it.schluessel }

    private val neutraleSchluessel = setOf(
        "yahoo-maerkte", "yahoo-unternehmen", "yahoo-rohstoffe", "yahoo-krypto", "google-wirtschaft", "reuters", "bbk", "snb", "eu-kommission", "euronews",
    )

    @Test
    fun everySourceHasSameKnownLanguageInBothVersions() {
        val de = allOf(true)
        val en = allOf(false)
        assertEquals(de.map { it.schluessel }, en.map { it.schluessel })
        for ((a, b) in de.zip(en)) {
            assertTrue(a.schluessel + " " + a.sprache, a.sprache in setOf("", "de", "en"))
            assertEquals(a.schluessel, a.sprache, b.sprache)
        }
    }

    // Without a fixed language are exactly the sources whose address follows the app's language.
    @Test
    fun neutralSourcesAreThoseWithUrlPerLanguage() {
        val en = allOf(false).associateBy { it.schluessel }
        for (q in allOf(true)) {
            val folgt = q.adresse != en.getValue(q.schluessel).adresse
            assertEquals(q.schluessel, folgt, q.sprache.isEmpty())
        }
        assertEquals(neutraleSchluessel, allOf(true).filter { it.sprache.isEmpty() }.map { it.schluessel }.toSet())
    }

    @Test
    fun languageMatchesUrlAndPublisher() {
        for (q in allOf(false)) {
            val h = host(q)
            val deutscheAdresse = h.endsWith(".de") || h.endsWith(".at") || deutschOhneLandesendung.any { h == it || h.endsWith(".$it") }
            when (q.sprache) {
                "de" -> assertTrue(q.schluessel + " " + h, deutscheAdresse)
                "en" -> {
                    assertFalse(q.schluessel + " " + h, deutscheAdresse)
                    assertFalse(q.schluessel, q.adresse.contains("/de/", ignoreCase = true) || q.adresse.contains("deutsch", ignoreCase = true))
                }
            }
        }
        assertEquals(deutscheSchluessel, allOf(false).filter { it.sprache == "de" }.map { it.schluessel }.toSet())
    }

    @Test
    fun filterRemovesExactlyTheNonEnglish() {
        val quellen = allOf(false)
        val bleibt = Rss.onlyEnglishSources(quellen, true)
        assertEquals(deutscheSchluessel, (quellen - bleibt.toSet()).map { it.schluessel }.toSet())
        assertTrue(bleibt.all { it.sprache.isEmpty() || it.sprache == "en" })
        assertEquals(deutscheSchluessel, Rss.NICHT_ENGLISCH)
        // Off: nothing is dropped
        assertEquals(quellen, Rss.onlyEnglishSources(quellen, false))
        // Other languages count as not English
        val fr = Rss.Quelle("x", "X", "https://example.org/rss", Rss.Kategorie.MAERKTE, Rss.Anbieter.PRESSE, sprache = "fr")
        assertTrue(Rss.onlyEnglishSources(listOf(fr), true).isEmpty())
    }

    @Test
    fun tabsWithoutRemainingSourceAreDropped() {
        val bleibt = Rss.onlyEnglishSources(allOf(false), true)
        assertTrue(bleibt.none { it.anbieter == Rss.Anbieter.TAGESSCHAU })
        for (a in listOf(Rss.Anbieter.YAHOO, Rss.Anbieter.GOOGLE, Rss.Anbieter.PRESSE, Rss.Anbieter.CNBC, Rss.Anbieter.NOTENBANKEN, Rss.Anbieter.BEHOERDEN, Rss.Anbieter.BRIEFE, Rss.Anbieter.TRUMP)) {
            assertTrue(a.name, bleibt.any { it.anbieter == a })
        }
    }

    @Test
    fun ownFeedsAndAccessesRemain() {
        val ntv = "https://www.n-tv.de/wirtschaft/rss"
        val eigen = Rss.eigene("Mein Feed", "https://beispiel.de/feed.xml")
        assertEquals("", eigen.sprache)
        val basis = Rss.onlyEnglishSources(allOf(false), true) + eigen
        // The address of a hidden fixed source is its own source as own access method
        val zugaenge = EigenerFeed.sourcesOf(listOf(EigenerFeed.Feed("k", "F", zugaenge = listOf(EigenerFeed.Zugang("n-tv", ntv)))), basis)
        assertEquals(1, zugaenge.size)
        assertEquals("", zugaenge[0].sprache)
        assertEquals(listOf(eigen) + zugaenge, Rss.onlyEnglishSources(listOf(eigen) + zugaenge, true))
        // Their headlines stay in the stored state too
        val e = Rss.Eintrag("Titel", "https://www.n-tv.de/a", 1L, quellen = setOf(zugaenge[0].schluessel))
        assertEquals(listOf(e), Rss.dropNonEnglish(listOf(e)))
    }

    @Test
    fun existingHeadlinesOfHiddenSourcesAreDropped() {
        fun e(titel: String, vararg quellen: String) = Rss.Eintrag(titel, "https://example.org/$titel", 1L, quellen = quellen.toSet())
        val liste = listOf(e("a", "ntv"), e("b", "bbc"), e("c", "ntv", "bbc"), e("d"), e("e", "tagesschau-boerse", "sz"), e("f", "yahoo-maerkte"))
        assertEquals(listOf("b", "c", "d", "f"), Rss.dropNonEnglish(liste).map { it.titel })
    }

    @Test
    fun defaultAndEffectOnlyForEnglish() {
        assertTrue(Settings().newsNurEnglisch)
        val en = Settings(languageAuto = false, language = Lang.EN)
        val de = Settings(languageAuto = false, language = Lang.DE)
        assertTrue(en.nurEnglischeQuellen)
        assertFalse(en.copy(newsNurEnglisch = false).nurEnglischeQuellen)
        assertFalse(de.nurEnglischeQuellen)
        // In German the list stays as it is
        val quellen = allOf(true)
        assertEquals(quellen, Rss.onlyEnglishSources(quellen, de.nurEnglischeQuellen))
        assertTrue(Rss.onlyEnglishSources(allOf(false), en.nurEnglischeQuellen).none { it.sprache == "de" })
    }
}
