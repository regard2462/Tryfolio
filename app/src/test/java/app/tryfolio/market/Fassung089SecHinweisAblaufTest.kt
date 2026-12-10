package app.tryfolio.market

import app.tryfolio.ui.secHinweisText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.89 Punkt 3] Die Hinweiszeile der SEC-Pause erscheint nur waehrend der Pause und ist danach weg.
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
        // Ablauf: ab dem Ende der Pause keine Zeile mehr
        assertEquals(0L, SecHinweis.ruhtBis(bis))
        assertNull(secHinweisText("AAPL", bis))
        assertNull(secHinweisText("AAPL", bis + 60_000L))
        // und die Takt-Reservierung laeuft wieder
        assertTrue(SecTakt.takt.reservieren(bis + 1L) >= 0L)
    }

    @Test
    fun werteOhneSecBerichteHabenNieEineZeile() {
        val jetzt = System.currentTimeMillis()
        SecTakt.takt.ablehnung(jetzt)
        assertNull(secHinweisText("SAP.DE", jetzt + 1_000L))
    }
}
