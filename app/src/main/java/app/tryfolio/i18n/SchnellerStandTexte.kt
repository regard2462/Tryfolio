package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zum gespeicherten Stand einer Wertpapierseite (0.81). Ein Schluessel je Text; der Test vergleicht beide Sprachen.
internal object SchnellerStandTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Hinter „Stand 14:05“ am Kurs und am Chart, solange der gespeicherte Stand noch angezeigt wird und der neue unterwegs ist
        "laedt" to "wird aktualisiert",
    )

    private val EN = mapOf(
        "laedt" to "updating",
    )
}
