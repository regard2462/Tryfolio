package app.tryfolio.market

// Make company names from various sources comparable (share class, listing suffix, par value and legal form
// removed); used for search terms at Yahoo and Google News and for name comparisons.
object Firmenname {

    // Suffix at the end of a Yahoo or Nasdaq name that does not belong to the company: ADR and listing suffixes
    // ("Sponsored", "Registered", "NY Reg", "- New York Re...", "ADR"/"ADS"), "ORD ..." including par value and
    // "Common Stock", "Capital Stock", "Ordinary Shares".
    private val US_ZUSATZ = Regex(
        "(?i)\\s*-\\s*new york re.*$|\\s+ny reg.*$|\\s+sponsored.*$|\\s+registered.*$|\\s+ad[rs]\\b.*$|\\s+ord\\b.*$" +
            "|,?\\s+(?:common|capital|ordinary)\\s+(?:stock|shares?)\\b.*$",
    )

    // Par value at the end: only with a currency sign or code or decimal separator ("$0.25", "EUR0.07", "3.5P",
    // "0,10"); bare whole numbers as in "Phillips 66" belong to the name.
    private val NENNWERT = Regex("(?i)[\\s,]+(?:\\$|eur|usd|gbp)\\d[\\d.,]*[a-z]?\\.?$|[\\s,]+\\d+[.,]\\d+[a-z]?\\.?$")

    // Share class at the end: "Class B", "Cl. B", "Series B", "ser. B", "ser.", "Vz", "Vzo", "St", "Namen-Akt.",
    // "Inhaber", "Inh.", "Nam." and a single class letter (A, B, C, I, N, P, R, S), but not after
    // "&" or "and" ("Seven & i").
    private val GATTUNG = Regex(
        "(?i),?\\s+(?:class|cl|series|ser)\\.?\\s+\\w\\.?(?=\\s*$)|,?\\s+(?:vzo|vz\\.?|st\\.?|ser\\.?)\\s*$" +
            "|,?\\s+(?:namen-akt\\.?|inhaber|inh\\.?|nam\\.?)\\s*$|,?\\s+(?<!&\\s)(?<!\\band\\s)[abcinprs]\\s*$",
    )

    // Legal form at the end: Inc, Corp, Co, Ltd, PLC, AG, SE, SA, N.V., AB, AS, Oyj and similar, plus
    // Aktiengesellschaft, p.l.c. and "& Co. KGaA".
    private val US_FORM = Regex(
        "(?i)(,?\\s+(?:incorporated|inc\\.?|corp\\.?|corporation|co\\.?|ltd\\.?|limited|plc|p\\.l\\.c\\.|ag|se|sa|s\\.a\\.|n\\.v\\.|nv|" +
            "asa|as|a[ /]*s|ab|oyj|a/s|s\\.p\\.a\\.|spa|aktiengesellschaft|vz\\.?|vzo|st\\.?|holdings?|& co\\. kgaa))+\\.?\\s*$",
    )

    // Legal form AB at the start ("AB Volvo" -> "Volvo").
    private val AB_ANFANG = Regex("(?i)^ab\\s+")

    // Name without parentheses, listing suffix, par value, share class and legal form: strip repeatedly at the end
    // as long as a word remains.
    fun bereinigt(name: String): String {
        var s = name.replace(app.tryfolio.engine.Muster.re("\\(.*?\\)"), " ")
        while (true) {
            val t = s.replace(US_ZUSATZ, " ").replace(NENNWERT, " ").replace(GATTUNG, " ").replace(US_FORM, " ")
                .replace(AB_ANFANG, "").replace(app.tryfolio.engine.Muster.re("\\s+"), " ").trim().trimEnd(',', ' ')
            if (t == s || t.isBlank()) break
            s = t
        }
        return s.trim()
    }

    // Search terms for the search for the US listing: the cleaned name and, if it contains a comma,
    // additionally the part before it (Yahoo short names such as "Ericsson, Telefonab. L M ser. B" -> "Ericsson").
    fun suchbegriffe(name: String): List<String> {
        val s = bereinigt(name)
        val vorKomma = if (s.contains(',')) bereinigt(s.substringBefore(',')) else null
        return listOfNotNull(s, vorKomma).filter { it.isNotEmpty() }.distinct()
    }

    // Name for comparing: as cleaned, then ø as o, æ as ae, sharp s as ss, without accents and without
    // legal form AS/ASA, in lower case as words; hyphens and slashes separate words,
    // "&" counts as a word of its own.
    fun worte(name: String): List<String> {
        var s = bereinigt(name).replace("ø", "o").replace("Ø", "o").replace("æ", "ae").replace("Æ", "ae")
            .replace("ß", "ss")
        s = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(app.tryfolio.engine.Muster.re("\\p{M}+"), "")
        s = s.lowercase().replace("&", " & ").replace(app.tryfolio.engine.Muster.re("\\ba[ /]?s\\b|\\basa\\b"), " ")
        return s.replace(app.tryfolio.engine.Muster.re("[\\-/]"), " ").split(app.tryfolio.engine.Muster.re("[\\s,]+")).map { it.trimEnd('.') }.filter { it.isNotEmpty() }
    }

    // If the name after stripping parentheses, listing suffix, par value and share class (without legal form) ends in
    // "Inc"/"Inc.": such companies are almost always US companies, no extra words apply to them.
    fun endetAufInc(name: String): Boolean {
        var s = name.replace(app.tryfolio.engine.Muster.re("\\(.*?\\)"), " ").replace(app.tryfolio.engine.Muster.re("\\s+"), " ").trim()
        while (true) {
            val t = s.replace(US_ZUSATZ, " ").replace(NENNWERT, " ").replace(GATTUNG, " ")
                .replace(app.tryfolio.engine.Muster.re("\\s+"), " ").trim().trimEnd(',', ' ')
            if (t == s || t.isBlank()) break
            s = t
        }
        return app.tryfolio.engine.Muster.re("(?i)\\binc\\.?$").containsMatchIn(s)
    }
}
