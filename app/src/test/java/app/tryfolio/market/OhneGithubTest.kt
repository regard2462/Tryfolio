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

// The installed app fetches from GitHub and related hosts only the check for a new version (OhneGithub).
// Without network: an interceptor answers itself, so it is visible which requests pass the block.
class OhneGithubTest {

    private val klient = OkHttpClient.Builder()
        .addInterceptor(OhneGithub.sperre)
        .addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("{}".toResponseBody()).build()
        }
        .build()

    private fun withHostPriority(url: String, methode: String = "GET"): Boolean {
        val k = Request.Builder().url(url).method(methode, if (methode == "GET") null else "".toRequestBody()).build()
        return try {
            klient.newCall(k).execute().use { it.code == 200 }
        } catch (e: IOException) {
            false
        }
    }

    @Test fun versionCheckPasses() {
        assertTrue(withHostPriority(Aktualisierung.QUELLE))
        // Spelling of the host does not matter
        assertTrue(withHostPriority(Aktualisierung.QUELLE.replace("api.github.com", "API.GitHub.com")))
        assertTrue(withHostPriority("https://api.github.com:443/repositories/1481010267/releases/latest"))
    }

    @Test fun onlyThisOneRequestPasses() {
        assertFalse(withHostPriority(Aktualisierung.QUELLE, "POST"))
        assertFalse(withHostPriority(Aktualisierung.QUELLE, "PUT"))
        assertFalse(withHostPriority(Aktualisierung.QUELLE + "?x=1"))
        assertFalse(withHostPriority(Aktualisierung.QUELLE.replace("https://", "http://")))
        assertFalse(withHostPriority(Aktualisierung.QUELLE.replace("api.github.com", "api.github.com:8443")))
        assertFalse(withHostPriority("https://api.github.com/repositories/1481010267/releases"))
        assertFalse(withHostPriority("https://api.github.com/repositories/1481010267/releases/latest/assets"))
        assertFalse(withHostPriority("https://api.github.com/repos/regard2462/Tryfolio/releases/latest"))
        assertFalse(withHostPriority("https://user:pw@api.github.com/repositories/1481010267/releases/latest"))
    }

    @Test fun everyOtherGithubHostIsDropped() {
        val hosts = listOf(
            "github.com", "www.github.com", "gist.github.com", "api.github.com", "raw.githubusercontent.com", "objects.githubusercontent.com",
            "avatars.githubusercontent.com", "githubusercontent.com", "unitedstates.github.io", "regard2462.github.io", "github.io",
            "cdn.jsdelivr.net", "codeberg.org", "www.codeberg.org", "pages.codeberg.org", "codeberg.page", "regard.codeberg.page",
        )
        for (h in hosts) for (variante in listOf(h, h.uppercase(), h.replaceFirstChar { it.uppercase() }, "$h.")) {
            for (schema in listOf("https", "http")) for (port in listOf("", ":8443", ":80")) {
                val url = "$schema://$variante$port/a/b.json"
                assertFalse("sollte gesperrt sein: $url", withHostPriority(url))
                assertTrue("gesperrter Host: $url", OhneGithub.isBlockedHost(variante))
            }
        }
        assertFalse(withHostPriority("https://raw.githubusercontent.com/regard2462/Tryfolio/main/daten/manifest.json"))
        assertFalse(withHostPriority("https://cdn.jsdelivr.net/gh/regard2462/Tryfolio@main/quellen.json"))
        assertFalse(withHostPriority("https://regard2462.github.io/Tryfolio/quellen.json"))
        assertFalse(withHostPriority("https://unitedstates.github.io/congress-legislators/legislators-current.json"))
        assertFalse(withHostPriority("https://raw.githubusercontent.com/kadoa-org/congress-trading-monitor/main/public/data/trades.json"))
        assertFalse(withHostPriority("https://github.com/regard2462/Tryfolio/releases"))
    }

    @Test fun otherHostsStayFree() {
        for (h in listOf("query1.finance.yahoo.com", "bioguide.congress.gov", "notgithub.com", "githubx.com", "github.com.example.org", "xgithub.io", "mygithubusercontent.com", "jsdelivr.net", "example.org")) {
            assertFalse(h, OhneGithub.isBlockedHost(h))
            assertTrue(h, withHostPriority("https://$h/x"))
        }
    }

    @Test fun redirectToGithubIsCaughtByNetworkPart() {
        // The block also sits as a network interceptor and so sees every request after a redirect
        val url = "https://raw.githubusercontent.com/x/y".toHttpUrl()
        assertTrue(OhneGithub.isDiscarded(url, "GET"))
        assertFalse(OhneGithub.isDiscarded("https://example.org/".toHttpUrl(), "GET"))
        assertFalse(OhneGithub.isDiscarded(Aktualisierung.QUELLE.toHttpUrl(), "GET"))
        assertTrue(OhneGithub.isDiscarded(Aktualisierung.QUELLE.toHttpUrl(), "POST"))
        try {
            klient.newCall(Request.Builder().url(url).build()).execute().close()
            fail("haette gesperrt werden muessen")
        } catch (e: IOException) {
            assertEquals("request to github host blocked", e.message)
        }
    }
}
