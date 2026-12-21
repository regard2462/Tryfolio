package app.tryfolio.i18n

// Core lines of the notes below tools and views, 0.78. The method is behind the info symbol.
internal object HinweisTexte {

    fun text(deutsch: Boolean, key: String): String = (if (deutsch) DE else EN)[key] ?: ""

    // Inserts the central short texts into other texts: {Hk} and {hk} (capitalized or lower-case start) for
    // „historisch und hypothetisch“, {hist}, {histPrognose}, {modell} for the whole disclaimer sentences.
    fun einsetzen(deutsch: Boolean, t: String): String {
        if (t.indexOf('{') < 0) return t
        val k = text(deutsch, "kurz")
        return t.replace("{Hk}", k).replace("{hk}", k.replaceFirstChar { it.lowercaseChar() })
            .replace("{hist}", text(deutsch, "hist")).replace("{histPrognose}", text(deutsch, "histPrognose")).replace("{modell}", text(deutsch, "modell"))
    }

    // All keys of one language (the test compares both languages)
    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "titel" to "Methode",
        "kurz" to "Historisch und hypothetisch",
        "hist" to "Historisch und hypothetisch, nur simuliert.",
        "modell" to "Modellrechnung, historisch und hypothetisch.",
        "annahmen" to "Rechnung auf Annahmen, keine Vorhersage.",
        "histPrognose" to "Historisch und hypothetisch, keine Prognose.",
        "zufall" to "Zufallspfade aus den echten Tagen des Zeitraums, keine Prognose.",
        "gleichlauf" to "Je niedriger der Gleichlauf, desto mehr bringt die Streuung.",
    )

    private val EN = mapOf(
        "titel" to "Method",
        "kurz" to "Historical and hypothetical",
        "hist" to "Historical and hypothetical, not actually achieved.",
        "modell" to "Model calculation, historical and hypothetical.",
        "annahmen" to "Based on assumptions, not a forecast.",
        "histPrognose" to "Historical and hypothetical, not a forecast.",
        "zufall" to "Random paths from the real days of the period, not a forecast.",
        "gleichlauf" to "The lower the correlation, the more diversification helps.",
    )
}
