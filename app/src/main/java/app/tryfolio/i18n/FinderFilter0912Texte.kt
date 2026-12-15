package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zu den eigenen Filtern des Aktienfinders (09.12.2026): speichern, umbenennen, loeschen, Alarm. Ein Schluessel je Text,
// Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object FinderFilter0912Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String? {
        var t = (if (deutsch) DE else EN)[key] ?: return null
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w).orEmpty()

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "speichern" to "Filter speichern",
        "name" to "Name",
        "vorsilbe" to "Filter",
        "umbenennen" to "Umbenennen",
        "umbenennen.titel" to "Filter umbenennen",
        "loeschen" to "Löschen",
        "loeschen.titel" to "Filter löschen",
        "loeschen.text" to "„{0}“ und der Alarm dazu werden entfernt.",
        "screener" to "Screener",
        "markt.america" to "USA",
        "markt.germany" to "Deutschland",
        "markt.uk" to "Großbritannien",
        "markt.switzerland" to "Schweiz",
        "markt.japan" to "Japan",
    )

    private val EN = mapOf(
        "speichern" to "Save filter",
        "name" to "Name",
        "vorsilbe" to "Filter",
        "umbenennen" to "Rename",
        "umbenennen.titel" to "Rename filter",
        "loeschen" to "Delete",
        "loeschen.titel" to "Delete filter",
        "loeschen.text" to "“{0}” and its alert will be removed.",
        "screener" to "Screener",
        "markt.america" to "USA",
        "markt.germany" to "Germany",
        "markt.uk" to "United Kingdom",
        "markt.switzerland" to "Switzerland",
        "markt.japan" to "Japan",
    )
}
