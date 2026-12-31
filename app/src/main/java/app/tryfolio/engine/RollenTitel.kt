package app.tryfolio.engine

// Official titles from SEC filings in German where there is a fixed equivalent (org charts of the German version):
// CEO Vorstandsvorsitzender, CFO Finanzvorstand, Chairman Vorsitzender, Director Mitglied des Board. Naturalized titles without a fixed
// German equivalent (Vice President, Managing Director, Executive Chairman) are left as they are. The remaining words match
// ExportHilfen.titel, so that PDF and chart translate the same titles alike.
object RollenTitel {
    // One pass: each phrase is replaced once, the longest first; what has already been replaced is not replaced again
    private val ERSATZ: Map<String, String> = mapOf(
        "chief executive officer" to "Vorstandsvorsitzender", "ceo" to "Vorstandsvorsitzender",
        "chief financial officer" to "Finanzvorstand", "cfo" to "Finanzvorstand",
        "chief operating officer" to "COO (Betriebschef)", "chief accounting officer" to "Leiter Rechnungswesen",
        "principal accounting officer" to "Leiter Rechnungswesen", "chief legal officer" to "Chefjurist", "clo" to "Chefjurist",
        "general counsel" to "Chefjurist", "gc" to "Chefjurist", "chief technology officer" to "CTO (Technikchef)", "chief compliance officer" to "Compliance-Chef",
        "chairman of the board" to "Vorsitzender des Verwaltungsrats", "chair of the board" to "Vorsitzender des Verwaltungsrats", "chairman" to "Vorsitzender",
        "chairwoman" to "Vorsitzende", "director" to "Mitglied des Verwaltungsrats", "and" to "und",
        "corporate secretary" to "Corporate Secretary", "secretary" to "Corporate Secretary", "sec" to "Corporate Secretary",
        // Left as they are
        "executive chairman" to "Vorsitzender mit operativer Rolle", "executive chair" to "Vorsitz mit operativer Rolle", "independent director" to "Unabhängiges Mitglied des Verwaltungsrats",
        "lead independent director" to "Leitendes unabhängiges Mitglied des Verwaltungsrats", "managing director" to "Managing Director",
        "senior vice president" to "Senior Vice President", "executive vice president" to "Executive Vice President", "vice president" to "Vice President",
        "svp" to "Senior Vice President", "evp" to "Executive Vice President", "vp" to "Vice President", "president" to "Präsident",
    )

    private val MUSTER: Regex = Regex(
        "(?i)\\b(" + ERSATZ.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } + ")\\b",
    )

    private val LEERRAUM = Regex("\\s+")

    fun inGerman(titel: String): String {
        val s = titel.trim()
        if (s.isEmpty()) return s
        return MUSTER.replace(s) { m -> ERSATZ[m.value.lowercase()] ?: m.value }.replace(LEERRAUM, " ").trim().trim(',').trim()
    }
}
