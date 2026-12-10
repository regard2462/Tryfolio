package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zu den Versionsstaenden (09.12.2026): frueherer Stand von Kurszielen, Prognosemarkt-Wahrscheinlichkeiten und Makrowerten.
// Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Versionen0912Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String? {
        var t = (if (deutsch) DE else EN)[key] ?: return null
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w).orEmpty()

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // "vor 27 Tagen 1,92 $"; bei einem Tag die Einzahl
    fun vor(tage: Long, wert: String): String = if (tage == 1L) t("vor.eins", wert) else t("vor.tage", tage.toString(), wert)

    private val DE = mapOf(
        "vor.eins" to "vor 1 Tag {0}",
        "vor.tage" to "vor {0} Tagen {1}",
        "revidiert" to "revidiert von {0} auf {1}",
        "kursziel" to "Kursziel im Mittel {0}",
        "weltJahr" to "Weltwachstum {0}: {1}",
    )

    private val EN = mapOf(
        "vor.eins" to "1 day ago {0}",
        "vor.tage" to "{0} days ago {1}",
        "revidiert" to "revised from {0} to {1}",
        "kursziel" to "Average price target {0}",
        "weltJahr" to "World growth {0}: {1}",
    )
}
