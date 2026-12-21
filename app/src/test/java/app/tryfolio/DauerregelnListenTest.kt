package app.tryfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Standing rule: scrolling must be smooth. Long lists are individual items of the LazyColumn with a fixed key and contentType.
// Fassung077RollenTest checks this for the security page, this test for the whole UI (items and itemsIndexed).
// Known places are in the baseline list, new places are red.
class DauerregelnListenTest {

    private val aufruf = Regex("""(?<![A-Za-z0-9_.])(?:items|itemsIndexed)\s*\(""")

    private fun argumente(code: String, offen: Int): String {
        var tiefe = 0
        var i = offen
        while (i < code.length) {
            when (code[i]) {
                '(' -> tiefe++
                ')' -> { tiefe--; if (tiefe == 0) return code.substring(offen, i + 1) }
            }
            i++
        }
        return code.substring(offen)
    }

    // Calls of items or itemsIndexed whose arguments must contain the word
    private fun ohne(muster: Regex): List<Pair<String, Int>> =
        DauerregelnHilfe.uiDateien().flatMap { d ->
            val q = DauerregelnHilfe.quelle(d)
            aufruf.findAll(q.lex.code).filter { m ->
                !muster.containsMatchIn(argumente(q.lex.code, m.range.last))
            }.map { d to q.lex.zeilenNr[it.range.first] }.toList()
        }

    @Test
    fun itemsHabenEinenKey() {
        DauerregelnHilfe.pruefeAnzahl("ui-Dateien", DauerregelnHilfe.uiDateien().size, 300)
        DauerregelnHilfe.pruefe("items-ohne-key", "items oder itemsIndexed in der Oberflaeche brauchen key = ...", ohne(Regex("""\bkey\s*=""")))
    }

    @Test
    fun itemsHabenEinenContentType() {
        DauerregelnHilfe.pruefe("items-ohne-contenttype", "items oder itemsIndexed in der Oberflaeche brauchen contentType = ...", ohne(Regex("""\bcontentType\s*=""")))
    }

    @Test
    fun suchtestErkenntItemsOhneKey() {
        val code = DauerregelnHilfe.lex("LazyColumn {\n items(liste) { }\n items(liste, key = { it }) { }\n x.items(a) { }\n}\n", "probe.kt").code
        val treffer = aufruf.findAll(code).map { argumente(code, it.range.last) }.toList()
        assertEquals(2, treffer.size)
        assertEquals(1, treffer.count { !Regex("""\bkey\s*=""").containsMatchIn(it) })
        assertTrue(treffer.any { it.contains("key") })
    }
}
