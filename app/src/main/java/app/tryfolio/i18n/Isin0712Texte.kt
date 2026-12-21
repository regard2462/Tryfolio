package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of 07.12.2026 (0.88): ISIN and WKN in the sheet of one's own bonds, rating of the issuer country in the government bond sheet.
// One key per text, placeholders {0}; the test compares both languages.
internal object Isin0712Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "wkn" to "WKN",
        "wknInfo" to "Die WKN steht in deutschen ISIN (DE000) an den Stellen sechs bis elf. Andere Länder vergeben keine WKN.",
        "rating" to "Rating {0}",
        "ratingHint" to "{0}, Quelle Wikipedia",
    )

    private val EN = mapOf(
        "wkn" to "WKN",
        "wknInfo" to "The WKN is part of German ISINs (DE000), characters six to eleven. Other countries do not issue a WKN.",
        "rating" to "Rating {0}",
        "ratingHint" to "{0}, source Wikipedia",
    )
}
