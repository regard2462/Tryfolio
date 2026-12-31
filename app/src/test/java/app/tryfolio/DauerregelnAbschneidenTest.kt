package app.tryfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Standing rules against truncated names and values: never ellipsis, no "..." as shortening, no own shortening of
// body text with maxLines, FadeOutText only where already present, no shrinking font. Values stay single-line, names
// wrap. The rules apply to the source code in ui and the texts. Known places are in the baseline list.
// Loading texts of the form "Wird geladen ..." (loading) are not a shortening.
class DauerregelnAbschneidenTest {

    private val ellipsis = Regex("""\bEllipsis\b""")
    private val maxZeilen = Regex("""\bmaxLines\s*=\s*(?:[2-9]|[1-9]\d+)\b""")
    private val auslauf = Regex("""(?<!fun )\bFadeOutText\s*\(""")
    private val schrumpf = Regex("""\b(?:ShrinkingText|TextAutoSize|autoSize)\b""")

    @Test
    fun neverTextOverflowEllipsis() {
        val alle = DauerregelnHilfe.allSourceFiles()
        DauerregelnHilfe.checkFindingCount("Quelldateien", alle.size, 500)
        val funde = DauerregelnHilfe.findingsInCode(alle, ellipsis)
        DauerregelnHilfe.checkIt("ellipsis", "Namen und Werte nie mit TextOverflow.Ellipsis abschneiden, Namen umbrechen oder Kuerzel nehmen", funde)
    }

    @Test
    fun noEllipsisAsAbbreviation() {
        val ui = DauerregelnHilfe.findingsIn(DauerregelnHilfe.uiFileLiterals()) { DauerregelnHilfe.hasEllipsisInText(it.text) }
        val texte = DauerregelnHilfe.findingsIn(DauerregelnHilfe.textFileLiterals()) { DauerregelnHilfe.hasEllipsisInText(it.text) && !DauerregelnHilfe.isLoadingText(it.text) }
        DauerregelnHilfe.checkIt("auslassung", "Kein Auslassungszeichen als Kuerzung eines Namens oder Textes (Ladetexte mit ' ...' am Ende sind erlaubt)", (ui + texte).distinct())
    }

    @Test
    fun noCustomTruncationOfBodyTextWithMaxLines() {
        val funde = DauerregelnHilfe.findingsInCode(DauerregelnHilfe.uiSourceFiles(), maxZeilen)
        DauerregelnHilfe.checkIt("maxlines", "Fliesstext nicht mit maxLines ab 2 kuerzen, ExpandableText oder TruncatedText nehmen", funde)
    }

    @Test
    fun fadeTextOnlyWhereAlreadyPresent() {
        val funde = DauerregelnHilfe.findingsInCode(DauerregelnHilfe.uiSourceFiles(), auslauf)
        DauerregelnHilfe.checkIt("auslauftext", "FadeOutText nicht fuer neue Stellen verwenden, Text bricht um oder ist aufklappbar", funde)
    }

    @Test
    fun noShrinkingFont() {
        val funde = DauerregelnHilfe.findingsInCode(DauerregelnHilfe.uiSourceFiles(), schrumpf)
        DauerregelnHilfe.checkIt("schrumpftext", "Keine automatisch schrumpfende Schrift, den Aufbau aendern statt die Schrift zu verkleinern", funde)
    }

    @Test
    fun scannerDetectsPatterns() {
        val q = "// TextOverflow.Ellipsis im Kommentar\nval a = \"Ellipsis im Text\"\nText(x, overflow = TextOverflow.Ellipsis, maxLines = 2)\nfun FadeOutText(x: String) {}\nFadeOutText(y)\nShrinkingText(z)\n"
        val code = DauerregelnHilfe.lex(q, "probe.kt").code
        assertEquals(1, ellipsis.findAll(code).count())
        assertEquals(1, maxZeilen.findAll(code).count())
        assertEquals(1, auslauf.findAll(code).count())
        assertEquals(1, schrumpf.findAll(code).count())
        assertFalse(maxZeilen.containsMatchIn("Text(x, maxLines = 1)"))
        assertTrue(DauerregelnHilfe.hasEllipsisInText("Name ..."))
        assertTrue(DauerregelnHilfe.hasEllipsisInText("Name …"))
        assertTrue(DauerregelnHilfe.isLoadingText("Wird geladen …"))
        assertFalse(DauerregelnHilfe.hasEllipsisInText("Name"))
    }
}
