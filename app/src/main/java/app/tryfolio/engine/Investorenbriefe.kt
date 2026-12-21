package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// What investors write (5.92), calculation part: letters from fund managers to their investors, searched for a stock.
// Only letters are read that the publishers put openly on their pages without registration and whose
// terms do not forbid personal use, plus, with a contact address, the fund reports at the SEC
// (N-CSR, N-CSRS). All only at runtime on the device. Per letter a short excerpt (at most two sentences,
// about 50 words) around the mention, the direction roughly from a word list and an assessment of
// self-interest: does the sender hold the stock, and does the statement match.
// Collection pages such as hfbestideas.com only appear as a link.
object Investorenbriefe {

    // Type of sender, for the assessment.
    enum class Art { HEDGEFONDS, FONDSGESELLSCHAFT, VERMOEGENSVERWALTER, HOLDING }

    // A sender with an overview page (seite + muster, group gruppe is the link) or fixed addresses. pdf: pattern
    // of the PDF link if the letter page itself only refers to the PDF. investor: identifier in Copytrading (13F).
    // kuerzel: stock of the sender itself (then the company writes about itself).
    data class Absender(
        val id: String,
        val name: String,
        val art: Art,
        val seite: String? = null,
        val muster: String? = null,
        val gruppe: Int = 1,
        val basis: String = "",
        val anzahl: Int = 1,
        val fest: List<String> = emptyList(),
        val pdf: String? = null,
        val ohne: String? = null,
        val investor: String? = null,
        val kuerzel: Set<String> = emptySet(),
    )

    // Senders that are also listed under Nachrichten > Briefe (News > Letters, market/Rss.kt): name and overview page in one place.
    // The other senders of both lists stay separate, because for them only the terms for one of the two
    // uses are noted.
    data class Gemeinsam(val name: String, val seite: String)

    val GEMEINSAM: Map<String, Gemeinsam> = mapOf(
        "oaktree" to Gemeinsam("Oaktree (Howard Marks)", "https://www.oaktreecapital.com/insights/memos"),
        "fairfax" to Gemeinsam("Fairfax (Prem Watsa)", "https://www.fairfax.ca/investors/"),
        "himalaya" to Gemeinsam("Himalaya Capital (Li Lu)", "https://www.himcap.com/publications"),
        "montaka" to Gemeinsam("Montaka Global Investments", "https://montaka.com/blogs/quarterly-letter/"),
    )

    private fun sharedPart(id: String): Gemeinsam = GEMEINSAM.getValue(id)

    // Inclusion only if: open, without registration, without a consent page before the letters, without a ban on robots in the
    // terms, personal use allowed or not prohibited. Terms and robots.txt last read on
    // 12.11.2026.
    val ABSENDER: List<Absender> = listOf(
        Absender(
            "tweedy", "Tweedy, Browne", Art.FONDSGESELLSCHAFT, "https://www.tweedyfunds.com/commentary/",
            "href=\"(https://www\\.tweedyfunds\\.com/article/fund-commentary-q[1-4]-\\d{4}/)\"",
            pdf = "https://www\\.tweedyfunds\\.com/wp-content/uploads/[^\"]*FundCommentary[^\"]*\\.pdf",
        ),
        Absender(
            "southeastern", "Southeastern Asset Management (Longleaf)", Art.FONDSGESELLSCHAFT, "https://southeasternasset.com/mutual-fund-commentaries/",
            "href=\"(https://southeasternasset\\.com/commentary/[1-4]q\\d{2}-[a-z-]+-commentary/)\"", anzahl = 3,
        ),
        Absender(
            "weitz", "Weitz Investment Management", Art.FONDSGESELLSCHAFT,
            fest = listOf("large-cap-equity-fund", "multi-cap-equity-fund", "partners-iii-opportunity-fund")
                .map { "https://weitzinvestments.com/sitefiles/live/documents/funds/commentary/$it-commentary.pdf" },
        ),
        Absender(
            "brown", "Brown Advisory", Art.VERMOEGENSVERWALTER,
            fest = listOf("large-cap-growth-strategy", "large-cap-sustainable-growth-strategy", "small-cap-fundamental-strategy")
                .map { "https://info.brownadvisory.com/us-quarterly-commentary-$it" },
        ),
        Absender(
            "montaka", sharedPart("montaka").name, Art.FONDSGESELLSCHAFT, sharedPart("montaka").seite,
            "href=\"(https://montaka\\.com/quarterly-update-q[1-4]-\\d{4}/)\"",
        ),
        Absender(
            "generation", "Generation Investment Management", Art.VERMOEGENSVERWALTER, "https://www.generationim.com/our-strategies/global-equity/",
            "href=\"(/media/[a-z0-9]+/generation-im-q[1-4]-\\d{4}-global-equity-investor-letter\\.pdf)\"", basis = "https://www.generationim.com",
        ),
        Absender(
            "polen", "Polen Capital", Art.VERMOEGENSVERWALTER,
            fest = listOf("focus-growth", "global-growth", "international-growth").map { "https://www.polencapital.com/perspectives/$it-commentary" },
        ),
        // As under Nachrichten > Briefe (market/Rss.kt)
        Absender(
            "oaktree", sharedPart("oaktree").name, Art.VERMOEGENSVERWALTER, sharedPart("oaktree").seite,
            "<a class=\"oc-title-link\" href=\"(/insights/memo/[^\"]+)\"", basis = "https://www.oaktreecapital.com", anzahl = 2, investor = "marks",
        ),
        Absender(
            "fairfax", sharedPart("fairfax").name, Art.HOLDING, sharedPart("fairfax").seite,
            "href=\"([^\"]*Shareholders?-Letter-\\d{4}[^\"]*\\.pdf)\"", basis = "https://www.fairfax.ca", investor = "watsa",
            kuerzel = setOf("FFH", "FFH.TO", "FRFHF"),
        ),
        Absender(
            "himalaya", sharedPart("himalaya").name, Art.HEDGEFONDS, sharedPart("himalaya").seite,
            "href=\"([^\"]*\\.pdf)\"", basis = "https://www.himcap.com", anzahl = 2, ohne = "Chinese", investor = "lilu",
        ),
    )

    fun letterSender(id: String): Absender? = ABSENDER.firstOrNull { it.id == id }

    // Name for display. Firms with several letters per quarter (Brown Advisory, Polen Capital, Weitz: one letter per strategy)
    // carry the strategy in the name, otherwise identically named entries with different tendencies would stand below each other.
    fun displayNameOf(b: Brief): String {
        val a = letterSender(b.absender) ?: return b.absender
        if (a.fest.size < 2 || b.link !in a.fest) return a.name
        val slug = b.link.trimEnd('/').substringAfterLast('/').removeSuffix(".pdf")
            .removePrefix("us-quarterly-commentary-").removeSuffix("-commentary")
        val strategie = slug.split('-').filter { it.isNotBlank() }.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        return if (strategie.isBlank()) a.name else a.name + ", " + strategie
    }

    // A read letter on the device. text: paragraphs, separated by line breaks.
    @Serializable
    data class Brief(
        val absender: String,
        val link: String,
        val quartal: String = "",
        val abgerufen: Long = 0L,
        val text: String = "",
        // For SEC reports: name of the fund and type of filing
        val name: String = "",
        val form: String = "",
    )

    // ------------------------------------------------------------ Overview page

    private fun absoluteUrl(link: String, basis: String, seite: String): String = when {
        link.startsWith("http") -> link
        link.startsWith("//") -> "https:$link"
        link.startsWith("/") -> (basis.ifBlank { Regex("^https?://[^/]+").find(seite)?.value.orEmpty() }) + link
        else -> seite.substringBeforeLast('/') + "/" + link
    }

    // Links of the newest letters on the overview page: with quarter or year in the link the newest first, otherwise in
    // the order of the page.
    fun links(html: String, a: Absender): List<String> {
        val muster = a.muster ?: return a.fest
        val seite = a.seite.orEmpty()
        val alle = Regex(muster, RegexOption.IGNORE_CASE).findAllSparingly(html)
            .map { absoluteUrl(it.groupValues[a.gruppe].replace("&amp;", "&"), a.basis, seite) }
            .filter { a.ohne == null || !it.contains(a.ohne, true) }
            .distinct().toList()
        val mitZeit = alle.map { it to (quarterOf(it.trimEnd('/').substringAfterLast('/'))?.schluessel ?: 0) }
        val geordnet = if (mitZeit.any { it.second > 0 }) mitZeit.sortedByDescending { it.second }.map { it.first } else alle
        return geordnet.take(a.anzahl)
    }

    // PDF link on a letter page by the sender's pattern; null without.
    fun pdfLink(html: String, a: Absender): String? {
        val m = a.pdf ?: return null
        return Regex("href=\"($m)\"", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.replace("&amp;", "&")
    }

    // ------------------------------------------------------------ Text

    private val ENTITAETEN = mapOf(
        "nbsp" to " ", "amp" to "&", "quot" to "\"", "apos" to "'", "lt" to "<", "gt" to ">", "ndash" to "–", "mdash" to "—",
        "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "hellip" to "…", "rsquor" to "’", "bull" to "•",
        "auml" to "ä", "ouml" to "ö", "uuml" to "ü", "Auml" to "Ä", "Ouml" to "Ö", "Uuml" to "Ü", "szlig" to "ß", "eacute" to "é",
        "egrave" to "è", "euro" to "€", "pound" to "£", "trade" to "™", "reg" to "®", "copy" to "©",
    )

    // Compile the pattern once: a regex with Unicode classes costs a lot of time and native memory on Android (ICU)
    private val R_DEZ = Regex("&#(\\d+);")
    private val R_HEX = Regex("&#[xX]([0-9a-fA-F]+);")
    private val R_NAME = Regex("&([A-Za-z]{2,8});")
    private val R_KOMMENTAR = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val R_RAUM = Regex("\\s+")
    private val R_WEG = listOf("script", "style", "noscript", "svg", "nav", "header", "footer", "form", "select", "button")
        .map { tag -> Regex("<$tag\\b.*?</$tag\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)) }
    private val R_ZELLE = Regex("</?(td|th)\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val R_BLOCK = Regex("<(br|/?p|/?div|/?li|/?tr|/?h[1-6]|/?ul|/?ol|/?table|/?section|/?article|/?blockquote)\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val R_TAG = Regex("<[^>]+>")
    private val R_ZEILENRAUM = Regex("[ \\x0B\\f\\r]+")
    private val R_TAB = Regex(" *\t[ \t]*")
    private val R_VOR_ZEICHEN = Regex(" ([,.;:!?])")
    private val R_SCHLUSS = Regex("[.!?…][\"”’)]?$")
    private val R_SEITENZAHL = Regex("^\\d{1,3}$")

    fun entitiesOf(s: String): String = s
        .replaceSparingly(R_DEZ) { m -> m.groupValues[1].toIntOrNull()?.takeIf { it in 1..0x10FFFF }?.let { String(Character.toChars(it)) } ?: m.value }
        .replaceSparingly(R_HEX) { m -> m.groupValues[1].toIntOrNull(16)?.takeIf { it in 1..0x10FFFF }?.let { String(Character.toChars(it)) } ?: m.value }
        .replaceSparingly(R_NAME) { m -> ENTITAETEN[m.groupValues[1]] ?: m.value }

    // Readable text of a page: without scripts, styles, navigation and header and footer lines; blocks become lines,
    // table cells are separated by tabs (for the holdings list).
    // [0.80] Only the surroundings of the mentions of a very large HTML document (SEC fund reports up to 12 MB): windows of
    // FENSTER characters each around every candidate, merged and cut at tag boundaries. The regex chain in textFromHtml
    // over the whole document produced copies of many megabytes per pass, and garbage collection slowed down the
    // UI. Without candidates or for small documents, the document itself.
    const val FENSTER = 30_000

    fun htmlExcerpt(html: String, suche: Suche, ab: Int = 400_000): String {
        if (html.length <= ab) return html
        val bereiche = ArrayList<IntRange>()
        for ((wort, egal) in suche.candidatesFor()) {
            var i = html.indexOf(wort, 0, ignoreCase = egal)
            while (i >= 0) {
                bereiche += maxOf(0, i - FENSTER)..minOf(html.length - 1, i + wort.length + FENSTER)
                i = html.indexOf(wort, i + wort.length + FENSTER, ignoreCase = egal)
            }
        }
        if (bereiche.isEmpty()) return ""
        bereiche.sortBy { it.first }
        val sb = StringBuilder()
        var von = bereiche[0].first
        var bis = bereiche[0].last
        fun flushSentence() {
            // Start at the first '>' after the beginning and stop at the last '<' before the end, so that no tag is half inside
            val a = if (von == 0) 0 else html.indexOf('>', von).let { if (it in von..bis) it + 1 else von }
            val e = if (bis >= html.length - 1) html.length else html.lastIndexOf('<', bis).let { if (it in a..bis) it else bis + 1 }
            if (e > a) sb.append("<p>").append(html, a, e).append("</p>")
        }
        for (r in bereiche.drop(1)) {
            if (r.first <= bis + 1) bis = maxOf(bis, r.last) else { flushSentence(); von = r.first; bis = r.last }
        }
        flushSentence()
        return sb.toString()
    }

    // [0.80] Calculate over letters and reports on one thread: leaves the other cores to the UI
    val rechnen: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default.limitedParallelism(1)

    // [0.80] Hits remembered per letter and security, use only on rechnen (one thread, therefore without a lock): the card searched
    // all letters anew every time a security page was opened
    private val fundGemerkt = HashMap<String, Fundstelle?>()

    fun cachedLetterFinding(brief: Brief, suche: Suche, name: String): Fundstelle? {
        val k = brief.link + "|" + brief.text.length + "|" + suche.grund + "|" + suche.basis + "|" + name
        if (fundGemerkt.containsKey(k)) return fundGemerkt[k]
        val f = letterFinding(brief, suche, name)
        if (fundGemerkt.size > 4000) fundGemerkt.clear()
        fundGemerkt[k] = f
        return f
    }

    fun textFromHtml(html: String): String {
        // Line breaks in the source text do not count, only the blocks
        var t = html.replace(R_KOMMENTAR, " ").replace(R_RAUM, " ")
        for (r in R_WEG) t = t.replace(r, " ")
        t = t.replace(R_ZELLE, "\t")
        t = t.replace(R_BLOCK, "\n")
        t = t.replace(R_TAG, " ")
        t = emptyOne(entitiesOf(t))
        return t.lines().map { it.replace(R_ZEILENRAUM, " ").replace(R_TAB, "\t").trim(' ', '\t') }
            .filter { it.isNotEmpty() }.joinToString("\n")
    }

    // Lines of the PDF reader into paragraphs: hyphenation at line end is removed, a paragraph ends after a sentence end
    // when the next line starts with a capital and the paragraph is long enough. Page numbers are dropped.
    fun textFromPdfLines(zeilen: List<String>): String {
        val aus = StringBuilder()
        val sb = StringBuilder()
        fun endOf() {
            val t = emptyOne(sb.toString()).replace(R_RAUM, " ").replace(R_VOR_ZEICHEN, "$1").trim()
            if (t.isNotEmpty()) aus.append(t).append('\n')
            sb.setLength(0)
        }
        for (roh in zeilen) {
            val z = roh.trim()
            if (z.isEmpty() || R_SEITENZAHL.matches(z)) continue
            if (z.startsWith("•") || (sb.length >= 200 && sb.trimEnd().lastOrNull() in setOf('.', '!', '?') && z.first().isUpperCase())) endOf()
            if (sb.isNotEmpty() && sb.endsWith("-") && z.firstOrNull()?.isLowerCase() == true) sb.setLength(sb.length - 1)
            else if (sb.isNotEmpty()) sb.append(' ')
            sb.append(z)
            if (sb.length >= 3000) endOf()
        }
        endOf()
        return aus.toString().trimEnd()
    }

    // Sentences of a paragraph. Abbreviations such as „Inc.“, „Corp.“, „U.S.“ or „z. B.“ do not end a sentence.
    private val ABKUERZUNGEN = listOf(
        "Inc.", "Corp.", "Co.", "Ltd.", "Cos.", "Bros.", "Hldgs.", "Mr.", "Ms.", "Mrs.", "Dr.", "St.", "No.", "vs.", "e.g.", "i.e.", "etc.",
        "U.S.", "U.K.", "approx.", "z.B.", "z. B.", "bzw.", "ca.", "Nr.", "Mio.", "Mrd.", "inkl.", "u.a.", "Jan.", "Feb.", "Aug.", "Sept.", "Oct.", "Nov.", "Dec.",
    )
    private const val PUNKT = '\u2024'

    // Non-breaking, narrow and invisible spaces, control characters and characters from symbol fonts of the PDFs as a
    // normal space.
    private val R_LEER = Regex("[\\p{Zs}\\u200B-\\u200D\\uFEFF\\u0000-\\u0008\\u000B-\\u001F\\uE000-\\uF8FF]")
    private fun emptyOne(s: String): String = s.replace(R_LEER, " ")

    // All abbreviations in one pattern, longest first
    private val R_ABK = Regex("(?<![\\p{L}])(?:" + ABKUERZUNGEN.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } + ")")
    private val R_INITIAL = Regex("(?<=\\b[A-Z])\\.(?=[A-Z]?\\.?\\s?[A-Z][a-z])")
    private val R_SATZENDE = Regex("(?<=[.!?…])[\"”’)]?\\s+(?=[\"„“‘(]?[A-ZÄÖÜ0-9])")
    private val R_WORT = Regex("[\\p{L}][\\p{L}'’-]*|\\d[\\d.,%]*")
    private val R_QUELLE = Regex("^(sources?|notes?|quelle|quellen|hinweis|anmerkung)\\s*:", RegexOption.IGNORE_CASE)

    fun sentencesOf(absatz: String): List<String> {
        var t = emptyOne(absatz)
        t = t.replace(R_ABK) { it.value.replace('.', PUNKT) }
        // Single capital letters with a period (initials, „S.A.“)
        t = t.replace(R_INITIAL, PUNKT.toString())
        return t.split(R_SATZENDE)
            .map { it.replace(PUNKT, '.').trim() }.filter { it.isNotEmpty() }
    }

    private fun wordList(s: String): List<String> = R_WORT.findAll(s).map { it.value }.toList()

    // Running text instead of a table line, heading or list: enough words, enough lower-case ones, few numbers.
    fun isProse(satz: String): Boolean {
        if (satz.contains('\t') || satz.length > 1500) return false
        val w = wordList(satz)
        if (w.size < 7) return false
        val klein = w.count { it.first().isLowerCase() }
        val zahlen = w.count { it.first().isDigit() }
        if (R_QUELLE.containsMatchIn(satz)) return false
        return klein >= 4 && zahlen * 4 < w.size
    }

    // ------------------------------------------------------------ Name of the stock

    // Legal forms and additions at the end, „The“ at the beginning.
    private val RECHTSFORM = Regex(
        "(?i)[,.]?\\s+(inc|incorporated|corp|corporation|co|company|cos|companies|ltd|limited|plc|ag|se|sa|s\\.a|nv|n\\.v|kgaa|" +
            "gmbh|aktiengesellschaft|a/s|asa|ab|oyj|spa|s\\.p\\.a|société européenne|societe europeenne|holdings?|group|" +
            "class [a-c]|common stock|ordinary shares|adr|ads|& co|\\.com)\\.?$",
    )

    private val R_KLAMMER = Regex("\\(.*?\\)")
    private val R_DOTCOM = Regex("(?i)\\.com\\b")
    private val R_BOERSENZUSATZ = Regex("\\.[A-Z]{1,3}$")
    private val R_LETZTES_WORT = Regex("([\\p{L}]+)[,;:]?$")
    private val R_TOKEN = Regex("[\\p{L}][\\p{L}-]*")

    fun baseCompanyName(name: String): String {
        var n = name.replace(R_KLAMMER, " ").replace(R_RAUM, " ").trim().removePrefix("The ").replace(R_DOTCOM, "").trim()
        while (true) {
            val k = RECHTSFORM.replace(n, "").trim().trimEnd(',', '.', '-', '&').trim()
            if (k == n || k.isEmpty()) break
            n = k
        }
        return n
    }

    // First words that on their own denote nothing; then the first two words count.
    private val ALLGEMEIN = setOf(
        "deutsche", "american", "general", "united", "first", "national", "international", "bank", "royal", "china", "taiwan", "japan",
        "new", "global", "southern", "northern", "eastern", "western", "pacific", "atlantic", "canadian", "british", "us", "energy",
        "capital", "digital", "advanced", "applied", "texas", "intercontinental", "union", "standard", "central", "home", "west",
        "east", "north", "south", "berkshire", "banco", "the", "air", "old", "public", "real", "dr", "dr.",
    )

    // Names that are also ordinary words: they only count if the text also names the company unambiguously (full name,
    // symbol with exchange) or writes it capitalised several times in mid-sentence.
    private val MEHRDEUTIG = setOf(
        "target", "block", "shell", "gap", "snap", "unity", "match", "carrier", "progressive", "booking", "ball", "crown", "best", "pool",
        "square", "sea", "on", "now", "fair", "box", "zoom", "focus", "core", "prime", "edge", "spirit", "insight", "align", "chase",
        "dollar", "general", "coherent", "elastic", "progress", "service", "southern", "evolution", "puma", "continental", "global",
        "energy", "union", "visa",
    )

    // Abbreviations in parentheses that are not exchange symbols.
    private val KEIN_KUERZEL = setOf(
        "USA", "GDP", "ETF", "CEO", "CFO", "EPS", "IPO", "ESG", "USD", "EUR", "GBP", "FCF", "ROE", "ROIC", "EBIT", "EBITDA", "MSCI", "NAV",
        "SEC", "FED", "AI", "AUM", "YTD", "QTD", "LLC", "LP", "PLC", "AG", "SE", "IT", "EU", "UK", "US", "API", "CAGR", "GLP", "FDA",
    )

    // Other names of well-known companies, by symbol without exchange suffix.
    private val ZUSATZNAMEN = mapOf(
        "GOOGL" to listOf("Google"), "GOOG" to listOf("Google"), "TSM" to listOf("TSMC"), "META" to listOf("Facebook"),
        "BRK-B" to listOf("Berkshire Hathaway"), "BRK-A" to listOf("Berkshire Hathaway"), "BRK.B" to listOf("Berkshire Hathaway"),
        "2330" to listOf("TSMC"), "005930" to listOf("Samsung"), "NOVO-B" to listOf("Novo Nordisk"), "MC" to listOf("LVMH"),
        "LLY" to listOf("Eli Lilly", "Lilly"), "MA" to listOf("Mastercard"), "V" to listOf("Visa"), "JPM" to listOf("JPMorgan", "JP Morgan"),
        "KO" to listOf("Coca-Cola"), "IBM" to listOf("IBM"), "PG" to listOf("Procter & Gamble", "P&G"), "UNH" to listOf("UnitedHealth"), "HD" to listOf("Home Depot"),
    )

    // Search pattern for a stock. sicher: full name of several words, additional names, symbol with exchange or $;
    // kurz: the first identifying word. Hits only count when capitalised, short abbreviations only in capital letters.
    class Suche(name: String, symbol: String) {
        val grund: String = baseCompanyName(name)
        val basis: String = symbol.uppercase().let { s ->
            if (R_BOERSENZUSATZ.containsMatchIn(s) && !s.startsWith("BRK.")) s.substringBeforeLast('.') else s
        }
        private val woerterGrund = grund.split(' ').filter { it.isNotBlank() }
        private val kurz: String? = when {
            woerterGrund.size <= 1 -> null
            woerterGrund.first().lowercase().trimEnd('.') in ALLGEMEIN -> woerterGrund.take(2).joinToString(" ").takeIf { woerterGrund.size > 2 }
            else -> woerterGrund.first()
        }?.takeIf { it.length >= 3 }
        // The full name without legal form is safe if it has several parts or is not an ordinary word.
        private val grundSicher = woerterGrund.size > 1 || grund.lowercase() !in MEHRDEUTIG
        private val zusatz = ZUSATZNAMEN[basis.substringBefore('.')].orEmpty()
        private val kurzMehrdeutig = kurz != null && (kurz.lowercase() in MEHRDEUTIG || kurz.lowercase() in ALLGEMEIN)

        private fun wordPattern(w: String): Regex =
            Regex("(?<![\\p{L}\\p{N}&])" + Regex.escape(w).replace(" ", "\\E\\s+\\Q") + "(?![\\p{L}\\p{N}]|-\\p{L})", RegexOption.IGNORE_CASE)

        private val musterGrund = grund.takeIf { it.length >= 2 }?.let(::wordPattern)
        private val musterKurz = kurz?.let(::wordPattern)
        private val musterZusatz = zusatz.map(::wordPattern)
        private val kuerzelRein = basis.substringBefore('-').substringBefore('.').takeIf { it.length in 1..6 && it.all { c -> c.isLetter() } }
        private val musterBoerse = kuerzelRein?.let {
            Regex("(?:NASDAQ|NYSE|Nasdaq|NYSE American|TSX|LSE|XETRA|Xetra|OTC)\\s*:\\s*$it(?![A-Za-z])")
        }
        private val musterDollar = kuerzelRein?.let { Regex("\\$$it(?![A-Za-z])") }
        private val musterKlammer = kuerzelRein?.takeIf { it.length >= 2 && it !in KEIN_KUERZEL }?.let { Regex("\\($it\\)") }

        // Capitalised as in the text: first letter capital; abbreviations up to four characters entirely in capitals.
        // [0.80] Words searched for in the raw HTML to parse only the surroundings of the mentions: first word
        // of the name (multi-part names often have &nbsp; or a break in between in the source), short name, additional names,
        // symbols from three letters (case-sensitive). Pair: word, ignore case or not.
        fun candidatesFor(): List<Pair<String, Boolean>> = buildList {
            val erstes = woerterGrund.firstOrNull()?.takeIf { it.length >= 3 } ?: grund.takeIf { it.length >= 2 }
            erstes?.let { add(it to true); if ('&' in it) add(it.replace("&", "&amp;") to true) }
            kurz?.let { add(it to true) }
            zusatz.forEach { z -> (z.split(' ').firstOrNull { it.length >= 3 } ?: z).let { add(it to true) } }
            kuerzelRein?.takeIf { it.length >= 3 }?.let { add(it to false) }
        }.distinct()

        // [0.80] Quick pre-check without patterns: if none of the words occurs, no mention can be found either
        fun mayMention(text: String): Boolean =
            candidatesFor().any { (w, egal) -> text.indexOf(w, ignoreCase = egal) >= 0 } || (kuerzelRein != null && text.contains(kuerzelRein))

        private fun hasMatchingSpelling(treffer: String, wort: String): Boolean {
            if (!treffer.first().isUpperCase()) return false
            val kompakt = wort.replace(" ", "")
            if (kompakt.length <= 4 && kompakt.all { !it.isLetter() || it.isUpperCase() }) return treffer.filterNot { it.isWhitespace() } == kompakt
            return true
        }

        private fun matchFor(text: String, muster: Regex?, wort: String?): List<IntRange> {
            if (muster == null || wort == null) return emptyList()
            return muster.findAllSparingly(text).filter { hasMatchingSpelling(it.value, wort) }.map { it.range }.toList()
        }

        // Unambiguous mention anywhere in the text.
        fun safely(text: String): Boolean =
            (grundSicher && matchFor(text, musterGrund, grund).isNotEmpty()) ||
                zusatz.indices.any { matchFor(text, musterZusatz[it], zusatz[it]).isNotEmpty() } ||
                musterBoerse?.containsMatchIn(text) == true || musterDollar?.containsMatchIn(text) == true ||
                musterKlammer?.containsMatchIn(text) == true

        // Capitalised in mid-sentence (a lower-case word precedes the hit).
        private fun isInsideWord(text: String, r: IntRange): Boolean {
            val davor = text.substring(maxOf(0, r.first - 80), r.first).trimEnd()
            val letztes = R_LETZTES_WORT.find(davor)?.groupValues?.get(1) ?: return false
            return letztes.first().isLowerCase()
        }

        // Context of a document: whether ambiguous names count there.
        fun isInContext(text: String): Boolean {
            if (safely(text)) return true
            val w = if (!grundSicher) grund else kurz ?: return false
            val m = if (!grundSicher) musterGrund else musterKurz
            return matchFor(text, m, w).count { isInsideWord(text, it) } >= 2
        }

        // Places where a sentence names the company; kontextOk from isInContext() for the whole document.
        fun placesOf(satz: String, kontextOk: Boolean): List<IntRange> {
            val l = ArrayList<IntRange>()
            if (grundSicher || kontextOk) l += matchFor(satz, musterGrund, grund)
            zusatz.indices.forEach { l += matchFor(satz, musterZusatz[it], zusatz[it]) }
            if (kurz != null && (!kurzMehrdeutig || kontextOk)) l += matchFor(satz, musterKurz, kurz)
            musterBoerse?.findAll(satz)?.forEach { l += it.range }
            musterDollar?.findAll(satz)?.forEach { l += it.range }
            musterKlammer?.findAll(satz)?.forEach { l += it.range }
            return l.sortedBy { it.first }
        }

        fun mentions(satz: String, kontextOk: Boolean): Boolean = placesOf(satz, kontextOk).isNotEmpty()
    }

    // ------------------------------------------------------------ Direction

    // Word beginnings (with *) or whole words and phrases, English and German.
    private val POSITIV = listOf(
        "contribut*", "outperform*", "attractive*", "undervalued", "compelling", "strong*", "robust", "impressive", "excellent", "beat",
        "beats", "exceeded", "upside", "opportunit*", "confident", "conviction", "favorable", "favourable", "accelerat*", "gain", "gains",
        "gained", "rose", "rallied", "surged", "added to", "initiated", "new position", "purchased", "bought", "increased our",
        "high-quality", "high quality", "durable", "dominant", "well positioned", "well-positioned", "cheap", "bargain", "tailwind*",
        "optimistic", "excited", "best-in-class", "leading", "winner*", "compounder*", "mispriced", "upgrade*",
        "beigetragen", "gekauft", "aufgestockt", "attraktiv*", "unterbewertet*", "stark*", "chance*", "überzeugt", "gestiegen", "zugelegt",
        "solide*", "führend*", "günstig*", "rückenwind", "gewinner*", "zuversichtlich",
    )
    private val NEGATIV = listOf(
        "detract*", "underperform*", "disappoint*", "weak*", "declin*", "fell", "falling", "dropped", "slump*", "headwind*", "overvalued",
        "expensive", "concern*", "worr*", "pressure*", "challeng*", "lost", "loss", "losses", "sold", "exited", "trimmed", "reduced",
        "eliminated", "downgrad*", "slowdown", "slowing", "missed", "uncertain*", "struggl*", "short", "shorted", "fraud*", "pessimis*",
        "deteriorat*", "overhang", "write-down", "impairment*", "lawsuit*", "litigation", "cut", "cuts",
        "verkauft", "reduziert", "belastet*", "enttäusch*", "schwach*", "gefallen", "gesunken", "überbewertet*", "teuer*", "sorge*",
        "gegenwind", "verlust*", "druck", "abgestoßen", "trennten",
    )
    private val VERNEINUNG = setOf("not", "no", "never", "nor", "hardly", "nicht", "kein", "keine", "keinen", "nie", "without", "ohne")

    private class Wortliste(woerter: List<String>) {
        val stamm = woerter.filter { it.endsWith("*") }.map { it.dropLast(1) }
        val ganz = woerter.filter { !it.endsWith("*") && !it.contains(' ') }.toSet()
        val wendung = woerter.filter { it.contains(' ') }
    }
    private val POS = Wortliste(POSITIV)
    private val NEG = Wortliste(NEGATIV)

    private fun countThem(tokens: List<String>, text: String, l: Wortliste): Int {
        var n = 0
        tokens.forEachIndexed { i, t ->
            if (t in l.ganz || l.stamm.any { t.startsWith(it) }) {
                val davor = tokens.subList(maxOf(0, i - 4), i)
                n += if (davor.any { it in VERNEINUNG }) -1 else 1
            }
        }
        n += l.wendung.count { text.contains(it) }
        return n
    }

    // 1 rather positive, -1 rather negative, 0 neutral or mixed. Roughly estimated from a word list.
    fun directionOf(text: String): Int {
        val klein = text.lowercase()
        val tokens = R_TOKEN.findAll(klein).map { it.value }.toList()
        // Negated positive counts as negative and vice versa
        val p = countThem(tokens, klein, POS)
        val n = countThem(tokens, klein, NEG)
        val wert = p - n
        return when {
            wert > 0 -> 1
            wert < 0 -> -1
            else -> 0
        }
    }

    // ------------------------------------------------------------ Own statements in the letter

    enum class Eigen { KAUF, HAELT, VERRINGERT, VERKAUF, SHORT }

    private val E_SHORT = Regex("\\b(short position|short positions|we are short|we were short|shorted|our short|sold short|short seller|leerverkauf\\w*|short gegangen)\\b")
    private val E_VERKAUF = Regex("\\b(sold (our|the|all|out|the remainder|the rest|the balance)|we sold|exited|exit(ed)? (our|the) position|eliminated|fully exited|liquidated|verkauft|ausgestiegen|abgestoßen|trennten uns)\\b")
    private val E_VERRINGERT = Regex("\\b(trimmed|reduced (our|the)|we reduced|pared|reduziert|verringert)\\b")
    private val E_KAUF = Regex("\\b(bought|purchased|initiated|new position|new holding|added to|we added|increased (our|the) (position|stake|holding)|gekauft|aufgestockt|neu ins portfolio|eingestiegen)\\b")
    private val E_HAELT = Regex("\\b(we own|we have owned|our position|our holding|our stake|our investment in|we hold|we continue to own|top contributors?|contributor|detractors?|holdings? in|portfolio holding|position in|unsere position|im portfolio|wir halten|unser bestand)\\b")

    // The mention is marked as not held: „Apple (not owned)“, „we do not own Apple“.
    private val E_NICHT_NACH = Regex(
        "^[\\s,]*\\(?\\s*(not owned|not held|not a holding|unowned|which we (do not|don't|did not|didn't) (own|hold)|nicht (im portfolio|im bestand|gehalten))",
        RegexOption.IGNORE_CASE,
    )
    private val E_NICHT_VOR = Regex(
        "(do not own|don't own|did not own|didn't own|not owning|not holding|no position in|lack of (exposure to|ownership of|a position in)|halten wir nicht|nicht investiert in)\\s+(\\S+\\s+){0,2}$",
        RegexOption.IGNORE_CASE,
    )

    fun isNotHeld(satz: String, stelle: IntRange): Boolean =
        E_NICHT_NACH.containsMatchIn(satz.substring(minOf(satz.length, stelle.last + 1)).take(60)) ||
            E_NICHT_VOR.containsMatchIn(satz.substring(0, stelle.first).takeLast(60))

    // The sentence is about the contribution to the fund return. For a stock not held, „detractor“ is not criticism: it
    // rose and was missing from the fund.
    private val E_BEITRAG = Regex("\\b(detract\\w*|contribut\\w*|underperform\\w*|outperform\\w*|relative (performance|returns?))\\b", RegexOption.IGNORE_CASE)

    private val E_HANDLUNG = listOf(Eigen.SHORT to E_SHORT, Eigen.VERKAUF to E_VERKAUF, Eigen.VERRINGERT to E_VERRINGERT, Eigen.KAUF to E_KAUF)

    // Clause around a position: up to the next semicolon, colon or „but“, „while“ (German „aber“,
    // „waehrend“) before and after. „and“ does not separate, enumerations such as „A, B and C were detractors“ belong together.
    private val TEILGRENZE = Regex("[;:]|\\s[–—]\\s|\\s(but|while|whereas|aber|während|wohingegen)\\s", RegexOption.IGNORE_CASE)

    // What the letter says near the mention about its own position: only in the same clause and at most twelve
    // words before and after. Buy, sell, reduce and short take precedence over mere holding (closest to the
    // action), so that „we sold Intel and bought Microsoft“ is a buy for Microsoft and „we exited our position
    // in Microsoft“ is a sale.
    fun ownStatement(satz: String, stellen: List<IntRange>): Eigen? {
        var handlung: Pair<Eigen, Int>? = null
        var haelt = false
        for (r in stellen) {
            if (isNotHeld(satz, r)) continue
            val anfang = TEILGRENZE.findAll(satz.substring(0, r.first)).lastOrNull()?.range?.last?.plus(1) ?: 0
            val ende = TEILGRENZE.find(satz, minOf(satz.length, r.last + 1))?.range?.first ?: satz.length
            val vor = satz.substring(anfang, r.first).split(R_RAUM).takeLast(12).joinToString(" ")
            val nach = satz.substring(minOf(ende, r.last + 1), ende).split(R_RAUM).take(12).joinToString(" ")
            val fenster = "$vor ${satz.substring(r)} $nach".lowercase()
            val a = vor.length + 1
            val b = a + r.last - r.first + 1
            for ((e, rx) in E_HANDLUNG) {
                for (m in rx.findAll(fenster)) {
                    val abstand = when {
                        m.range.last < a -> a - m.range.last
                        m.range.first >= b -> m.range.first - b
                        else -> 0
                    }
                    val bisher = handlung
                    if (bisher == null || abstand < bisher.second) handlung = e to abstand
                }
            }
            if (E_HAELT.containsMatchIn(fenster)) haelt = true
        }
        return handlung?.first ?: if (haelt) Eigen.HAELT else null
    }

    // The company is in a table with numbers (holdings list, top 10 list, weights): a table row with
    // mention and number, or the mention, followed at most by legal form and name parts, then a share in percent.
    private val NACH_NAME_ANTEIL = Regex("^(?:\\s+(?:Corp|Inc|Co|Ltd|plc|Class|Cl|[A-Z][\\p{L}.&'’-]*)\\.?,?){0,3}\\s+\\(?\\d{1,3}[.,]\\d{1,2}\\s?%")

    fun isInHoldingsList(text: String, suche: Suche, kontextOk: Boolean): Boolean {
        val tabelle = text.lineSequence().any { z ->
            z.contains('\t') && z.length <= 300 && z.any { it in '0'..'9' } && suche.mentions(z, kontextOk)
        }
        if (tabelle) return true
        return text.lineSequence().any { z ->
            suche.placesOf(z, kontextOk).any { r -> NACH_NAME_ANTEIL.containsMatchIn(z.substring(r.last + 1).take(60)) }
        }
    }

    // Advertising for the own offering in the letter.
    private val WERBUNG = Regex(
        "\\b(subscribe (to|now|today)|sign up (for|today|now)|open to new investors|accepting new (investors|clients)|invest with us|" +
            "become a (client|partner|subscriber)|schedule a call|book a (call|meeting)|minimum investment|jetzt abonnieren|jetzt investieren|" +
            "newsletter abonnieren|kunde werden)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun advertisingDisclaimer(text: String): Boolean = WERBUNG.containsMatchIn(text)

    // ------------------------------------------------------------ Quarter

    data class Quartal(val jahr: Int, val q: Int) {
        // 0 for a whole year (annual letter)
        val schluessel: Int get() = jahr * 10 + (if (q == 0) 4 else q)
        val text: String get() = if (q == 0) jahr.toString() else "Q$q $jahr"
    }

    private val MONATE = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
    private val MONATE_KURZ = mapOf("mar" to 1, "jun" to 2, "sep" to 3, "dec" to 4)
    private val ORDNUNG = mapOf("first" to 1, "second" to 2, "third" to 3, "fourth" to 4, "1st" to 1, "2nd" to 2, "3rd" to 3, "4th" to 4)

    // Quarter or year from link or text; mitJahr: a year number alone is enough (links of annual letters).
    fun quarterOf(s: String, mitJahr: Boolean = true): Quartal? {
        val t = s.lowercase()
        Regex("\\bq([1-4])[\\s_-]*(20\\d\\d)\\b").find(t)?.let { return Quartal(it.groupValues[2].toInt(), it.groupValues[1].toInt()) }
        Regex("(?<![a-z0-9])q([1-4])[\\s_-]*(\\d\\d)(?![0-9])").find(t)?.let { return Quartal(2000 + it.groupValues[2].toInt(), it.groupValues[1].toInt()) }
        Regex("(?<![a-z0-9])([1-4])q[\\s_-]*(\\d{2}|20\\d\\d)(?![0-9])").find(t)?.let {
            val j = it.groupValues[2].toInt()
            return Quartal(if (j < 100) 2000 + j else j, it.groupValues[1].toInt())
        }
        Regex("\\b(first|second|third|fourth|1st|2nd|3rd|4th) quarter(?: of)?,? (20\\d\\d)\\b").find(t)?.let {
            return Quartal(it.groupValues[2].toInt(), ORDNUNG.getValue(it.groupValues[1]))
        }
        Regex("\\b([1-4])\\.\\s*quartal\\s*(20\\d\\d)\\b").find(t)?.let { return Quartal(it.groupValues[2].toInt(), it.groupValues[1].toInt()) }
        Regex("\\b(" + MONATE.joinToString("|") + ")\\s+\\d{1,2},?\\s+(20\\d\\d)\\b").find(t)?.let {
            return Quartal(it.groupValues[2].toInt(), MONATE.indexOf(it.groupValues[1]) / 3 + 1)
        }
        Regex("(?<![a-z])(mar|jun|sep|dec)[a-z]*[\\s_-]?(\\d\\d)(?![0-9])").find(t)?.let {
            return Quartal(2000 + it.groupValues[2].toInt(), MONATE_KURZ.getValue(it.groupValues[1]))
        }
        if (mitJahr) Regex("(?<![0-9])(20\\d\\d)(?![0-9])").findAllSparingly(t).map { it.groupValues[1].toInt() }.filter { it in 2000..2099 }.maxOrNull()?.let { return Quartal(it, 0) }
        return null
    }

    // Quarter of a letter: from the link, otherwise from the beginning of the text.
    fun letterQuarter(link: String, text: String): Quartal? =
        quarterOf(link.substringAfterLast('/').ifBlank { link }) ?: quarterOf(text.take(4000), mitJahr = false)

    // ------------------------------------------------------------ Hits

    // A piece of text; gekuerzt: it ends before the end of its source (the UI then lets it run out into the fade).
    data class Stueck(val text: String, val gekuerzt: Boolean = false)

    // Excerpt around the mention: the sentence with the mention, plus the next one as long as together at most grenze words.
    // A sentence that is too long is shortened around the mention.
    fun excerptOf(saetze: List<String>, i: Int, stelle: IntRange?, grenze: Int = 50): String = excerptPiece(saetze, i, stelle, grenze).text

    fun excerptPiece(saetze: List<String>, i: Int, stelle: IntRange?, grenze: Int = 50): Stueck {
        val satz = saetze[i]
        val w = satz.split(R_RAUM).filter { it.isNotEmpty() }
        if (w.size > grenze) {
            val vorWoerter = if (stelle != null) satz.substring(0, stelle.first).split(R_RAUM).count { it.isNotEmpty() } else 0
            val start = (vorWoerter - grenze / 3).coerceIn(0, w.size - grenze)
            return Stueck(w.subList(start, start + grenze).joinToString(" "), gekuerzt = start + grenze < w.size)
        }
        val naechster = saetze.getOrNull(i + 1)
        // The next sentence only if it is complete (ends with a punctuation mark)
        if (naechster != null && isProse(naechster) && R_SCHLUSS.containsMatchIn(naechster)) {
            val zusammen = w.size + naechster.split(R_RAUM).count { it.isNotEmpty() }
            if (zusammen <= grenze) return Stueck("$satz $naechster")
        }
        return Stueck(satz)
    }

    fun wordCount(s: String): Int = s.split(R_RAUM).count { it.isNotEmpty() && it != "…" }

    // Passage around an excerpt in the whole letter: the paragraph with the excerpt, plus one paragraph before and after
    // each, as long as together at most grenze words. null if the excerpt cannot be found in the text.
    fun surroundingText(text: String, auszug: String, grenze: Int = 250): String? = surroundingPiece(text, auszug, grenze)?.text

    fun surroundingPiece(text: String, auszug: String, grenze: Int = 250): Stueck? {
        fun norm(s: String) = s.replace(R_RAUM, " ").trim()
        val schluessel = norm(auszug.removePrefix("… ").removeSuffix(" …")).take(40)
        if (schluessel.isEmpty()) return null
        val absaetze = text.split('\n').map(::norm).filter { it.isNotEmpty() }
        val i = absaetze.indexOfFirst { it.contains(schluessel) }
        if (i < 0) return null
        val w = absaetze[i].split(' ').filter { it.isNotEmpty() }
        if (wordCount(absaetze[i]) > grenze) {
            // A paragraph that is too long is shortened around the hit, as with the excerpt
            val pos = absaetze[i].indexOf(schluessel)
            val vor = absaetze[i].substring(0, pos).split(' ').count { it.isNotEmpty() }
            val start = (vor - grenze / 3).coerceIn(0, w.size - grenze)
            return Stueck(w.subList(start, start + grenze).joinToString(" "), gekuerzt = start + grenze < w.size)
        }
        val teile = ArrayList<String>()
        teile += absaetze[i]
        var zahl = wordCount(absaetze[i])
        // First the paragraph before, then the one after, each only as long as the word count permits
        absaetze.getOrNull(i - 1)?.let { davor ->
            if (zahl + wordCount(davor) <= grenze) {
                teile.add(0, davor)
                zahl += wordCount(davor)
            }
        }
        absaetze.getOrNull(i + 1)?.let { danach ->
            if (zahl + wordCount(danach) <= grenze) teile += danach
        }
        return Stueck(teile.joinToString("\n\n"))
    }

    // One hit per letter.
    @Serializable
    data class Fundstelle(
        val absender: String,
        val name: String,
        val link: String,
        val quartal: String = "",
        val schluessel: Int = 0,
        val auszug: String,
        val richtung: Int = 0,
        // Eigen as name, empty without information
        val eigen: String = "",
        val bestand: Boolean = false,
        val werbung: Boolean = false,
        val nennungen: Int = 1,
        val sec: Boolean = false,
        // The excerpt ends before the end of the sentence; the UI shows the fade there.
        val gekuerzt: Boolean = false,
    )

    // Best sentence of a letter about the stock: running text with a mention, with the most judgement and
    // position words; on a tie the first one. null if the letter does not name the stock in the running text.
    fun letterFinding(brief: Brief, suche: Suche, name: String): Fundstelle? {
        val text = brief.text
        if (text.isBlank() || !suche.mayMention(text)) return null
        val kontextOk = suche.isInContext(text)
        val saetze = text.split('\n').flatMap { sentencesOf(it) }
        var best = -1
        var bestWert = Int.MIN_VALUE
        var nennungen = 0
        saetze.forEachIndexed { i, s ->
            if (!isProse(s)) return@forEachIndexed
            val st = suche.placesOf(s, kontextOk)
            if (st.isEmpty()) return@forEachIndexed
            nennungen++
            val klein = s.lowercase()
            val tokens = R_TOKEN.findAll(klein).map { it.value }.toList()
            val wert = kotlin.math.abs(countThem(tokens, klein, POS)) + kotlin.math.abs(countThem(tokens, klein, NEG)) +
                (if (ownStatement(s, st) != null) 2 else 0) - (if (s.length > 600) 2 else 0)
            if (wert > bestWert) { bestWert = wert; best = i }
        }
        if (best < 0) return null
        val st = suche.placesOf(saetze[best], kontextOk)
        val stueck = excerptPiece(saetze, best, st.firstOrNull())
        val a = stueck.text
        val q = quarterOf(brief.quartal, mitJahr = true)
        val ohnePosition = st.isNotEmpty() && st.all { isNotHeld(saetze[best], it) }
        return Fundstelle(
            absender = brief.absender, name = name, link = brief.link, quartal = q?.text ?: "", schluessel = q?.schluessel ?: 0,
            // Direction from the sentence with the mention; only if it shows none, from the whole excerpt
            auszug = a, gekuerzt = stueck.gekuerzt,
            richtung = if (ohnePosition && E_BEITRAG.containsMatchIn(saetze[best])) 0 else directionOf(saetze[best]).takeIf { it != 0 } ?: directionOf(a),
            eigen = ownStatement(saetze[best], st)?.name ?: "",
            bestand = isInHoldingsList(text, suche, kontextOk), werbung = advertisingDisclaimer(text), nennungen = nennungen, sec = brief.form.isNotBlank(),
        )
    }

    // ------------------------------------------------------------ Classification

    // 13F state of a sender for the stock (from Copytrading); KEINE: the sender files 13F, the stock is not in it.
    enum class F13 { HAELT, NEU, ERHOEHT, VERRINGERT, VERKAUFT, KEINE }

    // What is known about the position, in the order of display.
    enum class Beleg {
        FIRMA_SELBST, F13_HAELT, F13_NEU, F13_ERHOEHT, F13_VERRINGERT, F13_VERKAUFT, F13_KEINE, SCHEDULE13,
        BRIEF_KAUF, BRIEF_HAELT, BRIEF_VERRINGERT, BRIEF_VERKAUF, BRIEF_SHORT, BESTANDSLISTE, UNBEKANNT,
    }

    enum class Lage { LONG, SHORT, VERKAUFT, FIRMA, UNBEKANNT }

    // Does the statement match the position.
    enum class Passt { EIGENE_POSITIV, EIGENE_KRITISCH, SHORT_NEGATIV, SHORT_POSITIV, NACH_VERKAUF_KRITISCH, POSITIV_TROTZ_VERKAUF, FIRMA_SELBST }

    data class Einordnung(
        val belege: List<Beleg>,
        val lage: Lage,
        val passt: Passt?,
        val art: Art?,
        val werbung: Boolean,
    ) {
        // Advertises on its own behalf: positive about an own position or negative about an own short position
        val inEigenerSache: Boolean get() = passt == Passt.EIGENE_POSITIV || passt == Passt.SHORT_NEGATIV || passt == Passt.FIRMA_SELBST
    }

    // Assessment of a hit. The statement in the letter is newer than the 13F state and takes precedence for the situation.
    // Without any information it stays at „keine Position bekannt“ (no position known), without a sentence on the fit.
    fun findingClassification(f: Fundstelle, art: Art?, f13: F13?, schedule13: Boolean, firma: Boolean): Einordnung {
        val belege = ArrayList<Beleg>()
        if (firma) belege += Beleg.FIRMA_SELBST
        when (f13) {
            F13.HAELT -> belege += Beleg.F13_HAELT
            F13.NEU -> belege += Beleg.F13_NEU
            F13.ERHOEHT -> belege += Beleg.F13_ERHOEHT
            F13.VERRINGERT -> belege += Beleg.F13_VERRINGERT
            F13.VERKAUFT -> belege += Beleg.F13_VERKAUFT
            F13.KEINE -> belege += Beleg.F13_KEINE
            null -> {}
        }
        if (schedule13) belege += Beleg.SCHEDULE13
        val eigen = f.eigen.takeIf { it.isNotBlank() }?.let { runCatching { Eigen.valueOf(it) }.getOrNull() }
        when (eigen) {
            Eigen.KAUF -> belege += Beleg.BRIEF_KAUF
            Eigen.HAELT -> belege += Beleg.BRIEF_HAELT
            Eigen.VERRINGERT -> belege += Beleg.BRIEF_VERRINGERT
            Eigen.VERKAUF -> belege += Beleg.BRIEF_VERKAUF
            Eigen.SHORT -> belege += Beleg.BRIEF_SHORT
            null -> {}
        }
        if (f.bestand && eigen == null && f13 == null && !schedule13 && !firma) belege += Beleg.BESTANDSLISTE
        val lage = when {
            firma -> Lage.FIRMA
            eigen == Eigen.SHORT -> Lage.SHORT
            eigen == Eigen.VERKAUF -> Lage.VERKAUFT
            eigen != null -> Lage.LONG
            f13 == F13.VERKAUFT -> Lage.VERKAUFT
            f13 != null && f13 != F13.KEINE -> Lage.LONG
            schedule13 || f.bestand -> Lage.LONG
            else -> Lage.UNBEKANNT
        }
        if (belege.isEmpty()) belege += Beleg.UNBEKANNT
        val passt = when {
            lage == Lage.FIRMA -> Passt.FIRMA_SELBST
            f.richtung == 0 -> null
            lage == Lage.LONG -> if (f.richtung > 0) Passt.EIGENE_POSITIV else Passt.EIGENE_KRITISCH
            lage == Lage.SHORT -> if (f.richtung < 0) Passt.SHORT_NEGATIV else Passt.SHORT_POSITIV
            lage == Lage.VERKAUFT -> if (f.richtung < 0) Passt.NACH_VERKAUF_KRITISCH else Passt.POSITIV_TROTZ_VERKAUF
            else -> null
        }
        return Einordnung(belege, lage, passt, art, f.werbung)
    }

    // ------------------------------------------------------------ Summary

    data class Zusammenfassung(val absender: Int, val positiv: Int, val negativ: Int, val neutral: Int, val eigeneSache: Int)

    // Per sender the newest hit counts.
    fun summaryOf(l: List<Pair<Fundstelle, Einordnung>>): Zusammenfassung {
        val je = l.groupBy { it.first.absender + "|" + it.first.name }.map { (_, g) -> g.maxBy { it.first.schluessel } }
        return Zusammenfassung(
            je.size, je.count { it.first.richtung > 0 }, je.count { it.first.richtung < 0 }, je.count { it.first.richtung == 0 },
            je.count { it.second.inEigenerSache },
        )
    }

    // Number of reports per direction for the overview above the table (0.77).
    data class Richtungen(val positiv: Int, val neutral: Int, val negativ: Int) {
        val summe: Int get() = positiv + neutral + negativ
        fun von(r: Int): Int = when { r > 0 -> positiv; r < 0 -> negativ; else -> neutral }
    }

    fun directionCounts(l: List<Fundstelle>): Richtungen =
        Richtungen(l.count { it.richtung > 0 }, l.count { it.richtung == 0 }, l.count { it.richtung < 0 })

    // Selection by direction (-1, 0, 1); without a selection the list stays as it is. The order stays.
    fun <T> selectionOf(l: List<T>, richtung: Int?, von: (T) -> Int): List<T> =
        if (richtung == null) l else l.filter { von(it).coerceIn(-1, 1) == richtung }

    // Deduplicates hits with the same fund and the same quarter (e.g. several strategies of the same firm
    // in the same quarter such as Brown Advisory or Polen Capital), so that no duplicate/contradictory rows arise.
    // Keeps per group the most informative entry (more mentions, own position statement, holdings list, direct letter, longer excerpt).
    fun deduplicate(l: List<Fundstelle>): List<Fundstelle> {
        if (l.size <= 1) return l
        fun fundKey(f: Fundstelle): String = f.name.trim().lowercase().ifBlank { f.absender.trim().lowercase() }
        fun letterQuarterKey(f: Fundstelle): String = if (f.schluessel > 0) "s:${f.schluessel}" else "q:${f.quartal.trim().lowercase()}"
        fun isBetterFinding(a: Fundstelle, b: Fundstelle): Boolean {
            if (a.nennungen != b.nennungen) return a.nennungen > b.nennungen
            val aEigen = a.eigen.isNotBlank()
            val bEigen = b.eigen.isNotBlank()
            if (aEigen != bEigen) return aEigen
            if (a.bestand != b.bestand) return a.bestand
            if (a.sec != b.sec) return !a.sec
            return a.auszug.length > b.auszug.length
        }
        val map = LinkedHashMap<String, Fundstelle>()
        for (f in l) {
            val k = fundKey(f) + "|" + letterQuarterKey(f)
            val bisher = map[k]
            if (bisher == null || isBetterFinding(f, bisher)) map[k] = f
        }
        return map.values.toList()
    }

    // Newest first; hits older than monate months before the newest quarter are dropped (without a quarter they stay).
    // Per fund and quarter at most one hit remains.
    fun recentFindings(l: List<Fundstelle>, heute: java.time.LocalDate, monate: Int = 15): List<Fundstelle> {
        val grenze = heute.minusMonths(monate.toLong()).let { it.year * 10 + (it.monthValue - 1) / 3 + 1 }
        return deduplicate(l.filter { it.schluessel == 0 || it.schluessel >= grenze }).sortedByDescending { it.schluessel }
    }

    // ------------------------------------------------------------ SEC: full-text search (efts.sec.gov)

    // Hit of the full-text search: filing, CIK, file, type, date received, name of the fund, reference date.
    data class SecTreffer(val adsh: String, val cik: String, val datei: String, val form: String, val tag: String, val name: String, val stichtag: String) {
        val adresse: String get() = "https://www.sec.gov/Archives/edgar/data/${cik.trimStart('0')}/${adsh.replace("-", "")}/$datei"
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    // Search for fund reports (N-CSR, N-CSRS) that name the name close to wort. NEAR(15): at most 15 words
    // apart; this drops reports that only carry the stock in the holdings list.
    fun secUrl(name: String, wort: String, von: String, bis: String): String =
        "https://efts.sec.gov/LATEST/search-index?q=" + enc("\"$name\" NEAR(15) $wort") +
            "&forms=N-CSR,N-CSRS&dateRange=custom&startdt=$von&enddt=$bis"

    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonObject.text(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
    private fun JsonObject.firstString(k: String): String = ((this[k] as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.content.orEmpty()

    fun secSearchHits(antwort: String): List<SecTreffer> = runCatching {
        val o = json.parseToJsonElement(antwort) as JsonObject
        val hits = ((o["hits"] as? JsonObject)?.get("hits") as? JsonArray).orEmpty()
        hits.mapNotNull { h ->
            val ho = h as? JsonObject ?: return@mapNotNull null
            val id = (ho["_id"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val src = ho["_source"] as? JsonObject ?: return@mapNotNull null
            val adsh = src.text("adsh").ifBlank { id.substringBefore(':') }
            val datei = id.substringAfter(':', "")
            val cik = src.firstString("ciks")
            if (adsh.isBlank() || datei.isBlank() || cik.isBlank() || !Regex("^[A-Za-z0-9._-]+$").matches(datei)) return@mapNotNull null
            SecTreffer(
                adsh, cik, datei, src.text("form").ifBlank { src.text("file_type") }, src.text("file_date"),
                fundDisplayName(src.firstString("display_names")), src.text("period_ending"),
            )
        }.distinctBy { it.adsh }
    }.getOrDefault(emptyList())

    // „GABELLI GROWTH FUND (CIK 0000806857)“ becomes „Gabelli Growth Fund“; short words up to three letters stay capitalised.
    fun fundDisplayName(roh: String): String {
        val n = roh.replace(Regex("\\s*\\(CIK [0-9]+\\)\\s*"), " ").replace(R_RAUM, " ").trim()
        if (n.any { it.isLowerCase() }) return n
        val klein = setOf("OF", "THE", "AND", "FOR", "IN", "ON", "AT", "BY", "TO")
        return n.split(' ').mapIndexed { i, w ->
            when {
                i > 0 && w in klein -> w.lowercase()
                w.length <= 3 && w.all { it.isLetter() } -> w
                else -> w.lowercase().replaceFirstChar { it.uppercase() }
            }
        }.joinToString(" ")
    }
}
