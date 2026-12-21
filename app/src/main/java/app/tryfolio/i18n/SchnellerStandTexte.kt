package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts on the saved state of a security page (0.81). One key per text; the test compares both languages.
internal object SchnellerStandTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // After „Stand 14:05“ at the price and the chart, as long as the saved state is still shown and the new one is on its way
        "laedt" to "wird aktualisiert",
    )

    private val EN = mapOf(
        "laedt" to "updating",
    )
}
