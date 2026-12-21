package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the complete review 0.79 (part C: holders and globe). One key per text, placeholders {0}, {1}.
internal object Durchsicht079CTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // All keys of one language (the test compares both languages)
    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Share bar of the holders: insiders and the remaining free float (institutions come from kernHalter)
        "hl.insider" to "Insider {0}",
        "hl.rest" to "Übrige {0}",
    )

    private val EN = mapOf(
        "hl.insider" to "Insiders {0}",
        "hl.rest" to "Other {0}",
    )
}

// Quick access in the current language
internal fun dc(key: String, vararg w: String): String = Durchsicht079CTexte.text(I18n.lang == Lang.DE, key, w.toList())
