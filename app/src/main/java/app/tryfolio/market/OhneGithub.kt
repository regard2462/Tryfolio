package app.tryfolio.market

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import java.io.IOException

// The installed app fetches nothing from GitHub and related hosts. The only exception is the check for a new
// version (Aktualisierung.QUELLE, GET, https). Everything else that used to come from there is fetched at build time and shipped
// as a file. The block sits in every network setup of the app and discards any other request to these hosts, also after a
// redirect. Links the user taps in the browser are not a fetch of the app.
object OhneGithub {
    // Suffixes (equal or subdomain), lowercase.
    private val HOSTS = listOf(
        "github.com", "githubusercontent.com", "github.io", "cdn.jsdelivr.net", "codeberg.org", "codeberg.page",
    )

    // At most one dot at the end, case does not matter.
    private fun sanitized(host: String): String = host.lowercase().trimEnd('.')

    fun isBlockedHost(host: String): Boolean {
        val h = sanitized(host)
        return HOSTS.any { h == it || h.endsWith(".$it") }
    }

    // The one permitted request: GET on the address of the version check, same spelling as the constant.
    fun allowed(url: HttpUrl, methode: String): Boolean {
        if (!methode.equals("GET", ignoreCase = true)) return false
        val e = Aktualisierung.QUELLE.toHttpUrlOrNull() ?: return false
        return url.scheme == e.scheme && sanitized(url.host) == sanitized(e.host) && url.port == e.port &&
            url.encodedPath == e.encodedPath && url.encodedQuery == null && url.encodedUsername.isEmpty()
    }

    // Is the request discarded?
    fun isDiscarded(url: HttpUrl, methode: String): Boolean = isBlockedHost(url.host) && !allowed(url, methode)

    val sperre = Interceptor { chain ->
        val r = chain.request()
        if (isDiscarded(r.url, r.method)) throw IOException("request to github host blocked")
        chain.proceed(r)
    }
}
