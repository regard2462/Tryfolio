package app.tryfolio.engine

// Host blocking of the page view for ads and trackers (0.88): requests of the article page to known ad and measurement services
// stay unanswered. The page loads faster and passes on less data. The article itself, its images and fonts
// come from other hosts and are not affected. On by default, can be switched off in the source sheet if a page is not readable
// without its scripts. The list is an own selection of common services, not a filter against content.
object LeserWerbeSperre {
    @Volatile
    var aktiv: Boolean = true

    private val HOSTS = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "googletagservices.com", "googletagmanager.com",
        "google-analytics.com", "adservice.google.com", "adnxs.com", "adsrvr.org", "taboola.com", "outbrain.com", "criteo.com",
        "criteo.net", "scorecardresearch.com", "quantserve.com", "amazon-adsystem.com", "rubiconproject.com", "pubmatic.com",
        "openx.net", "casalemedia.com", "smartadserver.com", "moatads.com", "hotjar.com", "krxd.net", "demdex.net", "bluekai.com",
        "ads-twitter.com", "adform.net", "sharethrough.com", "teads.tv", "zemanta.com", "2mdn.net", "serving-sys.com",
    )

    // Whether the host (or a subdomain of it) is blocked.
    fun isBlocked(host: String?): Boolean {
        val h = host?.lowercase()?.trimEnd('.') ?: return false
        if (h.isEmpty()) return false
        var teil = h
        while (true) {
            if (teil in HOSTS) return true
            val punkt = teil.indexOf('.')
            if (punkt < 0 || teil.indexOf('.', punkt + 1) < 0) return false
            teil = teil.substring(punkt + 1)
        }
    }

    // Whether a request is blocked: only with blocking switched on.
    fun blocksRequest(host: String?): Boolean = aktiv && isBlocked(host)
}
