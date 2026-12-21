package app.tryfolio.i18n

// Short texts of the rule check (0.79): region in the profile, weighting suggestion. One key per text, placeholders {0}, {1}.
internal object RegelTexte {
    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    private val DE = mapOf(
        "auf" to "{0} auf {1}",
        "rendite" to "Rendite pro Jahr",
    )

    private val EN = mapOf(
        "auf" to "{0} to {1}",
        "rendite" to "Return per year",
    )
}
