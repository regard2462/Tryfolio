package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts on "Wer kauft gerade", part 2 (09.12.2026): well-known investors from the 13F and politicians. One key per text,
// placeholders {0}, {1}; the test compares both languages.
internal object WerKauft0912Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String? {
        var t = (if (deutsch) DE else EN)[key] ?: return null
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w).orEmpty()

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "fonds.titel" to "Bekannte Investoren (13F vom {0})",
        "fonds.neu" to "neu",
        "fonds.mehr" to "aufgestockt",
        "pol.titel" to "Politiker, 90 Tage",
        "pol.haus" to "Haus",
        "pol.senat" to "Senat",
        "pol.regierung" to "Regierung",
        "mehr" to "und {0} weitere",
    )

    private val EN = mapOf(
        "fonds.titel" to "Well-known investors (13F of {0})",
        "fonds.neu" to "new",
        "fonds.mehr" to "added",
        "pol.titel" to "Politicians, 90 days",
        "pol.haus" to "House",
        "pol.senat" to "Senate",
        "pol.regierung" to "Administration",
        "mehr" to "and {0} more",
    )
}
