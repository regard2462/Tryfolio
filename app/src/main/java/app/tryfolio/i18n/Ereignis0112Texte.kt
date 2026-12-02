package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zu Tryfolio 0.86: Ereigniszeilen. Ein Schluessel je Text, Platzhalter {0}.
internal object Ereignis0112Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "eps.nichtVergleichbar" to "{0}, Erwartung nicht vergleichbar",
    )

    private val EN = mapOf(
        "eps.nichtVergleichbar" to "{0}, estimate not comparable",
    )
}
