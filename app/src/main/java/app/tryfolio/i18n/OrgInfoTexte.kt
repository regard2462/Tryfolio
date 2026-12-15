package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte des Infoblatts zu einem Kasten der Organigramme (0.81). Ein Schluessel je Text, Platzhalter {0} fuer Werte.
internal object OrgInfoTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // In der Sprache der App
    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, w.toList())

    // Alle Schluessel einer Sprache (der Test vergleicht beide Sprachen)
    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "leer" to "Kein eindeutiger Artikel gefunden",
        "keine" to "Keine Beschreibung gefunden",
        "konzern" to "Beschreibung des Konzerns {0}",
        "suche.wikidata" to "Suche in Wikidata",
        "suche" to "Suche in Wikipedia",
        "suche.wert" to "Öffnen",
        "spaeter" to "Wikipedia ist gerade nicht erreichbar. Später erneut versuchen.",
        "webseite" to "Webseite",
        "verband" to "Verband",
        "quelle.wikipedia" to "Wikipedia-Autoren, „{0}“ (CC BY-SA 4.0, gekürzt)",
    )

    private val EN = mapOf(
        "leer" to "No unambiguous article found",
        "keine" to "No description found",
        "konzern" to "Description of the group {0}",
        "suche.wikidata" to "Search Wikidata",
        "suche" to "Search Wikipedia",
        "suche.wert" to "Open",
        "spaeter" to "Wikipedia is not reachable right now. Try again later.",
        "webseite" to "Website",
        "verband" to "Association",
        "quelle.wikipedia" to "Wikipedia authors, “{0}” (CC BY-SA 4.0, shortened)",
    )
}
