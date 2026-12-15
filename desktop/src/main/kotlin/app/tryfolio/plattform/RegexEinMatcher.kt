package app.tryfolio.plattform

import java.util.regex.Matcher

// Alle Treffer eines Musters mit EINEM Matcher. Kotlins findAll legt je Treffer einen neuen Matcher an, und auf Android kopiert jeder
// Matcher (ICU) den ganzen Text in den nativen Speicher; bei grossen Texten mit vielen Treffern waren das hunderte Kopien zugleich.
// Gleiche Treffer wie Regex.findAll(text, startIndex); die Folge laesst sich mehrfach durchlaufen (jeder Durchlauf mit eigenem Matcher),
// die Treffer sind unabhaengig vom Matcher lesbar.
fun regexFindAllEinMatcher(re: Regex, text: CharSequence, startIndex: Int): Sequence<MatchResult> {
    if (startIndex < 0 || startIndex > text.length) throw IndexOutOfBoundsException("Start index out of bounds: $startIndex, input length: ${text.length}")
    val quelle = text.toString()
    return Sequence { EinMatcherDurchlauf(re, quelle, startIndex) }
}

private class EinMatcherDurchlauf(private val re: Regex, private val quelle: String, private val start: Int) : Iterator<MatchResult> {
    private val matcher: Matcher = re.toPattern().matcher(quelle)
    private var erstes = true
    private var gesucht = false
    private var gefunden = false

    override fun hasNext(): Boolean {
        if (!gesucht) {
            gefunden = if (erstes && start > 0) matcher.find(start) else matcher.find()
            erstes = false
            gesucht = true
        }
        return gefunden
    }

    override fun next(): MatchResult {
        if (!hasNext()) throw NoSuchElementException()
        gesucht = false
        return EinTreffer(re, quelle, matcher)
    }
}

private class EinTreffer(private val re: Regex, private val quelle: String, m: Matcher) : MatchResult {
    private val anzahl = m.groupCount() + 1
    private val von = IntArray(anzahl) { m.start(it) }
    private val bis = IntArray(anzahl) { m.end(it) }

    override val range: IntRange get() = von[0] until bis[0]
    override val value: String get() = quelle.substring(von[0], bis[0])
    override val groupValues: List<String> by lazy { List(anzahl) { if (von[it] >= 0) quelle.substring(von[it], bis[it]) else "" } }
    override val groups: MatchGroupCollection by lazy {
        object : AbstractCollection<MatchGroup?>(), MatchGroupCollection {
            override val size: Int get() = anzahl
            override fun iterator(): Iterator<MatchGroup?> = (0 until anzahl).map { get(it) }.iterator()
            override fun get(index: Int): MatchGroup? {
                if (index < 0 || index >= anzahl) throw IndexOutOfBoundsException("No group $index")
                return if (von[index] >= 0) MatchGroup(quelle.substring(von[index], bis[index]), von[index] until bis[index]) else null
            }
        }
    }

    override fun next(): MatchResult? {
        val naechster = bis[0] + if (bis[0] == von[0]) 1 else 0
        return if (naechster <= quelle.length) re.find(quelle, naechster) else null
    }
}
