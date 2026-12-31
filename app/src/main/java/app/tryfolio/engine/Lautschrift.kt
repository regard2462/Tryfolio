package app.tryfolio.engine

// Remove phonetic transcription from description texts (0.78): entries like „[ˈæpəlˌɪŋk]“ or „/ˈæpəl/“ appear in
// encyclopedia excerpts behind the name and get in the way in the app's short text. Square brackets and slash pairs
// are only removed if they contain phonetic characters; years, footnotes or abbreviations in parentheses stay.
object Lautschrift {

    // Characters that only occur in phonetic transcription: IPA extensions, stress and length marks, single letters
    private fun isVowel(c: Char): Boolean =
        c in 'ɐ'..'ʯ' || c == 'ˈ' || c == 'ˌ' || c == 'ː' || c == 'ˑ' ||
            c == 'æ' || c == 'ŋ' || c == 'θ' || c == 'ð' || c == 'œ' || c == 'ø' || c in '̀'..'ͯ'

    private val ECKIG = Regex("""\s*\[([^\[\]]{1,80})\]""")
    private val SCHRAEG = Regex("""\s*/([^/\s][^/]{0,60})/""")
    // Leftovers in round parentheses after removal: leading separators, empty parentheses
    private val KLAMMER_ANFANG = Regex("""\(\s*[;,]\s*""")
    private val KLAMMER_LEER = Regex("""\s*\(\s*\)""")
    private val LEER_VOR_ZEICHEN = Regex("""\s+([,.;:)])""")
    private val MEHRFACH = Regex("""[ \t]{2,}""")

    fun withoutFilter(text: String): String {
        if (text.none { isVowel(it) }) return text
        var t = ECKIG.replace(text) { m -> if (m.groupValues[1].any { isVowel(it) }) "" else m.value }
        t = SCHRAEG.replace(t) { m -> if (m.groupValues[1].any { isVowel(it) }) "" else m.value }
        t = KLAMMER_ANFANG.replace(t, "(")
        t = KLAMMER_LEER.replace(t, "")
        t = LEER_VOR_ZEICHEN.replace(t, "$1")
        return MEHRFACH.replace(t, " ").trim()
    }
}
