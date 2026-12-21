package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the customers and suppliers from the 10-K reports (0.83), lines of the Verflechtungen card and sheet on the connection.
// One key per text, placeholders {0}, {1}.
internal object Verflechtung083Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "label.kunde" to "Kunde laut 10-K, automatisch erkannt",
        "label.lieferant" to "Lieferant laut 10-K, automatisch erkannt",
        "quelle" to "SEC, 10-K von {0} ({1})",
        "hinweis.kunde" to "{0} nennt {1} im 10-K {2}, automatisch als Kunde erkannt.",
        "hinweis.lieferant" to "{0} nennt {1} im 10-K {2}, automatisch als Lieferant erkannt.",
        "namensnennung" to "SAMPOQ, 10-K Supply-Chain Graph (CC BY 4.0)",
    )

    private val EN = mapOf(
        "label.kunde" to "Customer per 10-K, automatically detected",
        "label.lieferant" to "Supplier per 10-K, automatically detected",
        "quelle" to "SEC, 10-K of {0} ({1})",
        "hinweis.kunde" to "{0} names {1} in its {2} 10-K, automatically detected as a customer.",
        "hinweis.lieferant" to "{0} names {1} in its {2} 10-K, automatically detected as a supplier.",
        "namensnennung" to "SAMPOQ, 10-K Supply-Chain Graph (CC BY 4.0)",
    )
}
