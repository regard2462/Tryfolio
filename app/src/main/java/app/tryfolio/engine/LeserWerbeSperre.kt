package app.tryfolio.engine

// Host-Sperre der Seitenansicht fuer Werbung und Tracker (0.88): Anfragen der Artikelseite an bekannte Werbe- und Messdienste
// bleiben ohne Antwort. Die Seite laedt schneller und gibt weniger Daten weiter. Der Artikel selbst, seine Bilder und Schriften
// kommen von anderen Rechnern und sind nicht betroffen. Ab Werk an, abschaltbar im Quellenblatt, falls eine Seite ohne ihre
// Skripte nicht lesbar ist. Die Liste ist eine eigene Auswahl gebraeuchlicher Dienste, kein Filter gegen Inhalte.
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

    // Ob der Rechner (oder eine Unterseite davon) gesperrt ist.
    fun gesperrt(host: String?): Boolean {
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

    // Ob eine Anfrage gesperrt wird: nur bei eingeschalteter Sperre.
    fun sperrtAnfrage(host: String?): Boolean = aktiv && gesperrt(host)
}
