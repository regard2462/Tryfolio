package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the collapsed block „Unternehmen“ on the security page: title, summary line and the names of the
// topics in it. One key per text, placeholders {0}, {1} for values.
internal object UnternehmenTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // In the app's language
    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, w.toList())

    // Summary line: number and names of the topics with data
    fun unter(deutsch: Boolean, themen: List<String>): String =
        text(deutsch, if (themen.size == 1) "unter.eins" else "unter.mehr", listOf(themen.size.toString(), themen.joinToString(", ")))

    fun unter(themen: List<String>): String = unter(I18n.lang == Lang.DE, themen)

    // All keys of one language (the test compares both languages)
    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "titel" to "Unternehmen",
        "unter.eins" to "{0} Thema: {1}",
        "unter.mehr" to "{0} Themen: {1}",
        "t.STANDORTE" to "Standorte",
        "t.GESCHICHTE" to "Geschichte",
        "t.AUFTRAG" to "Auftragsbestand",
        "t.PRUEFER" to "Prüfer",
        "t.RECHT" to "Rechtsstreit",
        "t.ENTLASSUNGEN" to "Entlassungen",
        "t.PATENTE" to "Patente",
        "t.EMISSIONEN" to "Emissionen",
        "t.STAATSGELD" to "Staatsgeld",
    )

    private val EN = mapOf(
        "titel" to "Company",
        "unter.eins" to "{0} topic: {1}",
        "unter.mehr" to "{0} topics: {1}",
        "t.STANDORTE" to "Locations",
        "t.GESCHICHTE" to "History",
        "t.AUFTRAG" to "Backlog",
        "t.PRUEFER" to "Auditor",
        "t.RECHT" to "Litigation",
        "t.ENTLASSUNGEN" to "Layoffs",
        "t.PATENTE" to "Patents",
        "t.EMISSIONEN" to "Emissions",
        "t.STAATSGELD" to "Government money",
    )
}
