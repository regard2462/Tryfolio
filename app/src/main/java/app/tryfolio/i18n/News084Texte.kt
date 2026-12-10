package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte fuer die Nachrichten-Dubletten-Faltung (0.84).
// Ein Schluessel je Text, Platzhalter {0}.
internal object News084Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun weitereQuellen(deutsch: Boolean, anzahl: Int, offen: Boolean): String = when {
        offen -> text(deutsch, "faltung.zuklappen")
        anzahl == 1 -> text(deutsch, "faltung.eine")
        else -> text(deutsch, "faltung.mehrere", anzahl.toString())
    }

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "faltung.eine" to "+1 weitere Quelle",
        "faltung.mehrere" to "+{0} weitere Quellen",
        "faltung.zuklappen" to "Weitere Quellen ausblenden",
    )

    private val EN = mapOf(
        "faltung.eine" to "+1 more source",
        "faltung.mehrere" to "+{0} more sources",
        "faltung.zuklappen" to "Hide more sources",
    )
}
