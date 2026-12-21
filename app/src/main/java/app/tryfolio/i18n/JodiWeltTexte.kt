package app.tryfolio.i18n

// Texts on stocks and production per country from the JODI World Database (ui/JodiWeltKarte.kt, engine/JodiWelt.kt). One key
// per text, placeholders {0}, {1} ... for values. Suffix .OEL or .GAS depending on the side.
internal object JodiWeltTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "titel.OEL" to "Öl: Lager nach Land", "titel.GAS" to "Erdgas: Lager nach Land",
        "kern.OEL" to "Rohöllager von {0} Ländern, Mio. Barrel", "kern.GAS" to "Gaslager von {0} Ländern, Mrd. m³",
        "kern.zum" to "{0}, Änderung zum Vorjahresmonat",
        "l.OEL" to "Lager {0}, Mio. Barrel", "l.GAS" to "Lager {0}, Mrd. m³",
        "f.OEL" to "Förderung {0}, Mio. Barrel am Tag", "f.GAS" to "Förderung {0}, Mrd. m³ im Monat",
        "alleL" to "Weitere Länder mit Lagerdaten", "alleF" to "Weitere Länder mit Förderdaten", "laender" to "{0} Länder",
        "info.OEL" to "Monatswerte der Joint Organisations Data Initiative (JODI, Stand {0}), gemeldet von den Ländern selbst.\n\n• Lager: Rohöl am Monatsende\n• Förderung: Rohöl\n• Anteil: an der Summe der meldenden Länder\n• Änderung: gegen denselben Monat des Vorjahres, nur Länder, die in beiden Monaten melden\n\nNicht jedes Land meldet jeden Monat. Die jüngsten Werte können später berichtigt werden.",
        "info.GAS" to "Monatswerte der Joint Organisations Data Initiative (JODI, Stand {0}), gemeldet von den Ländern selbst.\n\n• Lager: Erdgas am Monatsende\n• Förderung: Erdgas im Monat\n• Anteil: an der Summe der meldenden Länder\n• Änderung: gegen denselben Monat des Vorjahres, nur Länder, die in beiden Monaten melden\n\nNicht jedes Land meldet jeden Monat. Die jüngsten Werte können später berichtigt werden.",
        "quelle.OEL" to "JODI-Oil World Database", "quelle.GAS" to "JODI-Gas World Database",
    )

    private val EN = mapOf(
        "titel.OEL" to "Oil: stocks by country", "titel.GAS" to "Natural gas: stocks by country",
        "kern.OEL" to "Crude oil stocks of {0} countries, million barrels", "kern.GAS" to "Gas stocks of {0} countries, bcm",
        "kern.zum" to "{0}, change on the same month a year earlier",
        "l.OEL" to "Stocks {0}, million barrels", "l.GAS" to "Stocks {0}, bcm",
        "f.OEL" to "Production {0}, million barrels a day", "f.GAS" to "Production {0}, bcm a month",
        "alleL" to "More countries with stock data", "alleF" to "More countries with production data", "laender" to "{0} countries",
        "info.OEL" to "Monthly figures of the Joint Organisations Data Initiative (JODI, as of {0}), reported by the countries themselves.\n\n• Stocks: crude oil at month end\n• Production: crude oil\n• Share: of the sum of the reporting countries\n• Change: against the same month a year earlier, only countries that report in both months\n\nNot every country reports every month. The latest figures can be revised later.",
        "info.GAS" to "Monthly figures of the Joint Organisations Data Initiative (JODI, as of {0}), reported by the countries themselves.\n\n• Stocks: natural gas at month end\n• Production: natural gas in the month\n• Share: of the sum of the reporting countries\n• Change: against the same month a year earlier, only countries that report in both months\n\nNot every country reports every month. The latest figures can be revised later.",
        "quelle.OEL" to "JODI-Oil World Database", "quelle.GAS" to "JODI-Gas World Database",
    )
}
