package app.tryfolio.engine

import app.tryfolio.ui.Ident
import app.tryfolio.ui.SeitenMerker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// The security page scrolls without stutter. Computed values stay in the page's memory (SeitenMerker.gerechnet), and
// every entry of the LazyColumn carries a fixed key (search test over the source).
class Fassung077RollenTest {
    private fun sourcesOf(): File =
        listOf("src/main/java/app/tryfolio/ui", "../app/src/main/java/app/tryfolio/ui").map { File(it) }.first { it.isDirectory }

    // ---- computed

    @Test fun sameInputsComputeOnlyOnce() {
        val m = SeitenMerker()
        var aufrufe = 0
        val a = m.computed("k", listOf(1, "x")) { aufrufe++; listOf(1, 2, 3) }
        val b = m.computed("k", listOf(1, "x")) { aufrufe++; listOf(9) }
        assertEquals(1, aufrufe)
        assertSame(a, b)
    }

    @Test fun otherInputsRecompute() {
        val m = SeitenMerker()
        var aufrufe = 0
        assertEquals("a1", m.computed("k", listOf(1)) { aufrufe++; "a1" })
        assertEquals("a2", m.computed("k", listOf(2)) { aufrufe++; "a2" })
        assertEquals(2, aufrufe)
        // After that the new state applies
        assertEquals("a2", m.computed("k", listOf(2)) { aufrufe++; "a3" })
        assertEquals(2, aufrufe)
    }

    @Test fun keysAreIndependent() {
        val m = SeitenMerker()
        assertEquals(1, m.computed("a", listOf(0)) { 1 })
        assertEquals(2, m.computed("b", listOf(0)) { 2 })
        assertEquals(1, m.computed("a", listOf(0)) { 99 })
        assertEquals(2, m.computed("b", listOf(0)) { 99 })
    }

    @Test fun nullResultStaysCached() {
        val m = SeitenMerker()
        var aufrufe = 0
        val a: String? = m.computed("k", listOf(1)) { aufrufe++; null }
        val b: String? = m.computed("k", listOf(1)) { aufrufe++; "neu" }
        assertEquals(null, a)
        assertEquals(null, b)
        assertEquals(1, aufrufe)
    }

    @Test fun identityAppliesOnlyToSameInstance() {
        val liste = listOf(1, 2, 3)
        val kopie = listOf(1, 2, 3)
        assertEquals(Ident(liste), Ident(liste))
        assertNotEquals(Ident(liste), Ident(kopie))
        val m = SeitenMerker()
        var aufrufe = 0
        m.computed("k", listOf(Ident(liste))) { aufrufe++; 1 }
        m.computed("k", listOf(Ident(liste))) { aufrufe++; 1 }
        assertEquals(1, aufrufe)
        m.computed("k", listOf(Ident(kopie))) { aufrufe++; 1 }
        assertEquals(2, aufrufe)
    }

    @Test fun stateStaysSamePerKey() {
        val m = SeitenMerker()
        val a = m.zustand("x") { 1 }
        a.value = 5
        assertEquals(5, m.zustand("x") { 1 }.value)
    }

    // ---- search tests over ui/InstrumentScreen.kt

    // Arguments of a call from the opening parenthesis to the matching closing one (strings skipped)
    private fun callArguments(text: String, offen: Int): String {
        var tiefe = 0
        var i = offen
        var inString = false
        while (i < text.length) {
            val c = text[i]
            if (inString) {
                if (c == '\\') i++ else if (c == '"') inString = false
            } else when (c) {
                '"' -> inString = true
                '(' -> tiefe++
                ')' -> { tiefe--; if (tiefe == 0) return text.substring(offen, i + 1) }
            }
            i++
        }
        return text.substring(offen)
    }

    private fun findLazyCalls(text: String): List<Pair<Int, String>> {
        // item { ... } without parentheses also counts: it has no key
        val treffer = Regex("""(?<![A-Za-z0-9_.])(item|items|itemsIndexed)\s*[({]""").findAll(text)
        return treffer.map { m ->
            val zeile = text.substring(0, m.range.first).count { it == '\n' } + 1
            zeile to (if (text[m.range.last] == '(') callArguments(text, m.range.last) else "{")
        }.toList()
    }

    @Test fun everyPageItemHasKey() {
        val text = File(sourcesOf(), "InstrumentScreen.kt").readText()
        val alle = findLazyCalls(text)
        assertTrue("keine Eintraege gefunden", alle.size > 20)
        val ohne = alle.filter { !Regex("""\bkey\s*=""").containsMatchIn(it.second) }.map { it.first }
        assertTrue("item/items ohne key in InstrumentScreen.kt, Zeilen $ohne", ohne.isEmpty())
    }

    @Test fun everyPageItemHasContentTypeOrIsSingle() {
        // Lists with several entries of the same type (items, itemsIndexed) need the contentType
        val text = File(sourcesOf(), "InstrumentScreen.kt").readText()
        val ohne = Regex("""(?<![A-Za-z0-9_.])(items|itemsIndexed)\(""").findAll(text).map { m ->
            val zeile = text.substring(0, m.range.first).count { it == '\n' } + 1
            zeile to callArguments(text, m.range.last)
        }.filter { !it.second.contains("contentType") }.map { it.first }.toList()
        assertTrue("items ohne contentType, Zeilen $ohne", ohne.isEmpty())
    }

    @Test fun scannerDetectsItemWithoutKey() {
        val probe = "LazyColumn {\n    item { Text(\"a\") }\n    item(key = \"b\") { Text(\"b\") }\n    items(liste, key = { it }) { }\n}\n"
        val ohne = findLazyCalls(probe).filter { !Regex("""\bkey\s*=""").containsMatchIn(it.second) }.map { it.first }
        assertEquals(listOf(2), ohne)
    }

    @Test fun scrollPositionIsReadOnlyInLambdas() {
        val text = File(sourcesOf(), "InstrumentScreen.kt").readText()
        assertFalse("firstVisibleItemIndex im Aufbau der Seite", text.contains("firstVisibleItemIndex"))
        val zeilen = text.lines().filter { it.contains("canScrollBackward") }
        assertTrue("canScrollBackward ausserhalb eines Lambdas: $zeilen", zeilen.all { it.contains("{ !liste.canScrollBackward }") })
    }

    @Test fun cardRowsAreListItems() {
        // The cards that emit their rows as individual entries add their entries to the list via listSection
        val text = File(sourcesOf(), "InstrumentScreen.kt").readText()
        listOf(
            "opportunitiesSection(merker)", "dependenciesSection(merker)", "investorLettersSection(merker)", "eodhdListSection(merker)",
            "returnRiskSection(merker)", "etfLookThroughSection(merker)", "indexComponentsSection(merker)",
            "ukVotingRightsSection(merker)", "fdaSections(merker)", "agenciesSection(merker)", "lobbySection(merker)",
        ).forEach { assertTrue("fehlt: $it", text.contains(it)) }
    }
}
