package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung085KlammerAppTest {
    // Gleichbreite Schrift: jedes Zeichen 10 breit, Umbruch gierig an Leerzeichen, Leerzeichen am Zeilenende bleibt in der Zeile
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
                    // Breite ohne anhängendes Leerzeichen zählt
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
            override fun links(i: Int) = (i - zeilen[zeileVon(i)].start) * 10f
            override fun rechts(i: Int) = links(i) + 10f
        }
        fun zeileVon(i: Int) = KlammerUmbruch.zeileVon(zeilen, i)
    }

    // Wie die Oberfläche: Schritt für Schritt, jeder Umbruch wird am neuen Layout geprüft
    private fun plane(text: String, zeichen: Int): String {
        var stellen = emptyList<Int>()
        var versagt = emptySet<Int>()
        repeat(6) {
            val aktuell = KlammerUmbruch.ersetze(text, stellen)
            val l = Layout(aktuell, zeichen)
            val s = KlammerUmbruch.naechsteStelle(aktuell, l.zeilen, l.mass, zeichen * 10f, 10f, versagt)
            if (s < 0) return aktuell
            val neu = stellen + s
            val n = KlammerUmbruch.ersetze(text, neu)
            val ln = Layout(n, zeichen)
            val g = KlammerUmbruch.gruppen(text).first { it.first == s + 1 }
            if (KlammerUmbruch.einzeilig(ln.zeilen, g)) stellen = neu else versagt = versagt + (s + 1)
        }
        return KlammerUmbruch.ersetze(text, stellen)
    }

    @Test
    fun gruppenAußenUndVerschachtelt() {
        assertEquals(listOf(4..7), KlammerUmbruch.gruppen("abc (de) f"))
        assertEquals(listOf(0..8), KlammerUmbruch.gruppen("(a (b) c)"))
        assertEquals(emptyList<IntRange>(), KlammerUmbruch.gruppen("a (offen"))
        assertEquals(emptyList<IntRange>(), KlammerUmbruch.gruppen("zu) a"))
    }

    @Test
    fun beispielAusDemWunsch() {
        val t = "Umsatz im Quartal um 97 % gewachsen (3. Quartal 2026, zum Vorjahresquartal)"
        // 55 Zeichen pro Zeile: die Klammer (39 Zeichen) bricht mitten durch
        val vorher = Layout(t, 55)
        assertTrue(vorher.zeilen.size == 2 && vorher.zeilen[0].ende > t.indexOf("(") )
        val nachher = plane(t, 55)
        assertEquals("Umsatz im Quartal um 97 % gewachsen\n(3. Quartal 2026, zum Vorjahresquartal)", nachher)
    }

    @Test
    fun klammerLaenger_alsZeile_bleibt() {
        val t = "Wert x (eine sehr lange Erklaerung die niemals in eine Zeile passt) Ende"
        assertEquals(t, plane(t, 30))
    }

    @Test
    fun klammerSchonAmZeilenanfang_bleibt() {
        val t = "aaaa bbbb\n(cccc dddd)"
        assertEquals(t, plane(t, 30))
    }

    @Test
    fun passtOhneUmbruch_bleibt() {
        val t = "kurz (klammer) text"
        assertEquals(t, plane(t, 40))
    }

    @Test
    fun keinLeerzeichenVorKlammer_bleibt() {
        val t = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa(bbbb cccc) dd"
        assertEquals(t, plane(t, 40))
    }

    @Test
    fun mehrereKlammern() {
        val t = "Erste Aussage lang (a b c d e) und zweite Aussage lang (f g h i j) Schluss"
        val n = plane(t, 28)
        // Jede Klammer steht ganz in einer Zeile
        val l = Layout(n, 28)
        for (g in KlammerUmbruch.gruppen(n)) assertTrue(KlammerUmbruch.einzeilig(l.zeilen, g) || l.zeileVon(g.first) == l.zeileVon(g.last))
        assertEquals(t.length, n.length)
        assertEquals(t, n.replace('\n', ' '))
    }

    @Test
    fun ersetzenBehaeltLaenge() {
        assertEquals("a\n(b)", KlammerUmbruch.ersetze("a (b)", listOf(1)))
        assertEquals("a (b)", KlammerUmbruch.ersetze("a (b)", emptyList()))
    }

    @Test
    fun breiteZaehltBruchLeerzeichen() {
        val t = "xx (aaa bbb)"
        val l = Layout(t, 8)
        // Zeile 1 "xx (aaa ", Zeile 2 "bbb)": Gruppe = 4 + 4 Zeichen plus ein Leerzeichen = 90
        val g = KlammerUmbruch.gruppen(t).single()
        val a = l.zeileVon(g.first); val b = l.zeileVon(g.last)
        assertEquals(1, b - a)
        assertEquals(90f, KlammerUmbruch.breite(t, l.zeilen, l.mass, g, a, b, 10f), 0.01f)
        assertFalse(KlammerUmbruch.naechsteStelle(t, l.zeilen, l.mass, 80f, 10f) >= 0)
        assertEquals(2, KlammerUmbruch.naechsteStelle(t, l.zeilen, l.mass, 90f, 10f))
    }
}
