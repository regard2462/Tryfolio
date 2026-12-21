package app.tryfolio.engine

import app.tryfolio.plattform.regexFindAllSingleMatcher

// Regex without memory spikes on large texts (pages, XML, XBRL, JSON, PDF raw text, directories).
// Kotlin's findAll and replace with a transform create a new matcher per hit; on Android every matcher copies the whole text into
// native memory, with a text of several MB and hundreds of hits that was many hundreds of MB at once (annual index of the
// House of Representatives: 1.3 GB). From REGEX_GROSSER_TEXT characters (regexGrosserText) the functions here run with a single matcher; below that it is
// exactly Regex.findAll or Regex.replace. The results are the same in both cases.
const val REGEX_GROSSER_TEXT = 40_000

// Changeable for tests only: Int.MAX_VALUE always gives the old path (Regex.findAll), 0 always the new one (one matcher).
var regexGrosserText: Int = REGEX_GROSSER_TEXT

fun Regex.findAllSparingly(input: CharSequence, startIndex: Int = 0): Sequence<MatchResult> =
    if (input.length < regexGrosserText) findAll(input, startIndex) else regexFindAllSingleMatcher(this, input, startIndex)

// Like Regex.replace(input, transform).
fun Regex.replaceSparingly(input: CharSequence, transform: (MatchResult) -> CharSequence): String {
    if (input.length < regexGrosserText) return replace(input, transform)
    val laenge = input.length
    val sb = StringBuilder(laenge)
    var letzterStart = 0
    var gefunden = false
    for (treffer in regexFindAllSingleMatcher(this, input, 0)) {
        gefunden = true
        sb.append(input, letzterStart, treffer.range.first)
        sb.append(transform(treffer))
        letzterStart = treffer.range.last + 1
        if (letzterStart >= laenge) break
    }
    if (!gefunden) return input.toString()
    if (letzterStart < laenge) sb.append(input, letzterStart, laenge)
    return sb.toString()
}

// Like CharSequence.replace(regex, transform).
fun CharSequence.replaceSparingly(regex: Regex, transform: (MatchResult) -> CharSequence): String = regex.replaceSparingly(this, transform)
