package app.tryfolio.i18n

// Texts on the tab Rueckblick Top 20 in the stock finder (0.84). Placeholders {0}, {1} for values.
internal object FinderTop20Texte {

    fun text(deutsch: Boolean, k: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[k] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "chip" to "Rückblick Top 20",
        "kern" to "Von {1} Top-20-Depots seit {3} liegen {0} vor dem S&P 500, im Mittel {2} pro Jahr.",
        "kernOhne" to "Von {1} Top-20-Depots seit {3} liegen {0} vor dem S&P 500.",
        "stand" to "Stand {0}",
        "laedt" to "Kurse werden geladen ({0} von {1})",
        "raster" to "Raster",
        "liste" to "Liste",
        "seitKauf" to "Seit Kauf",
        "proJahr" to "Pro Jahr",
        "skalaKauf" to "Differenz zum S&P 500 in Punkten, seit Kauf",
        "skalaJahr" to "Differenz zum S&P 500 in Punkten pro Jahr, ab einem Jahr Haltedauer",
        "alle" to "Alle",
        "mehr" to "Mehr anzeigen",
        "blattTitel" to "Top 20 vom {0}",
        "blattKauf" to "Kauf am {0}",
        "depot" to "Top 20",
        "spx" to "S&P 500",
        "msci" to "MSCI World",
        "differenz" to "Differenz zum S&P 500",
        "proJahrZeile" to "Differenz pro Jahr",
        "werte" to "Die 20 Werte",
        "spalteGewicht" to "Gewicht",
        "spalteRendite" to "Rendite",
        "spalteDifferenz" to "Differenz",
        "keineDaten" to "Keine Daten",
        "hinweis" to "Keine Anlageberatung. Vergangenheit ist keine Prognose. Nicht mehr gehandelte Werte (Delisting) fehlen in den Daten, daher fallen Ergebnisse eher zu gut aus.",
    )

    private val EN = mapOf(
        "chip" to "Top 20 history",
        "kern" to "Of {1} top 20 portfolios since {3}, {0} are ahead of the S&P 500, {2} per year on average.",
        "kernOhne" to "Of {1} top 20 portfolios since {3}, {0} are ahead of the S&P 500.",
        "stand" to "As of {0}",
        "laedt" to "Loading prices ({0} of {1})",
        "raster" to "Grid",
        "liste" to "List",
        "seitKauf" to "Since purchase",
        "proJahr" to "Per year",
        "skalaKauf" to "Difference to the S&P 500 in points, since purchase",
        "skalaJahr" to "Difference to the S&P 500 in points per year, from one year of holding",
        "alle" to "All",
        "mehr" to "Show more",
        "blattTitel" to "Top 20 of {0}",
        "blattKauf" to "Bought on {0}",
        "depot" to "Top 20",
        "spx" to "S&P 500",
        "msci" to "MSCI World",
        "differenz" to "Difference to the S&P 500",
        "proJahrZeile" to "Difference per year",
        "werte" to "The 20 stocks",
        "spalteGewicht" to "Weight",
        "spalteRendite" to "Return",
        "spalteDifferenz" to "Difference",
        "keineDaten" to "No data",
        "hinweis" to "Not investment advice. Past performance is not a forecast. Delisted stocks are missing from the data, so the results may look too good.",
    )
}
