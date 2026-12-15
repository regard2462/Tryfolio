package app.tryfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Dauerregeln gegen abgeschnittene Namen und Werte: nie Ellipsis, kein "..." als Kuerzung, keine eigene Kuerzung von
// Fliesstext mit maxLines, AuslaufText nur wo schon vorhanden, keine schrumpfende Schrift. Werte bleiben einzeilig, Namen
// brechen um. Die Regeln gelten fuer den Quelltext in ui und die Texte. Bekannte Stellen stehen in der Basisliste.
// Ladetexte der Form "Wird geladen ..." sind keine Kuerzung.
class DauerregelnAbschneidenTest {

    private val ellipsis = Regex("""\bEllipsis\b""")
    private val maxZeilen = Regex("""\bmaxLines\s*=\s*(?:[2-9]|[1-9]\d+)\b""")
    private val auslauf = Regex("""(?<!fun )\bAuslaufText\s*\(""")
    private val schrumpf = Regex("""\b(?:SchrumpfText|TextAutoSize|autoSize)\b""")

    @Test
    fun niemalsTextOverflowEllipsis() {
        val alle = DauerregelnHilfe.alleDateien()
        DauerregelnHilfe.pruefeAnzahl("Quelldateien", alle.size, 500)
        val funde = DauerregelnHilfe.fundeImCode(alle, ellipsis)
        DauerregelnHilfe.pruefe("ellipsis", "Namen und Werte nie mit TextOverflow.Ellipsis abschneiden, Namen umbrechen oder Kuerzel nehmen", funde)
    }

    @Test
    fun keineAuslassungszeichenAlsKuerzung() {
        val ui = DauerregelnHilfe.fundeIn(DauerregelnHilfe.uiLiterale()) { DauerregelnHilfe.hatAuslassung(it.text) }
        val texte = DauerregelnHilfe.fundeIn(DauerregelnHilfe.textLiterale()) { DauerregelnHilfe.hatAuslassung(it.text) && !DauerregelnHilfe.istLadetext(it.text) }
        DauerregelnHilfe.pruefe("auslassung", "Kein Auslassungszeichen als Kuerzung eines Namens oder Textes (Ladetexte mit ' ...' am Ende sind erlaubt)", (ui + texte).distinct())
    }

    @Test
    fun keineEigeneKuerzungVonFliesstextMitMaxLines() {
        val funde = DauerregelnHilfe.fundeImCode(DauerregelnHilfe.uiDateien(), maxZeilen)
        DauerregelnHilfe.pruefe("maxlines", "Fliesstext nicht mit maxLines ab 2 kuerzen, AufklappText oder GekuerzterText nehmen", funde)
    }

    @Test
    fun auslaufTextNurWoSchonVorhanden() {
        val funde = DauerregelnHilfe.fundeImCode(DauerregelnHilfe.uiDateien(), auslauf)
        DauerregelnHilfe.pruefe("auslauftext", "AuslaufText nicht fuer neue Stellen verwenden, Text bricht um oder ist aufklappbar", funde)
    }

    @Test
    fun keineSchrumpfendeSchrift() {
        val funde = DauerregelnHilfe.fundeImCode(DauerregelnHilfe.uiDateien(), schrumpf)
        DauerregelnHilfe.pruefe("schrumpftext", "Keine automatisch schrumpfende Schrift, den Aufbau aendern statt die Schrift zu verkleinern", funde)
    }

    @Test
    fun suchtestErkenntDieMuster() {
        val q = "// TextOverflow.Ellipsis im Kommentar\nval a = \"Ellipsis im Text\"\nText(x, overflow = TextOverflow.Ellipsis, maxLines = 2)\nfun AuslaufText(x: String) {}\nAuslaufText(y)\nSchrumpfText(z)\n"
        val code = DauerregelnHilfe.lex(q, "probe.kt").code
        assertEquals(1, ellipsis.findAll(code).count())
        assertEquals(1, maxZeilen.findAll(code).count())
        assertEquals(1, auslauf.findAll(code).count())
        assertEquals(1, schrumpf.findAll(code).count())
        assertFalse(maxZeilen.containsMatchIn("Text(x, maxLines = 1)"))
        assertTrue(DauerregelnHilfe.hatAuslassung("Name ..."))
        assertTrue(DauerregelnHilfe.hatAuslassung("Name …"))
        assertTrue(DauerregelnHilfe.istLadetext("Wird geladen …"))
        assertFalse(DauerregelnHilfe.hatAuslassung("Name"))
    }
}
