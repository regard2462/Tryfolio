package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Auswahl nach Branche oder Thema in den Nachrichten (0.86) und der Zeile "Nachrichten" in den Trends.
object NewsBranchenTexte {

    private val DE: Map<String, String> = mapOf(
        "bn.pille" to "Branche",
        "bn.titel" to "Branche oder Thema",
        "bn.alle" to "Alle Branchen",
        "bn.zeile" to "Nachrichten",
        "bn.leer" to "Keine Nachrichten zu %s",
    )

    private val EN: Map<String, String> = mapOf(
        "bn.pille" to "Industry",
        "bn.titel" to "Industry or theme",
        "bn.alle" to "All industries",
        "bn.zeile" to "News",
        "bn.leer" to "No news about %s",
    )

    fun t(deutsch: Boolean, key: String, vararg args: Any?): String {
        val m = if (deutsch) DE else EN
        val s = m[key] ?: key
        return if (args.isEmpty()) s else s.replace("%s", args[0].toString())
    }

    fun t(key: String, vararg args: Any?): String = t(I18n.lang == Lang.DE, key, *args)
}
