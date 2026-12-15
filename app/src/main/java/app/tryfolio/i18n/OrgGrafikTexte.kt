package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Organigramm-Grafik (0.80). Ein Schluessel je Text, Platzhalter {0} fuer Werte.
internal object OrgGrafikTexte {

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
        "icon" to "Als Grafik",
        "export" to "Als SVG exportieren",
        "weitere" to "Weitere {0}",
        "weniger" to "Weniger",
        "kante.eigner" to "Eigentümer",
        "kante.waehlt" to "wählt",
        "kante.bestellt" to "bestellt",
        "kante.fuehrt" to "führt",
        "kante.kontrolliert" to "kontrolliert",
        "kante.beaufsichtigt" to "beaufsichtigt",
    )

    private val EN = mapOf(
        "icon" to "As chart",
        "export" to "Export as SVG",
        "weitere" to "{0} more",
        "weniger" to "Less",
        "kante.eigner" to "Owner",
        "kante.waehlt" to "elects",
        "kante.bestellt" to "appoints",
        "kante.fuehrt" to "manages",
        "kante.kontrolliert" to "oversees",
        "kante.beaufsichtigt" to "supervises",
    )
}
