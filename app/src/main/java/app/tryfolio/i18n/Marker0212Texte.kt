package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zu Tryfolio 0.86: Marker-Zeilen der Wertpapierseite. Ein Schluessel je Text, Platzhalter {0}.
internal object Marker0212Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "insider.keine" to "Keine Meldungen",
        "insider.plan" to "Plan nach 10b5-1",
        "briefe.mehr" to "Mehr: {0}",
    )

    private val EN = mapOf(
        "insider.keine" to "No filings",
        "insider.plan" to "10b5-1 plan",
        "briefe.mehr" to "More: {0}",
    )
}
