package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zur logarithmischen Preisachse beim Zeitraum Max (0.86).
internal object LogSkalaTexte {

    fun text(deutsch: Boolean, key: String): String = (if (deutsch) DE else EN)[key] ?: ""

    fun t(key: String): String = text(I18n.lang == Lang.DE, key)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "marke" to "log.",
        "erklaer" to "Die Preisachse wächst in gleichen Prozentschritten (logarithmisch). Gleiche Abstände bedeuten gleiche prozentuale Veränderung, so bleibt auch der frühe Verlauf über Jahrzehnte lesbar.",
    )

    private val EN = mapOf(
        "marke" to "log",
        "erklaer" to "The price axis grows in equal percentage steps (logarithmic). Equal distances mean equal percentage change, so the early years stay readable over decades.",
    )
}
