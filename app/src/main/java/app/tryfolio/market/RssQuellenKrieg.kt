package app.tryfolio.market

import app.tryfolio.market.Rss.Anbieter
import app.tryfolio.market.Rss.Kategorie
import app.tryfolio.market.Rss.Quelle

// Reiter „Krieg“ der Nachrichten (0.88): Feeds zu Krieg und bewaffneten Konflikten, je Feed am 10.12.2026 mit Browser-Kennung
// einmal abgerufen und gelesen. Anders als die Feeds seit 0.77 beginnen sie eingeschaltet, damit die Kategorie nicht leer
// ist (Rss.STANDARD_AUS enthaelt sie nicht; einzeln im Quellenblatt abschaltbar). Nur Titel, kurzer Anriss und Link zur Quelle;
// der Artikel oeffnet auf der Originalseite.
// Feeds mit gemischtem Inhalt (Weltnachrichten, Ausland) behalten nur Meldungen, die von Krieg oder bewaffnetem Konflikt handeln
// (nurKonflikt, engine/KriegStichwoerter). Bedingungen: die Rubriken von BBC, The Guardian, DW, France 24, Sky News, ZDFheute, Deutschlandfunk und
// tagesschau.de gehoeren zu Haeusern, deren andere Rubriken die App schon liest (gleiche Lage wie dort, persoenlicher, nicht
// kommerzieller Gebrauch im Feed-Leser, Quellenangabe). Al Jazeera steht schon als Feed „aljazeera“ (Sender) und wird nicht doppelt angelegt.
object RssQuellenKrieg {
    private const val MIN = 60_000L

    private fun q(
        s: String, name: String, url: String, gruppe: String, kurz: String = name, minuten: Long = 15, sprache: String = "en", nurKonflikt: Boolean = true,
    ) = Quelle(
        "krieg-$s", name, url, Kategorie.KRIEG, Anbieter.KRIEG, kurz = kurz, abstandMs = minuten * MIN, gruppe = gruppe,
        sprache = sprache, nurKonflikt = nurKonflikt,
    )

    // Schluessel aller Feeds dieser Liste
    val SCHLUESSEL: Set<String> by lazy { quellen().mapTo(LinkedHashSet()) { it.schluessel } }

    fun quellen(): List<Quelle> = gemeinsam() + zusatz()

    // Feeds beider Fassungen
    private fun gemeinsam(): List<Quelle> = listOf(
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

    // Weitere Feeds dieser Rubrik
    private fun zusatz(): List<Quelle> = emptyList()
}
