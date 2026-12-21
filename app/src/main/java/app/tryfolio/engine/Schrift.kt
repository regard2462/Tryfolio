package app.tryfolio.engine

// [0.80] Script of a name. Names from registers come in the script of the country (Hebrew, Cyrillic, Chinese,
// Japanese, Arabic ...); the app shows companies and persons in Latin script. Latin are the letters up to U+024F
// (Basic, Latin-1, Extensions A and B), Extensions C to E and the full-width letters. Pure calculation without
// platform calls.
object Schrift {
    fun lateinisch(c: Char): Boolean = c.code <= 0x024F || c.code in 0x1E00..0x1EFF || c.code in 0x2C60..0x2C7F ||
        c.code in 0xA720..0xA7FF || c.code in 0xFF21..0xFF3A || c.code in 0xFF41..0xFF5A

    // No letter outside the Latin script (digits and punctuation do not count)
    fun istLateinisch(s: String): Boolean = s.none { it.isLetter() && !lateinisch(it) }

    // At least one letter of another script
    fun hatFremdschrift(s: String): Boolean = !istLateinisch(s)
}
