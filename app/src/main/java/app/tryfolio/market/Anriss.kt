package app.tryfolio.market

import app.tryfolio.engine.findAllSparingly

// Lead for feeds that only deliver titles (ECB, SNB, Fed; their terms permit use with attribution):
// the first paragraphs after the heading, at most 400 characters, cut at the end of a sentence. Navigation, cookie notices
// and the .gov header lines are dropped; the Fed writes „For release at … Share“ before the first paragraph. Pages without text
// (the SNB's data portal) yield an empty lead. If the lead ends in the middle of the text, this is stated in Ergebnis.gekuerzt;
// the UI then lets it fade out.
object Anriss {
    // Text of the lead; gekuerzt: it does not end at the end of a sentence.
    data class Ergebnis(val text: String, val gekuerzt: Boolean = false)

    private val OHNE = Regex("<(script|style|noscript|nav|header|footer|template|svg)\\b[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val BLOCK = Regex("<(p|li|h[1-4])\\b[^>]*>(.*?)</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val STOP = Regex("(?i)cookie|einwilligung|consent|\\.gov website|https?://|for media inquiries|©")
    private val FREIGABE = Regex("^For release at .*?(-->\\s*)+", RegexOption.IGNORE_CASE)

    fun teaserFromHtml(html: String, titel: String): String = readFrom(html, titel).text

    fun readFrom(html: String, titel: String): Ergebnis {
        val bloecke = BLOCK.findAllSparingly(html.replace(OHNE, " ")).map { toPlainText(it.groupValues[2]) }.toList()
        val ganz = norm(titel)
        // SNB: „Medienmitteilung - Zwischenbericht …“, the page names only the part after the dash
        val teil = norm(titel.substringAfterLast(" - "))
        fun isHeadline(b: String): Boolean {
            val n = norm(b)
            return n.isNotEmpty() && (n == ganz || (teil.length >= 12 && n.startsWith(teil)) || (n.length >= 12 && ganz.endsWith(n)))
        }
        val ab = bloecke.indexOfFirst { isHeadline(it) }.let { if (it >= 0) it + 1 else 0 }
        val sb = StringBuilder()
        for (roh in bloecke.drop(ab)) {
            val b = roh.replace(FREIGABE, "").trim()
            if (b.length < 60 || STOP.containsMatchIn(b) || isHeadline(b)) continue
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(b)
            if (b.last() !in ".!?:…\"“”") sb.append('.')
            if (sb.length >= 160) break
        }
        return trimDown(sb.toString(), 400)
    }

    private fun trimDown(s: String, max: Int): Ergebnis {
        if (s.length <= max) return Ergebnis(s)
        val ende = Regex("[.!?](\\s|$)").findAll(s.take(max)).lastOrNull()?.range?.first
        return if (ende != null && ende > 80) Ergebnis(s.take(ende + 1)) else Ergebnis(s.take(max).substringBeforeLast(' ').trimEnd(), gekuerzt = true)
    }

    private fun norm(s: String): String = s.lowercase().replace(app.tryfolio.engine.Muster.re("[^\\p{L}\\p{N}]+"), " ").trim()

    private fun toPlainText(s: String): String = Rss.toPlainText(Sonderleser.entitiesOf(s.replace(Regex("<[^>]+>"), " ")))
}
