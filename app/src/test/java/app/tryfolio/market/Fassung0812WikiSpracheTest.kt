package app.tryfolio.market

import app.tryfolio.i18n.WikiSprache0812Texte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Fassung0812WikiSpracheTest {
    @Test fun noteOnlyForEnglishExtractInGermanApp() {
        assertEquals("Englische Wikipedia", WikiSprache0812Texte.noteFor(true, "en"))
        assertEquals("Englische Wikipedia", WikiSprache0812Texte.noteFor(true, "EN"))
        assertNull(WikiSprache0812Texte.noteFor(true, "de"))
        assertNull(WikiSprache0812Texte.noteFor(true, ""))
        assertNull(WikiSprache0812Texte.noteFor(true, null))
        assertNull(WikiSprache0812Texte.noteFor(false, "en"))
    }
}
