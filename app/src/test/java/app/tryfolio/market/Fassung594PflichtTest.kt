package app.tryfolio.market

import app.tryfolio.i18n.De
import app.tryfolio.i18n.En
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Mandatory statements of the sources (5.94): BLS sentence and daily quota, feed addresses of SNB and Bundesbank.
class Fassung594PflichtTest {

    @Test
    fun blsQuota() {
        var t = 1_000_000L
        val k = Abrufkontingent(null) { t }
        repeat(20) { assertTrue(k.allowed(Abrufkontingent.BLS)); k.bookEntry(Abrufkontingent.BLS); t += 60_000L }
        assertFalse(k.allowed(Abrufkontingent.BLS))
        t += 86_400_000L
        assertTrue(k.allowed(Abrufkontingent.BLS))
    }

    @Test
    fun textsOf() {
        val satz = "BLS.gov cannot vouch for the data or analyses derived from these data after the data have been retrieved from BLS.gov."
        // [0.84] Source line with date, the mandatory sentence is an addition in the source appendix
        assertTrue(De.blsNote("03.11.2026").contains("03.11.2026") && En.blsNote("3 Nov 2026").contains("3 Nov 2026"))
        assertEquals(satz, app.tryfolio.ui.BLS_PFLICHTSATZ)
    }

    @Test
    fun feeds() {
        val de = Rss.builtInSources(true); val en = Rss.builtInSources(false)
        assertEquals("https://www.snb.ch/public/rss/de/news", de.first { it.schluessel == "snb" }.adresse)
        assertEquals("https://www.snb.ch/public/rss/en/news", en.first { it.schluessel == "snb" }.adresse)
        assertTrue(de.first { it.schluessel == "bbk" }.adresse.contains("/de/633286/"))
        assertTrue(en.first { it.schluessel == "bbk" }.adresse.contains("/en/633306/"))
    }
}
