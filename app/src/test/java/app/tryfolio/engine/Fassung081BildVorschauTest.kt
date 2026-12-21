package app.tryfolio.engine

import app.tryfolio.i18n.BildVorschauTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// image preview: states preview, saved, error; file name; sharing only after saving; texts in both languages.
class Fassung081BildVorschauTest {

    @Test
    fun startsAsPreviewWithDownloadWithoutShare() {
        val z = BildVorschauLogik.anfang
        assertTrue(z is BildVorschauZustand.Vorschau)
        assertTrue(BildVorschauLogik.isDownloadVisible(z))
        assertFalse(BildVorschauLogik.isContinueVisible(z))
        assertFalse(BildVorschauLogik.isErrorVisible(z))
    }

    @Test
    fun afterSuccessShareInsteadOfDownload() {
        val z = BildVorschauLogik.stateAfterSave("a.png", "Download/a.png")
        assertTrue(z is BildVorschauZustand.Gespeichert)
        assertTrue(BildVorschauLogik.isContinueVisible(z))
        assertFalse(BildVorschauLogik.isDownloadVisible(z))
        assertEquals("Download/a.png", BildVorschauLogik.storageLine(z as BildVorschauZustand.Gespeichert))
    }

    @Test
    fun fileNameShownWithoutLocation() {
        val z = BildVorschauLogik.stateAfterSave("a.png", "") as BildVorschauZustand.Gespeichert
        assertEquals("a.png", BildVorschauLogik.storageLine(z))
    }

    @Test
    fun errorAllowsDownloadAndHidesShare() {
        val z = BildVorschauLogik.stateAfterSave("a.png", null)
        assertTrue(z is BildVorschauZustand.Fehler)
        assertTrue(BildVorschauLogik.isErrorVisible(z))
        assertTrue(BildVorschauLogik.isDownloadVisible(z))
        assertFalse(BildVorschauLogik.isContinueVisible(z))
    }

    @Test
    fun fileNameIsCleanWithExactlyOneExtension() {
        assertEquals("tryfolio-AAPL-kurz.png", BildVorschauLogik.fileNameFor("tryfolio-AAPL-kurz", "png"))
        assertEquals("tryfolio-AAPL-kurz.png", BildVorschauLogik.fileNameFor("tryfolio-AAPL-kurz.png", ".PNG"))
        assertEquals("a-b.jpg", BildVorschauLogik.fileNameFor("a/b:", "jpg"))
        assertEquals("bild.png", BildVorschauLogik.fileNameFor("  ", ""))
        assertEquals("Müller-Aktie.png", BildVorschauLogik.fileNameFor("Müller Aktie", "png"))
    }

    @Test
    fun locationFromDocumentCode() {
        assertEquals("Download/x.png", BildVorschauLogik.locationFromDocumentId("primary:Download/x.png"))
        assertEquals("", BildVorschauLogik.locationFromDocumentId("msf:1234"))
        assertEquals("", BildVorschauLogik.locationFromDocumentId(null))
    }

    @Test
    fun textsMatchInBothLanguagesWithoutDash() {
        assertEquals(BildVorschauTexte.keyOf(true), BildVorschauTexte.keyOf(false))
        for (de in listOf(true, false)) for ((k, v) in BildVorschauTexte.allOf(de)) {
            assertTrue("leer: $k", v.isNotBlank())
            assertFalse("Gedankenstrich: $k", v.contains('–') || v.contains('—'))
        }
        assertEquals("Gespeichert: x", BildVorschauTexte.text(true, "gespeichert", "x"))
        assertEquals("Saved: x", BildVorschauTexte.text(false, "gespeichert", "x"))
    }
}
