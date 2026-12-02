package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte des aufgeklappten Artikels im Abschnitt Informationen. Ein Schluessel je Text, Platzhalter {0}; der Test vergleicht beide Sprachen.
internal object WikiArtikelTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "link" to "Wikipedia",
        "ganz" to "Ganzen Artikel lesen",
        "laedt" to "Artikel wird geladen",
        "stand" to "Artikelstand {0}. Zahlen darin können älter sein als die Kennzahlen dieser Seite.",
        "stand.leer" to "Zahlen im Auszug können älter sein als die Kennzahlen dieser Seite.",
    )

    private val EN = mapOf(
        "link" to "Wikipedia",
        "ganz" to "Read full article",
        "laedt" to "Loading article",
        "stand" to "Article as of {0}. Figures in it can be older than the figures on this page.",
        "stand.leer" to "Figures in the excerpt can be older than the figures on this page.",
    )
}
