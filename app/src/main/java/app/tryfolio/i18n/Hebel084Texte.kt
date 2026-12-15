package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zu Hebelprodukten auf der Watchlist (0.84). Ein Schlüssel je Text.
internal object Hebel084Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "hb.kopf" to "Hebelprodukte",
        "hb.abgelaufen" to "Abgelaufen",
        "hb.analyse.eins" to "1 Hebelprodukt zählt in der Analyse nicht mit",
        "hb.analyse.viele" to "{0} Hebelprodukte zählen in der Analyse nicht mit",
    )

    private val EN = mapOf(
        "hb.kopf" to "Leverage products",
        "hb.abgelaufen" to "Expired",
        "hb.analyse.eins" to "1 leverage product is not part of the analysis",
        "hb.analyse.viele" to "{0} leverage products are not part of the analysis",
    )
}
