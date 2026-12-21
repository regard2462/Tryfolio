package app.tryfolio.plattform

// Embedded browser for MarketWatch articles and the financial knowledge on the computer (WebBaustein of the desktop version).
// On Android the web view does that, here there is nothing to load.
object WebBaustein {
    val groesseMb: Int = 0
    fun noetig(link: String): Boolean = false
    val installiert: Boolean get() = true
    suspend fun installieren(fortschritt: (Float) -> Unit): Boolean = true
    suspend fun artikelOeffnen(link: String, titel: String): Boolean = false
    val artikelGeladen: Boolean = false
    val artikelOffen: Boolean = false
    suspend fun artikelText(): List<String>? = null
}
