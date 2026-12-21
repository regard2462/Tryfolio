package app.tryfolio.market

// Matching of a company to the names in a register (trials, recalls): name smoothing as for the FDA, plus
// per register a small list of known subsidiaries and brands. Better no hit than a wrong one.
object RegisterName {

    // Name of the company and known subsidiaries, normalized. The list per register maps normalized company names (or
    // their first one or two words) to further names.
    fun namesOf(firma: String, alias: Map<String, List<String>>): List<String> {
        val n = Fda.normal(firma)
        if (n.isBlank()) return emptyList()
        val kurz = n.split(' ').take(2).joinToString(" ")
        return (listOf(n) + (alias[n] ?: alias[kurz] ?: alias[n.substringBefore(' ')]).orEmpty()).distinct()
    }

    // Uppercase without accents and punctuation, "&" as AND, single spaces, one space at the front and back.
    fun text(s: String): String {
        val roh = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKD)
            .replace(app.tryfolio.engine.Muster.re("\\p{M}"), "").uppercase().replace("&", " AND ")
        return " " + roh.replace(Regex("[^A-Z0-9]+"), " ").trim() + " "
    }

    // Search term for the register: the first two words of a name.
    fun searchTerms(namen: List<String>): List<String> = namen.map { it.split(' ').take(2).joinToString(" ") }.distinct()

    private val TOCHTER = listOf(" SUBSIDIARY ", " AFFILIATE ", " DIVISION ", " BRAND ", " COMPANY OF ", " UNIT ")

    // Whether a register name matches one of the names. Equal or with the name as start of the words always counts, likewise
    // „... a subsidiary of <NAME>“. With enthaelt the name also counts in the middle of the register name („AMERICAN HONDA MOTOR“).
    // A company with „KGaA“ in the register name does not belong to a name without „KGaA“ („Merck“ versus „Merck KGaA“).
    fun fitsTo(registerName: String, namen: List<String>, enthaelt: Boolean = false): Boolean {
        val t = text(registerName)
        if (t.isBlank()) return false
        val f = Fda.normal(registerName)
        return namen.any { n ->
            if (n.isBlank()) return@any false
            if (t.contains(" KGAA ") && !n.contains("KGAA")) return@any false
            f == n || f.startsWith("$n ") || (enthaelt && t.contains(" $n ")) ||
                (TOCHTER.any { t.contains(it) } && t.contains(" OF $n "))
        }
    }
}
