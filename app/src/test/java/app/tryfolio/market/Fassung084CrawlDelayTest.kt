package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Crawl-delay aus der robots.txt der Feed-Hosts (am 26.11.2026 gelesen, Sekunden). Der Abstand eines Feeds, auch beim
// Ziehen zum Aktualisieren, ist nie kuerzer.
class Fassung084CrawlDelayTest {

    private val delays = mapOf(
        "destatis.de" to 30, "nasdaq.com" to 30, "ecb.europa.eu" to 5, "bankingsupervision.europa.eu" to 5,
        "channelnewsasia.com" to 10, "eba.europa.eu" to 10, "cleantechnica.com" to 600, "diw.de" to 20,
    )

    private fun delay(host: String): Int? = delays.entries.firstOrNull { host == it.key || host.endsWith("." + it.key) }?.value

    @Test
    fun abstandFolgtDemCrawlDelayDesHosts() {
        var geprueft = 0
        for (q in Rss.eingebaut(true) + Rss.eingebaut(false)) {
            val host = java.net.URI(q.adresse).host ?: continue
            val d = delay(host) ?: continue
            geprueft++
            assertTrue(q.schluessel, q.abstandMs >= d * 1000L)
            assertTrue(q.schluessel + " beim Aktualisieren", NewsRepository.sperrfrist(q.abstandMs, true) >= d * 1000L)
        }
        assertTrue(geprueft >= 8)
    }

    @Test
    fun sperrfristBeimAktualisierenBleibtKuerzerAberNichtUnterDreissigSekunden() {
        assertEquals(120_000L, NewsRepository.sperrfrist(120_000L, false))
        assertEquals(30_000L, NewsRepository.sperrfrist(120_000L, true))
        assertEquals(30 * 60_000L - 120_000L, NewsRepository.sperrfrist(30 * 60_000L, true))
    }
}
