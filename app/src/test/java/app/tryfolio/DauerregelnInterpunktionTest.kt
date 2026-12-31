package app.tryfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Standing rules for punctuation in app texts: no dashes (em, en or hyphen with spaces),
// no semicolons, ranges with "bis" (to) instead of a dash. A single en dash stays allowed as a placeholder for a
// missing value. Only string literals of the i18n files and the Texte objects are checked. Known places are in
// the baseline list, new places are red. In files of the guide, the financial knowledge and the README the limit is zero.
class DauerregelnInterpunktionTest {

    @Test
    fun noEmDashInTexts() {
        val funde = DauerregelnHilfe.findingsIn(DauerregelnHilfe.textFileLiterals()) { DauerregelnHilfe.hasEmDash(it.text) }
        DauerregelnHilfe.checkIt("geviertstrich", "Kein Geviertstrich in App-Texten, fehlender Wert nur als einzelnes Halbgeviert", funde)
    }

    @Test
    fun noEnDashAsDashOrRange() {
        val funde = DauerregelnHilfe.findingsIn(DauerregelnHilfe.textFileLiterals()) { DauerregelnHilfe.hasEnDash(it.text) }
        DauerregelnHilfe.checkIt("halbgeviertstrich", "Kein Halbgeviertstrich im Text, Spannen mit bis (EN to) schreiben", funde)
    }

    @Test
    fun noHyphenAsDashInTexts() {
        val funde = DauerregelnHilfe.findingsIn(DauerregelnHilfe.textFileLiterals()) { DauerregelnHilfe.hasHyphenAsDash(it.text) }
        DauerregelnHilfe.checkIt("bindestrich-gedankenstrich", "Kein Gedankenstrich aus Bindestrich mit Leerzeichen (Wort - Wort)", funde)
    }

    @Test
    fun noSemicolonsInTexts() {
        val funde = DauerregelnHilfe.findingsIn(DauerregelnHilfe.textFileLiterals()) { DauerregelnHilfe.hasSemicolonInText(it.text) }
        DauerregelnHilfe.checkIt("semikolon", "Kein Semikolon in App-Texten, zwei Saetze oder ein Komma schreiben", funde)
    }

    @Test
    fun noEmDashInGuideFinanceKnowledgeAndReadme() {
        val textArten = setOf("json", "md", "txt", "html", "xml", "csv")
        val dateien = ArrayList<File>()
        dateien += DauerregelnHilfe.assets().walkTopDown().filter { it.isFile && it.extension in textArten }
        dateien += DauerregelnHilfe.parseResources().walkTopDown().filter { it.isFile && it.extension == "xml" && it.path.replace('\\', '/').contains("/values") }
        dateien += File(DauerregelnHilfe.projectRootDir(), "README.md")
        assertTrue("zu wenige Textdateien gefunden: ${dateien.size}", dateien.size > 50)
        val funde = ArrayList<String>()
        for (f in dateien) {
            f.readText().lines().forEachIndexed { i, z -> if (z.contains('—')) funde += "${f.name}:${i + 1}" }
        }
        assertTrue("Dauerregel verletzt [geviertstrich-dateien]: Geviertstrich in Anleitung, Finanzwissen oder README: ${funde.take(20)}", funde.isEmpty())
    }

    @Test
    fun scannerDetectsCharactersAndSkipsComments() {
        assertTrue(DauerregelnHilfe.hasEmDash("a — b"))
        assertFalse(DauerregelnHilfe.hasEmDash("a - b"))
        assertTrue(DauerregelnHilfe.hasEnDash("1–3 Tage"))
        assertFalse(DauerregelnHilfe.hasEnDash("–"))
        assertTrue(DauerregelnHilfe.hasHyphenAsDash("Erst - dann"))
        assertFalse(DauerregelnHilfe.hasHyphenAsDash("Pfeil -> Ziel und 5 -3"))
        assertTrue(DauerregelnHilfe.hasSemicolonInText("Erst das eine; dann das andere"))
        assertFalse(DauerregelnHilfe.hasSemicolonInText("Fish &amp; Chips und &nbsp;Rest"))
        // masked quote, template with literal, raw string, comment with dash
        val q = "// Kommentar — lang\nval a = \"er sagt \\\"x\\\" \\u2014 y\"\nval b = \"v \${\"—\"} w\"\nval c = \"\"\"roh — text\"\"\"\nval d = 'x'\n"
        val l = DauerregelnHilfe.lex(q, "probe.kt").literale
        assertEquals(3, l.size)
        assertTrue(l[0].text.contains('—'))
        assertFalse("Literal in der Vorlage gehoert nicht zum aeusseren Text", l[1].text.contains('—'))
        assertTrue(l[2].text.contains('—'))
    }
}
