package app.tryfolio.market

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import java.io.IOException

// Die installierte App ruft nichts von GitHub und verwandten Hosts ab. Einzige Ausnahme ist die Pruefung auf eine neue
// Fassung (Aktualisierung.QUELLE, GET, https). Alles Uebrige, was frueher von dort kam, wird beim Bauen geholt und als Datei
// mitgeliefert. Die Sperre sitzt in jedem Netzaufbau der App und verwirft jede andere Anfrage an diese Hosts, auch nach einer
// Weiterleitung. Links, die der Nutzer im Browser antippt, sind kein Abruf der App.
object OhneGithub {
    // Endungen (gleich oder Unterdomain), kleingeschrieben.
    private val HOSTS = listOf(
        "github.com", "githubusercontent.com", "github.io", "cdn.jsdelivr.net", "codeberg.org", "codeberg.page",
    )

    // Hoechstens ein Punkt am Ende, Gross- und Kleinschreibung egal.
    private fun sauber(host: String): String = host.lowercase().trimEnd('.')

    fun gesperrtHost(host: String): Boolean {
        val h = sauber(host)
        return HOSTS.any { h == it || h.endsWith(".$it") }
    }

    // Die eine erlaubte Anfrage: GET auf die Adresse der Fassungspruefung, gleiche Schreibweise wie die Konstante.
    fun erlaubt(url: HttpUrl, methode: String): Boolean {
        if (!methode.equals("GET", ignoreCase = true)) return false
        val e = Aktualisierung.QUELLE.toHttpUrlOrNull() ?: return false
        return url.scheme == e.scheme && sauber(url.host) == sauber(e.host) && url.port == e.port &&
            url.encodedPath == e.encodedPath && url.encodedQuery == null && url.encodedUsername.isEmpty()
    }

    // Wird die Anfrage verworfen?
    fun verworfen(url: HttpUrl, methode: String): Boolean = gesperrtHost(url.host) && !erlaubt(url, methode)

    val sperre = Interceptor { chain ->
        val r = chain.request()
        if (verworfen(r.url, r.method)) throw IOException("request to github host blocked")
        chain.proceed(r)
    }
}
