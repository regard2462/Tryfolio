package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der aktuellen Nachrichten je Thema und Konflikt in Maerkte (0.88). Zweisprachig DE/EN, keine Gedankenstriche, keine Semikolons.
internal object Krieg0912Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "nachrichten" to "Aktuelle Nachrichten",
        "nachrichten.erk" to "Schlagzeilen der letzten {0} Tage aus Google News zu Stichworten des Themas, neueste zuerst. Antippen öffnet den Artikel.",
        "nachrichten.konflikt.erk" to "Schlagzeilen der letzten {0} Tage aus Google News zu diesem Konflikt, neueste zuerst. Antippen öffnet den Artikel.",
        "nachrichten.leer" to "Keine Schlagzeilen geladen",
    )

    private val EN = mapOf(
        "nachrichten" to "Latest news",
        "nachrichten.erk" to "Headlines from the past {0} days from Google News for keywords of the topic, newest first. Tap to open the article.",
        "nachrichten.konflikt.erk" to "Headlines from the past {0} days from Google News on this conflict, newest first. Tap to open the article.",
        "nachrichten.leer" to "No headlines loaded",
    )
}
