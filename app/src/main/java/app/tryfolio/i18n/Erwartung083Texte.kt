package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte 0.83: Schätzungsrevisionen der Analysten (Analysten-Blatt, Bericht) und Kursfaktoren (Rendite und Risiko, Bericht).
// Ein Schlüssel je Text, Platzhalter {0}, {1}.
internal object Erwartung083Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "rev.titel" to "Schätzungsrevisionen",
        "rev.0y" to "Gewinnschätzung, laufendes Jahr",
        "rev.1y" to "Gewinnschätzung, nächstes Jahr",
        "rev.steigend" to "steigend {0}",
        "rev.fallend" to "fallend {0}",
        "rev.gleich" to "unverändert",
        "rev.gleichMit" to "unverändert {0}",
        "rev.hint" to "30 Tage: {0} hoch, {1} runter",
        "rev.verlauf" to "Gewinn je Aktie, Geschäftsjahr {0}",
        "rev.verlaufOhneJahr" to "Gewinn je Aktie",
        "rev.vor" to "vor {0} Tagen",
        "rev.heute" to "heute",
        "rev.z7" to "Revisionen, 7 Tage",
        "rev.z30" to "Revisionen, 30 Tage",
        "rev.zahl" to "{0} hoch, {1} runter",
        "rev.analysten" to "{0} Analysten",
        "rev.erkl" to "Zeigt, wie Analysten ihre Gewinnschätzung (EPS) verändert haben. Eine Revision zählt einen Analysten, der seine Schätzung angehoben (hoch) oder gesenkt (runter) hat. Steigende Schätzungen gelten oft als gutes Zeichen. Das ist keine Prognose und keine Anlageberatung.",
        "rev.berichtHinweis" to "Quelle: Datenanbieter (Analystenschätzungen). Prozent: Gewinnschätzung heute gegen die vor 90 Tagen.",
        "kf.titel" to "Was bewegt den Kurs",
        "kf.index" to "Beta zum {0}",
        "kf.zins" to "Zinsempfindlichkeit",
        "kf.dollar" to "Beta zum Dollar-Index",
        "kf.oel" to "Beta zum Ölpreis",
        "kf.zinsWert" to "{0} % je Prozentpunkt",
        "kf.hint" to "Tagesrenditen, 2 Jahre · R² {0}",
        "kf.kraft.schwach" to "schwach",
        "kf.kraft.mittel" to "mittel",
        "kf.kraft.deutlich" to "deutlich",
        "kf.erkl.index" to "Bewegt sich der {0} an einem Tag um 1 %, bewegte sich die Aktie im Schnitt um {1} %. Beta 1 heißt gleich starke Schwankung wie der Index.",
        "kf.erkl.zins" to "Steigt die Rendite 10-jähriger US-Staatsanleihen um einen Prozentpunkt, bewegte sich die Aktie im Schnitt um {0} %.",
        "kf.erkl.dollar" to "Bewegt sich der Dollar-Index an einem Tag um 1 %, bewegte sich die Aktie im Schnitt um {0} %.",
        "kf.erkl.oel" to "Bewegt sich der Ölpreis (WTI-Future) an einem Tag um 1 %, bewegte sich die Aktie im Schnitt um {0} %.",
        "kf.erkl.rest" to "R² {0} (1,00 wäre vollständig) zeigt, welcher Anteil der Tagesschwankung der Aktie sich so erklären lässt (Aussagekraft {1}). Gerechnet aus {2} Handelstagen der letzten zwei Jahre, jeder Faktor für sich. Rechenergebnis aus der Vergangenheit, keine Vorhersage. Schließen Börse und Faktor zu verschiedenen Zeiten, fällt das Beta eher zu klein aus.",
        "kf.berichtHinweis" to "Beta und Zinsempfindlichkeit aus Tagesrenditen der letzten zwei Jahre, je Faktor einzeln, mit R² als Aussagekraft. Rechenergebnis aus der Vergangenheit, keine Vorhersage.",
        "kf.berichtZeile" to "{0}, R² {1}",
    )

    private val EN = mapOf(
        "rev.titel" to "Estimate revisions",
        "rev.0y" to "EPS estimate, current year",
        "rev.1y" to "EPS estimate, next year",
        "rev.steigend" to "rising {0}",
        "rev.fallend" to "falling {0}",
        "rev.gleich" to "unchanged",
        "rev.gleichMit" to "unchanged {0}",
        "rev.hint" to "30 days: {0} up, {1} down",
        "rev.verlauf" to "Earnings per share, fiscal year {0}",
        "rev.verlaufOhneJahr" to "Earnings per share",
        "rev.vor" to "{0} days ago",
        "rev.heute" to "today",
        "rev.z7" to "Revisions, 7 days",
        "rev.z30" to "Revisions, 30 days",
        "rev.zahl" to "{0} up, {1} down",
        "rev.analysten" to "{0} analysts",
        "rev.erkl" to "Shows how analysts changed their earnings estimate (EPS). A revision counts one analyst who raised (up) or cut (down) the estimate. Rising estimates are often read as a good sign. This is not a forecast and not investment advice.",
        "rev.berichtHinweis" to "Source: data provider (analyst estimates). Percent: estimate today against the estimate 90 days ago.",
        "kf.titel" to "What moves the price",
        "kf.index" to "Beta to the {0}",
        "kf.zins" to "Rate sensitivity",
        "kf.dollar" to "Beta to the dollar index",
        "kf.oel" to "Beta to the oil price",
        "kf.zinsWert" to "{0}% per percentage point",
        "kf.hint" to "Daily returns, 2 years · R² {0}",
        "kf.kraft.schwach" to "weak",
        "kf.kraft.mittel" to "moderate",
        "kf.kraft.deutlich" to "clear",
        "kf.erkl.index" to "When the {0} moves 1% in a day, the stock moved {1}% on average. Beta 1 means the same swings as the index.",
        "kf.erkl.zins" to "When the yield of 10-year US Treasuries rises by one percentage point, the stock moved {0}% on average.",
        "kf.erkl.dollar" to "When the dollar index moves 1% in a day, the stock moved {0}% on average.",
        "kf.erkl.oel" to "When the oil price (WTI future) moves 1% in a day, the stock moved {0}% on average.",
        "kf.erkl.rest" to "R² {0} (1.00 would be complete) shows which share of the stock's daily swings this explains (strength {1}). Calculated from {2} trading days of the last two years, each factor on its own. A result calculated from the past, not a forecast. When the exchange and the factor close at different times, beta tends to come out too small.",
        "kf.berichtHinweis" to "Beta and rate sensitivity from daily returns of the last two years, each factor on its own, with R² as strength. A result calculated from the past, not a forecast.",
        "kf.berichtZeile" to "{0}, R² {1}",
    )
}
