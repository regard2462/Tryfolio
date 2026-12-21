package app.tryfolio.ui

// Bracket content stays together when wrapping: within short brackets binden() replaces the normal spaces with
// non-breaking ones (U+00A0). The line then breaks before the bracket, never inside it. Long brackets stay unchanged, so
// that no unbreakable line arises that is wider than the screen.
internal object KlammerUmbruch {
    const val MAX_ZEICHEN = 40

    // For explanatory and running text: keep number and unit together, then bind brackets.
    fun fuerAnzeige(text: String): String = binden(ZahlEinheit.fest(text))

    fun binden(text: String): String {
        if ('(' !in text) return text
        val aus = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '(') {
                val ende = passende(text, i)
                if (ende > i && ende - i + 1 <= MAX_ZEICHEN) {
                    aus.append(c)
                    for (k in i + 1..ende) aus.append(if (text[k] == ' ') ' ' else text[k])
                    i = ende + 1
                    continue
                }
            }
            aus.append(c)
            i++
        }
        return aus.toString()
    }

    // Index of the closing bracket for the bracket at start; -1 without a counterpart or with a line break in between.
    private fun passende(text: String, start: Int): Int {
        var tiefe = 0
        for (k in start until text.length) {
            when (text[k]) {
                '\n' -> return -1
                '(' -> tiefe++
                ')' -> { tiefe--; if (tiefe == 0) return k }
            }
        }
        return -1
    }
}
