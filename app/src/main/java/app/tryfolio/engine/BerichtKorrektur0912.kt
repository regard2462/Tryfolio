package app.tryfolio.engine

// [0912, Gemini Welle 1 Rest: XBRL ecd Clawback] Das Deckblatt eines 10-K (Inline-XBRL; ein 10-Q hat die Haken nicht, an drei echten 10-Q geprueft) traegt zwei Haken, die die SEC seit 2023
// verlangt: "Abschluss enthaelt die Korrektur eines Fehlers" (dei:DocumentFinStmtErrorCorrectionFlag) und "eine dieser Korrekturen ist eine
// Neufassung, die eine Rueckforderungsanalyse der Vorstandsverguetung verlangt" (dei:DocumentFinStmtRestatementRecoveryAnalysisFlag).
// Am echten Bestand geprueft (Probeabrufe 09.12.2026): Apple, Microsoft und Super Micro tragen nur den ersten Haken, ungesetzt; ein 10-K/A
// mit gesetzten Haken (Enviri) traegt beide als ix:nonNumeric mit format="ixt:fixed-true". Die ecd-Elemente zur Rueckforderung selbst
// (Clawback-Politik, Betraege) stehen in keinem der geprueften Berichte; sie gehoeren in Teil III und stehen meist in der Einladung zur
// Hauptversammlung. Gelesen werden deshalb nur die beiden Haken. Reine Textsuche ohne Netz.
object BerichtKorrektur {
    // Bitmaske
    const val KORREKTUR = 1
    const val RUECKFORDERUNG = 2

    // Die Haken stehen auf dem Deckblatt, hinter dem Kopfteil (ix:header): bei Enviri nach 25 KB, Apple 118 KB, Microsoft 282 KB, Super Micro 368 KB,
    // JPMorgan 1,25 MB (Probeabrufe 09.12.2026). Bei Firmen mit sehr grossem Kopfteil kann das Deckblatt weiter hinten stehen; gelesen wird deshalb als
    // Strom bis 12 MB, im Speicher bleibt nur ein kleines Fenster um den Treffer.
    const val LESE_BYTES = 12_000_000

    // Ob der Text die Haken ueberhaupt traegt (auch ungesetzt); fehlen sie bei einem abgeschnittenen Lesen, ist nichts gelesen
    fun getaggt(html: String): Boolean = html.contains("DocumentFinStmtErrorCorrectionFlag")

    private val TAG = Regex("<ix:nonNumeric\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val NAME = Regex("\\bname\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val FORMAT = Regex("\\bformat\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val GESETZT = listOf("\u2612", "\u2611", "\u2713", "\u2714", "&#9746;", "&#9745;", "&#x2612;", "&#x2611;", "&#253;", "&#xfd;", "\u00fd", "&#254;", "&#xfe;", "\u00fe")

    private fun wahr(tag: String, text: String, ende: Int): Boolean {
        val f = FORMAT.find(tag)?.groupValues?.get(1)?.lowercase().orEmpty()
        return when {
            f.endsWith("true") -> true
            f.endsWith("false") -> false
            // Haekchenfeld als Zeichen: gesetzt, wenn ein angekreuztes Zeichen im Inhalt steht
            f.contains("ballotbox") || f.isEmpty() -> {
                val inhalt = text.substring(ende, minOf(text.length, ende + 120)).substringBefore("</ix:nonNumeric")
                GESETZT.any { inhalt.contains(it, ignoreCase = true) } || inhalt.trim().equals("true", ignoreCase = true)
            }
            else -> false
        }
    }

    // Gesetzte Haken des Deckblatts als Bitmaske; 0, wenn keiner gesetzt oder nicht getaggt ist
    fun lesen(html: String): Int {
        var m = 0
        for (t in TAG.findAllSparsam(html)) {
            val name = NAME.find(t.value)?.groupValues?.get(1) ?: continue
            val bit = when {
                name.equals("dei:DocumentFinStmtErrorCorrectionFlag", true) -> KORREKTUR
                name.equals("dei:DocumentFinStmtRestatementRecoveryAnalysisFlag", true) -> RUECKFORDERUNG
                else -> continue
            }
            if (wahr(t.value, html, t.range.last + 1)) m = m or bit
        }
        // Rueckforderungsanalyse setzt eine Korrektur voraus
        return if (m and RUECKFORDERUNG != 0) m or KORREKTUR else m
    }

    // Formulare, deren Deckblatt die Haken traegt
    val FORMEN = setOf("10-K", "10-K/A", "10-KT", "10-KT/A")
}
