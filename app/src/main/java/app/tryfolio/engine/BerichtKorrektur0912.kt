package app.tryfolio.engine

// [0912, Gemini Welle 1 Rest: XBRL ecd Clawback] The cover page of a 10-K (inline XBRL; a 10-Q does not have the check boxes, checked on
// three real 10-Qs) carries two check boxes that the SEC has required since 2023: "financial statements include the correction of an error"
// (dei:DocumentFinStmtErrorCorrectionFlag) and "one of these corrections is a restatement that requires a recovery analysis of executive
// compensation" (dei:DocumentFinStmtRestatementRecoveryAnalysisFlag). Checked on the real stock (test fetches 09.12.2026): Apple, Microsoft
// and Super Micro carry only the first check box, unchecked; a 10-K/A with checked boxes (Enviri) carries both as ix:nonNumeric with
// format="ixt:fixed-true". The ecd elements on the recovery itself (clawback policy, amounts) are in none of the checked reports; they
// belong in Part III and are usually in the invitation to the annual general meeting. Therefore only the two check boxes are read. Pure
// text search without network.
object BerichtKorrektur {
    // Bit mask
    const val KORREKTUR = 1
    const val RUECKFORDERUNG = 2

    // The check boxes are on the cover page, behind the header part (ix:header): for Enviri after 25 KB, Apple 118 KB, Microsoft 282 KB, Super Micro 368 KB,
    // JPMorgan 1.25 MB (test fetches 09.12.2026). For companies with a very large header part the cover page can be further back; therefore it is read as
    // a stream up to 12 MB, only a small window around the hit stays in memory.
    const val LESE_BYTES = 12_000_000

    // Whether the text carries the check boxes at all (also unchecked); if they are missing in a truncated read, nothing has been read
    fun isTagged(html: String): Boolean = html.contains("DocumentFinStmtErrorCorrectionFlag")

    private val TAG = Regex("<ix:nonNumeric\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val NAME = Regex("\\bname\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val FORMAT = Regex("\\bformat\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val GESETZT = listOf("\u2612", "\u2611", "\u2713", "\u2714", "&#9746;", "&#9745;", "&#x2612;", "&#x2611;", "&#253;", "&#xfd;", "\u00fd", "&#254;", "&#xfe;", "\u00fe")

    private fun isTrueValue(tag: String, text: String, ende: Int): Boolean {
        val f = FORMAT.find(tag)?.groupValues?.get(1)?.lowercase().orEmpty()
        return when {
            f.endsWith("true") -> true
            f.endsWith("false") -> false
            // Check box field as characters: checked if a ticked character is in the content
            f.contains("ballotbox") || f.isEmpty() -> {
                val inhalt = text.substring(ende, minOf(text.length, ende + 120)).substringBefore("</ix:nonNumeric")
                GESETZT.any { inhalt.contains(it, ignoreCase = true) } || inhalt.trim().equals("true", ignoreCase = true)
            }
            else -> false
        }
    }

    // Checked boxes of the cover page as a bit mask; 0 if none is checked or not tagged
    fun readFrom(html: String): Int {
        var m = 0
        for (t in TAG.findAllSparingly(html)) {
            val name = NAME.find(t.value)?.groupValues?.get(1) ?: continue
            val bit = when {
                name.equals("dei:DocumentFinStmtErrorCorrectionFlag", true) -> KORREKTUR
                name.equals("dei:DocumentFinStmtRestatementRecoveryAnalysisFlag", true) -> RUECKFORDERUNG
                else -> continue
            }
            if (isTrueValue(t.value, html, t.range.last + 1)) m = m or bit
        }
        // Recovery analysis presupposes a correction
        return if (m and RUECKFORDERUNG != 0) m or KORREKTUR else m
    }

    // Forms whose cover page carries the check boxes
    val FORMEN = setOf("10-K", "10-K/A", "10-KT", "10-KT/A")
}
