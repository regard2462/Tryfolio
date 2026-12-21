package app.tryfolio.market

// Letter or digit like \p{L} and \p{N} in Regex.
internal fun Char.isWordCharacter(): Boolean = isLetter() || when (category) {
    CharCategory.DECIMAL_DIGIT_NUMBER, CharCategory.LETTER_NUMBER, CharCategory.OTHER_NUMBER -> true
    else -> false
}

// Contiguous sequences of letters and digits.
internal fun wordSequences(t: String): List<String> {
    val ergebnis = ArrayList<String>()
    val sb = StringBuilder()
    for (c in t) {
        if (c.isWordCharacter()) sb.append(c) else if (sb.isNotEmpty()) { ergebnis.add(sb.toString()); sb.clear() }
    }
    if (sb.isNotEmpty()) ergebnis.add(sb.toString())
    return ergebnis
}

// Whether wort occurs in t without a letter or digit before and after it, with or without distinguishing upper and lower case.
internal fun containsWholeWord(t: String, wort: String, ignoreCase: Boolean = true): Boolean {
    if (wort.isEmpty()) return false
    var i = t.indexOf(wort, 0, ignoreCase = ignoreCase)
    while (i >= 0) {
        val ende = i + wort.length
        if ((i == 0 || !t[i - 1].isWordCharacter()) && (ende >= t.length || !t[ende].isWordCharacter())) return true
        i = t.indexOf(wort, i + 1, ignoreCase = ignoreCase)
    }
    return false
}
