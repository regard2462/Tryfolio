package app.tryfolio.market

// Reads an annual report without relying on its chapters. Forms 20-F are built differently by every company, and some 10-K (Intel, GE) are laid out like a brochure
// without item headings. The reader looks at the sentences instead: what the company says about competition and the headings of its
// risks. Everything is quoted verbatim; a report that does not clearly say something leaves that part empty. Pure functions without network.
object FreeFormReport {
    class Parts(val competition: String = "", val risks: List<String> = emptyList())

    private const val MAX_RISKS = 4
    private const val MIN_RISKS = 3
    private const val REGION = 1_500

    // A PDF-like layout breaks a sentence into lines: a line that starts in lower case belongs to the one before it
    internal fun paragraphs(text: String): List<String> {
        val out = ArrayList<String>()
        for (raw in text.lineSequence()) {
            val l = raw.replace('\u00a0', ' ').replace('\u200b', ' ').replace(Regex("\\s+"), " ").trim().trimStart('\u2022', '\uffee', ' ')
            if (l.isEmpty()) continue
            val last = out.lastOrNull()
            if (last != null && last.length in 25..1_500 && last.last() !in ".!?:;" && (l[0].isLowerCase() || last.last() == ',')) out[out.size - 1] = "$last $l" else out += l
        }
        return out
    }

    // ------------------------------------------------------------ Competition

    private val COMPETITORS = Regex("(?i)\\bcompetitors (?:include|are|such as)\\b|\\bcompetes? (?:with|against)\\b|\\bcompetition from\\b")
    private val COMPETITIVE = Regex("(?i)\\b(?:highly|intensely|very|extremely|increasingly) competitive\\b|\\b(?:face|faces|encounter|intense|significant|strong) competition\\b")

    // Competition for staff, patients or takeover targets is not the competition for customers
    private val OTHER_COMPETITION = Regex("(?i)talent|recruit|personnel|individuals|executive|director|intellectual property|employees|patients|shareholders|acquisition|forward-looking|remuneration")

    private fun competition(paragraphs: List<String>): String {
        var second = ""
        for (p in paragraphs) {
            if (!p.contains("compet", true)) continue
            for (s in BerichtText.sentencesOf(p.take(4_000))) {
                if (s.length !in 50..320 || !s.endsWith('.') || OTHER_COMPETITION.containsMatchIn(s) || !s[0].isUpperCase()) continue
                if (COMPETITORS.containsMatchIn(s) && s.contains(Regex("(?i)\\bwe\\b|\\bour\\b"))) return s
                if (second.isEmpty() && COMPETITIVE.containsMatchIn(s)) second = s
            }
        }
        return second
    }

    // ------------------------------------------------------------ Risks

    private val RISK_CHAPTER = Regex("(?i)^(?:(?:item\\s*(?:1a|3\\.?\\s*d?)|3\\.\\s*d)\\.?\\s*)?(?:[a-d]\\.\\s*)?(?:our |principal |key )?risk factors\\b.{0,45}$|^(?:our )?principal risks(?: and uncertainties)?$")
    private val RISK_END = Regex("(?i)^item\\s*(?:1b|1c|2|4)\\b.{0,60}$|^unresolved staff comments$|^(?:4\\.?\\s*a?\\.?\\s*)?information on the company$")
    private val RISK_WORD = Regex("(?i)\\b(?:could|may|might|depend\\w*|subject to|exposed?|fail(?:ure|s)?|unable|inability|rely|relian\\w*|adverse\\w*|harm|disrupt\\w*|threat\\w*|competitive|volatil\\w*|fluctuat\\w*|pressures?|declines?)\\b")
    private val GENERIC = Regex(
        "(?i)described (?:below|above|in)|discussed (?:below|above|in)|following (?:risk|factor)|risk factors|any of these|these risks|this section|annual report|forward-looking|\\bsee\\b|should (?:carefully )?(?:consider|read)|" +
            "^(?:in addition|for example|as a result|however|moreover|furthermore|such|these|this|if any|also|generally|by |in this context|additionally|risks? (?:related|relating) to)\\b|not (?:currently )?(?:known|aware)|materiali[sz]e|mitigat|fiduciary|announcement|we can avoid|:$",
    )
    private val TITLED = Regex("^\\p{Lu}[\\p{L} ,&'/()-]{3,70}: (?=\\p{Lu})")
    private val TOPICS = listOf("suppl", "customer|client", "compet|pric", "regulat|law|legislat|tariff|sanction|export", "cyber|security|data", "patent|intellectual", "demand|econom", "litigation|legal")

    // The heading of a risk: a paragraph of one sentence with the explanation below it, or a title with a colon and a sentence
    private fun riskHeading(p: String, next: String): String? {
        val titled = TITLED.find(p)
        val s = if (titled != null) p.substring(titled.range.last + 1) else p
        if (s.length !in 45..330 || !s[0].isUpperCase() || GENERIC.containsMatchIn(p) || !RISK_WORD.containsMatchIn(s)) return null
        if (s.count { it.isDigit() } > 6 || s.split(' ').size < 8 || BerichtText.sentencesOf(s).size > 1) return null
        if (next.length < 180) return null
        return s
    }

    // Some reports (Shell, Novartis) put a title or a label like "Risk description" above a short summary of the risk
    private fun summary(before: String, p: String): String? {
        if (before.length > 90 || p.length !in 30..450 || GENERIC.containsMatchIn(p)) return null
        if (before.equals("Risk description", true) && p.length <= 250 && !p.endsWith('.') && !p.endsWith(':')) return p
        val s = BerichtText.sentencesOf(p).first()
        return s.takeIf { it.length in 45..330 && it.endsWith('.') && it[0].isUpperCase() && RISK_WORD.containsMatchIn(it) && it.none { c -> c.isDigit() } }
    }

    private fun risks(paragraphs: List<String>): List<String> {
        var best = emptyList<String>()
        var skip = -1
        for ((k, p) in paragraphs.withIndex()) {
            if (k < skip || p.length > 90 || !RISK_CHAPTER.containsMatchIn(p)) continue
            val found = LinkedHashSet<String>()
            val summaries = LinkedHashSet<String>()
            var i = k + 1
            while (i < minOf(paragraphs.size - 1, k + REGION)) {
                if (i > k + 20 && RISK_END.containsMatchIn(paragraphs[i])) break
                riskHeading(paragraphs[i], paragraphs[i + 1])?.let { found += it }
                summary(paragraphs[i - 1], paragraphs[i])?.let { summaries += it }
                i++
            }
            if (found.size < MIN_RISKS) found += summaries
            if (found.size > best.size) { best = found.toList(); skip = k + 200 }
        }
        if (best.size < MIN_RISKS) return emptyList()
        // One per topic, in the order of the report; without enough topics the first ones
        val chosen = LinkedHashSet<String>()
        for (t in TOPICS) { if (chosen.size >= MAX_RISKS) break; best.firstOrNull { it !in chosen && Regex("(?i)\\b(?:$t)").containsMatchIn(it) }?.let { chosen += it } }
        for (r in best) { if (chosen.size >= MIN_RISKS) break; chosen += r }
        return best.filter { it in chosen }
    }

    fun read(text: String): Parts {
        val p = paragraphs(text)
        return Parts(competition(p), risks(p))
    }
}
