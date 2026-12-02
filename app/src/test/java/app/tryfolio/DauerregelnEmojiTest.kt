package app.tryfolio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Dauerregel: Keine Emojis und keine Piktogramm-Zeichen (auch kein Warnzeichen) in Oberflaeche und Texten.
// Richtung zeigt nur das gezeichnete Dreieck der App, dafuer gibt es Fassung077RichtungsDreieckeTest.
// Bekannte Stellen stehen in der Basisliste (Regel emoji), neue Stellen sind rot.
class DauerregelnEmojiTest {

    @Test
    fun keineEmojisInOberflaecheUndTexten() {
        val funde = DauerregelnHilfe.fundeIn(DauerregelnHilfe.anzeigeLiterale()) { DauerregelnHilfe.hatEmoji(it.text) }
        DauerregelnHilfe.pruefe("emoji", "Kein Emoji und kein Piktogramm-Zeichen in Oberflaeche oder Texten", funde)
    }

    @Test
    fun suchtestErkenntEmojiAberKeinenNormalenText() {
        assertTrue(DauerregelnHilfe.hatEmoji("Achtung ⚠"))
        assertTrue(DauerregelnHilfe.hatEmoji("Hoch 🚀"))
        assertTrue(DauerregelnHilfe.hatEmoji("⭐"))
        assertFalse(DauerregelnHilfe.hatEmoji("Preis 10 € · Kürzel • →"))
        // Literal mit Escape in einem Quelltext wird entschluesselt gefunden, Kommentare nicht
        val l = DauerregelnHilfe.lex("// ⚠ Kommentar\nval a = \"\\u26A0 Warnung\"\n", "probe.kt")
        assertTrue(l.literale.size == 1 && DauerregelnHilfe.hatEmoji(l.literale[0].text))
    }
}
