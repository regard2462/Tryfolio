package app.tryfolio.plattform

// Embedded browser for MarketWatch articles and the financial knowledge on the computer (WebBaustein of the desktop version).
// On Android the web view does that, here there is nothing to load.
object WebBaustein {
    val groesseMb: Int = 0
    fun isNeeded(link: String): Boolean = false
    val installiert: Boolean get() = true
    suspend fun installIt(fortschritt: (Float) -> Unit): Boolean = true
    suspend fun openArticle(link: String, titel: String): Boolean = false
    val artikelGeladen: Boolean = false
    val artikelOffen: Boolean = false
    suspend fun articleParagraphs(): List<String>? = null
}
