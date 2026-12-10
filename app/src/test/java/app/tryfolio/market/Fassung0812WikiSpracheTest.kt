package app.tryfolio.market

import app.tryfolio.i18n.WikiSprache0812Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Fassung0812WikiSpracheTest {
    @Test fun hinweisNurFuerEnglischenAuszugInDeutscherApp() {
        assertEquals("Englische Wikipedia", WikiSprache0812Texte.hinweis(true, "en"))
        assertEquals("Englische Wikipedia", WikiSprache0812Texte.hinweis(true, "EN"))
        assertNull(WikiSprache0812Texte.hinweis(true, "de"))
        assertNull(WikiSprache0812Texte.hinweis(true, ""))
        assertNull(WikiSprache0812Texte.hinweis(true, null))
        assertNull(WikiSprache0812Texte.hinweis(false, "en"))
    }
}
