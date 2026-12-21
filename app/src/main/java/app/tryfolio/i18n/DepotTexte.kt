package app.tryfolio.i18n

// Texts on portfolio, Analytics and the portfolio tools, 0.78. One key per text, placeholders {0}, {1} ... for values.
internal object DepotTexte {

    fun text(deutsch: Boolean, key: String, w: List<String>): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // All keys of one language (the test compares both languages)
    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Tool list: titles of the bundles with several tools
        "wb.DEPOTCHECK" to "Depot-Check",
        "wb.RENDITE" to "Rendite",
        "wb.GEWICHTUNG" to "Gewichtung",
        "wb.SPAREN" to "Sparen",
        "wb.STRATEGIEN" to "Strategien",
        "wb.MAERKTE" to "Langfristig",
        "wb.ANALYSTEN" to "Analysten",
        "wb.OPTIONEN" to "Optionen",
        // Portfolio history
        "dv.zeitgewichtet" to "Pro Jahr (zeitgewichtet)",
        "dv.geldgewichtet" to "Rendite pro Jahr (geldgewichtet)",
        "dv.alle" to "Alle in der Aktivität",
        // Investor profile
        "ap.zuVerkaeufenUnter" to "Gewinnfaktor und Durchschnitt im Depotverlauf",
        // Diversification
        "st.globus" to "Mein Depot im Globus",
        "st.globusUnter" to "Karte, Vergleich mit dem Weltindex, Land je Aktie",
        "st.etfEuro" to "Kosten deiner ETFs pro Jahr, etwa",
        // Presidential documents
        "pd.info" to "Executive Orders, Proklamationen und Memoranden des US-Präsidenten aus den letzten zwölf Monaten, aus dem Federal Register. Ein Bezug zu einem Wertpapier steht nur da, wenn der Titel die Firma oder ein Erzeugnis der Branche nennt.",
        // Wealth building
        "wl.prozentStart" to "Anteil am Startwert",
        // Dividends
        "div.vorSteuern" to "vor Steuern {0}",
        "div.termineUnter" to "Ex-Tage und Zahltage aller Werte",
        // What if
        "sz.umrechnung" to "nur Umrechnung",
        "sz.crash" to "Währungsschock im Crash-Test",
        "sz.crashUnter" to "Alle Fremdwährungen, Stärke wählbar",
    )

    private val EN = mapOf(
        "wb.DEPOTCHECK" to "Portfolio check",
        "wb.RENDITE" to "Returns",
        "wb.GEWICHTUNG" to "Weighting",
        "wb.SPAREN" to "Saving",
        "wb.STRATEGIEN" to "Strategies",
        "wb.MAERKTE" to "Long term",
        "wb.ANALYSTEN" to "Analysts",
        "wb.OPTIONEN" to "Options",
        "dv.zeitgewichtet" to "Per year (time-weighted)",
        "dv.geldgewichtet" to "Return per year (money-weighted)",
        "dv.alle" to "All in activity",
        "ap.zuVerkaeufenUnter" to "Profit factor and averages in the portfolio history",
        "st.globus" to "My portfolio on the globe",
        "st.globusUnter" to "Map, comparison with the world index, country per stock",
        "st.etfEuro" to "Costs of your ETFs per year, about",
        "pd.info" to "Executive orders, proclamations and memoranda of the US president from the last twelve months, from the Federal Register. A link to a security appears only when the title names the company or a product of its industry.",
        "wl.prozentStart" to "Share of the start value",
        "div.vorSteuern" to "before taxes {0}",
        "div.termineUnter" to "Ex-dates and payment dates of all stocks",
        "sz.umrechnung" to "conversion only",
        "sz.crash" to "Currency shock in the crash test",
        "sz.crashUnter" to "All foreign currencies, strength adjustable",
    )
}
