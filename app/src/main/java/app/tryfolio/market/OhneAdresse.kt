package app.tryfolio.market

import okhttp3.HttpUrl
import okhttp3.Interceptor
import java.io.IOException

// Data fetches never send an e-mail address, neither in the address nor in a header (since 5.92).
// Runs as the last step before sending; a request with an address is discarded instead of sent.
// Only exception: fetches from the SEC (sec.gov) with the contact address that the user enters themselves under „Zugaenge“.
object OhneAdresse {
    private val ADRESSE = Regex("[A-Za-z0-9._%+-]+(@|%40)[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}")

    fun containsAny(text: String) = ADRESSE.containsMatchIn(text)

    // Path and query of the address as well as all headers except cookies (the server sets those itself); a user part counts too.
    fun containsAny(url: HttpUrl, kopf: Iterable<Pair<String, String>>): Boolean =
        containsAny(url.encodedPath) || url.encodedQuery?.let { containsAny(it) } == true ||
            url.encodedUsername.isNotEmpty() || kopf.any { (name, wert) -> !name.equals("Cookie", true) && containsAny(wert) }

    fun sec(host: String) = host == "sec.gov" || host.endsWith(".sec.gov")

    val sperre = Interceptor { chain ->
        val r = chain.request()
        if (!sec(r.url.host) && containsAny(r.url, r.headers)) throw IOException("request with e-mail address blocked")
        chain.proceed(r)
    }
}
