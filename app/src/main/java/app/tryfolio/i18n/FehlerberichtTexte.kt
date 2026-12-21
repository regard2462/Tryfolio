package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the error report page (profile, about, at the very bottom). One key per text, placeholders {0}; the test compares both languages.
object FehlerberichtTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "titel" to "Fehlerbericht",
        "hinweis" to "Wird nur auf diesem Gerät erstellt und nie automatisch gesendet. Ohne Depot, Beträge, Namen und Schlüssel.",
        "teilen" to "Teilen",
        "speichern" to "Als Datei speichern",
        "kopieren" to "In die Zwischenablage kopieren",
        "leeren" to "Protokoll leeren",
        "kopiert" to "Bericht kopiert",
        "gespeichert" to "Bericht gespeichert",
        "geleert" to "Protokoll geleert",
        "beschreibung" to "Bericht, {0} Zeilen",
    )

    private val EN = mapOf(
        "titel" to "Error report",
        "hinweis" to "Created on this device only and never sent automatically. No portfolio, amounts, names or keys.",
        "teilen" to "Share",
        "speichern" to "Save as file",
        "kopieren" to "Copy to clipboard",
        "leeren" to "Clear log",
        "kopiert" to "Report copied",
        "gespeichert" to "Report saved",
        "geleert" to "Log cleared",
        "beschreibung" to "Report, {0} lines",
    )
}
