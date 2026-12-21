package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of 09.12.2026 (F2): marking of an overweighted security when only buying more and third-party cost flat fee below 0.01 %.
// One key per text, placeholders {0}; the test compares both languages.
internal object Leistung0912Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String? {
        var t = (if (deutsch) DE else EN)[key] ?: return null
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w).orEmpty()

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "um.uebergew" to "übergewichtet",
        "um.uebergew.hint" to "wird nicht verkauft",
        "fee.klein" to "Feste Pauschale je Order, hier unter {0} des Gegenwerts",
    )

    private val EN = mapOf(
        "um.uebergew" to "overweight",
        "um.uebergew.hint" to "not sold",
        "fee.klein" to "Flat fee per order, here under {0} of the order value",
    )
}
