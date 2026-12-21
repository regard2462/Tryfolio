package app.tryfolio.i18n

// Texts on the random portfolios in the stock finder's backtest, 0.78, rewritten in 0.81. Placeholders {0}, {1} for values.
internal object FinderZufallTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "kopf" to "Rückblick {0} bis {1}",
        "titel" to "Zufallsdepots",
        "finderNetto" to "Finder nach Kosten",
        "proJahr" to "pro Jahr",
        "uniNdx" to "Nasdaq-100 Schnitt",
        "kern" to "Im Rückblick lag der Finder vor {0} von {1} ausgelosten Depots aus {2} Aktien desselben Index. Statistisch nicht gesichert.",
        "gegenUeber" to "Gegen den {0} ist das ein Vorsprung von {1} Prozentpunkten pro Jahr.",
        "gegenUnter" to "Gegen den {0} ist das ein Rückstand von {1} Prozentpunkten pro Jahr: Der Finder schlägt den Index nicht.",
        "mitte" to "Ausgeloste Depots, Mitte {0}",
        "finder" to "Finder {0}",
        "indexMarke" to "{0} {1}",
        "info" to "Zum Vergleich lost die App {0} Zufallsdepots mit je {1} gleich gewichteten Aktien aus demselben Index aus und zieht monatlich neu (über {2} Monate). 90 % brachten {3} bis {4} pro Jahr.\n\n• Durchgezogene Linie: Top 20 des Finders nach Kosten. Gestrichelte Linie: Vergleichsindex.\n• Zufallsdepots rechnen ohne Kosten, das macht den Vergleich für den Finder streng.\n• Der Anteil gilt nach Kosten.\n• Ein einzelner Zeitraum reicht nicht als statistischer Beweis.\n\nRückrechnung, keine Prognose.",
        "infoNaeherung" to "Der Anteil ist aus den gespeicherten Stufen der Verteilung genähert.",
    )

    private val EN = mapOf(
        "kopf" to "Backtest {0} to {1}",
        "titel" to "Random portfolios",
        "finderNetto" to "Finder after costs",
        "proJahr" to "per year",
        "uniNdx" to "Nasdaq-100 average",
        "kern" to "In the backtest the finder beat {0} of {1} drawn portfolios of {2} stocks from the same index. Not statistically confirmed.",
        "gegenUeber" to "Against the {0} that is a lead of {1} percentage points per year.",
        "gegenUnter" to "Against the {0} that is a shortfall of {1} percentage points per year: the finder does not beat the index.",
        "mitte" to "Drawn portfolios, median {0}",
        "finder" to "Finder {0}",
        "indexMarke" to "{0} {1}",
        "info" to "For comparison, the app draws {0} random portfolios of {1} equally weighted stocks from the same index and redraws monthly (over {2} months). 90% earned {3} to {4} per year.\n\n• Solid line: the finder's 20 stocks with the most points, after costs. Dashed line: comparison index.\n• Random portfolios are calculated without costs, which makes the comparison strict for the finder.\n• The share is after costs.\n• One period alone is no statistical proof.\n\nHistorical and hypothetical, not a forecast.",
        "infoNaeherung" to "The share is estimated from the stored steps of the distribution.",
    )
}
