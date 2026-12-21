package app.tryfolio.engine

import kotlin.math.max
import kotlin.math.min

// [0.82] rules for the page break of the report, purely computed (ExportBericht.Bau applies them):
// - a paragraph of up to KURZ_ABSATZ lines is never split between two pages, longer ones only with at least MIN_ZEILEN lines per page
//   (preferably after the end of a sentence).
// - a short list (bullet points, news) stays together, a long one is split with at least MIN_ZEILEN entries per page.
// - a table up to TABELLE_ZUSAMMEN points high stays on one page, a larger one starts with header row and two rows and repeats
//   the header row on every following page.
object SeitenRegeln {
    const val KURZ_ABSATZ = 8
    const val MIN_ZEILEN = 2
    const val LISTE_ZUSAMMEN = 170f
    const val TABELLE_ZUSAMMEN = 230f

    private val SATZENDE = charArrayOf('.', '!', '?', ':', '"', '”', ')')

    // How many lines of a paragraph are on the current page (frei: that many lines still have room there).
    // Returns: all lines if they fit; 0 if the whole paragraph moves to the next page; otherwise the number of lines before the break
    fun absatzTeilung(zeilen: List<String>, frei: Int): Int {
        val n = zeilen.size
        if (frei >= n) return n
        if (n <= KURZ_ABSATZ) return 0
        val k = min(frei, n - MIN_ZEILEN)
        if (k < MIN_ZEILEN) return 0
        // prefer the end of a sentence if it is at most three lines before the end of the page
        for (i in k downTo max(MIN_ZEILEN, k - 3)) {
            val s = zeilen[i - 1].trimEnd()
            if (s.isNotEmpty() && s.last() in SATZENDE) return i
        }
        return k
    }

    // How many entries of a list (heights in points) are on the current page (frei: room in points).
    // Returns: all if they fit; 0 if the whole list moves to the next page (it is at most zusammen high); otherwise the
    // number before the break, so that at least mindest entries are on both pages
    fun listeTeilung(hoehen: List<Float>, frei: Float, zusammen: Float = LISTE_ZUSAMMEN, mindest: Int = MIN_ZEILEN): Int {
        val n = hoehen.size
        val gesamt = hoehen.sum()
        if (gesamt <= frei) return n
        if (gesamt <= zusammen) return 0
        var k = 0
        var summe = 0f
        while (k < n && summe + hoehen[k] <= frei) { summe += hoehen[k]; k++ }
        k = min(k, n - mindest)
        return if (k < mindest) 0 else k
    }

    // maximum height of heading with introduction that moves to the new page with a table
    const val ANKER_MAX = 150f

    // Does the heading with its introduction (anker, ankerY to y) move with the table to the new page? Yes, if there is an anchor, it is not already
    // at the top of the page (oben = page margin) and with the introduction is not taller than ANKER_MAX
    fun ankerZiehtMit(hatAnker: Boolean, ankerY: Float, y: Float, oben: Float): Boolean =
        hatAnker && ankerY > oben + 1f && y - ankerY <= ANKER_MAX

    // room a table needs before its first row: all of it if it is small (gesamt = rows without header, 0 = unknown), otherwise header and two rows
    fun tabellenStart(kopf: Float, zeilenGesamt: Float, zeile: Float): Float =
        if (zeilenGesamt > 0f && kopf + zeilenGesamt <= TABELLE_ZUSAMMEN) kopf + zeilenGesamt else kopf + MIN_ZEILEN * zeile
}
