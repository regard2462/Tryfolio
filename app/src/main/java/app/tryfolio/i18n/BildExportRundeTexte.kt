package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Additional texts of the portfolio and heatmap image exports (engine/BildExporte.kt): reference figures, column headers, area, scale, count.
// One key per text, placeholders {0}. The test compares both languages.
internal object BildExportRundeTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Portfolio
        "depot.titel" to "Übungsdepot",
        "depot.positionen" to "Positionen, Anteil am Depotwert",
        "depot.spalteWert" to "Wert",
        "depot.spalteAnteil" to "Anteil",
        "depot.spalteHeute" to "Heute",
        "depot.bargeld" to "Bargeld",
        "depot.wetten" to "Offene Wetten",
        "depot.basiswert" to "{0}, Basiswert {1}",
        "depot.bezugDepot" to "Heute in Prozent vom Depotwert von gestern, mit Bargeld",
        "depot.bezugWertpapiere" to "Nur die Wertpapiere: {0} heute",
        "depot.verlaufIndex" to "Verlauf der Wertpapiere, zeitgewichtet, Beginn = 100",
        "depot.verlaufProzent" to "Verlauf der Wertpapiere, zeitgewichtet, Veränderung seit Beginn",
        "depot.bis" to "{0} bis {1}",
        // Heatmap
        "heat.gruppiertBranche" to "nach Branche",
        "heat.gruppiertRegion" to "nach Region",
        "heat.flaecheMarkt" to "Fläche: Börsenwert",
        "heat.flaecheDepot" to "Fläche: Positionswert im Depot, ohne Hebelprodukte und Wetten",
        "heat.flaecheGleich" to "Fläche: alle gleich groß",
        "heat.flaecheFonds" to "Fläche: Anteil im Fonds",
        "heat.flaecheFondsRest" to "Fläche: Anteil im Fonds. Nicht gezeichnet: {1} ({0} %, keine Veränderung bekannt)",
        "heat.marktAuswahl" to "die {0} größten Aktien",
        "heat.zaehlung" to "{0} von {1} mit Kurs",
        "heat.gleich" to "{0} unverändert",
        "heat.skala" to "Farbe voll ab ±{0} %, stärkere Bewegungen gleich gefärbt",
        "heat.ohneAenderung" to "Dunkelgrau: keine Veränderung bekannt",
        "heat.flaechenAnteil" to "{0} der Fläche",
        "heat.ohneBeschriftung" to "Ohne Beschriftung in der Fläche: {0}",
        "heat.undWeitere" to "und {0} weitere",
    )

    private val EN = mapOf(
        "depot.titel" to "Practice portfolio",
        "depot.positionen" to "Positions, share of portfolio value",
        "depot.spalteWert" to "Value",
        "depot.spalteAnteil" to "Share",
        "depot.spalteHeute" to "Today",
        "depot.bargeld" to "Cash",
        "depot.wetten" to "Open bets",
        "depot.basiswert" to "{0}, underlying {1}",
        "depot.bezugDepot" to "Today in percent of yesterday's portfolio value, incl. cash",
        "depot.bezugWertpapiere" to "Securities only: {0} today",
        "depot.verlaufIndex" to "Securities, time-weighted, start = 100",
        "depot.verlaufProzent" to "Securities, time-weighted, change since start",
        "depot.bis" to "{0} to {1}",
        "heat.gruppiertBranche" to "by industry",
        "heat.gruppiertRegion" to "by region",
        "heat.flaecheMarkt" to "Area: market value",
        "heat.flaecheDepot" to "Area: position value in the portfolio, without leveraged products and bets",
        "heat.flaecheGleich" to "Area: all equal",
        "heat.flaecheFonds" to "Area: share in the fund",
        "heat.flaecheFondsRest" to "Area: share in the fund. Not drawn: {1} ({0} %, no change known)",
        "heat.marktAuswahl" to "the {0} largest stocks",
        "heat.zaehlung" to "{0} of {1} with a price",
        "heat.gleich" to "{0} unchanged",
        "heat.skala" to "Full color from ±{0} %, larger moves look the same",
        "heat.ohneAenderung" to "Dark gray: no change known",
        "heat.flaechenAnteil" to "{0} of the area",
        "heat.ohneBeschriftung" to "Unlabeled in the map: {0}",
        "heat.undWeitere" to "and {0} more",
    )
}
