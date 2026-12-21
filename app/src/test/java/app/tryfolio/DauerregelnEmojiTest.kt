package app.tryfolio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Standing rule: no emojis and no pictogram characters (no warning sign either) in the UI and texts.
// Direction is shown only by the app's drawn triangle, for that there is Fassung077RichtungsDreieckeTest.
// Known places are in the baseline list (rule emoji), new places are red.
class DauerregelnEmojiTest {

    @Test
    fun noEmojisInUiAndTexts() {
        val funde = DauerregelnHilfe.findingsIn(DauerregelnHilfe.displayLiterals()) { DauerregelnHilfe.hasEmoji(it.text) }
        DauerregelnHilfe.checkIt("emoji", "Kein Emoji und kein Piktogramm-Zeichen in Oberflaeche oder Texten", funde)
    }

    @Test
    fun scannerDetectsEmojiButNotPlainText() {
        assertTrue(DauerregelnHilfe.hasEmoji("Achtung ⚠"))
        assertTrue(DauerregelnHilfe.hasEmoji("Hoch 🚀"))
        assertTrue(DauerregelnHilfe.hasEmoji("⭐"))
        assertFalse(DauerregelnHilfe.hasEmoji("Preis 10 €  Kürzel • →"))
        // A literal with an escape in a source file is found decoded, comments are not
        val l = DauerregelnHilfe.lex("// ⚠ Kommentar\nval a = \"\\u26A0 Warnung\"\n", "probe.kt")
        assertTrue(l.literale.size == 1 && DauerregelnHilfe.hasEmoji(l.literale[0].text))
    }
}
