package app.tryfolio.market

import app.tryfolio.engine.findAllSparingly

// Subject of an SEC proceeding in short form. Read is the text at the front of the order (PDF, PdfText) or the
// header line of the page of a Litigation Release (HTML). The orders are in English; the text remains a quotation of the
// original, nothing is translated. Pure text logic without network.
//   Order: heading in capital letters („ORDER INSTITUTING CEASE-AND-DESIST PROCEEDINGS PURSUANT TO SECTION 21C ...“),
//   often followed by a section „Summary“ with the core in the first sentences.
object SecGegenstand {

    private const val MAX_SATZ = 240
    private const val MIN_SATZ = 25

    // Start of the heading: first occurrence of one of these title beginnings in capital letters
    private val TITELSTART = Regex("\\b(ORDER|NOTICE OF|INITIAL DECISION|OPINION OF THE COMMISSION|DECISION)\\b")

    // Word of the heading: without lowercase letters, except section references like „12(j)“ or „15(b)(1),“
    private val PARAGRAF = Regex("^\\(?\\d+[A-Z]?\\([a-z0-9]+\\)(\\([a-z0-9]+\\))?[,;]?\\)?$")
    private val ROEMISCH = Regex("^[IVX]+\\.$")

    private fun isCapitalizedWord(w: String): Boolean {
        if (ROEMISCH.matches(w)) return false
        if (PARAGRAF.matches(w)) return true
        if (w.none { it.isLetterOrDigit() }) return false
        return w.none { it.isLowerCase() }
    }

    // Text of a page: join lines with a space, unify whitespace
    fun text(zeilen: List<String>, max: Int = 12_000): String =
        zeilen.joinToString(" ").replace(' ', ' ').replace(Regex("\\s+"), " ").trim().take(max)

    // Heading of the order in the original (capital letters); empty if none can be found
    fun titleOf(text: String): String {
        val m = TITELSTART.find(text) ?: return ""
        val w = text.substring(m.range.first).split(' ').filter { it.isNotEmpty() }
        val aus = ArrayList<String>()
        for (x in w) {
            if (aus.size >= 60 || !isCapitalizedWord(x)) break
            aus += x
        }
        // A heading consists of more than one word („DECISION“ alone is a hit in running text)
        return if (aus.size >= 3) aus.joinToString(" ").trimEnd(',', ';') else ""
    }

    private val BEZUG = Regex("\\b(SECTIONS?|RULE)\\s+(\\d[\\w()]*(?:(?:,\\s*|\\s+AND\\s+)\\d[\\w()]*)*)")
    private val KLAUSELENDE = Regex(",\\s*(?:MAKING|AND IMPOSING|IMPOSING|AND NOTICE)\\b|\\s(?:MAKING|AND IMPOSING|IMPOSING)\\s")

    // Legal bases of a clause in short form: „Section 21C“, „Section 8A, Section 21C“, „Rule 102(e)“
    private fun clauseReferences(klausel: String): String = BEZUG.findAll(klausel).joinToString(", ") { m ->
        (if (m.groupValues[1] == "RULE") "Rule " else if (m.groupValues[1] == "SECTIONS") "Sections " else "Section ") +
            m.groupValues[2].replace(Regex("\\s+AND\\s+"), " and ")
    }

    // Short form of the heading: sentence case, the legal basis („PURSUANT TO SECTION 21C OF THE ... ACT OF 1934“) in
    // parentheses at the end. Example: „Order instituting cease-and-desist proceedings, making findings, and imposing a
    // cease-and-desist order (Section 21C)“.
    fun shortenTitle(titel: String): String {
        var t = titel.trim()
        if (t.isEmpty()) return ""
        for (trenner in listOf(" AS TO ", " REGARDING ", " CONCERNING ")) t = t.substringBefore(trenner)
        var klammer = ""
        val i = t.indexOf("PURSUANT TO ")
        if (i >= 0) {
            val rest = t.substring(i + "PURSUANT TO ".length)
            val ende = KLAUSELENDE.find(rest)?.range?.first ?: rest.length
            val ref = clauseReferences(rest.substring(0, ende))
            if (ref.isNotEmpty()) klammer = " ($ref)"
            t = (t.substring(0, i).trimEnd() + rest.substring(ende)).replace(" ,", ",").trim()
        }
        val satz = t.lowercase().replace(Regex("\\s+"), " ").trim().trimEnd(',')
        if (satz.isEmpty()) return ""
        return satz.replaceFirstChar { it.uppercase() } + klammer
    }

    private val ABKUERZUNG = setOf(
        "inc", "corp", "co", "ltd", "llc", "lp", "llp", "plc", "no", "nos", "v", "vs", "mr", "ms", "mrs", "dr", "jr", "sr", "st", "sec",
        "id", "cf", "approx", "eg", "ie", "etc", "u.s", "u.k", "l.p", "l.l.c", "s.a", "n.v", "jan", "feb", "mar", "apr", "jun", "jul",
        "aug", "sep", "sept", "oct", "nov", "dec", "fed", "supp", "para", "paras", "ex", "exh", "rel", "dep", "dept", "assn", "bros",
    )

    // End of the first sentence from start: period, exclamation or question mark before a capital letter or quotation mark;
    // abbreviations („Inc.“, „U.S.“, „No.“) and single capital letters („John Q. Smith“) do not end a sentence.
    fun firstSentence(text: String): String {
        val re = Regex("([.!?])[\"”’)]?\\s+(?=[A-Z“\"(])")
        for (m in re.findAllSparingly(text)) {
            val vor = text.substring(0, m.range.first).substringAfterLast(' ')
            val wort = vor.trim('(', '"', '“', '‘', '\'').lowercase()
            if (m.groupValues[1] == "." && (wort in ABKUERZUNG || (wort.length == 1 && wort[0].isLetter()) || wort.all { it.isDigit() } && wort.isNotEmpty() && wort.length <= 2)) continue
            return text.substring(0, m.range.first + 1).trim()
        }
        return text.trim().takeIf { it.endsWith(".") } ?: ""
    }

    private val SUMMARY = Regex("(?:^|\\s)(?:[A-Z]\\.\\s+)?(?:Summary|SUMMARY)\\s+(?:\\d+\\.\\s+)?(?=[A-Z])")

    // First sentence of the section „Summary“; empty without a section or if the sentence is too short or too long
    fun summaryOf(text: String): String {
        val m = SUMMARY.find(text) ?: return ""
        val s = firstSentence(text.substring(m.range.last + 1)).replace(Regex("\\s+"), " ")
        return s.takeIf { it.length in MIN_SATZ..MAX_SATZ } ?: ""
    }

    // Short subject from the text lines of an order: sentence from the summary, otherwise the heading in short form
    fun subjectFromOrder(zeilen: List<String>): String {
        val t = text(zeilen)
        if (t.isEmpty()) return ""
        summaryOf(t).takeIf { it.isNotEmpty() }?.let { return it }
        return shortenTitle(titleOf(t))
    }

    private fun entitiesOf(s: String) = s.replace("&amp;", "&").replace("&#039;", "'").replace("&#39;", "'").replace("&quot;", "\"").replace("&#x27;", "'").replace("&nbsp;", " ").trim()

    private val TITEL_HTML = listOf(
        Regex("<meta[^>]+property=[\"']og:title[\"'][^>]+content=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE),
        Regex("<h1[^>]*>(.*?)</h1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
        Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
    )

    // General page titles that say nothing about the case
    private val ALLGEMEIN = Regex("^(Litigation Release|Administrative Proceeding|SEC\\.gov|Release No)", RegexOption.IGNORE_CASE)

    // Subject from the page of a Litigation Release: heading of the page, if it says more than the number
    fun subjectFromPage(html: String): String {
        for (r in TITEL_HTML) for (m in r.findAllSparingly(html)) {
            val t = entitiesOf(m.groupValues[1].replace(Regex("<[^>]*>"), " ")).replace(Regex("\\s+"), " ").substringBefore(" | ").trim()
            if (t.length in 15..MAX_SATZ && !ALLGEMEIN.containsMatchIn(t)) return t
        }
        return ""
    }
}
