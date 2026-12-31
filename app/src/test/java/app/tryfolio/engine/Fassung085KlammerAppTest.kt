package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung085KlammerAppTest {
    // monospaced font: every character 10 wide, greedy wrapping at spaces, a space at the line end stays in the line
    private class Layout(val text: String, val zeichen: Int) {
        val zeilen = ArrayList<KlammerUmbruch.Zeile>()
        init {
            var start = 0
            while (start < text.length) {
                var ende = start
                var letzterBruch = -1
                var umbruch = false
                while (ende < text.length) {
                    val c = text[ende]
                    if (c == '\n') { ende++; umbruch = true; break }
                    // width without trailing space counts
                    val inhalt = ende - start + (if (c == ' ') 0 else 1)
                    if (inhalt > zeichen) break
                    if (c == ' ') letzterBruch = ende
                    ende++
                }
                if (!umbruch && ende < text.length) {
                    ende = if (letzterBruch >= start) letzterBruch + 1 else maxOf(ende, start + 1)
                }
                zeilen += KlammerUmbruch.Zeile(start, ende)
                start = ende
            }
        }
        val mass = object : KlammerUmbruch.Mass {
            override fun links(i: Int) = (i - zeilen[lineIndexOf(i)].start) * 10f
            override fun rightEdge(i: Int) = links(i) + 10f
        }
        fun lineIndexOf(i: Int) = KlammerUmbruch.lineIndexOf(zeilen, i)
    }

    // like the UI: step by step, every break is checked on the new layout
    private fun plane(text: String, zeichen: Int): String {
        var stellen = emptyList<Int>()
        var versagt = emptySet<Int>()
        repeat(6) {
            val aktuell = KlammerUmbruch.replaceWithBreaks(text, stellen)
            val l = Layout(aktuell, zeichen)
            val s = KlammerUmbruch.nextBreakPoint(aktuell, l.zeilen, l.mass, zeichen * 10f, 10f, versagt)
            if (s < 0) return aktuell
            val neu = stellen + s
            val n = KlammerUmbruch.replaceWithBreaks(text, neu)
            val ln = Layout(n, zeichen)
            val g = KlammerUmbruch.groupsOf(text).first { it.first == s + 1 }
            if (KlammerUmbruch.fitsOneLine(ln.zeilen, g)) stellen = neu else versagt = versagt + (s + 1)
        }
        return KlammerUmbruch.replaceWithBreaks(text, stellen)
    }

    @Test
    fun groupsOuterAndNested() {
        assertEquals(listOf(4..7), KlammerUmbruch.groupsOf("abc (de) f"))
        assertEquals(listOf(0..8), KlammerUmbruch.groupsOf("(a (b) c)"))
        assertEquals(emptyList<IntRange>(), KlammerUmbruch.groupsOf("a (offen"))
        assertEquals(emptyList<IntRange>(), KlammerUmbruch.groupsOf("zu) a"))
    }

    @Test
    fun exampleFromTheRequest() {
        val t = "Umsatz im Quartal um 97 % gewachsen (3. Quartal 2026, zum Vorjahresquartal)"
        // 55 characters per line: the parenthesis (39 characters) breaks in the middle
        val vorher = Layout(t, 55)
        assertTrue(vorher.zeilen.size == 2 && vorher.zeilen[0].ende > t.indexOf("(") )
        val nachher = plane(t, 55)
        assertEquals("Umsatz im Quartal um 97 % gewachsen\n(3. Quartal 2026, zum Vorjahresquartal)", nachher)
    }

    @Test
    fun bracketLonger_thanLine_stays() {
        val t = "Wert x (eine sehr lange Erklaerung die niemals in eine Zeile passt) Ende"
        assertEquals(t, plane(t, 30))
    }

    @Test
    fun bracketAlreadyAtLineStart_stays() {
        val t = "aaaa bbbb\n(cccc dddd)"
        assertEquals(t, plane(t, 30))
    }

    @Test
    fun fitsWithoutWrap_stays() {
        val t = "kurz (klammer) text"
        assertEquals(t, plane(t, 40))
    }

    @Test
    fun noSpaceBeforeBracket_stays() {
        val t = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa(bbbb cccc) dd"
        assertEquals(t, plane(t, 40))
    }

    @Test
    fun severalBrackets() {
        val t = "Erste Aussage lang (a b c d e) und zweite Aussage lang (f g h i j) Schluss"
        val n = plane(t, 28)
        // every parenthesis is entirely in one line
        val l = Layout(n, 28)
        for (g in KlammerUmbruch.groupsOf(n)) assertTrue(KlammerUmbruch.fitsOneLine(l.zeilen, g) || l.lineIndexOf(g.first) == l.lineIndexOf(g.last))
        assertEquals(t.length, n.length)
        assertEquals(t, n.replace('\n', ' '))
    }

    @Test
    fun replacingKeepsLength() {
        assertEquals("a\n(b)", KlammerUmbruch.replaceWithBreaks("a (b)", listOf(1)))
        assertEquals("a (b)", KlammerUmbruch.replaceWithBreaks("a (b)", emptyList()))
    }

    @Test
    fun widthCountsBreakingSpace() {
        val t = "xx (aaa bbb)"
        val l = Layout(t, 8)
        // line 1 "xx (aaa ", line 2 "bbb)": group = 4 + 4 characters plus one space = 90
        val g = KlammerUmbruch.groupsOf(t).single()
        val a = l.lineIndexOf(g.first); val b = l.lineIndexOf(g.last)
        assertEquals(1, b - a)
        assertEquals(90f, KlammerUmbruch.breadthOf(t, l.zeilen, l.mass, g, a, b, 10f), 0.01f)
        assertFalse(KlammerUmbruch.nextBreakPoint(t, l.zeilen, l.mass, 80f, 10f) >= 0)
        assertEquals(2, KlammerUmbruch.nextBreakPoint(t, l.zeilen, l.mass, 90f, 10f))
    }
}
