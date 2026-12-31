package app.tryfolio.engine

// Which links the app shows itself (0.68): web pages yes; files, downloads, login,
// payment and stores open externally.
object AppLinkRegel {
    private val dateiEndungen = listOf(
        ".pdf", ".zip", ".apk", ".aab", ".csv", ".xlsx", ".xls", ".ods", ".json", ".xml", ".txt",
        ".dmg", ".msi", ".exe", ".deb", ".rpm", ".gz", ".tgz", ".7z",
    )
    private val externeRechner = listOf(
        "github.com", "githubusercontent.com", "buymeacoffee.com", "x.com", "twitter.com",
        "play.google.com", "apps.apple.com", "accounts.google.com",
    )
    private val kontoTeile = setOf(
        "login", "signin", "sign-in", "signup", "sign-up", "register", "registration", "account",
        "accounts", "settings", "oauth", "auth", "apikey", "api-key", "app-passwords",
    )

    // Path without protocol and host, without query and anchor, lower case
    private fun pathFor(adresse: String): String {
        val ohneProtokoll = adresse.substringAfter("://")
        val i = ohneProtokoll.indexOf('/')
        if (i < 0) return ""
        return ohneProtokoll.substring(i).substringBefore('#').substringBefore('?').lowercase()
    }

    fun opensInApp(link: String): Boolean {
        val a = WissenQuellen.addressFrom(link) ?: return false
        val pf = pathFor(a)
        if (dateiEndungen.any { pf.endsWith(it) }) return false
        val host = WissenQuellen.fundProvider(a)
        if (externeRechner.any { host == it || host.endsWith(".$it") }) return false
        if (pf.split('/').any { it in kontoTeile }) return false
        return true
    }
}
