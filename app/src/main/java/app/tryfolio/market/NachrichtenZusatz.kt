package app.tryfolio.market

// [Nachrichten 0.77] Additional news sources. The lists can be filled
// without touching Rss or the loader. QUELLEN come after the built-in sources (same structure as
// Rss.eingebaut). STANDARD_AUS: keys that start switched off. NUR_ANSICHT: keys that appear only in the list
// (no background fetch, not in widgets, notifications and review). KEIN_LESEMODUS: hosts whose
// articles appear only as a headline with link.
//
// [0.81] Bundle „Chips und KI“: feeds on AI and technology, switched off until chosen (source sheet, one switch for the
// whole bundle). Only title, short teaser and link to the source. IEEE Spectrum (spectrum.ieee.org): page read only
// on tap. BBC News: feeds expressly welcome to be embedded. CNBC: personal, non-commercial use.
// The Guardian: RSS for personal, non-commercial purposes according to the terms of use.
//
// [0.84] Seven more feeds (freight, energy and climate, CNBC Europe and Asia, cash.ch, EMA), switched off until chosen. Only
// title, short teaser and link to the source. Terms per feed: The Loadstar permits redistribution of up to three paragraphs with
// attribution. Carbon Brief permits unaltered reuse for non-commercial purposes with name and link. CleanTechnica
// states personal, non-commercial use and offers an RSS page. EMA permits reproduction with attribution.
// cash.ch offers the feed free of charge on its own page. CNBC: personal, non-commercial use. Articles with
// a paywall (The Loadstar, cash.ch) open the original page first, the text is read from the loaded
// page only on tap.
object NachrichtenZusatz {
    // Keys of the bundle „Chips und KI“ (all switched off until chosen)
    val KI_CHIPS: List<String> = listOf("ki-ieee", "ki-bbc", "ki-cnbc", "ki-guardian")

    // Freight, energy and climate, CNBC, cash.ch, EMA (all switched off until chosen)
    val PAKET3: List<String> = listOf("loadstar", "carbon-brief", "cleantechnica", "cnbc-europa", "cnbc-asien", "cash-ch", "ema")

    val QUELLEN: List<Rss.Quelle> = listOf(
        Rss.Quelle("ki-ieee", "IEEE Spectrum", "https://spectrum.ieee.org/feeds/topic/artificial-intelligence.rss", Rss.Kategorie.UNTERNEHMEN, Rss.Anbieter.PRESSE, kurz = "IEEE Spectrum AI", abstandMs = 30 * 60_000L, sprache = "en"),
        Rss.Quelle("ki-bbc", "BBC News", "https://feeds.bbci.co.uk/news/technology/rss.xml", Rss.Kategorie.UNTERNEHMEN, Rss.Anbieter.PRESSE, kurz = "BBC Technology", abstandMs = 15 * 60_000L, sprache = "en"),
        Rss.Quelle("ki-cnbc", "CNBC", "https://www.cnbc.com/id/19854910/device/rss/rss.html", Rss.Kategorie.UNTERNEHMEN, Rss.Anbieter.PRESSE, kurz = "CNBC Technology", abstandMs = 15 * 60_000L, sprache = "en"),
        Rss.Quelle("ki-guardian", "The Guardian", "https://www.theguardian.com/technology/artificialintelligenceai/rss", Rss.Kategorie.UNTERNEHMEN, Rss.Anbieter.PRESSE, kurz = "The Guardian AI", abstandMs = 15 * 60_000L, sprache = "en"),
        Rss.Quelle("loadstar", "The Loadstar", "https://theloadstar.com/feed/", Rss.Kategorie.KONJUNKTUR, Rss.Anbieter.PRESSE, kurz = "The Loadstar", abstandMs = 30 * 60_000L, sprache = "en"),
        Rss.Quelle("carbon-brief", "Carbon Brief", "https://www.carbonbrief.org/feed/", Rss.Kategorie.ROHSTOFFE_DEVISEN, Rss.Anbieter.PRESSE, kurz = "Carbon Brief", abstandMs = 60 * 60_000L, sprache = "en"),
        Rss.Quelle("cleantechnica", "CleanTechnica", "https://cleantechnica.com/feed/", Rss.Kategorie.ROHSTOFFE_DEVISEN, Rss.Anbieter.PRESSE, kurz = "CleanTechnica", abstandMs = 30 * 60_000L, sprache = "en"),
        Rss.Quelle("cnbc-europa", "CNBC", "https://www.cnbc.com/id/19794221/device/rss/rss.html", Rss.Kategorie.MAERKTE, Rss.Anbieter.PRESSE, kurz = "CNBC Europe", abstandMs = 15 * 60_000L, sprache = "en"),
        Rss.Quelle("cnbc-asien", "CNBC", "https://www.cnbc.com/id/19832390/device/rss/rss.html", Rss.Kategorie.MAERKTE, Rss.Anbieter.PRESSE, kurz = "CNBC Asia", abstandMs = 15 * 60_000L, sprache = "en"),
        Rss.Quelle("cash-ch", "cash.ch", "https://www.cash.ch/rss-article.xml", Rss.Kategorie.MAERKTE, Rss.Anbieter.PRESSE, kurz = "cash.ch", abstandMs = 15 * 60_000L, sprache = "de"),
        Rss.Quelle("ema", "European Medicines Agency", "https://www.ema.europa.eu/en/news.xml", Rss.Kategorie.UNTERNEHMEN, Rss.Anbieter.BEHOERDEN, kurz = "EMA", abstandMs = 30 * 60_000L, sprache = "en"),
    )
    val STANDARD_AUS: Set<String> = KI_CHIPS.toSet() + PAKET3.toSet()
    val NUR_ANSICHT: Set<String> = emptySet()
    val KEIN_LESEMODUS: List<String> = emptyList()
}
