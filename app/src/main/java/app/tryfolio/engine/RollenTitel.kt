package app.tryfolio.engine

// Amtsbezeichnungen aus Meldungen der SEC auf Deutsch, wo es eine feste Entsprechung gibt (Organigramme der deutschen Fassung):
// CEO Vorstandsvorsitzender, CFO Finanzvorstand, Chairman Vorsitzender, Director Mitglied des Board. Eingebürgerte Titel ohne feste
// deutsche Entsprechung (Vice President, Managing Director, Executive Chairman) bleiben stehen. Die übrigen Wörter entsprechen
// ExportHilfen.titel, damit PDF und Grafik dieselben Titel gleich übersetzen.
object RollenTitel {
    // Ein Durchlauf: jede Wendung wird einmal ersetzt, die längste zuerst; was schon ersetzt ist, wird nicht noch einmal ersetzt
    private val ERSATZ: Map<String, String> = mapOf(
        "chief executive officer" to "Vorstandsvorsitzender", "ceo" to "Vorstandsvorsitzender",
        "chief financial officer" to "Finanzvorstand", "cfo" to "Finanzvorstand",
        "chief operating officer" to "COO (Betriebschef)", "chief accounting officer" to "Leiter Rechnungswesen",
        "principal accounting officer" to "Leiter Rechnungswesen", "chief legal officer" to "Chefjurist", "clo" to "Chefjurist",
        "general counsel" to "Chefjurist", "gc" to "Chefjurist", "chief technology officer" to "CTO (Technikchef)", "chief compliance officer" to "Compliance-Chef",
        "chairman of the board" to "Vorsitzender des Verwaltungsrats", "chair of the board" to "Vorsitzender des Verwaltungsrats", "chairman" to "Vorsitzender",
        "chairwoman" to "Vorsitzende", "director" to "Mitglied des Verwaltungsrats", "and" to "und",
        "corporate secretary" to "Corporate Secretary", "secretary" to "Corporate Secretary", "sec" to "Corporate Secretary",
        // Bleiben stehen
        "executive chairman" to "Vorsitzender mit operativer Rolle", "executive chair" to "Vorsitz mit operativer Rolle", "independent director" to "Unabhängiges Mitglied des Verwaltungsrats",
        "lead independent director" to "Leitendes unabhängiges Mitglied des Verwaltungsrats", "managing director" to "Managing Director",
        "senior vice president" to "Senior Vice President", "executive vice president" to "Executive Vice President", "vice president" to "Vice President",
        "svp" to "Senior Vice President", "evp" to "Executive Vice President", "vp" to "Vice President", "president" to "Präsident",
    )

    private val MUSTER: Regex = Regex(
        "(?i)\\b(" + ERSATZ.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } + ")\\b",
    )

    private val LEERRAUM = Regex("\\s+")

    fun deutsch(titel: String): String {
        val s = titel.trim()
        if (s.isEmpty()) return s
        return MUSTER.replace(s) { m -> ERSATZ[m.value.lowercase()] ?: m.value }.replace(LEERRAUM, " ").trim().trim(',').trim()
    }
}
