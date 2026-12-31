package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// arXiv feeds and Barron's via Google News: built in, off by default, with the rules from FeedAnzeige.
class Fassung0112FeedQuellenTest {

    private val arxiv = listOf("arxiv-optics", "arxiv-mesoscale", "arxiv-signal")

    private fun allOf(deutsch: Boolean) = Rss.builtInSources(deutsch)

    @Test
    fun arxivFeedsAreBuiltInAndOffByDefault() {
        for (deutsch in listOf(true, false)) {
            val liste = allOf(deutsch)
            for (k in arxiv) {
                val q = liste.single { it.schluessel == k }
                assertTrue(k, q.adresse.startsWith("https://rss.arxiv.org/rss/"))
                assertEquals(k, Rss.Anbieter.TECHNIK, q.anbieter)
                assertEquals(k, "en", q.sprache)
                assertTrue(k, FeedAnzeige.isTitleOnly(q))
                assertEquals(k, FeedAnzeige.ARXIV_ABSTAND_MS, FeedAnzeige.pauseMillisFor(q))
                assertTrue(k, k in Rss.disabledSources(""))
                assertFalse(k, k in Rss.disabledSources(Rss.toggleKind("", k, true)))
            }
        }
        val adressen = allOf(true).filter { it.schluessel in arxiv }.map { it.adresse }
        assertEquals(
            listOf("https://rss.arxiv.org/rss/physics.optics", "https://rss.arxiv.org/rss/cond-mat.mes-hall", "https://rss.arxiv.org/rss/eess.SP"),
            adressen,
        )
    }

    @Test
    fun cnbcFinanceAndEarningsExistOnce() {
        val liste = allOf(true)
        for ((k, id) in listOf("cnbc-finanzen" to "10000664", "cnbc-ergebnisse" to "15839135")) {
            val q = liste.single { it.schluessel == k }
            assertEquals("https://www.cnbc.com/id/$id/device/rss/rss.html", q.adresse)
            assertEquals(Rss.Anbieter.CNBC, q.anbieter)
        }
        assertEquals(liste.size, liste.map { it.adresse }.toSet().size)
    }

    @Test
    fun barronsRunsViaGoogleNewsWithoutOwnFeed() {
        val b = allOf(true).single { it.schluessel == "barrons" }
        assertTrue(b.google)
        assertTrue(b.adresse.startsWith("https://news.google.com/rss/search?q=site:barrons.com"))
        assertTrue("barrons" in Rss.disabledSources(""))
        // The same pattern as with the existing sources without own feed
        for (k in listOf("zacks", "kitco", "ap-wirtschaft")) {
            val q = allOf(true).single { it.schluessel == k }
            assertTrue(k, q.google)
            assertTrue(k, q.adresse.startsWith("https://news.google.com/rss/search?q=site:"))
        }
    }
}
