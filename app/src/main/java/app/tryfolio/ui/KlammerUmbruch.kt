package app.tryfolio.ui

// Klammerinhalt bleibt beim Umbrechen zusammen: Innerhalb kurzer Klammern ersetzt binden() die normalen Leerzeichen durch
// geschuetzte (U+00A0). Umgebrochen wird dann vor der Klammer, nie mitten darin. Lange Klammern bleiben unveraendert, damit
// keine nicht umbrechbare Zeile entsteht, die breiter ist als der Bildschirm.
internal object KlammerUmbruch {
    const val MAX_ZEICHEN = 40

    // Fuer Erklaer- und Fliesstexte: Zahl und Einheit zusammenhalten, dann Klammern binden.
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

    // Index der schliessenden Klammer zur Klammer bei start; -1 ohne Gegenstueck oder bei Zeilenumbruch dazwischen.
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
