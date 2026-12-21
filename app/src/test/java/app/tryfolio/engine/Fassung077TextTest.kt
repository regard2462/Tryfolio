package app.tryfolio.engine

import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

// Text pass 0.77: The German texts contain no dashes and none of the banned words.
// All texts of De are checked: properties directly, functions with example values.
class Fassung077TextTest {
    private val strich = listOf(0x2013.toChar(), 0x2014.toChar())
    private val gesperrt = listOf("Burggraben", "Griechen")
    private val gesperrtDe = Regex("Burggr(a|ä)b|(?<![A-Za-z])Grieche(n)?(?![a-zA-Z])")
    private val gesperrtEn = Regex("(?i)greeks")

    // Texts from before 0.77 with a dash as a range indicator (1 to 3 days, times of day).
    private val aelter = setOf("getBankDays", "withdrawalArrives", "getWithdrawalOptionSub", "regFromTo", "sectorName", "marketHours", "getZgPolyUngueltig", "regHoursCountryHint")

    private fun textsOf(obj: Any = De): List<Pair<String, String>> {
        val aus = ArrayList<Pair<String, String>>()
        fun collectAll(name: String, wert: Any?) {
            when (wert) {
                is String -> aus.add(name to wert)
                is Iterable<*> -> wert.forEach { collectAll(name, it) }
                is Pair<*, *> -> { collectAll(name, wert.first); collectAll(name, wert.second) }
            }
        }
        for (m in obj.javaClass.methods) {
            if (Modifier.isStatic(m.modifiers) || m.declaringClass == Any::class.java) continue
            val args: List<Any?> = m.parameterTypes.map<Class<*>, Any?> {
                when (it) {
                    Int::class.javaPrimitiveType -> 1
                    Long::class.javaPrimitiveType -> 1L
                    Double::class.javaPrimitiveType -> 1.5
                    Boolean::class.javaPrimitiveType -> true
                    String::class.java -> "x"
                    else -> null
                }
            }
            if (m.parameterTypes.indices.any { args[it] == null }) continue
            try { collectAll(m.name, m.invoke(obj, *args.toTypedArray())) } catch (_: Throwable) { }
        }
        return aus
    }

    @Test fun noDashesAndNoBannedWords() {
        val alle = textsOf()
        assertTrue("zu wenige Texte gelesen: ${alle.size}", alle.size > 2000)
        val fehler = alle.filter { (name, t) ->
            gesperrt.any { t.contains(it) } || (name !in aelter && strich.any { t.contains(it) })
        }
        assertTrue(fehler.joinToString("\n") { (n, t) -> n + ": " + t.take(80) }, fehler.isEmpty())
    }

    @Test fun noBannedWordsInEnglish() {
        val fehler = textsOf(En).filter { (_, t) -> gesperrtEn.containsMatchIn(t) }
        assertTrue(fehler.joinToString("\n") { (n, t) -> n + ": " + t.take(80) }, fehler.isEmpty())
    }

    // Finance knowledge data (German and English, lessons, glossary, search index).
    @Test fun financeKnowledgeWithoutBannedWords() {
        val wurzel = listOf(java.io.File("src/main/assets/finanzwissen/data"), java.io.File("../app/src/main/assets/finanzwissen/data")).first { it.exists() }
        assertTrue("Ordner fehlt: ${wurzel.absolutePath}", wurzel.isDirectory)
        val dateien = wurzel.walkTopDown().filter { it.isFile && it.extension == "json" }.toList()
        assertTrue(dateien.size > 100)
        val fehler = ArrayList<String>()
        for (f in dateien) {
            val en = f.path.replace('\\', '/').contains("/data/en/")
            val muster = if (en) gesperrtEn else gesperrtDe
            val text = f.readText()
            if (muster.containsMatchIn(text)) fehler.add(f.name)
        }
        assertTrue(fehler.joinToString("\n"), fehler.isEmpty())
    }
}
