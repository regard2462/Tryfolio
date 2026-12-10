package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// arXiv-Feeds und Barron's ueber Google News: eingebaut, ab Werk aus, mit den Regeln aus FeedAnzeige.
class Fassung0112FeedQuellenTest {

    private val arxiv = listOf("arxiv-optics", "arxiv-mesoscale", "arxiv-signal")

    private fun alle(deutsch: Boolean) = Rss.eingebaut(deutsch)

    @Test
    fun arxivFeedsSindEingebautUndAbWerkAus() {
        for (deutsch in listOf(true, false)) {
            val liste = alle(deutsch)
            for (k in arxiv) {
                val q = liste.single { it.schluessel == k }
                assertTrue(k, q.adresse.startsWith("https://rss.arxiv.org/rss/"))
                assertEquals(k, Rss.Anbieter.TECHNIK, q.anbieter)
                assertEquals(k, "en", q.sprache)
                assertTrue(k, FeedAnzeige.nurTitel(q))
                assertEquals(k, FeedAnzeige.ARXIV_ABSTAND_MS, FeedAnzeige.pauseMs(q))
                assertTrue(k, k in Rss.ausgeschaltet(""))
                assertFalse(k, k in Rss.ausgeschaltet(Rss.schalten("", k, true)))
            }
        }
        val adressen = alle(true).filter { it.schluessel in arxiv }.map { it.adresse }
        assertEquals(
            listOf("https://rss.arxiv.org/rss/physics.optics", "https://rss.arxiv.org/rss/cond-mat.mes-hall", "https://rss.arxiv.org/rss/eess.SP"),
            adressen,
        )
    }

    @Test
    fun cnbcFinanzenUndErgebnisseSindEinmalDa() {
        val liste = alle(true)
        for ((k, id) in listOf("cnbc-finanzen" to "10000664", "cnbc-ergebnisse" to "15839135")) {
            val q = liste.single { it.schluessel == k }
            assertEquals("https://www.cnbc.com/id/$id/device/rss/rss.html", q.adresse)
            assertEquals(Rss.Anbieter.CNBC, q.anbieter)
        }
        assertEquals(liste.size, liste.map { it.adresse }.toSet().size)
    }

    @Test
    fun barronsLaeuftWieDieAnderenQuellenOhneEigenenFeedUeberGoogleNews() {
        val b = alle(true).single { it.schluessel == "barrons" }
        assertTrue(b.google)
        assertTrue(b.adresse.startsWith("https://news.google.com/rss/search?q=site:barrons.com"))
        assertTrue("barrons" in Rss.ausgeschaltet(""))
        // Dasselbe Muster wie bei den vorhandenen Quellen ohne eigenen Feed
        for (k in listOf("zacks", "kitco", "ap-wirtschaft")) {
            val q = alle(true).single { it.schluessel == k }
            assertTrue(k, q.google)
            assertTrue(k, q.adresse.startsWith("https://news.google.com/rss/search?q=site:"))
        }
    }
}
