package app.tryfolio.market

import app.tryfolio.market.Rss.Anbieter
import app.tryfolio.market.Rss.Kategorie
import app.tryfolio.market.Rss.Quelle

// Further feeds (0.88), each feed fetched and read once on 08.12.2026 with a browser identifier, all switched off until chosen
// (RssQuellen.SCHLUESSEL). Shown are only title, link and a teaser of up to ANRISS_PRESSE_MAX characters (ANRISS_KURZ, FeedAnzeige);
// the text of the page is read only on tap. The terms of the providers were read beforehand:
// - New York Times: the page of the RSS feeds permits them for personal use in a reader program and in
//   non-commercial blogs, with attribution. Technology stands next to Business, Economy and Dealbook.
// - Apricitas, Noahpinion and Not Boring are Substack newsletters. Substack's terms of use prohibit
//   reading out the pages with robots but do not name the feed; it is the service's offering for reader programs, which the
//   already built-in Substack blogs use too. One fetch per hour, no full text.
// Not included because the terms could not be read (fetch with 401, 403 or without text): Wall Street Journal, Financial Times
// (new sections), Investor's Business Daily, Alpha Architect, Yardeni. Elm Wealth delivers the feed with about 3 MB, more than the app
// reads per feed. Bilello and Clouded Judgement lack terms of use that deal with the feed.
object RssQuellen0812 {
    private const val MIN = 60_000L

    // Keys whose teaser is shortened to ANRISS_PRESSE_MAX (blogs without full text)
    val ANRISS_KURZ: Set<String> = setOf("blog-apricitas", "blog-noahpinion", "blog-notboring")

    private fun blogSource(s: String, name: String, url: String) =
        Quelle("blog-$s", name, url, Kategorie.BLOGS, Anbieter.BRIEFE, abstandMs = 60 * MIN, volltext = false, sprache = "en")

    fun sourcesOf(): List<Quelle> = listOf(
        Quelle("nyt-technology", "The New York Times", "https://rss.nytimes.com/services/xml/rss/nyt/Technology.xml", Kategorie.UNTERNEHMEN, Anbieter.WELTPRESSE,
            kurz = "NYT", abstandMs = 15 * MIN, gruppe = "nyt", sprache = "en"),
        blogSource("apricitas", "Apricitas Economics", "https://www.apricitas.io/feed"),
        blogSource("noahpinion", "Noahpinion", "https://www.noahpinion.blog/feed"),
        blogSource("notboring", "Not Boring", "https://www.notboring.co/feed"),
    )
}
