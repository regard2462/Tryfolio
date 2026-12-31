package app.tryfolio.desktop

import app.tryfolio.plattform.Plattform
import app.tryfolio.plattform.WebBaustein
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

// Article in the window with a human: the window shows a MarketWatch article, the person operates the page themselves.
// Once it is loaded, the app reads the text from the window. Runs only on its own, with a test filter on WebBausteinFensterProbe
// and TROETE_WEBFENSTER=<folder containing Chromium>.
class WebBausteinFensterProbe {

    @Test
    fun articleInWindow() {
        val ordner = System.getenv("TROETE_WEBFENSTER")
        assumeTrue("nur mit TROETE_WEBFENSTER", !ordner.isNullOrBlank())
        System.setProperty("java.awt.headless", "false")
        Plattform.init(File(ordner!!))
        assertTrue("Chromium vorhanden", WebBaustein.installiert)
        val feed = HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI("https://feeds.content.dowjones.io/public/rss/mw_topstories")).build(),
            HttpResponse.BodyHandlers.ofString(),
        ).body()
        val links = Regex("<link>(https://www\\.marketwatch\\.com/story/[^<]+)</link>").findAll(feed).map { it.groupValues[1] }.take(4).toList()
        assertTrue("Links im Feed", links.isNotEmpty())
        println("Fenster offen: ${links.first()}")
        runBlocking { WebBaustein.openArticle(links.first(), "MarketWatch") }
        // Wait up to 120 seconds, every 500 ms, until the page in the window is loaded
        val ende = System.currentTimeMillis() + 120_000
        while (!WebBaustein.artikelGeladen && System.currentTimeMillis() < ende) Thread.sleep(500)
        val absaetze = runBlocking { WebBaustein.articleParagraphs() }.orEmpty()
        println("${absaetze.size} Absaetze: ${links.first().substringAfter("/story/").take(60)}")
        absaetze.take(2).forEach { println("  " + it.take(120)) }
        WebBaustein.endIt()
        assertTrue("Text aus dem Fenster", absaetze.isNotEmpty())
    }
}
