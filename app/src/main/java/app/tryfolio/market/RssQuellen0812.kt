package app.tryfolio.market

import app.tryfolio.market.Rss.Anbieter
import app.tryfolio.market.Rss.Kategorie
import app.tryfolio.market.Rss.Quelle

// Weitere Feeds (0.88), je Feed am 08.12.2026 mit Browser-Kennung einmal abgerufen und gelesen, alle ausgeschaltet bis zur Wahl
// (RssQuellen.SCHLUESSEL). Angezeigt werden nur Titel, Link und ein Anriss bis ANRISS_PRESSE_MAX Zeichen (ANRISS_KURZ, FeedAnzeige);
// der Text der Seite wird erst auf Tipp gelesen. Die Bedingungen der Anbieter wurden vorher gelesen:
// - New York Times: Die Seite der RSS-Feeds erlaubt sie fuer den persoenlichen Gebrauch in einem Leseprogramm und in
//   nicht kommerziellen Blogs, mit Quellenangabe. Technology steht zu Business, Economy und Dealbook.
// - Apricitas, Noahpinion und Not Boring sind Substack-Newsletter. Die Nutzungsbedingungen von Substack verbieten das
//   Auslesen der Seiten mit Robotern, nennen den Feed aber nicht; er ist das Angebot des Dienstes fuer Leseprogramme, das auch die
//   schon eingebauten Substack-Blogs nutzen. Ein Abruf je Stunde, kein Volltext.
// Nicht aufgenommen, weil die Bedingungen nicht lesbar waren (Abruf mit 401, 403 oder ohne Text): Wall Street Journal, Financial Times
// (neue Bereiche), Investor's Business Daily, Alpha Architect, Yardeni. Elm Wealth liefert den Feed mit rund 3 MB, mehr als die App
// je Feed liest. Bei Bilello und Clouded Judgement fehlen Nutzungsbedingungen, die den Feed behandeln.
object RssQuellen0812 {
    private const val MIN = 60_000L

    // Schluessel, deren Anriss auf ANRISS_PRESSE_MAX gekuerzt wird (Blogs ohne Volltext)
    val ANRISS_KURZ: Set<String> = setOf("blog-apricitas", "blog-noahpinion", "blog-notboring")

    private fun blog(s: String, name: String, url: String) =
        Quelle("blog-$s", name, url, Kategorie.BLOGS, Anbieter.BRIEFE, abstandMs = 60 * MIN, volltext = false, sprache = "en")

    fun quellen(): List<Quelle> = listOf(
        Quelle("nyt-technology", "The New York Times", "https://rss.nytimes.com/services/xml/rss/nyt/Technology.xml", Kategorie.UNTERNEHMEN, Anbieter.WELTPRESSE,
            kurz = "NYT", abstandMs = 15 * MIN, gruppe = "nyt", sprache = "en"),
        blog("apricitas", "Apricitas Economics", "https://www.apricitas.io/feed"),
        blog("noahpinion", "Noahpinion", "https://www.noahpinion.blog/feed"),
        blog("notboring", "Not Boring", "https://www.notboring.co/feed"),
    )
}
