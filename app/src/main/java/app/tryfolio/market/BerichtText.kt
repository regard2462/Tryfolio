package app.tryfolio.market

// Texts from the annual report to the SEC (Form 10-K), in the company's own wording (English): description of the business model
// (Item 1, first paragraph), explanation of the segments, main competitors (Competition section) and the heading sentences
// of the risk factors (Item 1A, set in bold at the start of each risk). The report is converted into lines with bold marks,
// everything else is pure functions without network. If a part is missing in the text, the result stays empty there, a placeholder is never created.
object BerichtText {
    // Result per company: form and filing date (YYYY-MM-DD) of the report, then the parts
    class Firmentext(
        val form: String,
        val eingang: String,
        val geschaeft: List<String> = emptyList(),
        // Name of the segment according to the annual report and the sentence that describes it
        val segmente: List<Pair<String, String>> = emptyList(),
        val risiken: List<String> = emptyList(),
        // Company names from the Competition section, only if they are clearly recognizable; otherwise a sentence verbatim
        val wettbewerber: List<String> = emptyList(),
        val wettbewerbSatz: String = "",
    ) {
        val leer: Boolean get() = geschaeft.isEmpty() && segmente.isEmpty() && risiken.isEmpty() && wettbewerber.isEmpty() && wettbewerbSatz.isEmpty()
    }

    // ------------------------------------------------------------ Reading the report from the stream

    // Hard upper limit (unpacked) and the stretch still read after the start of "Item 1A. Risk Factors"
    const val MAX_BERICHT_BYTES = 6_000_000L
    const val NACH_RISIKO_BYTES = 800_000
    private const val PRUEFSCHRITT = 192 * 1024

    // Reads the main document until there is enough after the start of the risk factors or the limit is reached. Only
    // the newest chunk is checked each time, never the whole buffer. The rest of the stream is not consumed.
    fun readReportStream(ein: java.io.InputStream, max: Long = MAX_BERICHT_BYTES, nachRisiko: Int = NACH_RISIKO_BYTES): String {
        var buf = ByteArray(1 shl 20)
        var len = 0
        val puffer = ByteArray(16_384)
        var ende = max
        var naechste = PRUEFSCHRITT
        var gefunden = false
        while (len < ende) {
            val n = ein.read(puffer, 0, minOf(puffer.size.toLong(), ende - len).toInt())
            if (n < 0) break
            if (len + n > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, len + n))
            puffer.copyInto(buf, len, 0, n)
            len += n
            if (!gefunden && len >= naechste) {
                naechste = len + PRUEFSCHRITT
                val von = maxOf(0, len - PRUEFSCHRITT - 8_192)
                val fenster = app.tryfolio.engine.Rohstoffprofil.toPlainText(buf.decodeToString(von, len))
                val beginn = app.tryfolio.engine.Rohstoffprofil.riskSectionStart(fenster)
                // A hit at the very end of the window (for instance in the table of contents) counts only when text follows it
                if (beginn >= 0 && fenster.length - beginn > 600) {
                    gefunden = true
                    ende = minOf(max, len.toLong() + nachRisiko)
                }
            }
        }
        return buf.decodeToString(0, len)
    }

    // ------------------------------------------------------------ HTML to lines with bold marks

    private const val FETT_AN = '\u0001'
    private const val FETT_AUS = '\u0002'
    private val LEERE_TAGS = setOf("br", "hr", "img", "meta", "link", "input", "col", "area", "base", "wbr")
    private val BLOCK = setOf("p", "div", "tr", "li", "h1", "h2", "h3", "h4", "h5", "h6", "table", "ul", "ol", "br", "hr", "section", "article", "center", "blockquote", "body")
    private val VERWERFEN = setOf("ix:header", "script", "style", "head")
    private val RAUM = Regex("[ \t]+")
    private val FETT_STIL = Regex("(?i)font-weight\\s*:\\s*(bold|[6-9]00)")
    private val ENTITAETEN = mapOf(
        "amp" to '&', "lt" to '<', "gt" to '>', "quot" to '"', "apos" to '\'', "nbsp" to ' ', "ensp" to ' ', "emsp" to ' ', "thinsp" to ' ',
        "ndash" to '-', "mdash" to '-', "rsquo" to '\'', "lsquo" to '\'', "ldquo" to '"', "rdquo" to '"', "bull" to '•', "reg" to '®', "trade" to '™',
    )

    private fun signsOf(c: Char): Char = when (c) {
        ' ', ' ', ' ', ' ', ' ', ' ', '​' -> ' '
        '‘', '’' -> '\''
        '“', '”' -> '"'
        '–', '—', '−', '�' -> '-'
        else -> c
    }

    // One line per block; bold text is between FETT_AN and FETT_AUS, line breaks in the source do not count
    internal fun linesFor(html: String): List<String> {
        class Offen(val name: String, val fett: Boolean)
        val n = html.length
        val aus = StringBuilder(minOf(n, 4_000_000) / 3 + 16)
        val stapel = ArrayList<Offen>()
        var fettTiefe = 0
        var markeOffen = false
        var skip: String? = null

        fun emptyOne() { if (aus.isNotEmpty() && aus[aus.length - 1] != ' ' && aus[aus.length - 1] != '\n') aus.append(' ') }
        fun endLine() {
            if (markeOffen) { aus.append(FETT_AUS); markeOffen = false }
            while (aus.isNotEmpty() && aus[aus.length - 1] == ' ') aus.setLength(aus.length - 1)
            if (aus.isNotEmpty() && aus[aus.length - 1] != '\n') aus.append('\n')
        }
        fun text(c0: Char) {
            val c = signsOf(c0)
            if (c == '\n' || c == '\r' || c.isWhitespace()) { emptyOne(); return }
            if (c < ' ') return
            if (fettTiefe > 0 && !markeOffen) { aus.append(FETT_AN); markeOffen = true }
            else if (fettTiefe == 0 && markeOffen) { aus.append(FETT_AUS); markeOffen = false }
            aus.append(c)
        }
        fun dayOf(inhalt: String) {
            if (inhalt.isEmpty()) return
            val c0 = inhalt[0]
            if (c0 == '!' || c0 == '?') return
            val zu = c0 == '/'
            val p = if (zu) 1 else 0
            var q = p
            while (q < inhalt.length && !inhalt[q].isWhitespace() && inhalt[q] != '/') q++
            val name = inhalt.substring(p, q).lowercase()
            val selbst = inhalt.endsWith("/")
            val sk = skip
            if (sk != null) { if (zu && name == sk) skip = null; return }
            if (!zu && name in VERWERFEN && !selbst) { skip = name; return }
            if (zu) {
                val i = stapel.indexOfLast { it.name == name }
                if (i >= 0) while (stapel.size > i) { if (stapel.removeAt(stapel.size - 1).fett) fettTiefe-- }
                if (fettTiefe <= 0) { fettTiefe = 0; if (markeOffen) { aus.append(FETT_AUS); markeOffen = false } }
                if (name in BLOCK) endLine() else if (name == "td" || name == "th") emptyOne()
            } else {
                if (name in BLOCK) endLine()
                if (name in LEERE_TAGS || selbst) return
                val fett = name == "b" || name == "strong" || (inhalt.contains("font-weight") && FETT_STIL.containsMatchIn(inhalt))
                stapel += Offen(name, fett)
                if (fett) fettTiefe++
            }
        }

        var i = 0
        while (i < n) {
            val c = html[i]
            if (c == '<') {
                var j = i + 1
                var anf = ' '
                while (j < n) {
                    val d = html[j]
                    if (anf != ' ') { if (d == anf) anf = ' ' } else if (d == '"' || d == '\'') anf = d else if (d == '>') break
                    j++
                }
                if (j >= n) break
                dayOf(html.substring(i + 1, j))
                i = j + 1
                continue
            }
            if (skip != null) {
                val k = html.indexOf('<', i)
                i = if (k < 0) n else k
                continue
            }
            if (c == '&') {
                val k = html.indexOf(';', i + 1)
                if (k in (i + 2)..(i + 10)) {
                    val e = html.substring(i + 1, k)
                    val z: Char? = if (e[0] == '#') {
                        val num = if (e.length > 1 && (e[1] == 'x' || e[1] == 'X')) e.substring(2).toIntOrNull(16) else e.substring(1).toIntOrNull()
                        num?.takeIf { it in 1..0xFFFF }?.toChar()
                    } else ENTITAETEN[e.lowercase()]
                    if (z != null) { text(z); i = k + 1; continue }
                }
            }
            text(c)
            i++
        }
        endLine()
        return aus.toString().split('\n').map { it.replace(RAUM, " ").trim() }.filter { z -> z.any { it != FETT_AN && it != FETT_AUS && !it.isWhitespace() } }
    }

    // A line with and without bold marks
    internal class Z(val roh: String) {
        val klar: String = roh.filter { it != FETT_AN && it != FETT_AUS }.trim()
    }

    // ------------------------------------------------------------ Sections (items)

    private val KOPF = Regex("^item\\s*(\\d{1,2}[a-c]?)\\s*[.:]?\\s*(.*)$", RegexOption.IGNORE_CASE)

    // Number of the item if the line is a heading (not the table of contents with a page number, not a reference in the text)
    private fun headingNumber(z: Z, naechste: Z?): String? {
        val m = KOPF.find(z.klar) ?: return null
        val rest = m.groupValues[2].trim().trimStart('-', ':', '.', ' ').trim()
        if (rest.length > 90 || rest.contains(". ")) return null
        if (rest.isNotEmpty() && rest.last().isDigit()) return null
        if (rest.isEmpty() && (naechste == null || naechste.klar.length > 60)) return null
        return m.groupValues[1].lowercase()
    }

    private class Kopf(val idx: Int, val nr: String)

    private fun headings(z: List<Z>): List<Kopf> = z.indices.mapNotNull { i -> headingNumber(z[i], z.getOrNull(i + 1))?.let { Kopf(i, it) } }

    // Lines of an item: from the heading to the next heading of another item; with several hits (table of
    // contents, references) the longest section counts. Under 1500 characters it is none.
    private fun rangeOf(z: List<Z>, koepfe: List<Kopf>, nr: String): IntRange? {
        var beste: IntRange? = null
        var laenge = 0
        for ((k, h) in koepfe.withIndex()) {
            if (h.nr != nr) continue
            val ende = koepfe.drop(k + 1).firstOrNull { it.nr != nr }?.idx ?: z.size
            val von = h.idx + 1
            val l = (von until ende).sumOf { z[it].klar.length }
            if (l > laenge) { beste = von until ende; laenge = l }
        }
        return beste?.takeIf { laenge > 1_500 }
    }

    // ------------------------------------------------------------ Sentences

    private val ABKUERZUNG = Regex("(?:\\b(?:Inc|Corp|Co|Ltd|Mr|Mrs|Ms|Dr|St|No|vs|etc|Jr|Sr)|\\bU\\.S|\\be\\.g|\\bi\\.e|\\bU\\.K|\\bp\\.m|\\ba\\.m)\\.$")
    private val SATZENDE = Regex("(?<=[.!?])\\s+(?=[\"'(]?[\\p{Lu}\\d])")

    // Sentences of a paragraph; a period after an abbreviation (Inc., U.S.) does not end a sentence
    internal fun sentencesOf(text: String): List<String> {
        val aus = ArrayList<String>()
        for (t in text.split(SATZENDE)) {
            if (aus.isNotEmpty() && ABKUERZUNG.containsMatchIn(aus.last())) aus[aus.size - 1] = aus.last() + " " + t else aus += t
        }
        return aus.map { it.trim() }.filter { it.isNotEmpty() }
    }

    // ------------------------------------------------------------ Business model

    private val VORBEHALT = Regex(
        "(?i)forward-looking|this annual report|this report|annual report on form|all references to|unless the context|table of contents|" +
            "except for historical|as used in this|\"we,\"|\"us,\"|\"our\" refer|fiscal year (?:20|19)\\d\\d (?:is|was|ended)|safe harbor|incorporated by reference",
    )

    // How the company counts its year says nothing about its business
    private val CALENDAR = Regex("(?i)fiscal year (?:is|ends|consists)|52- or 53-week|52 or 53 weeks?")

    // The first sentences of the first descriptive paragraph of Item 1 (at most three, at most about 650 characters, whole sentences only)
    internal fun businessModelText(z: List<Z>, bereich: IntRange): List<String> {
        for (i in bereich) {
            val l = z[i].klar
            if (l.length < 150 || l.length > 5_000) continue
            if (l.first() == '•' || VORBEHALT.containsMatchIn(l.take(200))) continue
            val s = sentencesOf(l)
            if (s.isEmpty() || s[0].length > 600 || s[0].length < 40) continue
            val aus = ArrayList<String>()
            var summe = 0
            for (x in s) {
                if (CALENDAR.containsMatchIn(x)) continue
                if (aus.size >= 3 || (aus.isNotEmpty() && summe + x.length > 650)) break
                aus += x
                summe += x.length
            }
            if (aus.isNotEmpty()) return aus
        }
        return emptyList()
    }

    // ------------------------------------------------------------ Segments

    private fun segmentPattern(name: String): Regex? {
        val w = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (w.isEmpty() || w.joinToString(" ").length < 3) return null
        val teile = w.joinToString("\\s+") { if (it.equals("and", true) || it == "&") "(?:and|&)" else Regex.escape(it) }
        return Regex(
            "(?i)\\b$teile\\b(?:\\s+(?:reportable\\s+|operating\\s+)?(?:segment|business))?\\s+" +
                "(?:includes?|comprises?|consists?\\s+of|encompasses|offers|provides|is\\s+comprised\\s+of|is\\s+composed\\s+of|represents|contains)\\b",
        )
    }

    // The sentence in Item 1 that describes the segment ("Our X segment includes ..."), per name from the segment data of the report
    internal fun segmentDescriptions(z: List<Z>, bereich: IntRange, namen: List<String>): List<Pair<String, String>> {
        val aus = ArrayList<Pair<String, String>>()
        for (name in namen.distinct().take(8)) {
            val re = segmentPattern(name) ?: continue
            for (i in bereich) {
                val l = z[i].klar
                val m = re.find(l) ?: continue
                val s = sentencesOf(l).firstOrNull { it.contains(m.value) } ?: continue
                if (s.length in 40..420) { aus += name to s; break }
            }
        }
        return aus
    }

    // ------------------------------------------------------------ Risks

    private val RISIKO_SCHLUESSEL = Regex("(?i)export|suppl|customer|competi|regulat|tariff|sanction|manufactur|foundr|concentrat|depend|cyber|litigation")

    // Text with which the line begins in bold (bold runs with only whitespace between them joined); null if the line does not begin in bold
    private fun boldLeadIn(roh: String): String? {
        val s = roh.trimStart()
        if (s.isEmpty() || s[0] != FETT_AN) return null
        val sb = StringBuilder()
        var an = false
        loop@ for (c in s) {
            when {
                c == FETT_AN -> an = true
                c == FETT_AUS -> an = false
                an -> sb.append(c)
                c.isWhitespace() -> sb.append(' ')
                else -> break@loop
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private val RISIKO_KEIN_TITEL = Regex("(?i)^(item\\s*1a|risks? (related|relating) to|risk factors|summary of)")

    // All heading sentences of the risks in the order of the report (bold at the start of a line, sentence ending with a period)
    internal fun riskHeadings(z: List<Z>, bereich: IntRange): List<String> {
        val aus = ArrayList<String>()
        for (i in bereich) {
            val t = boldLeadIn(z[i].roh) ?: continue
            if (t.length !in 40..380 || !(t.endsWith(".") || t.endsWith(".\"")) || !t[0].isUpperCase()) continue
            if (t.split(' ').size < 6 || RISIKO_KEIN_TITEL.containsMatchIn(t)) continue
            if (t !in aus) aus += t
        }
        return aus
    }

    // Three to five points: preferably those with keywords (export, supply chain, customers, competition, regulation), otherwise the first ones;
    // in the order of the report. Fewer than two headings yield nothing.
    internal fun riskFactors(z: List<Z>, bereich: IntRange): List<String> {
        val alle = riskHeadings(z, bereich)
        if (alle.size < 2) return emptyList()
        val wahl = alle.filter { RISIKO_SCHLUESSEL.containsMatchIn(it) }.take(5).toMutableList()
        for (t in alle) { if (wahl.size >= 3) break; if (t !in wahl) wahl += t }
        return alle.filter { it in wahl }
    }

    // ------------------------------------------------------------ Competition

    private val WETTBEWERB_KOPF = Regex("(?i)^competition(?: and [a-z ]{3,30})?$")
    private val AUFZAEHLUNG = Regex("(?i)\\b(?:such as|including|includes?|like|e\\.g\\.,?)[:\\s]+")
    private val NAME = Regex("^\\p{Lu}[\\p{L}\\p{N}&'.\\-]*(?: \\p{Lu}[\\p{L}\\p{N}&'.\\-]*){0,3}$")
    private const val RECHTSFORM = "Inc|Incorporated|Corp|Corporation|Co|Company|Ltd|Limited|LLC|plc|PLC"
    // A legal form in the middle of the enumeration ("Foo, Inc., Bar Corp., and Baz") is dropped, so that its period does not end the list; likewise at the end of an entry
    private val RECHTSFORM_MITTEN = Regex(",?\\s+(?:$RECHTSFORM)\\b\\.?(?=\\s*,|\\s+and\\b|\\s+or\\b)")
    private val RECHTSFORM_ENDE = Regex("\\s+(?:$RECHTSFORM)\\.?$")
    private val GENERISCH = setOf(
        "the", "our", "we", "in", "as", "some", "many", "other", "others", "these", "those", "this", "that", "their", "certain", "it", "if", "for",
        "with", "and", "or", "but", "a", "an", "all", "any", "both", "such", "several", "various", "new", "existing", "large", "small",
    )

    private fun looksLikeName(t: String): Boolean = NAME.matches(t) && t.substringBefore(' ').lowercase().trim('.', ',') !in GENERISCH

    // Result of the name search: suspicious if an entry starts with a capital but cannot be a name (too long, special characters); then the sentence applies verbatim
    internal class Namen(val namen: List<String>, val auffaellig: Boolean)

    // Company names from enumerations in sentences that speak of competition ("such as AMD, Broadcom, Intel, and Qualcomm"). An enumeration counts
    // only with at least two names, it ends at the first entry that is not a name (lower case: "other firms").
    internal fun competitorEdges(text: String): Namen {
        val namen = LinkedHashSet<String>()
        var auffaellig = false
        for (satz in sentencesOf(text)) {
            if (!satz.contains("compet", ignoreCase = true)) continue
            for (m in AUFZAEHLUNG.findAll(satz)) {
                // Each keyword on its own (an "includes" before it must not swallow a later "such as"); the enumeration ends at the punctuation mark
                val rest = RECHTSFORM_MITTEN.replace(satz.substring(m.range.last + 1, minOf(satz.length, m.range.last + 262)), "")
                val ende = rest.indexOfFirst { it == '.' || it == ';' || it == ':' || it == '(' || it == ')' }
                val liste = if (ende >= 0) rest.substring(0, ende) else rest
                val teile = liste.split(Regex(",\\s*(?:and\\s+|or\\s+)?|\\s+and\\s+|\\s+or\\s+")).map { RECHTSFORM_ENDE.replace(it.trim().trim(','), "") }.filter { it.isNotEmpty() }
                val ok = ArrayList<String>()
                for (t in teile) {
                    if (looksLikeName(t)) ok += t
                    else { if (t[0].isUpperCase()) auffaellig = true; break }
                }
                if (ok.size >= 2) namen += ok
            }
        }
        return Namen(namen.take(8), auffaellig)
    }

    // Names of the competitors, otherwise the first sentence with "compet" verbatim (40 to 320 characters)
    internal fun competitionStatements(z: List<Z>, bereich: IntRange): Pair<List<String>, String> {
        var start = -1
        for (i in bereich) {
            if (WETTBEWERB_KOPF.matches(z[i].klar) && (z.getOrNull(i + 1)?.klar?.length ?: 0) >= 60) { start = i; break }
        }
        if (start < 0) return emptyList<String>() to ""
        val sb = StringBuilder()
        for (i in start + 1..bereich.last) {
            val l = z[i].klar
            val kopfartig = l.length <= 50 && l.last() !in ".:;," && l[0] != '•' && l[0].isUpperCase() && (z.getOrNull(i + 1)?.klar?.length ?: 0) >= 60
            if (kopfartig && sb.length > 100) break
            sb.append(l).append(' ')
            if (sb.length > 6_000) break
        }
        val text = sb.toString()
        val n = competitorEdges(text)
        if (n.namen.size >= 2 && !n.auffaellig) return n.namen to ""
        val satz = sentencesOf(text).firstOrNull { it.contains("compet", ignoreCase = true) && it.length in 40..320 }.orEmpty()
        return emptyList<String>() to satz
    }

    // ------------------------------------------------------------ Risk factors for comparison with the previous year

    // All heading sentences of the risks (Item 1A) in the order of the report. vollstaendig: the section ends before the
    // next heading (Item 1B or 2); otherwise the text ended earlier (cut off) and the list is incomplete.
    class Risikoliste(val ueberschriften: List<String>, val vollstaendig: Boolean)

    fun riskList(html: String): Risikoliste? {
        val z = linesFor(html).map { Z(it) }
        val b = rangeOf(z, headings(z), "1a") ?: return null
        return Risikoliste(riskHeadings(z, b), b.last + 1 < z.size)
    }

    // ------------------------------------------------------------ Everything

    // Excerpt from the main document of a 10-K (HTML); null for other forms (20-F and 40-F have different sections) or without a hit.
    // segmentNamen: names of the segments from the XBRL analysis of the same report.
    fun excerptOf(html: String, form: String, eingang: String, segmentNamen: List<String> = emptyList()): Firmentext? {
        if (!form.startsWith("10-K")) return null
        val z = linesFor(html).map { Z(it) }
        val kopf = headings(z)
        val i1 = rangeOf(z, kopf, "1")
        val i1a = rangeOf(z, kopf, "1a")
        val wb = i1?.let { competitionStatements(z, it) } ?: (emptyList<String>() to "")
        val f = Firmentext(
            form = form, eingang = eingang,
            geschaeft = i1?.let { businessModelText(z, it) }.orEmpty(),
            segmente = i1?.let { segmentDescriptions(z, it, segmentNamen) }.orEmpty(),
            risiken = i1a?.let { riskFactors(z, it) }.orEmpty(),
            wettbewerber = wb.first, wettbewerbSatz = wb.second,
        )
        return f.takeIf { !it.leer }
    }
}
