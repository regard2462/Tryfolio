package app.tryfolio.market

import app.tryfolio.ui.secHinweisText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.89 item 3] The note row of the SEC pause appears only during the pause and is gone afterwards.
class Fassung089SecHinweisAblaufTest {
    @After
    fun aufraeumen() = SecTakt.takt.zuruecksetzen()

    @Test
    fun zeileSteht_solangeDiePauseLaeuft_undVerschwindetDanach() {
        val jetzt = System.currentTimeMillis()
        SecTakt.takt.zuruecksetzen()
        assertNull(secHinweisText("AAPL", jetzt))
        SecTakt.takt.ablehnung(jetzt)
        val bis = SecHinweis.ruhtBis(jetzt)
        assertEquals(jetzt + SecTakt.PAUSE_MS, bis)
        assertNotNull(secHinweisText("AAPL", jetzt + 1_000L))
        assertNotNull(secHinweisText("AAPL", bis - 1L))
        // Expiry: from the end of the pause no row any more
        assertEquals(0L, SecHinweis.ruhtBis(bis))
        assertNull(secHinweisText("AAPL", bis))
        assertNull(secHinweisText("AAPL", bis + 60_000L))
        // and the cadence reservation runs again
        assertTrue(SecTakt.takt.reservieren(bis + 1L) >= 0L)
    }

    @Test
    fun werteOhneSecBerichteHabenNieEineZeile() {
        val jetzt = System.currentTimeMillis()
        SecTakt.takt.ablehnung(jetzt)
        assertNull(secHinweisText("SAP.DE", jetzt + 1_000L))
    }
}
