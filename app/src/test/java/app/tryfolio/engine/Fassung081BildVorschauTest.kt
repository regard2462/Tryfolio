package app.tryfolio.engine

import app.tryfolio.i18n.BildVorschauTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Bildvorschau: Zustaende Vorschau, gespeichert, Fehler; Dateiname; Teilen erst nach dem Speichern; Texte in beiden Sprachen.
class Fassung081BildVorschauTest {

    @Test
    fun anfangIstVorschauMitHerunterladenOhneTeilen() {
        val z = BildVorschauLogik.anfang
        assertTrue(z is BildVorschauZustand.Vorschau)
        assertTrue(BildVorschauLogik.herunterladenSichtbar(z))
        assertFalse(BildVorschauLogik.weiterSichtbar(z))
        assertFalse(BildVorschauLogik.fehlerSichtbar(z))
    }

    @Test
    fun nachErfolgGibtEsTeilenUndKeinHerunterladen() {
        val z = BildVorschauLogik.nachSpeichern("a.png", "Download/a.png")
        assertTrue(z is BildVorschauZustand.Gespeichert)
        assertTrue(BildVorschauLogik.weiterSichtbar(z))
        assertFalse(BildVorschauLogik.herunterladenSichtbar(z))
        assertEquals("Download/a.png", BildVorschauLogik.ablageZeile(z as BildVorschauZustand.Gespeichert))
    }

    @Test
    fun ohneOrtStehtDerDateiname() {
        val z = BildVorschauLogik.nachSpeichern("a.png", "") as BildVorschauZustand.Gespeichert
        assertEquals("a.png", BildVorschauLogik.ablageZeile(z))
    }

    @Test
    fun fehlerLaesstHerunterladenZuUndTeilenWeg() {
        val z = BildVorschauLogik.nachSpeichern("a.png", null)
        assertTrue(z is BildVorschauZustand.Fehler)
        assertTrue(BildVorschauLogik.fehlerSichtbar(z))
        assertTrue(BildVorschauLogik.herunterladenSichtbar(z))
        assertFalse(BildVorschauLogik.weiterSichtbar(z))
    }

    @Test
    fun dateinameIstSauberMitGenauEinerEndung() {
        assertEquals("tryfolio-AAPL-kurz.png", BildVorschauLogik.dateiname("tryfolio-AAPL-kurz", "png"))
        assertEquals("tryfolio-AAPL-kurz.png", BildVorschauLogik.dateiname("tryfolio-AAPL-kurz.png", ".PNG"))
        assertEquals("a-b.jpg", BildVorschauLogik.dateiname("a/b:", "jpg"))
        assertEquals("bild.png", BildVorschauLogik.dateiname("  ", ""))
        assertEquals("Müller-Aktie.png", BildVorschauLogik.dateiname("Müller Aktie", "png"))
    }

    @Test
    fun ortAusDokumentKennung() {
        assertEquals("Download/x.png", BildVorschauLogik.ortAusDokumentId("primary:Download/x.png"))
        assertEquals("", BildVorschauLogik.ortAusDokumentId("msf:1234"))
        assertEquals("", BildVorschauLogik.ortAusDokumentId(null))
    }

    @Test
    fun textenBeideSprachenGleichUndOhneGedankenstrich() {
        assertEquals(BildVorschauTexte.schluessel(true), BildVorschauTexte.schluessel(false))
        for (de in listOf(true, false)) for ((k, v) in BildVorschauTexte.alle(de)) {
            assertTrue("leer: $k", v.isNotBlank())
            assertFalse("Gedankenstrich: $k", v.contains('–') || v.contains('—'))
        }
        assertEquals("Gespeichert: x", BildVorschauTexte.text(true, "gespeichert", "x"))
        assertEquals("Saved: x", BildVorschauTexte.text(false, "gespeichert", "x"))
    }
}
