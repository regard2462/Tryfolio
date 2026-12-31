package app.tryfolio.plattform

import androidx.compose.ui.platform.UriHandler
import app.tryfolio.i18n.I18n
import okhttp3.OkHttpClient
import okhttp3.Request
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import java.util.concurrent.TimeUnit

// Network access of the iOS parts (logos, article text, downloads). Prices and news run via MarketApi as everywhere.
internal object Netz {
    // BROWSER: identifier for article texts and downloads from the browser. Logos and other fetches of the app identify with
    // Ersatzabrufe.KENNUNG; Yahoo, CNN Fear & Greed and Nasdaq use MarketApi.BROWSER_UA. No details about the user.
    val BROWSER: String get() = app.tryfolio.market.Browserkennung.ios()

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .addInterceptor(app.tryfolio.market.OhneGithub.sperre)
            .addNetworkInterceptor(app.tryfolio.market.OhneGithub.sperre)
            .addNetworkInterceptor(app.tryfolio.market.OhneAdresse.sperre)
            .build()
    }

    // null on error, at most max bytes.
    fun bytes(url: String, max: Int = 4 * 1024 * 1024, kennung: String = app.tryfolio.market.Ersatzabrufe.KENNUNG): ByteArray? = runCatching {
        // Wikimedia and SEC get the open app identifier (Browserkennung.userAgentFor), the SEC no fetch without a contact.
        val k = app.tryfolio.market.Browserkennung.userAgentForUrl(url, kennung) ?: return@runCatching null
        val req = Request.Builder().url(url)
            .header("User-Agent", k)
            .header("Accept-Language", if (I18n.lang.code == "de") "de-DE,de;q=0.9,en;q=0.6" else "en-GB,en;q=0.9")
            .build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return@use null
            r.body?.bytes()?.takeIf { it.size <= max }
        }
    }.getOrNull()
}

// Open addresses in Safari.
object Browser : UriHandler {
    val zuletzt = mutableListOf<String>()

    fun openResource(adresse: String): Boolean {
        if (!adresse.startsWith("http://", true) && !adresse.startsWith("https://", true)) return false
        val url = NSURL.URLWithString(adresse) ?: return false
        zuletzt += adresse
        UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any?>(), completionHandler = null)
        return true
    }

    override fun openUri(uri: String) {
        if (!openResource(uri)) throw IllegalStateException("Browser nicht verfuegbar")
    }
}
