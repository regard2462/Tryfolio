package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the second round of the 0.90 findings (base year note of the reverse DCF card and others). One key per text, placeholders {0}, {1}.
internal object Fassung090Befunde2Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "z.basisjahr" to "Das Startjahr {0} war sehr schwach.",
        "rd.basisjahr" to "Das erste Jahr ({0}) lag weit unter den übrigen. Das Wachstum misst die Erholung von diesem Basisjahr, nicht das Tempo der Firma.",
    )

    private val EN = mapOf(
        "z.basisjahr" to "The starting year {0} was very weak.",
        "rd.basisjahr" to "The first year ({0}) was far below the others. The growth measures the recovery from that base year, not the pace of the company.",
    )
}
