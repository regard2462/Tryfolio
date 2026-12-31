package app.tryfolio.market

import app.tryfolio.ui.secNoticeText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.89 item 3] The note row of the SEC pause appears only during the pause and is gone afterwards.
class Fassung089SecHinweisAblaufTest {
    @After
    fun cleanUp() = SecTakt.takt.resetState()

    @Test
    fun lineShown_whilePauseRuns_andVanishesAfter() {
        val jetzt = System.currentTimeMillis()
        SecTakt.takt.resetState()
        assertNull(secNoticeText("AAPL", jetzt))
        SecTakt.takt.rejectionOf(jetzt)
        val bis = SecHinweis.pausedUntil(jetzt)
        assertEquals(jetzt + SecTakt.PAUSE_MS, bis)
        assertNotNull(secNoticeText("AAPL", jetzt + 1_000L))
        assertNotNull(secNoticeText("AAPL", bis - 1L))
        // Expiry: from the end of the pause no row any more
        assertEquals(0L, SecHinweis.pausedUntil(bis))
        assertNull(secNoticeText("AAPL", bis))
        assertNull(secNoticeText("AAPL", bis + 60_000L))
        // and the cadence reservation runs again
        assertTrue(SecTakt.takt.reserveSlot(bis + 1L) >= 0L)
    }

    @Test
    fun stocksWithoutSecReportsNeverHaveALine() {
        val jetzt = System.currentTimeMillis()
        SecTakt.takt.rejectionOf(jetzt)
        assertNull(secNoticeText("SAP.DE", jetzt + 1_000L))
    }
}
