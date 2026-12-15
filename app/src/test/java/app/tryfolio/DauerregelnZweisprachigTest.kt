package app.tryfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Dauerregel: Jede deutsche Aenderung steht auch englisch. In jeder Texte-Datei mit einer deutschen (DE) und einer
// englischen (EN) Textkarte haben beide dieselben Schluessel. Strikt, ohne Basisliste.
class DauerregelnZweisprachigTest {

    private val kopf = Regex("""^\s*(?:private\s+|internal\s+)?val\s+(DE|EN)\b.*=\s*mapOf\(""")
    private val ende = Regex("""^\s*(?:private\s+|internal\s+)?(?:val|fun|object|class)\s""")
    private val schluessel = Regex(""""([^"\\]+)"\s+to\s""")

    // Schluessel je Karte (DE oder EN) einer Datei
    private fun karten(zeilen: List<String>): Map<String, Set<String>> {
        val m = HashMap<String, Set<String>>()
        for (i in zeilen.indices) {
            val k = kopf.find(zeilen[i]) ?: continue
            val ks = HashSet<String>()
            var j = i
            while (true) {
                schluessel.findAll(zeilen[j]).forEach { ks += it.groupValues[1] }
                j++
                if (j >= zeilen.size || ende.containsMatchIn(zeilen[j])) break
            }
            m[k.groupValues[1]] = ks
        }
        return m
    }

    @Test
    fun deUndEnHabenDieselbenSchluessel() {
        val dateien = DauerregelnHilfe.alleDateien().filter { it.startsWith("i18n/") }
        DauerregelnHilfe.pruefeAnzahl("i18n-Dateien", dateien.size, 100)
        var geprueft = 0
        val fehler = ArrayList<String>()
        for (d in dateien) {
            val k = karten(DauerregelnHilfe.quelle(d).inhalt.lines())
            val de = k["DE"] ?: continue
            val en = k["EN"] ?: continue
            geprueft++
            val nurDe = de - en
            val nurEn = en - de
            if (nurDe.isNotEmpty() || nurEn.isNotEmpty()) {
                fehler += "$d: nur deutsch ${nurDe.sorted().take(8)}, nur englisch ${nurEn.sorted().take(8)}"
            }
        }
        DauerregelnHilfe.pruefeAnzahl("Dateien mit DE und EN", geprueft, 80)
        assertTrue("Dauerregel verletzt [zweisprachig]: Jede deutsche Aenderung auch englisch. Schluessel ohne Gegenstueck: $fehler", fehler.isEmpty())
    }

    @Test
    fun suchtestErkenntFehlendenSchluessel() {
        val q = "private val DE = mapOf(\n    \"a\" to \"x\",\n    \"b\" to \"y\",\n)\nprivate val EN = mapOf(\n    \"a\" to \"x\",\n)\nfun f() = 1\n"
        val k = karten(q.lines())
        assertEquals(setOf("a", "b"), k["DE"])
        assertEquals(setOf("a"), k["EN"])
    }
}
