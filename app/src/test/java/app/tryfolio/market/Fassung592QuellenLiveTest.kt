package app.tryfolio.market

import app.tryfolio.engine.Fruehwarnung
import app.tryfolio.engine.Quellenbuendel
import app.tryfolio.engine.Stimmungsbarometer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

// Health check of the most important readers against the real sources, only locally and only with the switch:
//   gradlew :desktop:test --tests '*Fassung592QuellenLive*' -Dtryfolio.live=true --rerun-tasks --info
// Only via :desktop:test: in :app:testDebugUnitTest (Android variant of OkHttp without Robolectric) every fetch already fails in the
// cookie storage and everything appears as BLOCKED.
// One line per source HEALTH|quelle|OK|BLOCKED|DRIFT|Hinweis. DRIFT (response unreadable) makes the test fail,
// BLOCKED (403/429, no network) does not: that can be due to the machine or network. Only the app's open user agent
// is sent, no personal data.
class Fassung592QuellenLiveTest {

    private val api = MarketApi()

    // Unsuccessful response with HTTP status (0 without connection)
    private class HttpFehler(val code: Int) : java.io.IOException("http $code")

    private fun liveProbe(id: String, name: String, block: suspend () -> Boolean): Quellenbuendel.Befund {
        val vorher = Quellen.gesundheit.value[id]?.fehler ?: 0
        var art: Quellenbuendel.Fehler? = null
        var hinweisCode = 0
        val ok = runBlocking {
            try {
                block()
            } catch (e: UnerwarteteAntwort) {
                art = Quellenbuendel.Fehler.FORM
                false
            } catch (e: HttpFehler) {
                // 404 also counts as blocked here: the address is not public (for instance a private repo)
                art = when {
                    e.code == 0 -> Quellenbuendel.Fehler.NETZ
                    e.code >= 500 -> Quellenbuendel.Fehler.SERVER
                    else -> Quellenbuendel.Fehler.GESPERRT
                }
                hinweisCode = e.code
                false
            } catch (e: Exception) {
                false
            }
        }
        val g = Quellen.gesundheit.value[id]
        // Error type from the interception, if it counted an error in this run
        if (art == null && g != null && g.fehler > vorher) art = g.art
        val befund = Quellenbuendel.findingFor(ok, art)
        val hinweis = if (ok) "" else listOfNotNull(art?.name, (hinweisCode.takeIf { it > 0 } ?: g?.code?.takeIf { it > 0 })?.toString()).joinToString(" ")
        println("HEALTH|$name|$befund|$hinweis")
        return befund
    }

    private suspend fun text(url: String): String {
        val a = api.buildRequest(url, mapOf("Accept" to "application/json, text/csv, */*"))
        if (!a.ok) throw HttpFehler(a.code)
        return a.text.orEmpty()
    }

    @Test fun healthCheck() {
        assumeTrue(System.getProperty("tryfolio.live") == "true")
        Quellen.resetForTest(null)
        val befunde = listOf(
            liveProbe("yahoo", "yahoo-chart") { api.chartQuote("AAPL") != null },
            liveProbe("yahoo", "yahoo-quote") { api.quotesBatchOnly(listOf("AAPL", "SAP.DE")).isNotEmpty() },
            liveProbe("yahoo", "yahoo-news") { api.news("AAPL", "en").isNotEmpty() },
            liveProbe("ezb", "ezb-einlagesatz") { api.ecbDepositRate() != null },
            liveProbe("wikipedia", "wikipedia") { api.wikiSummary("de", "Apple") != null },
            liveProbe("erwaehnungen", "apewisdom") { api.apeWisdom().isNotEmpty() },
            liveProbe("stimmung", "krypto-angst-gier") {
                Stimmungsbarometer.parseCryptoMood(text(Stimmungsbarometer.KRYPTO)) ?: Quellen.failUnexpected("stimmung", "fng")
                true
            },
            liveProbe("uswirtschaft", "treasury") {
                val jahr = java.time.LocalDate.now().year
                Fruehwarnung.parseTreasuryCsv(text(Fruehwarnung.treasuryUrl(jahr))).ifEmpty { Quellen.failUnexpected("uswirtschaft", "csv") }
                true
            },
            liveProbe("polymarket", "polymarket") {
                val a = Json.parseToJsonElement(text(Prognose.POLY + "/events?limit=1&closed=false")) as? JsonArray
                if (a == null || a.isEmpty()) Quellen.failUnexpected("polymarket", "events")
                true
            },
            liveProbe("github", "neue-fassung") {
                Aktualisierung.readFrom(text(Aktualisierung.QUELLE)) != null || Quellen.failUnexpected("github", "releases")
            },
        )
        assertTrue("DRIFT bei mindestens einer Quelle", befunde.none { it == Quellenbuendel.Befund.DRIFT })
    }
}
