package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of 08.12.2026 (data and tools): price reaction after results, price target history, scenarios, trend regime, error types,
// relative time, IPO filter, recently used tools. One key per text, placeholders {0}, {1}; the test compares both languages.
internal object MarktDaten0812Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Price reaction after results
        "kz.tag7" to "Nach 7 Tagen",
        "kz.tag30" to "Nach 30 Tagen",
        "kz.luecke" to "Eröffnungslücke",
        "kz.umsatz" to "Umsatz gegen Vorjahresquartal",
        "kz.info" to "Alle Werte gegen den letzten Schluss vor der Reaktion. Die Eröffnungslücke ist der Sprung vom Schluss zur Eröffnung am Reaktionstag. 7 und 30 Tage zählen ab dem Reaktionstag.",
        // Price target history and research houses
        "ziel.heute" to "Mittleres Kursziel heute",
        "ziel.vor" to "Mittleres Kursziel vor {0} Monaten",
        "ziel.haeuser" to "{0} Häuser",
        "ziel.info" to "Je Haus zählt das jüngste Kursziel aus den zwölf Monaten vor dem Stichtag. Yahoo liefert nur einen begrenzten Verlauf, ältere Stichtage fehlen deshalb oft.",
        "haus.frueher" to "Frühere Urteile",
        "haus.zeile" to "{0}  {1}",
        // Scenarios in the reverse DCF
        "sz.titel" to "Szenarien",
        "sz.bear" to "Bear, {0} Wachstum",
        "sz.base" to "Base, {0} Wachstum",
        "sz.bull" to "Bull, {0} Wachstum",
        "sz.wert" to "{0} pro Jahr",
        "sz.hoechst" to "Höchstkurs für {0} Rendite",
        "sz.info" to "Der Gewinn wächst über die Laufzeit mit dem Wachstum des Falls, danach gilt das gewählte Ziel-KGV. Base nimmt die Erwartung der Analysten, ohne sie das bisherige Wachstum. Bear und Bull liegen eine Standardabweichung der bisherigen Jahreswachstumsraten ({0} Punkte) darunter und darüber. Die Kursrendite zählt ohne Dividenden, der Höchstkurs rechnet sie mit.",
        "sz.recht" to "Keine Anlageberatung.",
        // Trend regime
        "tr.titel" to "Trendregime",
        "tr.STARK_AUF" to "Starker Aufwärtstrend",
        "tr.AUF" to "Aufwärtstrend",
        "tr.RUECKSETZER" to "Aufwärtstrend mit Rücksetzer",
        "tr.SEITWAERTS" to "Seitwärts",
        "tr.GEGENBEWEGUNG" to "Gegenbewegung im Abwärtstrend",
        "tr.AB" to "Abwärtstrend",
        "tr.STARK_AB" to "Starker Abwärtstrend",
        "tr.info" to "Lage des Kurses zu den Durchschnitten der letzten 20, 50 und 200 Tage und zur Lage von 50 zu 200 Tagen. Das beschreibt die Lage und sagt nichts voraus.",
        // Error types and age of the data
        "fe.pausiert" to "Die Quelle pausiert kurz, weil zu viele Abrufe liefen. Es geht automatisch weiter.",
        "rel.gerade" to "gerade eben",
        "rel.min" to "vor {0} Min.",
        "rel.std" to "vor {0} Std.",
        "rel.gestern" to "gestern",
        "rel.tage" to "vor {0} Tagen",
        "rel.zwischen" to "Zwischengespeichert, Stand {0}. Wiederholt automatisch.",
        // IPO filter
        "ipo.alle" to "Alle",
        "ipo.g100" to "ab 100 Mio. $",
        "ipo.g500" to "ab 500 Mio. $",
        "ipo.g1000" to "ab 1 Mrd. $",
        "ipo.ohneSpac" to "Ohne SPAC",
        "ipo.nurSpac" to "Nur SPAC",
        "ipo.leer" to "Keine Börsengänge für diese Auswahl.",
        // Sectors under Märkte
        "sek.titel" to "Sektoren",
        // Sorting within the sector of the heatmap
        "hm.boersenwert" to "Börsenwert",
        "hm.gewinner" to "Gewinner",
        "hm.verlierer" to "Verlierer",
        "hm.beitrag" to "Beitrag",
        "hm.info" to "Beitrag ist die Bewegung mal Anteil am Börsenwert des Sektors, also wer den Sektor am stärksten bewegt.",
        "hm.leer" to "Keine Werte in dieser Sortierung.",
        // Quarterly calendar
        "qz.merkliste" to "Merkliste",
        "qz.keineAuswahl" to "Keine Termine dieser Auswahl unter {0} Terminen.",
        // Discover in the empty search
        "ent.titel" to "Entdecken",
        "ent.chips" to "Chips und KI",
        "ent.dividende" to "Dividendenklassiker",
        "ent.rohstoffe" to "Rohstoffe und Energie",
        "ent.europa" to "Europäische Schwergewichte",
        "ent.auto" to "Autohersteller",
        "ent.ruestung" to "Rüstung und Luftfahrt",
        "ent.finanz" to "Banken und Zahlungen",
        "ent.pharma" to "Pharma und Gesundheit",
    )

    private val EN = mapOf(
        "kz.tag7" to "After 7 days",
        "kz.tag30" to "After 30 days",
        "kz.luecke" to "Opening gap",
        "kz.umsatz" to "Revenue vs. prior-year quarter",
        "kz.info" to "All values against the last close before the reaction. The opening gap is the jump from that close to the open on the reaction day. 7 and 30 days count from the reaction day.",
        "ziel.heute" to "Average price target today",
        "ziel.vor" to "Average price target {0} months ago",
        "ziel.haeuser" to "{0} firms",
        "ziel.info" to "For each firm, the latest price target from the twelve months before the date counts. Yahoo provides only a limited history, so older dates are often missing.",
        "haus.frueher" to "Earlier ratings",
        "haus.zeile" to "{0}  {1}",
        "sz.titel" to "Scenarios",
        "sz.bear" to "Bear, {0} growth",
        "sz.base" to "Base, {0} growth",
        "sz.bull" to "Bull, {0} growth",
        "sz.wert" to "{0} per year",
        "sz.hoechst" to "Maximum price for {0} return",
        "sz.info" to "Earnings grow over the horizon at the growth of each case, then the chosen target P/E applies. Base uses the analysts' expectation, or past growth without it. Bear and Bull sit one standard deviation of past yearly growth rates ({0} points) below and above. The price return excludes dividends, the maximum price includes them.",
        "sz.recht" to "Not investment advice.",
        "tr.titel" to "Trend regime",
        "tr.STARK_AUF" to "Strong uptrend",
        "tr.AUF" to "Uptrend",
        "tr.RUECKSETZER" to "Uptrend with pullback",
        "tr.SEITWAERTS" to "Sideways",
        "tr.GEGENBEWEGUNG" to "Counter-move in downtrend",
        "tr.AB" to "Downtrend",
        "tr.STARK_AB" to "Strong downtrend",
        "tr.info" to "Position of the price against the 20, 50 and 200 day averages and the position of 50 against 200 days. This describes the position and predicts nothing.",
        "fe.pausiert" to "The source is pausing briefly because too many requests ran. It continues automatically.",
        "rel.gerade" to "just now",
        "rel.min" to "{0} min ago",
        "rel.std" to "{0} h ago",
        "rel.gestern" to "yesterday",
        "rel.tage" to "{0} days ago",
        "rel.zwischen" to "Cached, as of {0}. Retries automatically.",
        "ipo.alle" to "All",
        "ipo.g100" to "from $100M",
        "ipo.g500" to "from $500M",
        "ipo.g1000" to "from $1B",
        "ipo.ohneSpac" to "No SPAC",
        "ipo.nurSpac" to "SPAC only",
        "ipo.leer" to "No offerings for this selection.",
        "sek.titel" to "Sectors",
        "hm.boersenwert" to "Market cap",
        "hm.gewinner" to "Gainers",
        "hm.verlierer" to "Losers",
        "hm.beitrag" to "Contribution",
        "hm.info" to "Contribution is the move times the share of the sector's market cap, so who moves the sector most.",
        "hm.leer" to "No values in this sorting.",
        "qz.merkliste" to "Watchlist",
        "qz.keineAuswahl" to "No dates in this selection among {0} dates.",
        "ent.titel" to "Discover",
        "ent.chips" to "Chips and AI",
        "ent.dividende" to "Dividend classics",
        "ent.rohstoffe" to "Commodities and energy",
        "ent.europa" to "European heavyweights",
        "ent.auto" to "Carmakers",
        "ent.ruestung" to "Defense and aerospace",
        "ent.finanz" to "Banks and payments",
        "ent.pharma" to "Pharma and health",
    )
}
