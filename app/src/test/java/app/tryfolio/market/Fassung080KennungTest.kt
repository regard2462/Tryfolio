package app.tryfolio.market

import app.tryfolio.i18n.DatenschutzTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Kennung je Host: SEC mit Kontakt, Wikimedia App und Fassung ohne Adresse, alles andere Chrome. Texte der Datenschutzseite.
class Fassung080KennungTest {

    private val chrome = Browserkennung.windows()
    private val kontakt = "abc123@example.org"

    private fun fuer(host: String, gesetzt: String? = null, k: String = kontakt) = Browserkennung.kennungFuer(host, chrome, gesetzt, k)

    @Test fun wikimediaBekommtAppKennungOhneAdresse() {
        val app = "Tryfolio/" + Aktualisierung.FASSUNG
        for (h in listOf("en.wikipedia.org", "de.wikipedia.org", "upload.wikimedia.org", "commons.wikimedia.org", "wikimedia.org", "query.wikidata.org", "www.wikidata.org", "www.mediawiki.org")) {
            assertEquals(h, app, fuer(h))
        }
        assertFalse(app.contains("@"))
        assertFalse(app.contains("github"))
        assertFalse(app.contains("http"))
    }

    @Test fun secBekommtAppUndKontakt() {
        val erwartet = "Tryfolio/" + Aktualisierung.FASSUNG + " " + kontakt
        assertEquals(erwartet, fuer("data.sec.gov"))
        assertEquals(erwartet, fuer("efts.sec.gov"))
        assertEquals(erwartet, fuer("www.sec.gov"))
        assertEquals(erwartet, fuer("sec.gov"))
        // Chrome-Kennung vom Aufrufer wird ersetzt, eine gueltige SEC-Kennung bleibt
        assertEquals(erwartet, fuer("data.sec.gov", gesetzt = chrome))
        assertEquals("Tryfolio/" + Aktualisierung.FASSUNG + " x@example.org", fuer("data.sec.gov", gesetzt = "Tryfolio/" + Aktualisierung.FASSUNG + " x@example.org"))
    }

    @Test fun secOhneGueltigenKontaktKeinAbruf() {
        assertNull(fuer("data.sec.gov", k = ""))
        assertNull(fuer("efts.sec.gov", k = "kein-kontakt"))
        assertNull(fuer("www.sec.gov", gesetzt = chrome, k = " "))
    }

    @Test fun redditBekommtAppKennung() {
        val app = "Tryfolio/" + Aktualisierung.FASSUNG
        for (h in listOf("www.reddit.com", "oauth.reddit.com", "reddit.com")) assertEquals(h, app, fuer(h))
        assertEquals(chrome, fuer("arctic-shift.photon-reddit.com"))
        assertEquals(chrome, fuer("notreddit.com"))
    }

    @Test fun andereHostsBehaltenChrome() {
        assertEquals(chrome, fuer("finance.yahoo.com"))
        assertEquals(chrome, fuer("example.com"))
        assertEquals(chrome, fuer("notsec.gov"))
        assertEquals(chrome, fuer("wikipedia.org.example.com"))
        assertTrue(chrome.startsWith("Mozilla/5.0"))
    }

    @Test fun hostAusAdresse() {
        assertEquals("upload.wikimedia.org", Browserkennung.hostVon("https://upload.wikimedia.org/wikipedia/commons/a/ab/Logo.svg"))
        assertEquals("data.sec.gov", Browserkennung.hostVon("https://data.sec.gov:443/submissions/CIK0001045810.json?x=1"))
        assertEquals("", Browserkennung.hostVon("asset:logo.png"))
        assertEquals(chrome, Browserkennung.kennungFuerAdresse("asset:logo.png", chrome))
    }

    @Test fun secKennungWieBisher() {
        assertEquals("Tryfolio/" + Aktualisierung.FASSUNG + " " + kontakt, SecInsider.kennung(" $kontakt "))
        assertNull(SecInsider.kennung("keine-adresse"))
    }

    @Test fun datenschutzNenntQuellenSpeicherdauerUndLoeschen() {
        for (de in listOf(true, false)) {
            val personen = DatenschutzTexte.text(de, "personen.b")
            for (q in listOf("SEC", "BaFin", "Finansinspektionen", "AMF", "AFM", "Clerk of the House", "Senate eFD", "Office of Government Ethics", "Wikimedia Commons", "13F")) {
                assertTrue("$q/$de", personen.contains(q))
            }
            assertTrue(personen.contains(if (de) "Speicherdauer" else "Retention"))
            val geraet = DatenschutzTexte.text(de, "geraet.b")
            assertTrue(geraet.contains(if (de) "Löschen" else "Deleting") && geraet.contains(if (de) "Deinstallieren" else "uninstalling"))
        }
    }

    @Test fun datenschutzTexteInBeidenSprachen() {
        assertEquals(DatenschutzTexte.schluessel(true), DatenschutzTexte.schluessel(false))
        val keys = DatenschutzTexte.schluessel(true)
        assertTrue("titel" in keys && "kern" in keys)
        for (a in DatenschutzTexte.ABSCHNITTE) for (s in listOf("t", "k", "b")) assertTrue("$a.$s" in keys)
        for (de in listOf(true, false)) for (k in keys) {
            val t = DatenschutzTexte.text(de, k)
            assertTrue("$k/$de leer", t.isNotBlank())
            assertFalse("$k/$de Gedankenstrich", t.contains('—') || t.contains('–'))
            assertFalse("$k/$de Semikolon", t.contains(';'))
        }
        assertEquals("Datenschutz", DatenschutzTexte.text(true, "titel"))
        assertEquals("Privacy", DatenschutzTexte.text(false, "titel"))
    }
}
