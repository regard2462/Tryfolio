package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of round 20: period of the net figure of the insider filings (3951), counting of the overall direction (3950).
// One key per text, placeholders {0}, {1}.
object Runde20Texte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, w.toList())

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "netto.jahr" to "in 12 Monaten",
        "gsr.indikatoren" to "{0} Indikatoren, verwandte zählen zusammen als ein Signal",
    )

    private val EN = mapOf(
        "netto.jahr" to "in 12 months",
        "gsr.indikatoren" to "{0} indicators, related ones count together as one signal",
    )
}
