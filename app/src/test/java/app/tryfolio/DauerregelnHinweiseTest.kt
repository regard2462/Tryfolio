package app.tryfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Dauerregeln fuer feste Inhalte: Urteile wie kaufen oder unterbewertet sind erlaubt, solange der Hinweis
// "Keine Anlageberatung" (EN "Not investment advice") in den Texten vorhanden ist. Der Einleitungssatz der Werkzeuglisten
// (ptIntro) bleibt gestrichen, die Beschreibungen je Werkzeug bleiben. Strikt, ohne Basisliste.
class DauerregelnHinweiseTest {

    @Test
    fun hinweisKeineAnlageberatungStehtDeutschUndEnglischInDenTexten() {
        val texte = DauerregelnHilfe.textLiterale().map { it.text }
        assertTrue("Dauerregel verletzt [anlageberatung]: Hinweis 'Keine Anlageberatung' fehlt in den deutschen Texten", texte.any { it.contains("Keine Anlageberatung") })
        assertTrue("Dauerregel verletzt [anlageberatung]: Hinweis 'Not investment advice' fehlt in den englischen Texten", texte.any { it.contains("Not investment advice") })
    }

    @Test
    fun einleitungssatzDerWerkzeuglistenBleibtGestrichen() {
        val funde = DauerregelnHilfe.textLiterale().filter { it.text == "ptIntro" }.map { it.datei to it.zeile }
        assertTrue("Dauerregel verletzt [pt-intro]: Der Einleitungssatz ptIntro ist gestrichen, nicht wieder anlegen: $funde", funde.isEmpty())
    }

    @Test
    fun suchtestFindetLiteralInTexteObjekt() {
        val l = DauerregelnHilfe.lex("object XTexte {\n    val a = \"ptIntro\"\n}\n", "probe.kt").literale
        assertEquals(1, l.size)
        assertEquals("ptIntro", l[0].text)
        assertEquals(2, l[0].zeile)
    }
}
