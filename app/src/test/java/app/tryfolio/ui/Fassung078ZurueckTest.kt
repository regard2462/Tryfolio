package app.tryfolio.ui

import app.tryfolio.engine.Blattzustand
import app.tryfolio.engine.Tagesrueckblick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Back leads to the sheet from which the page was opened.
class Fassung078ZurueckTest {
    @Test
    fun sheetWaitsUnderPageAndReturnsAtOnce() {
        val w = Wiederkehr(false)
        assertFalse(w.wartet)
        w.leave()
        assertTrue(w.wartet)
        assertTrue(w.seiteKommt)
        assertFalse(w.sofort)
        w.pageSettled()
        assertTrue(w.wartet)
        assertFalse(w.seiteKommt)
        w.navigateBack()
        assertFalse(w.wartet)
        assertTrue(w.sofort)
    }

    @Test
    fun restoredSheetExpectsNoPage() {
        val w = Wiederkehr(true)
        assertTrue(w.wartet)
        assertFalse(w.seiteKommt)
        w.navigateBack()
        assertFalse(w.wartet)
        assertTrue(w.sofort)
    }

    @Test
    fun closedSheetSlidesInAgainNextTime() {
        val w = Wiederkehr(false)
        w.leave()
        w.pageSettled()
        w.navigateBack()
        w.forgetAll()
        assertFalse(w.wartet)
        assertFalse(w.sofort)
        assertFalse(w.seiteKommt)
    }

    @Test
    fun returnWithoutWaitingChangesNothing() {
        val w = Wiederkehr(false)
        w.navigateBack()
        assertFalse(w.sofort)
        assertFalse(w.wartet)
    }

    @Test
    fun leavingAgainAfterReturning() {
        val w = Wiederkehr(false)
        w.leave(); w.pageSettled(); w.navigateBack()
        w.leave()
        assertTrue(w.wartet)
        assertFalse(w.sofort)
        assertTrue(w.seiteKommt)
    }

    @Test
    fun legRoundTrip() {
        val text = Blattzustand.legText("CALL", -2, 187.5)
        assertEquals(Triple("CALL", -2, 187.5), Blattzustand.parseLeg(text))
        assertEquals(Triple("AKTIE", 100, 0.0), Blattzustand.parseLeg(Blattzustand.legText("AKTIE", 100, 0.0)))
    }

    @Test
    fun unreadableLegIsDropped() {
        assertNull(Blattzustand.parseLeg(""))
        assertNull(Blattzustand.parseLeg("CALL|x|100.0"))
        assertNull(Blattzustand.parseLeg("CALL|1"))
        assertNull(Blattzustand.parseLeg("CALL|1|NaN"))
        assertNull(Blattzustand.parseLeg("|1|100.0"))
    }

    @Test
    fun messageRoundTrip() {
        val n = Tagesrueckblick.Nachricht("Titel | mit Strich", "Quelle", "https://example.org/a", 1_762_948_800_000L)
        assertEquals(n, Blattzustand.newsFromFields(Blattzustand.newsFields(n)))
        assertTrue(Blattzustand.newsFields(null).isEmpty())
        assertNull(Blattzustand.newsFromFields(emptyList()))
        assertNull(Blattzustand.newsFromFields(listOf("a", "b", "c", "keine Zahl")))
    }
}
