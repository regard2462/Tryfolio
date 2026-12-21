package app.tryfolio.market

import app.tryfolio.market.Rss.Anbieter
import app.tryfolio.market.Rss.Kategorie
import app.tryfolio.market.Rss.Quelle

// Tab „Krieg“ of the news (0.88): feeds on war and armed conflicts, each feed fetched and read once on 10.12.2026
// with a browser identifier. Unlike the feeds since 0.77 they start switched on, so that the category is not
// empty (Rss.STANDARD_AUS does not contain them; can be switched off individually in the source sheet). Only title, short teaser and link to the source;
// the article opens on the original page.
// Feeds with mixed content (world news, foreign affairs) keep only reports that deal with war or armed conflict
// (nurKonflikt, engine/KriegStichwoerter). Terms: the sections of BBC, The Guardian, DW, France 24, Sky News, ZDFheute, Deutschlandfunk and
// tagesschau.de belong to outlets whose other sections the app already reads (same situation as there, personal, non-commercial
// use in the feed reader, attribution). Al Jazeera already exists as feed „aljazeera“ (broadcaster) and is not created twice.
object RssQuellenKrieg {
    private const val MIN = 60_000L

    private fun q(
        s: String, name: String, url: String, gruppe: String, kurz: String = name, minuten: Long = 15, sprache: String = "en", nurKonflikt: Boolean = true,
    ) = Quelle(
        "krieg-$s", name, url, Kategorie.KRIEG, Anbieter.KRIEG, kurz = kurz, abstandMs = minuten * MIN, gruppe = gruppe,
        sprache = sprache, nurKonflikt = nurKonflikt,
    )

    // Keys of all feeds of this list
    val SCHLUESSEL: Set<String> by lazy { sourcesOf().mapTo(LinkedHashSet()) { it.schluessel } }

    fun sourcesOf(): List<Quelle> = sharedPart() + extrasOf()

    // Feeds of both versions
    private fun sharedPart(): List<Quelle> = listOf(
        q("tagesschau-ausland", "tagesschau.de", "https://www.tagesschau.de/ausland/index~rss2.xml", "tagesschau", "tagesschau", minuten = 10, sprache = "de"),
        q("bbc-welt", "BBC News", "https://feeds.bbci.co.uk/news/world/rss.xml", "bbc", "BBC"),
        q("bbc-nahost", "BBC News", "https://feeds.bbci.co.uk/news/world/middle_east/rss.xml", "bbc", "BBC"),
        q("bbc-europa", "BBC News", "https://feeds.bbci.co.uk/news/world/europe/rss.xml", "bbc", "BBC"),
        q("bbc-afrika", "BBC News", "https://feeds.bbci.co.uk/news/world/africa/rss.xml", "bbc", "BBC"),
        q("guardian-ukraine", "The Guardian", "https://www.theguardian.com/world/ukraine/rss", "guardian", "Guardian"),
        q("guardian-nahost", "The Guardian", "https://www.theguardian.com/world/middleeast/rss", "guardian", "Guardian"),
        q("dw-welt", "DW", "https://rss.dw.com/rdf/rss-en-world", "dw", "DW"),
        q("zdf-politik", "ZDFheute", "https://www.zdfheute.de/rss/zdf/nachrichten/politik", "zdf", "ZDF", sprache = "de"),
        q("dlf-politik", "Deutschlandfunk", "https://www.deutschlandfunk.de/politikportal-100.rss", "dlf", "DLF", sprache = "de"),
        q("france24-nahost", "France 24", "https://www.france24.com/en/middle-east/rss", "france24", "France 24"),
        q("france24-europa", "France 24", "https://www.france24.com/en/europe/rss", "france24", "France 24"),
        q("france24-afrika", "France 24", "https://www.france24.com/en/africa/rss", "france24", "France 24"),
        q("sky-welt", "Sky News", "https://feeds.skynews.com/feeds/rss/world.xml", "sky", "Sky"),
    )

    // Further feeds of this section
    private fun extrasOf(): List<Quelle> = emptyList()
}
