package app.tryfolio.market

import app.tryfolio.engine.findAllSparsam

// Gegenstand eines SEC-Verfahrens in Kurzform. Gelesen wird der Text vorn in der Anordnung (PDF, PdfText) oder die
// Kopfzeile der Seite eines Litigation Release (HTML). Die Anordnungen sind englisch; der Text bleibt ein Zitat des
// Originals, nichts wird uebersetzt. Reine Textlogik ohne Netz.
//   Anordnung: Ueberschrift in Grossbuchstaben („ORDER INSTITUTING CEASE-AND-DESIST PROCEEDINGS PURSUANT TO SECTION 21C ...“),
//   danach oft ein Abschnitt „Summary“ mit dem Kern in den ersten Saetzen.
object SecGegenstand {

    private const val MAX_SATZ = 240
    private const val MIN_SATZ = 25

    // Anfang der Ueberschrift: erstes Vorkommen eines dieser Titelanfaenge in Grossbuchstaben
    private val TITELSTART = Regex("\\b(ORDER|NOTICE OF|INITIAL DECISION|OPINION OF THE COMMISSION|DECISION)\\b")

    // Wort der Ueberschrift: ohne Kleinbuchstaben, ausser Paragrafenangaben wie „12(j)“ oder „15(b)(1),“
    private val PARAGRAF = Regex("^\\(?\\d+[A-Z]?\\([a-z0-9]+\\)(\\([a-z0-9]+\\))?[,;]?\\)?$")
    private val ROEMISCH = Regex("^[IVX]+\\.$")

    private fun grossWort(w: String): Boolean {
        if (ROEMISCH.matches(w)) return false
        if (PARAGRAF.matches(w)) return true
        if (w.none { it.isLetterOrDigit() }) return false
        return w.none { it.isLowerCase() }
    }

    // Text einer Seite: Zeilen mit einem Leerzeichen verbinden, Leerraum vereinheitlichen
    fun text(zeilen: List<String>, max: Int = 12_000): String =
        zeilen.joinToString(" ").replace(' ', ' ').replace(Regex("\\s+"), " ").trim().take(max)

    // Ueberschrift der Anordnung im Original (Grossbuchstaben); leer, wenn keine zu finden ist
    fun titel(text: String): String {
        val m = TITELSTART.find(text) ?: return ""
        val w = text.substring(m.range.first).split(' ').filter { it.isNotEmpty() }
        val aus = ArrayList<String>()
        for (x in w) {
            if (aus.size >= 60 || !grossWort(x)) break
            aus += x
        }
        // Eine Ueberschrift besteht aus mehr als einem Wort („DECISION“ allein ist ein Treffer im Fliesstext)
        return if (aus.size >= 3) aus.joinToString(" ").trimEnd(',', ';') else ""
    }

    private val BEZUG = Regex("\\b(SECTIONS?|RULE)\\s+(\\d[\\w()]*(?:(?:,\\s*|\\s+AND\\s+)\\d[\\w()]*)*)")
    private val KLAUSELENDE = Regex(",\\s*(?:MAKING|AND IMPOSING|IMPOSING|AND NOTICE)\\b|\\s(?:MAKING|AND IMPOSING|IMPOSING)\\s")

    // Rechtsgrundlagen einer Klausel in Kurzform: „Section 21C“, „Section 8A, Section 21C“, „Rule 102(e)“
    private fun bezuege(klausel: String): String = BEZUG.findAll(klausel).joinToString(", ") { m ->
        (if (m.groupValues[1] == "RULE") "Rule " else if (m.groupValues[1] == "SECTIONS") "Sections " else "Section ") +
            m.groupValues[2].replace(Regex("\\s+AND\\s+"), " and ")
    }

    // Kurzform der Ueberschrift: Satzschreibung, die Rechtsgrundlage („PURSUANT TO SECTION 21C OF THE ... ACT OF 1934“) als
    // Klammer hinten. Beispiel: „Order instituting cease-and-desist proceedings, making findings, and imposing a
    // cease-and-desist order (Section 21C)“.
    fun titelKurz(titel: String): String {
        var t = titel.trim()
        if (t.isEmpty()) return ""
        for (trenner in listOf(" AS TO ", " REGARDING ", " CONCERNING ")) t = t.substringBefore(trenner)
        var klammer = ""
        val i = t.indexOf("PURSUANT TO ")
        if (i >= 0) {
            val rest = t.substring(i + "PURSUANT TO ".length)
            val ende = KLAUSELENDE.find(rest)?.range?.first ?: rest.length
            val ref = bezuege(rest.substring(0, ende))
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

    // Ende des ersten Satzes ab start: Punkt, Ausrufe- oder Fragezeichen vor einem Grossbuchstaben oder Anfuehrungszeichen;
    // Abkuerzungen („Inc.“, „U.S.“, „No.“) und einzelne Grossbuchstaben („John Q. Smith“) beenden keinen Satz.
    fun ersterSatz(text: String): String {
        val re = Regex("([.!?])[\"”’)]?\\s+(?=[A-Z“\"(])")
        for (m in re.findAllSparsam(text)) {
            val vor = text.substring(0, m.range.first).substringAfterLast(' ')
            val wort = vor.trim('(', '"', '“', '‘', '\'').lowercase()
            if (m.groupValues[1] == "." && (wort in ABKUERZUNG || (wort.length == 1 && wort[0].isLetter()) || wort.all { it.isDigit() } && wort.isNotEmpty() && wort.length <= 2)) continue
            return text.substring(0, m.range.first + 1).trim()
        }
        return text.trim().takeIf { it.endsWith(".") } ?: ""
    }

    private val SUMMARY = Regex("(?:^|\\s)(?:[A-Z]\\.\\s+)?(?:Summary|SUMMARY)\\s+(?:\\d+\\.\\s+)?(?=[A-Z])")

    // Erster Satz des Abschnitts „Summary“; leer ohne Abschnitt oder wenn der Satz zu kurz oder zu lang ist
    fun zusammenfassung(text: String): String {
        val m = SUMMARY.find(text) ?: return ""
        val s = ersterSatz(text.substring(m.range.last + 1)).replace(Regex("\\s+"), " ")
        return s.takeIf { it.length in MIN_SATZ..MAX_SATZ } ?: ""
    }

    // Kurzer Gegenstand aus den Textzeilen einer Anordnung: Satz aus der Zusammenfassung, sonst die Ueberschrift in Kurzform
    fun ausAnordnung(zeilen: List<String>): String {
        val t = text(zeilen)
        if (t.isEmpty()) return ""
        zusammenfassung(t).takeIf { it.isNotEmpty() }?.let { return it }
        return titelKurz(titel(t))
    }

    private fun entitaeten(s: String) = s.replace("&amp;", "&").replace("&#039;", "'").replace("&#39;", "'").replace("&quot;", "\"").replace("&#x27;", "'").replace("&nbsp;", " ").trim()

    private val TITEL_HTML = listOf(
        Regex("<meta[^>]+property=[\"']og:title[\"'][^>]+content=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE),
        Regex("<h1[^>]*>(.*?)</h1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
        Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
    )

    // Allgemeine Seitentitel, die nichts ueber den Fall sagen
    private val ALLGEMEIN = Regex("^(Litigation Release|Administrative Proceeding|SEC\\.gov|Release No)", RegexOption.IGNORE_CASE)

    // Gegenstand aus der Seite eines Litigation Release: Ueberschrift der Seite, wenn sie mehr sagt als die Nummer
    fun ausSeite(html: String): String {
        for (r in TITEL_HTML) for (m in r.findAllSparsam(html)) {
            val t = entitaeten(m.groupValues[1].replace(Regex("<[^>]*>"), " ")).replace(Regex("\\s+"), " ").substringBefore(" | ").trim()
            if (t.length in 15..MAX_SATZ && !ALLGEMEIN.containsMatchIn(t)) return t
        }
        return ""
    }
}
