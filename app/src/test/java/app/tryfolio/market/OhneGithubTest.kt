package app.tryfolio.market

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

// Die installierte App ruft von GitHub und verwandten Hosts nur die Pruefung auf eine neue Fassung ab (OhneGithub).
// Ohne Netz: ein Zwischenstueck antwortet selbst, so ist sichtbar, welche Anfragen die Sperre passieren.
class OhneGithubTest {

    private val klient = OkHttpClient.Builder()
        .addInterceptor(OhneGithub.sperre)
        .addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("{}".toResponseBody()).build()
        }
        .build()

    private fun durch(url: String, methode: String = "GET"): Boolean {
        val k = Request.Builder().url(url).method(methode, if (methode == "GET") null else "".toRequestBody()).build()
        return try {
            klient.newCall(k).execute().use { it.code == 200 }
        } catch (e: IOException) {
            false
        }
    }

    @Test fun dieFassungspruefungGehtDurch() {
        assertTrue(durch(Aktualisierung.QUELLE))
        // Schreibweise des Hosts egal
        assertTrue(durch(Aktualisierung.QUELLE.replace("api.github.com", "API.GitHub.com")))
        assertTrue(durch("https://api.github.com:443/repositories/1481010267/releases/latest"))
    }

    @Test fun nurDieseEineAnfrageGehtDurch() {
        assertFalse(durch(Aktualisierung.QUELLE, "POST"))
        assertFalse(durch(Aktualisierung.QUELLE, "PUT"))
        assertFalse(durch(Aktualisierung.QUELLE + "?x=1"))
        assertFalse(durch(Aktualisierung.QUELLE.replace("https://", "http://")))
        assertFalse(durch(Aktualisierung.QUELLE.replace("api.github.com", "api.github.com:8443")))
        assertFalse(durch("https://api.github.com/repositories/1481010267/releases"))
        assertFalse(durch("https://api.github.com/repositories/1481010267/releases/latest/assets"))
        assertFalse(durch("https://api.github.com/repos/regard2462/Tryfolio/releases/latest"))
        assertFalse(durch("https://user:pw@api.github.com/repositories/1481010267/releases/latest"))
    }

    @Test fun jederAndereGithubHostWirdVerworfen() {
        val hosts = listOf(
            "github.com", "www.github.com", "gist.github.com", "api.github.com", "raw.githubusercontent.com", "objects.githubusercontent.com",
            "avatars.githubusercontent.com", "githubusercontent.com", "unitedstates.github.io", "regard2462.github.io", "github.io",
            "cdn.jsdelivr.net", "codeberg.org", "www.codeberg.org", "pages.codeberg.org", "codeberg.page", "regard.codeberg.page",
        )
        for (h in hosts) for (variante in listOf(h, h.uppercase(), h.replaceFirstChar { it.uppercase() }, "$h.")) {
            for (schema in listOf("https", "http")) for (port in listOf("", ":8443", ":80")) {
                val url = "$schema://$variante$port/a/b.json"
                assertFalse("sollte gesperrt sein: $url", durch(url))
                assertTrue("gesperrter Host: $url", OhneGithub.gesperrtHost(variante))
            }
        }
        assertFalse(durch("https://raw.githubusercontent.com/regard2462/Tryfolio/main/daten/manifest.json"))
        assertFalse(durch("https://cdn.jsdelivr.net/gh/regard2462/Tryfolio@main/quellen.json"))
        assertFalse(durch("https://regard2462.github.io/Tryfolio/quellen.json"))
        assertFalse(durch("https://unitedstates.github.io/congress-legislators/legislators-current.json"))
        assertFalse(durch("https://raw.githubusercontent.com/kadoa-org/congress-trading-monitor/main/public/data/trades.json"))
        assertFalse(durch("https://github.com/regard2462/Tryfolio/releases"))
    }

    @Test fun andereHostsBleibenFrei() {
        for (h in listOf("query1.finance.yahoo.com", "bioguide.congress.gov", "notgithub.com", "githubx.com", "github.com.example.org", "xgithub.io", "mygithubusercontent.com", "jsdelivr.net", "example.org")) {
            assertFalse(h, OhneGithub.gesperrtHost(h))
            assertTrue(h, durch("https://$h/x"))
        }
    }

    @Test fun eineWeiterleitungAufGithubWirdVomNetzTeilGefangen() {
        // Die Sperre sitzt auch als Netzwerk-Zwischenstueck und sieht so jede Anfrage nach einer Weiterleitung
        val url = "https://raw.githubusercontent.com/x/y".toHttpUrl()
        assertTrue(OhneGithub.verworfen(url, "GET"))
        assertFalse(OhneGithub.verworfen("https://example.org/".toHttpUrl(), "GET"))
        assertFalse(OhneGithub.verworfen(Aktualisierung.QUELLE.toHttpUrl(), "GET"))
        assertTrue(OhneGithub.verworfen(Aktualisierung.QUELLE.toHttpUrl(), "POST"))
        try {
            klient.newCall(Request.Builder().url(url).build()).execute().close()
            fail("haette gesperrt werden muessen")
        } catch (e: IOException) {
            assertEquals("request to github host blocked", e.message)
        }
    }
}
