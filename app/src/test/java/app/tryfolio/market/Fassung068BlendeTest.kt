package app.tryfolio.market

import app.tryfolio.engine.Investorenbriefe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Shortened texts carry no ellipsis; whether they are shortened is in a flag (fade in the UI).
class Fassung068BlendeTest {

    @Test
    fun teaserWithoutCharactersWithMarker() {
        val lang = Anriss.readFrom("<p>" + "wort ".repeat(120) + "</p>", "x")
        assertTrue(lang.gekuerzt)
        assertFalse(lang.text.contains("…"))
        assertTrue(lang.text.length <= 400)
        // Shortened at the end of a sentence or whole: no flag
        val satz = Anriss.readFrom("<p>" + "Ein langer Satz über Geldpolitik und Zinsen. ".repeat(20) + "</p>", "x")
        assertFalse(satz.gekuerzt)
        assertTrue(satz.text.endsWith("."))
        val kurz = Anriss.readFrom("<p>Ein kurzer Absatz über Geldpolitik, der genug Zeichen hat, um als Anriss zu gelten.</p>", "x")
        assertFalse(kurz.gekuerzt)
        assertEquals(Anriss.teaserFromHtml("<p>" + "wort ".repeat(120) + "</p>", "x"), lang.text)
    }

    @Test
    fun excerptWithoutCharactersWithMarker() {
        val lang = (1..90).joinToString(" ") { if (it == 45) "Microsoft" else "word$it" } + "."
        val stelle = lang.indexOf("Microsoft").let { it until it + 9 }
        val vorn = Investorenbriefe.excerptPiece(listOf(lang), 0, stelle)
        assertFalse(vorn.text.contains("…"))
        assertTrue(vorn.gekuerzt)
        assertTrue(vorn.text.contains("Microsoft"))
        // The passage in the letter can still be found with the excerpt
        val absatz = (1..300).joinToString(" ") { if (it == 250) "Gamma" else "wort$it" }
        val u = Investorenbriefe.surroundingPiece("Kopf.\n$absatz\nFuss.", absatz.substring(absatz.indexOf("Gamma"), absatz.indexOf("Gamma") + 20))
        assertNotNull(u)
        assertFalse(u!!.text.contains("…"))
        assertTrue(u.text.contains("Gamma wort251"))
        assertTrue(Investorenbriefe.wordCount(u.text) <= 250)
        // Short paragraph: whole, without flag
        val ganz = Investorenbriefe.surroundingPiece("Eins.\nDer Absatz nennt Delta und bleibt kurz.\nDrei.", "Der Absatz nennt Delta")
        assertNotNull(ganz)
        assertFalse(ganz!!.gekuerzt)
    }
}
