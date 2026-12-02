package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Nachbesserung vom 25.11.2026: Reiter News in der Watchlist. Ein Schlüssel je Text.
internal object W25Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "wn.werte" to "Werte",
        "wn.zeile" to "News zur Watchlist",
        "wn.leer" to "Keine Schlagzeilen zu den Werten dieser Liste",
    )

    private val EN = mapOf(
        "wn.werte" to "Assets",
        "wn.zeile" to "Watchlist news",
        "wn.leer" to "No headlines for the assets on this list",
    )
}
