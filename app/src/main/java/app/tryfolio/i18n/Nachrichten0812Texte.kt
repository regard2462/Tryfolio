package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zu Nachrichten und Berichten (0.88): Feeds finden, Bot-Pruefung im Lesemodus, Deutung der Bewegungen im Rueckblick,
// Prognosemaerkte zu einem Wert, Morgenbericht und Wochenvorschau, Promo-Schalter, Werbesperre und Stufenansicht der Quellen.
// Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Nachrichten0812Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Eigene Feeds
        "feed.abgewiesen" to "Die Seite weist automatische Abrufe ab. Die App umgeht das nicht.",
        "feed.gefunden" to "Feed gefunden bei {0}, {1} Schlagzeilen.",
        // Lesemodus
        "bot.meldung" to "Die Seite verlangt eine Prüfung gegen automatische Zugriffe. Die App umgeht sie nicht. Im Browser öffnen.",
        // Rueckblick
        "bew.sigma" to "{0}-fache übliche Tagesschwankung",
        "bew.art.analyst" to "Analysten",
        "bew.art.ausblick" to "Ausblick",
        "bew.art.zahlen" to "Quartalszahlen",
        "bew.art.uebernahme" to "Übernahme",
        "bew.art.regulierung" to "Regulierung",
        "bew.art.kapital" to "Kapitalmaßnahme",
        "bew.art.produkt" to "Produkt",
        "bew.art.auftrag" to "Auftrag",
        // Prognosemaerkte je Wert
        "pw.reiter" to "Zu {0}",
        "pw.leer" to "Keine passenden Märkte gefunden.",
        "pw.hinweis" to "Treffer der offenen Suche bei Polymarket. Sie nennen den Firmennamen oder das Kürzel im Titel. Sport, kleine und entschiedene Märkte fehlen.",
        "pw.zeile" to "Prognosemärkte",
        "pw.zeile.eins" to "{0} Markt bei Polymarket",
        "pw.zeile.viele" to "{0} Märkte bei Polymarket",
        // Morgenbericht und Wochenvorschau
        "bericht.morgen" to "Morgenbericht melden",
        "bericht.woche" to "Wochenvorschau melden",
        "bericht.hinweis" to "Morgenbericht werktags ab 8 Uhr: Futures und Termine des Tages. Wochenvorschau montags: Termine der Woche. Beide nur mit Inhalt, ab Werk aus.",
        "morgen.titel" to "Morgenbericht",
        "woche.titel" to "Wochenvorschau",
        "morgen.futures" to "Futures: {0}",
        "morgen.heute" to "Heute: {0}",
        "morgen.fed" to "Fed-Zinsentscheid",
        "morgen.ezb" to "EZB-Zinsentscheid",
        "morgen.cpi" to "US-Inflation",
        "morgen.boe" to "BoE-Zinsentscheid",
        "morgen.boj" to "BoJ-Zinsentscheid",
        "morgen.snb" to "SNB-Zinsentscheid",
        "morgen.zahlen" to "Zahlen von {0}",
        "woche.zeile" to "{0}: {1}",
        // Nachrichten
        "promo.schalter" to "Promo und Werbung ausblenden",
        "promo.info" to "Blendet Schlagzeilen aus, die nach Titel und Herausgeber Werbung, Kauflisten oder Ratgeber sind. Ab Werk aus. Sport und Unterhaltung bleiben, sie stehen weiter unter Alle.",
        "promo.zahl" to "{0} Schlagzeilen betroffen",
        "promo.zahl.eins" to "{0} Schlagzeile betroffen",
        "sperre.schalter" to "Werbung in der Seitenansicht sperren",
        "sperre.info" to "Die Seitenansicht lädt keine bekannten Werbe- und Messdienste. Der Artikel selbst bleibt unberührt. Bei einer Seite, die so nicht lädt, ausschalten.",
        "stufe.haus" to "Nach Haus",
        "stufe.rang" to "Nach Rang",
        "stufe.flaggschiff" to "Agenturen und Leitmedien",
        "stufe.amtlich" to "Notenbanken und Behörden",
        "stufe.presse" to "Presse und Sender",
        "stufe.analysen" to "Analysen und Blogs",
        "stufe.portale" to "Portale und Sonstige",
        // Insider
        "insider.fenster" to "Andere Fenster: Der Simulator rechnet mit zehn Tagen (wählbar bis 30), die seltenen Käufe zählen drei Käufer in einer Woche.",
    )

    private val EN = mapOf(
        "feed.abgewiesen" to "The site rejects automated requests. The app does not work around that.",
        "feed.gefunden" to "Feed found at {0}, {1} headlines.",
        "bot.meldung" to "The page asks for a check against automated access. The app does not work around it. Open in browser.",
        "bew.sigma" to "{0} times the usual daily swing",
        "bew.art.analyst" to "Analysts",
        "bew.art.ausblick" to "Outlook",
        "bew.art.zahlen" to "Earnings",
        "bew.art.uebernahme" to "Deal",
        "bew.art.regulierung" to "Regulation",
        "bew.art.kapital" to "Capital action",
        "bew.art.produkt" to "Product",
        "bew.art.auftrag" to "Contract",
        "pw.reiter" to "On {0}",
        "pw.leer" to "No matching markets found.",
        "pw.hinweis" to "Results of the open search at Polymarket. They name the company or ticker in the title. Sports, small and decided markets are left out.",
        "pw.zeile" to "Prediction markets",
        "pw.zeile.eins" to "{0} market at Polymarket",
        "pw.zeile.viele" to "{0} markets at Polymarket",
        "bericht.morgen" to "Notify with morning report",
        "bericht.woche" to "Notify with week preview",
        "bericht.hinweis" to "Morning report on weekdays from 8 am: futures and the day's events. Week preview on Mondays: events of the week. Both only with content, off by default.",
        "morgen.titel" to "Morning report",
        "woche.titel" to "Week preview",
        "morgen.futures" to "Futures: {0}",
        "morgen.heute" to "Today: {0}",
        "morgen.fed" to "Fed rate decision",
        "morgen.ezb" to "ECB rate decision",
        "morgen.cpi" to "US inflation",
        "morgen.boe" to "BoE rate decision",
        "morgen.boj" to "BoJ rate decision",
        "morgen.snb" to "SNB rate decision",
        "morgen.zahlen" to "Earnings of {0}",
        "woche.zeile" to "{0}: {1}",
        "promo.schalter" to "Hide promo and ads",
        "promo.info" to "Hides headlines that look like ads, buy lists or advice pieces by title and publisher. Off by default. Sports and entertainment stay, they remain under All.",
        "promo.zahl" to "{0} headlines affected",
        "promo.zahl.eins" to "{0} headline affected",
        "sperre.schalter" to "Block ads in the page view",
        "sperre.info" to "The page view does not load known ad and measurement services. The article itself stays untouched. Turn it off for a page that does not load this way.",
        "stufe.haus" to "By house",
        "stufe.rang" to "By rank",
        "stufe.flaggschiff" to "Agencies and leading media",
        "stufe.amtlich" to "Central banks and agencies",
        "stufe.presse" to "Press and broadcasters",
        "stufe.analysen" to "Analysis and blogs",
        "stufe.portale" to "Portals and other",
        "insider.fenster" to "Other windows: the simulator uses ten days (selectable up to 30), the rare buys count three buyers in one week.",
    )
}
