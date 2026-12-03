package app.tryfolio.engine

import app.tryfolio.market.Nahestehend

// Anzeige von Namen und Funktionen aus den Meldungen der SEC. Die Namen sind beim Lesen schon in die Anzeigeform
// („Arthur D Levinson“) gebracht, hier kommt nur die einheitliche Schreibweise dazu. Funktionen: abgeschnittene Endwoerter
// ergaenzen (das Feld der SEC fasst 30 Zeichen), Abkuerzungen ausschreiben, in der deutschen Fassung uebersetzen.
object InsiderAnzeige {

    private val LEERRAUM = Regex("\\s+")

    // Name wie in Mandaten und Berichten: einzelne Anfangsbuchstaben mit Punkt („Timothy D. Cook“); Gesellschaften bleiben.
    fun person(p: String): String {
        if (Nahestehend.ist(p)) return Nahestehend.anzeige(p)
        val t = p.trim().replace(LEERRAUM, " ")
        if (t.isEmpty() || Runde9a.istGesellschaft(t)) return t
        val teile = t.split(' ').map { w -> if (w.length == 1 && w[0].isLetter()) "$w." else w }
        return Runde9a.namenSchreibweise(teile.joinToString(" "))
    }

    // Woerter, mit denen Funktionen der SEC enden koennen; ein abgeschnittenes Endwort wird damit ergaenzt, wenn nur eines passt.
    private val ENDWOERTER = listOf(
        "Officer", "President", "Executive", "Operating", "Financial", "Accounting", "Resources", "Technology", "Administrative",
        "Counsel", "Secretary", "Treasurer", "Controller", "Development", "Marketing", "Information", "Strategy", "Compliance",
        "Commercial", "Legal", "Chairman", "Director", "Manager", "Affairs", "Relations", "Operations", "Engineering", "Science",
        "Sciences", "Products", "Services", "Business", "International", "Corporate", "Principal", "Chief", "Senior", "General",
    )

    // Das Feld der SEC fasst 30 Zeichen: Eine Funktion, die in dieser Laenge mitten im Wort endet, bekommt das Wort zurueck.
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

    // Funktion in der Sprache der App: ergaenzt, Abkuerzungen ausgeschrieben (CFO, SVP, EVP, GC), deutsch uebersetzt.
    fun titel(roh: String, de: Boolean): String {
        val t = KUERZEL_MUSTER.replace(vervollstaendigt(roh)) { KUERZEL.getValue(it.value) }
        if (t.isEmpty()) return t
        val aus = ExportHilfen.titel(t, de)
        return if (de) deutschNachbessern(aus) else aus
    }

    // Die Amtsbezeichnungen der Organigramme sagen "Mitglied des Board"; bei Meldungen der SEC steht der Verwaltungsrat.
    private val DE_NACH = listOf(
        Regex("\\bMitglied des Board\\b") to "Mitglied des Verwaltungsrats",
        Regex("\\bGovernment Affairs\\b") to "Regierungsbeziehungen",
        Regex("\\b10 ?% ?Owner\\b", RegexOption.IGNORE_CASE) to "Großaktionär ab 10 %",
    )

    private fun deutschNachbessern(s: String): String = DE_NACH.fold(s) { x, (m, z) -> m.replace(x, z) }

    // Funktion der Meldung; fehlt sie, steht die Rolle (S, F, A, N) in Worten. Ein blosses "Director" wird in der deutschen Fassung uebersetzt.
    fun titelOderRolle(titel: String, rolleText: String, de: Boolean): String =
        if (titel.isNotBlank()) titel(titel, de) else if (de && rolleText == "Director") titel(rolleText, de) else rolleText
}
