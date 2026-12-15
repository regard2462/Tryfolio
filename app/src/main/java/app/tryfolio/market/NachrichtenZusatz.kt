package app.tryfolio.market

// [Nachrichten 0.77] Zusaetzliche Nachrichtenquellen. Die Listen lassen sich fuellen,
// ohne Rss oder den Lader anzufassen. QUELLEN stehen hinter den eingebauten Quellen (gleicher Aufbau wie
// Rss.eingebaut). STANDARD_AUS: Schluessel, die ausgeschaltet beginnen. NUR_ANSICHT: Schluessel, die nur in der Liste
// erscheinen (kein Abruf im Hintergrund, nicht in Widgets, Mitteilungen und Rueckblick). KEIN_LESEMODUS: Rechner, deren
// Artikel nur als Schlagzeile mit Link erscheinen.
//
// [0.81] Buendel „Chips und KI“: Feeds zu KI und Technik, ausgeschaltet bis zur Wahl (Quellenblatt, ein Schalter fuer das
// ganze Buendel). Nur Titel, kurzer Anriss und Link zur Quelle. IEEE Spectrum (spectrum.ieee.org): Seite nur auf Antippen
// gelesen. BBC News: Feeds zum Einbinden ausdruecklich erwuenscht. CNBC: persoenlicher, nicht kommerzieller Gebrauch.
// The Guardian: RSS fuer persoenliche, nicht kommerzielle Zwecke nach den Nutzungsbedingungen.
//
// [0.84] Sieben weitere Feeds (Fracht, Energie und Klima, CNBC Europa und Asien, cash.ch, EMA), ausgeschaltet bis zur Wahl. Nur
// Titel, kurzer Anriss und Link zur Quelle. Bedingungen je Feed: The Loadstar erlaubt Weitergabe bis zu drei Absaetzen mit
// Quellenangabe. Carbon Brief erlaubt unveraenderte Uebernahme zu nicht kommerziellen Zwecken mit Namen und Link. CleanTechnica
// nennt persoenlichen, nicht kommerziellen Gebrauch und bietet eine RSS-Seite an. EMA erlaubt Wiedergabe mit Quellenangabe.
// cash.ch bietet den Feed auf einer eigenen Seite gratis an. CNBC: persoenlicher, nicht kommerzieller Gebrauch. Artikel mit
// Bezahlschranke (The Loadstar, cash.ch) oeffnen zuerst die Originalseite, der Text wird nur auf Antippen aus der geladenen
// Seite gelesen.
object NachrichtenZusatz {
    // Schluessel des Buendels „Chips und KI“ (alle ausgeschaltet bis zur Wahl)
    val KI_CHIPS: List<String> = listOf("ki-ieee", "ki-bbc", "ki-cnbc", "ki-guardian")

    // Fracht, Energie und Klima, CNBC, cash.ch, EMA (alle ausgeschaltet bis zur Wahl)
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
