package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Heatmap eines ETFs, dessen Liste vom Anbieter oder vom US-Zwilling stammt. Ein Schluessel je Text, Platzhalter {0}, {1};
// der Test vergleicht beide Sprachen.
internal object EtfAnbieterTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "hm.standAnbieter" to "Bestand laut {0}, Stand {1}",
        "hm.indexGleich" to "gleicher Index",
        "hm.indexAehnlich" to "ähnlicher Index",
        "hm.naeherung" to "Näherung über {0} ({1})",
        "hm.standNaeherung" to "Näherung über {0} ({2}), Bestand laut SEC N-PORT, Stand {1}",
    )

    private val EN = mapOf(
        "hm.standAnbieter" to "Holdings per {0}, as of {1}",
        "hm.indexGleich" to "same index",
        "hm.indexAehnlich" to "similar index",
        "hm.naeherung" to "Approximation via {0} ({1})",
        "hm.standNaeherung" to "Approximation via {0} ({2}), holdings per SEC N-PORT, as of {1}",
    )
}
