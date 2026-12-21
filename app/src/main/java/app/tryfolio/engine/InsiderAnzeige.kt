package app.tryfolio.engine

import app.tryfolio.market.Nahestehend

// Display of names and functions from the SEC filings. The names are already brought into the display form
// („Arthur D Levinson“) when read, here only the uniform spelling is added. Functions: complete truncated final words
// (the SEC field holds 30 characters), spell out abbreviations, translate in the German version.
object InsiderAnzeige {

    private val LEERRAUM = Regex("\\s+")

    // Name as in mandates and reports: single initials with a period („Timothy D. Cook“); companies stay.
    fun person(p: String): String {
        if (Nahestehend.ist(p)) return Nahestehend.anzeige(p)
        val t = p.trim().replace(LEERRAUM, " ")
        if (t.isEmpty() || Runde9a.istGesellschaft(t)) return t
        val teile = t.split(' ').map { w -> if (w.length == 1 && w[0].isLetter()) "$w." else w }
        return Runde9a.namenSchreibweise(teile.joinToString(" "))
    }

    // Words that SEC functions can end with; a truncated final word is completed with one of them if only one fits.
    private val ENDWOERTER = listOf(
        "Officer", "President", "Executive", "Operating", "Financial", "Accounting", "Resources", "Technology", "Administrative",
        "Counsel", "Secretary", "Treasurer", "Controller", "Development", "Marketing", "Information", "Strategy", "Compliance",
        "Commercial", "Legal", "Chairman", "Director", "Manager", "Affairs", "Relations", "Operations", "Engineering", "Science",
        "Sciences", "Products", "Services", "Business", "International", "Corporate", "Principal", "Chief", "Senior", "General",
    )

    // The SEC field holds 30 characters: a function that ends mid-word at this length gets the word back.
    fun vervollstaendigt(titel: String): String {
        val t = titel.trim().replace(LEERRAUM, " ")
        if (t.length < 27) return t
        val i = t.lastIndexOf(' ')
        val letztes = if (i < 0) t else t.substring(i + 1)
        if (letztes.length < 2 || ENDWOERTER.any { it.equals(letztes, true) }) return t
        val treffer = ENDWOERTER.filter { it.startsWith(letztes, ignoreCase = true) }
        val wort = treffer.singleOrNull() ?: return t
        return (if (i < 0) "" else t.substring(0, i + 1)) + wort
    }

    private val KUERZEL = mapOf(
        "CEO" to "Chief Executive Officer", "CFO" to "Chief Financial Officer", "COO" to "Chief Operating Officer",
        "CTO" to "Chief Technology Officer", "CAO" to "Chief Accounting Officer", "CLO" to "Chief Legal Officer",
        "CIO" to "Chief Information Officer", "CMO" to "Chief Marketing Officer", "CHRO" to "Chief Human Resources Officer",
    )
    private val KUERZEL_MUSTER = Regex("\\b(" + KUERZEL.keys.joinToString("|") + ")\\b")

    // Function in the app's language: completed, abbreviations spelled out (CFO, SVP, EVP, GC), translated into German.
    fun titel(roh: String, de: Boolean): String {
        val t = KUERZEL_MUSTER.replace(vervollstaendigt(roh)) { KUERZEL.getValue(it.value) }
        if (t.isEmpty()) return t
        val aus = ExportHilfen.titel(t, de)
        return if (de) deutschNachbessern(aus) else aus
    }

    // The office titles of the org charts say "Mitglied des Board"; in SEC filings it is the Verwaltungsrat (board of directors).
    private val DE_NACH = listOf(
        Regex("\\bMitglied des Board\\b") to "Mitglied des Verwaltungsrats",
        Regex("\\bGovernment Affairs\\b") to "Regierungsbeziehungen",
        Regex("\\b10 ?% ?Owner\\b", RegexOption.IGNORE_CASE) to "Großaktionär ab 10 %",
    )

    private fun deutschNachbessern(s: String): String = DE_NACH.fold(s) { x, (m, z) -> m.replace(x, z) }

    // Function from the filing; if it is missing, the role (S, F, A, N) is written out in words. A bare "Director" is translated in the German version.
    fun titelOderRolle(titel: String, rolleText: String, de: Boolean): String =
        if (titel.isNotBlank()) titel(titel, de) else if (de && rolleText == "Director") titel(rolleText, de) else rolleText
}
