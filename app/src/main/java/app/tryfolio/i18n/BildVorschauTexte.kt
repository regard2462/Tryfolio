package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the image preview (ui/BildVorschau.kt). One key per text, placeholders {0}; the test compares both languages.
internal object BildVorschauTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    fun alle(deutsch: Boolean): Map<String, String> = if (deutsch) DE else EN

    private val DE = mapOf(
        "herunterladen" to "Herunterladen",
        "abbrechen" to "Abbrechen",
        "teilen" to "Teilen",
        "imOrdner" to "Im Ordner zeigen",
        "schliessen" to "Schließen",
        "gespeichert" to "Gespeichert: {0}",
        "fehler" to "Die Datei konnte nicht geschrieben werden.",
        "bild" to "Vorschau des Bildes",
        // Image exports of chart, portfolio and heatmap
        "chart.knopf" to "Chart als Bild",
        "depot.knopf" to "Depot als Bild",
        "heat.knopf" to "Heatmap als Bild",
        "verbergen" to "Beträge verbergen",
        "fuss.app" to "Tryfolio",
        "fuss.stand" to "Stand {0}",
        "fuss.uebung" to "Übungsdepot",
        "fuss.keine" to "Keine Anlageberatung",
        "chart.quelle" to "Quelle: {0}",
        "chart.leer" to "Keine Kursdaten",
        "depot.titel" to "Depot",
        "depot.heute" to "heute",
        "depot.positionen" to "Größte Positionen",
        "depot.weitere" to "und {0} weitere",
        "heat.steigen" to "{0} steigen",
        "heat.fallen" to "{0} fallen",
        "heat.leer" to "Keine Daten",
    )

    private val EN = mapOf(
        "herunterladen" to "Download",
        "abbrechen" to "Cancel",
        "teilen" to "Share",
        "imOrdner" to "Show in folder",
        "schliessen" to "Close",
        "gespeichert" to "Saved: {0}",
        "fehler" to "The file could not be written.",
        "bild" to "Image preview",
        // Image exports of chart, portfolio and heatmap
        "chart.knopf" to "Chart as image",
        "depot.knopf" to "Portfolio as image",
        "heat.knopf" to "Heatmap as image",
        "verbergen" to "Hide amounts",
        "fuss.app" to "Tryfolio",
        "fuss.stand" to "As of {0}",
        "fuss.uebung" to "Practice portfolio",
        "fuss.keine" to "Not investment advice",
        "chart.quelle" to "Source: {0}",
        "chart.leer" to "No price data",
        "depot.titel" to "Portfolio",
        "depot.heute" to "today",
        "depot.positionen" to "Largest positions",
        "depot.weitere" to "and {0} more",
        "heat.steigen" to "{0} rising",
        "heat.fallen" to "{0} falling",
        "heat.leer" to "No data",
    )
}
