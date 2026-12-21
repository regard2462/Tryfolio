package app.tryfolio.engine

import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

// Version 0.78: markup of the explanatory texts. The parsing is correct, every German markup has its English
// counterpart and no text contains dashes.
class Fassung078ErklaertextTest {

    @Test fun paragraphsBulletsAndHeadings() {
        val b = Erklaertext.splitApart("Was es ist.\n\nSo liest man es:\n• Rot: hoch\n• ohne Begriff\n\n\nGrenzen stehen hier.\n")
        assertEquals(
            listOf(
                Erklaertext.Absatz("Was es ist."), Erklaertext.Luecke, Erklaertext.Kopf("So liest man es:"),
                Erklaertext.Punkt("Rot", "hoch"), Erklaertext.Punkt(null, "ohne Begriff"), Erklaertext.Luecke,
                Erklaertext.Absatz("Grenzen stehen hier."),
            ),
            b,
        )
        assertEquals(Erklaertext.Zahl(absaetze = 2, punkte = 2, koepfe = 1, skalen = 0, luecken = 2), Erklaertext.countThem("Was es ist.\n\nSo liest man es:\n• Rot: hoch\n• ohne Begriff\n\nGrenzen stehen hier."))
    }

    @Test fun headingOnlyShortAndWithFollowingText() {
        // At the end of the text a line with a colon is an ordinary paragraph
        assertEquals(listOf(Erklaertext.Absatz("Die Phasen:")), Erklaertext.splitApart("Die Phasen:"))
        val lang = "Diese Zeile ist deutlich zu lang für eine Zwischenüberschrift:"
        assertTrue(lang.length > Erklaertext.KOPF_MAX)
        assertEquals(Erklaertext.Absatz(lang), Erklaertext.splitApart("$lang\n• a").first())
        // Two sentences on one line are not a heading
        assertEquals(Erklaertext.Absatz("Erst das. Dann das:"), Erklaertext.splitApart("Erst das. Dann das:\n• a").first())
        assertEquals(Erklaertext.Kopf("Ablauf:"), Erklaertext.splitApart("Ablauf:\n1. eins").first())
    }

    @Test fun termOnlyShortAndWithoutPunctuation() {
        fun pointOf(t: String) = Erklaertext.splitApart("• $t").single() as Erklaertext.Punkt
        assertEquals("VaR 95 %", pointOf("VaR 95 %: An 95 von 100 Tagen war der Verlust kleiner.").begriff)
        assertEquals("Positiv heißt", pointOf("Positiv heißt: mehr Arbeitskräfte.").begriff)
        // Time of day, a sentence before the colon, too many words, nothing after it
        assertNull(pointOf("Handel ab 9:30 Uhr").begriff)
        assertNull(pointOf("Erst lesen. Dann: handeln").begriff)
        assertNull(pointOf("Arbeitsmarktdaten und Aktien je nach Lage: Boyd").begriff)
        assertNull(pointOf("Folgendes gilt:").begriff)
        assertEquals("Folgendes gilt:", pointOf("Folgendes gilt:").text)
    }

    @Test fun scaleWithLimitAndEnds() {
        val s = Erklaertext.splitApart("[skala] AAA | AA | A | BBB | BB | B | CCC | D ; grenze=BBB ; links=beste Note ; rechts=Zahlungsausfall").single() as Erklaertext.Skala
        assertEquals(listOf("AAA", "AA", "A", "BBB", "BB", "B", "CCC", "D"), s.stufen)
        assertEquals(3, s.grenze)
        assertEquals("beste Note", s.links)
        assertEquals("Zahlungsausfall", s.rechts)
        val ohne = Erklaertext.splitApart("[skala] schwach | mäßig | stark").single() as Erklaertext.Skala
        assertEquals(-1, ohne.grenze)
        assertNull(ohne.links)
        // An unknown or last level as boundary separates nothing; a single level is not a scale
        assertEquals(-1, (Erklaertext.splitApart("[skala] a | b ; grenze=c").single() as Erklaertext.Skala).grenze)
        assertEquals(-1, (Erklaertext.splitApart("[skala] a | b ; grenze=b").single() as Erklaertext.Skala).grenze)
        assertTrue(Erklaertext.splitApart("[skala] allein").single() is Erklaertext.Absatz)
    }

    @Test fun unmarkedStaysOneText() {
        assertFalse(Erklaertext.isMarkedUp("Ein Satz. Noch einer."))
        assertTrue(Erklaertext.isMarkedUp("Ein Satz.\n\nNoch einer."))
        assertTrue(Erklaertext.isMarkedUp("• Punkt"))
        assertEquals(listOf(Erklaertext.Absatz("Ein Satz. Noch einer.")), Erklaertext.splitApart("Ein Satz. Noch einer."))
    }

    // All texts of one language: properties directly, functions with example values (the same for both languages).
    private fun textsOf(obj: Any): Map<String, List<String>> {
        val aus = LinkedHashMap<String, MutableList<String>>()
        fun collectAll(name: String, wert: Any?) {
            when (wert) {
                is String -> aus.getOrPut(name) { ArrayList() }.add(wert)
                is Iterable<*> -> wert.forEach { collectAll(name, it) }
                is Pair<*, *> -> { collectAll(name, wert.first); collectAll(name, wert.second) }
            }
        }
        for (m in obj.javaClass.methods.sortedBy { it.name + it.parameterTypes.joinToString { p -> p.name } }) {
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
            val schluessel = m.name + "/" + m.parameterTypes.size
            try { collectAll(schluessel, m.invoke(obj, *args.toTypedArray())) } catch (_: Throwable) { }
        }
        return aus
    }

    @Test fun germanAndEnglishStructuredAlike() {
        val de = textsOf(De)
        val en = textsOf(En)
        assertTrue("zu wenige Texte gelesen: ${de.size}", de.size > 2000)
        var gegliedert = 0
        val fehler = ArrayList<String>()
        for ((name, d) in de) {
            val e = en[name] ?: continue
            if (d.size != e.size) continue
            for (i in d.indices) {
                if (!Erklaertext.isMarkedUp(d[i]) && !Erklaertext.isMarkedUp(e[i])) continue
                gegliedert++
                val zd = Erklaertext.countThem(d[i])
                val ze = Erklaertext.countThem(e[i])
                // Whether a line is a subheading or a paragraph depends on its length; the sum is compared.
                val gleich = zd.absaetze + zd.koepfe == ze.absaetze + ze.koepfe && zd.punkte == ze.punkte && zd.skalen == ze.skalen && zd.luecken == ze.luecken
                if (!gleich) fehler.add("$name[$i]: de $zd, en $ze")
            }
        }
        assertTrue("zu wenige gegliederte Texte: $gegliedert", gegliedert > 100)
        assertTrue(fehler.joinToString("\n"), fehler.isEmpty())
    }

    // The same on the source, so that every branch of a selection counts too: per entry the same number of blank lines,
    // bullet points and scales in both languages.
    private fun quelle(datei: String): Map<String, List<Int>> {
        val pfad = "src/main/java/app/tryfolio/i18n/$datei"
        val f = listOf(java.io.File(pfad), java.io.File("app/$pfad"), java.io.File("../app/$pfad")).first { it.exists() }
        val kopf = Regex("^\\s*override (?:val|fun) (\\w+)")
        val aus = LinkedHashMap<String, IntArray>()
        var name: String? = null
        fun numberFrom(zeile: String, teil: String) = zeile.windowed(teil.length) { if (it == teil) 1 else 0 }.sum()
        for (zeile in f.readLines()) {
            kopf.find(zeile)?.let { name = it.groupValues[1] }
            val n = name ?: continue
            val z = aus.getOrPut(n) { IntArray(3) }
            z[0] += numberFrom(zeile, "\\n\\n"); z[1] += numberFrom(zeile, Erklaertext.PUNKT); z[2] += numberFrom(zeile, Erklaertext.SKALA)
        }
        return aus.mapValues { it.value.toList() }
    }

    @Test fun sourceTextStructuredAlikeInBothLanguages() {
        val de = quelle("De.kt")
        val en = quelle("En.kt")
        assertTrue("zu wenige Eintraege: ${de.size}", de.size > 4000)
        assertTrue("zu wenige gegliederte Eintraege", de.count { it.value[0] + it.value[1] > 0 } > 100)
        val fehler = de.filter { (name, z) -> en[name] != null && en[name] != z }.map { (name, z) -> "$name: de $z, en ${en[name]}" }
        assertTrue(fehler.joinToString("; "), fehler.isEmpty())
    }

    @Test fun scalesInTheTextsAreReadable() {
        var skalen = 0
        for (obj in listOf<Any>(De, En)) for ((name, liste) in textsOf(obj)) for (t in liste) {
            for (zeile in t.split('\n')) {
                if (!zeile.contains(Erklaertext.SKALA)) continue
                assertTrue("$name: Skala nicht am Zeilenanfang", zeile.startsWith(Erklaertext.SKALA))
                val s = Erklaertext.splitApart(zeile).single()
                assertTrue("$name: $zeile", s is Erklaertext.Skala && s.stufen.size >= 2)
                if (zeile.contains("grenze=")) assertTrue("$name: Grenze unbekannt", (s as Erklaertext.Skala).grenze >= 0)
                skalen++
            }
        }
        assertTrue("Skalen: $skalen", skalen >= 4)
    }

    // Texts from before 0.77 with a dash as a range indicator (as in Fassung077TextTest).
    private val aelter = setOf("getBankDays", "withdrawalArrives", "getWithdrawalOptionSub", "regFromTo", "sectorName", "marketHours", "getZgPolyUngueltig", "regHoursCountryHint")

    @Test fun structuredTextsHaveNoDashes() {
        val strich = listOf(0x2013.toChar(), 0x2014.toChar())
        val fehler = ArrayList<String>()
        for (obj in listOf<Any>(De, En)) for ((name, liste) in textsOf(obj)) {
            if (name.substringBefore('/') in aelter) continue
            for (t in liste) {
                if (obj === En && !Erklaertext.isMarkedUp(t)) continue
                if (strich.any { t.contains(it) }) fehler.add((if (obj === De) "de " else "en ") + name + ": " + t.take(80))
            }
        }
        assertTrue(fehler.joinToString("\n"), fehler.isEmpty())
    }
}
