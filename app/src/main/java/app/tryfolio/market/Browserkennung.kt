package app.tryfolio.market

import app.tryfolio.engine.Uhr

// Browser identifier of the app: an ordinary Chrome identifier whose major version moves along with time, so that even
// years without a new version it is not conspicuously old. An ordinary Chrome raises its major version about every
// four weeks. The starting point is the built-in version at the build date; a signed source bundle can name a newer
// starting point (browser.chrome from browser.ab). The higher of the two calculations applies.
object Browserkennung {
    const val CHROME_BASIS = 154
    const val CHROME_AB = "2026-11-09"
    const val TAGE_JE_FASSUNG = 28

    // Count forward at most this many versions (about five years), after that the number stays.
    const val MAX_ZUWACHS = 65

    // Number that applies from the day ab (YYYY-MM-DD), counted forward to now; 0 with an unreadable day.
    fun majorVersionFrom(basis: Int, ab: String, jetzt: Long): Int {
        val teile = ab.split('-').map { it.toIntOrNull() ?: return 0 }
        if (teile.size != 3 || basis !in 1..999) return 0
        val tag0 = runCatching { java.time.LocalDate.of(teile[0], teile[1], teile[2]).toEpochDay() }.getOrNull() ?: return 0
        val tage = Math.floorDiv(jetzt, 86_400_000L) - tag0
        if (tage <= 0) return basis
        return basis + (tage / TAGE_JE_FASSUNG).toInt().coerceAtMost(MAX_ZUWACHS)
    }

    // Major version at the time jetzt: the higher of the built-in and the bundle starting point.
    fun chromeMajorVersion(jetzt: Long = Uhr.nowValue()): Int {
        val eingebaut = majorVersionFrom(CHROME_BASIS, CHROME_AB, jetzt)
        val b = Quellen.aktiv
        val ausBuendel = if (b.browserChrome > 0 && b.browserAb.isNotEmpty()) majorVersionFrom(b.browserChrome, b.browserAb, jetzt) else 0
        return maxOf(eingebaut, ausBuendel)
    }

    fun windows(jetzt: Long = Uhr.nowValue()): String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${chromeMajorVersion(jetzt)}.0.0.0 Safari/537.36"

    fun android(jetzt: Long = Uhr.nowValue()): String =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${chromeMajorVersion(jetzt)}.0.0.0 Mobile Safari/537.36"

    // Safari on the iPhone: major version of the system, one more every September (26 in September 2025).
    fun ios(jetzt: Long = Uhr.nowValue()): String {
        val tag = Math.floorDiv(jetzt, 86_400_000L)
        val d = java.time.LocalDate.ofEpochDay(tag)
        val major = (26 + (d.year - 2025) - if (d.monthValue < 9) 1 else 0).coerceIn(26, 60)
        return "Mozilla/5.0 (iPhone; CPU iPhone OS ${major}_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/$major.0 Mobile/15E148 Safari/604.1"
    }

    // Contact address for the SEC (settings.secKontakt), set by AppState on every change of the settings.
    @Volatile var secKontakt: String = ""

    private fun isUnderDomain(host: String, domain: String): Boolean = host == domain || host.endsWith(".$domain")

    fun isWikimediaHost(host: String): Boolean = listOf("wikipedia.org", "wikimedia.org", "wikidata.org", "mediawiki.org").any { isUnderDomain(host, it) }

    fun isSecHost(host: String): Boolean = isUnderDomain(host, "sec.gov")

    // filings.xbrl.org asks for a recognizable identifier with a link: app, version and the project page, no address of a person.
    fun isEsefHost(host: String): Boolean = isUnderDomain(host, "filings.xbrl.org")

    const val PROJEKTSEITE = "https://github.com/regard2462/Tryfolio"

    fun esefUserAgent(): String = appUserAgent() + " (+$PROJEKTSEITE)"

    // [0.90] Wikimedia policy (User-Agent policy): descriptive identifier with a URL as contact route; as with filings.xbrl.org the public project page
    fun wikimediaUserAgent(): String = appUserAgent() + " (+$PROJEKTSEITE)"

    // Reddit requires in its API terms an identifier of one's own, not a browser identifier.
    fun isRedditHost(host: String): Boolean = isUnderDomain(host, "reddit.com")

    // Host name of an address in lower case; empty if not an address with a scheme.
    fun hostOf(adresse: String): String =
        adresse.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':').lowercase()

    // App identifier according to the Wikimedia policy: app and version, without address and without a person.
    fun appUserAgent(): String = "Tryfolio/" + Aktualisierung.FASSUNG

    // [0.90] Identifier for the SEC: neutral, without app or project name, only the entered contact address (by default a random address
    // @example.org, SecInsider.randomContact). Without a valid address null (then no fetch).
    const val SEC_VORSATZ = "Mozilla/5.0 "

    fun secUserAgent(kontakt: String): String? {
        val k = kontakt.trim()
        if (!Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(k)) return null
        return SEC_VORSATZ + k
    }

    private fun isSecUserAgent(k: String): Boolean = k.startsWith(SEC_VORSATZ) && secUserAgent(k.substringAfter(SEC_VORSATZ, "")) == k

    // The one place for the identifier of a fetch: Wikimedia gets the app identifier, the SEC app and contact (null without
    // contact, then nothing is fetched), all other hosts standard (Chrome identifier or one chosen by the caller).
    // gesetzt: SEC identifier already built by the caller, applies only if it is valid.
    fun userAgentFor(host: String, standard: String, gesetzt: String? = null, kontakt: String = secKontakt): String? = when {
        // Wikimedia rejects browser identifiers without a browser as a bot (429) and requires in its policy a descriptive identifier with a contact route: app, version
        // and the public project page, no address and no person
        isWikimediaHost(host) -> wikimediaUserAgent()
        isRedditHost(host) -> appUserAgent()
        isEsefHost(host) -> esefUserAgent()
        isSecHost(host) -> gesetzt?.takeIf { isSecUserAgent(it) } ?: secUserAgent(kontakt)
        else -> standard
    }

    // Like userAgentFor, with the address instead of the host name.
    fun userAgentForUrl(adresse: String, standard: String): String? = userAgentFor(hostOf(adresse), standard)
}
