package app.tryfolio.market

import kotlinx.coroutines.delay

// Shared fetch from the SEC for the company modules order backlog, auditor and litigation: at most five
// fetches per second, no fetch during a block after 403 or 429.
internal object FirmaSec {
    private val api by lazy { MarketApi() }

    // The SEC has refused, then the app's block applies
    class Gesperrt : Exception()

    // Header with the app's identifier (contact only at the SEC)
    fun headerOf(kennung: String, accept: String = "application/json") = mapOf("User-Agent" to kennung, "Accept" to accept)

    suspend fun buildRequest(url: String, kennung: String, max: Int = 3_000_000, accept: String = "application/json"): MarketApi.Antwort {
        if (AbrufAblage.isBlocked("q:sec")) throw Gesperrt()
        delay(200)
        return api.buildRequest(url, headerOf(kennung, accept), max = max)
    }

    // Answer as a stream, for instance for the main document of an annual report; null on a network error or error status
    suspend fun <T> streamOf(url: String, kennung: String, lesen: (java.io.InputStream) -> T): T? {
        if (AbrufAblage.isBlocked("q:sec")) throw Gesperrt()
        delay(200)
        return api.streamOf(url, headerOf(kennung, "text/html, */*"), lesen)
    }
}
