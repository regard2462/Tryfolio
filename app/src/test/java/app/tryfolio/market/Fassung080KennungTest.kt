package app.tryfolio.market

import app.tryfolio.i18n.DatenschutzTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// User agent per host: SEC with contact, Wikimedia app and version without address, everything else Chrome. Texts of the privacy page.
class Fassung080KennungTest {

    private val chrome = Browserkennung.windows()
    private val kontakt = "abc123@example.org"

    private fun forItem(host: String, gesetzt: String? = null, k: String = kontakt) = Browserkennung.userAgentFor(host, chrome, gesetzt, k)

    @Test fun wikimediaGetsAppIdWithProjectPageNoPerson() {
        val app = "Tryfolio/" + Aktualisierung.FASSUNG + " (+https://github.com/regard2462/Tryfolio)"
        for (h in listOf("en.wikipedia.org", "de.wikipedia.org", "upload.wikimedia.org", "commons.wikimedia.org", "wikimedia.org", "query.wikidata.org", "www.wikidata.org", "www.mediawiki.org")) {
            assertEquals(h, app, forItem(h))
        }
        // The policy requires a way of contact: the public project page, never an address or a path
        assertFalse(app.contains("@"))
        assertFalse(app.contains("\\"))
        assertFalse(app.contains("C:"))
    }

    @Test fun secGetsAppAndContact() {
        val erwartet = "Mozilla/5.0 " + kontakt
        assertEquals(erwartet, forItem("data.sec.gov"))
        assertEquals(erwartet, forItem("efts.sec.gov"))
        assertEquals(erwartet, forItem("www.sec.gov"))
        assertEquals(erwartet, forItem("sec.gov"))
        // Chrome user agent from the caller is replaced, a valid SEC user agent stays
        assertEquals(erwartet, forItem("data.sec.gov", gesetzt = chrome))
        assertEquals("Mozilla/5.0 x@example.org", forItem("data.sec.gov", gesetzt = "Mozilla/5.0 x@example.org"))
        // Neutral: no app or project name in the SEC user agent
        assertFalse(erwartet.contains("Tryfolio", ignoreCase = true))
    }

    @Test fun noSecFetchWithoutValidContact() {
        assertNull(forItem("data.sec.gov", k = ""))
        assertNull(forItem("efts.sec.gov", k = "kein-kontakt"))
        assertNull(forItem("www.sec.gov", gesetzt = chrome, k = " "))
    }

    @Test fun redditGetsAppId() {
        val app = "Tryfolio/" + Aktualisierung.FASSUNG
        for (h in listOf("www.reddit.com", "oauth.reddit.com", "reddit.com")) assertEquals(h, app, forItem(h))
        assertEquals(chrome, forItem("arctic-shift.photon-reddit.com"))
        assertEquals(chrome, forItem("notreddit.com"))
    }

    @Test fun otherHostsKeepChrome() {
        assertEquals(chrome, forItem("finance.yahoo.com"))
        assertEquals(chrome, forItem("example.com"))
        assertEquals(chrome, forItem("notsec.gov"))
        assertEquals(chrome, forItem("wikipedia.org.example.com"))
        assertTrue(chrome.startsWith("Mozilla/5.0"))
    }

    @Test fun hostFromUrl() {
        assertEquals("upload.wikimedia.org", Browserkennung.hostOf("https://upload.wikimedia.org/wikipedia/commons/a/ab/Logo.svg"))
        assertEquals("data.sec.gov", Browserkennung.hostOf("https://data.sec.gov:443/submissions/CIK0001045810.json?x=1"))
        assertEquals("", Browserkennung.hostOf("asset:logo.png"))
        assertEquals(chrome, Browserkennung.userAgentForUrl("asset:logo.png", chrome))
    }

    @Test fun secIdAsBefore() {
        assertEquals("Mozilla/5.0 " + kontakt, SecInsider.identifierOf(" $kontakt "))
        assertNull(SecInsider.identifierOf("keine-adresse"))
    }

    @Test fun privacyNamesSourcesRetentionAndDeletion() {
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

    @Test fun privacyTextsInBothLanguages() {
        assertEquals(DatenschutzTexte.keyOf(true), DatenschutzTexte.keyOf(false))
        val keys = DatenschutzTexte.keyOf(true)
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
