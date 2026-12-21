package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of round 19: reference of the change in the financials sheet (3703), currency of the short overview (3810), notes of the charts.
// One key per text, placeholders {0}, {1}.
object Runde19Texte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, w.toList())

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "bezug.vq" to "gegen Vorquartal",
        "bezug.vj" to "gegen Vorjahr",
        "bezug.vjq" to "gegen Vorjahresquartal",
        "sb.waehrung" to "Kurs, Chart und Ziele in Handelswährung ({0}), jeder Betrag nennt seine Währung.",
        "sb.waehrungOhneZiele" to "Kurs und Chart in Handelswährung ({0}), jeder Betrag nennt seine Währung.",
    )

    private val EN = mapOf(
        "bezug.vq" to "vs previous quarter",
        "bezug.vj" to "vs previous year",
        "bezug.vjq" to "vs same quarter last year",
        "sb.waehrung" to "Price, chart and targets in trading currency ({0}), every amount names its currency.",
        "sb.waehrungOhneZiele" to "Price and chart in trading currency ({0}), every amount names its currency.",
    )
}
