package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte des Artikelblatts (Wikipedia-Artikel im Abschnitt Informationen). Ein Schluessel je Text, Platzhalter {0}; der Test vergleicht beide Sprachen.
internal object WikiArtikelTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "lesen" to "Ganzen Artikel lesen",
        "browser" to "Im Browser lesen",
        "laedt" to "Artikel wird geladen",
        "fehler" to "Der Artikel ließ sich nicht laden.",
        "gesperrt" to "Wikipedia hat die Abrufe vorübergehend begrenzt. Später erneut öffnen.",
        "leer" to "Zu diesem Artikel liegt kein Text vor.",
        "erneut" to "Erneut laden",
        "quelle" to "Wikipedia, „{0}“ (CC BY-SA 4.0), als Text ohne Bilder, Tabellen und Einzelnachweise",
        "autoren" to "Autoren und Versionen",
    )

    private val EN = mapOf(
        "lesen" to "Read full article",
        "browser" to "Read in browser",
        "laedt" to "Loading article",
        "fehler" to "The article could not be loaded.",
        "gesperrt" to "Wikipedia has temporarily limited requests. Open again later.",
        "leer" to "There is no text for this article.",
        "erneut" to "Load again",
        "quelle" to "Wikipedia, “{0}” (CC BY-SA 4.0), as text without images, tables and references",
        "autoren" to "Authors and revisions",
    )
}
