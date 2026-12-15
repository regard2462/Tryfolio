package app.tryfolio.engine

import app.tryfolio.plattform.regexFindAllEinMatcher

// Regex ohne Speicherspitze bei grossen Texten (Seiten, XML, XBRL, JSON, PDF-Rohtext, Verzeichnisse).
// Kotlins findAll und replace mit Umformung legen je Treffer einen neuen Matcher an; auf Android kopiert jeder Matcher den ganzen Text in den
// nativen Speicher, bei einem Text von mehreren MB und hunderten Treffern waren das viele hundert MB zugleich (Jahresverzeichnis des
// Repraesentantenhauses: 1,3 GB). Ab REGEX_GROSSER_TEXT Zeichen (regexGrosserText) laufen die Funktionen hier mit einem einzigen Matcher; darunter ist es
// genau Regex.findAll bzw. Regex.replace. Die Ergebnisse sind in beiden Faellen dieselben.
const val REGEX_GROSSER_TEXT = 40_000

// Nur fuer Tests aenderbar: Int.MAX_VALUE gibt immer den alten Weg (Regex.findAll), 0 immer den neuen (ein Matcher).
var regexGrosserText: Int = REGEX_GROSSER_TEXT

fun Regex.findAllSparsam(input: CharSequence, startIndex: Int = 0): Sequence<MatchResult> =
    if (input.length < regexGrosserText) findAll(input, startIndex) else regexFindAllEinMatcher(this, input, startIndex)

// Wie Regex.replace(input, transform).
fun Regex.replaceSparsam(input: CharSequence, transform: (MatchResult) -> CharSequence): String {
    if (input.length < regexGrosserText) return replace(input, transform)
    val laenge = input.length
    val sb = StringBuilder(laenge)
    var letzterStart = 0
    var gefunden = false
    for (treffer in regexFindAllEinMatcher(this, input, 0)) {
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

// Wie CharSequence.replace(regex, transform).
fun CharSequence.replaceSparsam(regex: Regex, transform: (MatchResult) -> CharSequence): String = regex.replaceSparsam(this, transform)
