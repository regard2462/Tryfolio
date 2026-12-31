package app.tryfolio.market

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Version 5.92: no email address in data fetches.
class Fassung592OhneAdresseTest {
    private fun headerOf(vararg p: Pair<String, String>) = p.toList()

    @Test fun onlySecExcluded() {
        assertTrue(OhneAdresse.sec("data.sec.gov"))
        assertTrue(OhneAdresse.sec("www.sec.gov"))
        assertFalse(OhneAdresse.sec("notsec.gov"))
        assertFalse(OhneAdresse.sec("sec.gov.example.org"))
    }

    @Test fun urlDetectedInHeader() {
        assertTrue(OhneAdresse.containsAny("https://data.sec.gov/x".toHttpUrl(), headerOf("User-Agent" to "Tryfolio/5.92 jemand@example.org")))
    }

    @Test fun urlDetectedInQuery() {
        assertTrue(OhneAdresse.containsAny("https://example.org/api?mail=jemand%40example.org".toHttpUrl(), headerOf()))
        assertTrue(OhneAdresse.containsAny("https://example.org/api?mail=jemand@example.org".toHttpUrl(), headerOf()))
    }

    @Test fun normalFetchesRemain() {
        assertFalse(OhneAdresse.containsAny("https://cdn.jsdelivr.net/gh/regard2462/Tryfolio@main/quellen.json".toHttpUrl(),
            headerOf("User-Agent" to "Tryfolio/5.92 (open-source practice depot)")))
        assertFalse(OhneAdresse.containsAny("https://query1.finance.yahoo.com/v8/finance/chart/SAP.DE?range=1y&interval=1d".toHttpUrl(),
            headerOf("User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36", "Accept-Language" to "de-DE,de;q=0.9")))
    }

    // No fixed user agent in the code contains an address; noreply addresses of code hosters count too.
    @Test fun noUrlInIdentifiers() {
        val wurzel = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
        val treffer = listOf("app/src/main", "app/src/android", "desktop/src/main").map { File(wurzel, it) }.filter { it.exists() }
            .flatMap { d -> d.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }
            .flatMap { f -> f.readLines().filter { "User-Agent" in it || "UA =" in it }.filter { OhneAdresse.containsAny(it) }.map { f.name + ": " + it.trim() } }
        assertTrue(treffer.joinToString("\n"), treffer.isEmpty())
    }
}
