package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Cadence of all SEC fetches (SecTakt): at most four starts per second, pause after a block, queue limited. Without network, with own clock.
class Fassung0812SecTaktTest {

    @Test fun tenConcurrentFetchesStart250MsApart() {
        val t = SecTakt.Takt()
        val waiten = (0 until 10).map { t.reserveSlot(1_000L) }
        assertEquals((0 until 10).map { it * 250L }, waiten)
    }

    @Test fun neverMoreThanFourStartsPerSecond() {
        val t = SecTakt.Takt()
        val starts = (0 until 40).map { 1_000L + t.reserveSlot(1_000L) }
        for (a in starts) assertTrue(starts.count { it >= a && it < a + 1_000L } <= 4)
    }

    @Test fun mayStartImmediatelyAfterIdle() {
        val t = SecTakt.Takt()
        assertEquals(0L, t.reserveSlot(0L))
        assertEquals(0L, t.reserveSlot(10_000L))
        assertEquals(250L, t.reserveSlot(10_000L))
    }

    @Test fun queueIsBounded() {
        val t = SecTakt.Takt(250L, 1_000L)
        val antworten = (0 until 8).map { t.reserveSlot(0L) }
        assertEquals(listOf(0L, 250L, 500L, 750L, 1_000L), antworten.take(5))
        assertEquals(SecTakt.VOLL, antworten[5])
        // Rejected slots consume nothing: later it works again
        assertEquals(0L, t.reserveSlot(5_000L))
    }

    @Test fun allFetchesRestTenMinutesAfterBlock() {
        val t = SecTakt.Takt()
        t.reserveSlot(0L); t.reserveSlot(0L)
        t.rejectionOf(1_000L)
        assertEquals(SecTakt.PAUSIERT, t.reserveSlot(1_001L))
        assertEquals(SecTakt.PAUSIERT, t.reserveSlot(1_000L + SecTakt.PAUSE_MS - 1))
        assertEquals(0L, t.reserveSlot(1_000L + SecTakt.PAUSE_MS))
    }

    @Test fun longerBlockRemains() {
        val t = SecTakt.Takt()
        t.rejectionOf(0L, 30 * 60_000L)
        t.rejectionOf(1_000L, 60_000L)
        assertEquals(30 * 60_000L, t.currentPauseEnd())
    }

    @Test fun blockPagesAreRecognized() {
        assertTrue(SecTakt.isBlockResponse(429, null))
        assertTrue(SecTakt.isBlockResponse(403, "<html>Request Rate Threshold Exceeded</html>"))
        assertTrue(SecTakt.isBlockResponse(403, "Your Request Originates from an Undeclared Automated Tool"))
        assertTrue(SecTakt.isBlockResponse(403, null))
        assertFalse(SecTakt.isBlockResponse(403, "<Error><Code>AccessDenied</Code></Error>"))
        assertFalse(SecTakt.isBlockResponse(404, "rate"))
    }

    // An address without a file answers with 403 and the error page of the file storage (daily index of a day without publication):
    // no throttling, the source stays in operation. Block pages and 403 without text still pause the whole source.
    @Test fun missingFileDoesNotPauseSource() {
        val s3 = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Error><Code>AccessDenied</Code><Message>Access Denied</Message><RequestId>X1</RequestId></Error>"
        assertTrue(Quellen.isMissingSecFile(s3))
        assertFalse(Quellen.isMissingSecFile("<html>Request Rate Threshold Exceeded</html>"))
        assertFalse(Quellen.isMissingSecFile("Your Request Originates from an Undeclared Automated Tool"))
        assertFalse(Quellen.isMissingSecFile(""))
        assertFalse(Quellen.isMissingSecFile("<Error><Code>AccessDenied</Code><Message>Request Rate too high</Message></Error>"))
    }

    // The note appears only for securities with reports at the SEC (US ticker without exchange suffix)
    @Test fun secNoteOnlyForUsStocks() {
        assertTrue(SecHinweis.isRulePossible("AAPL"))
        assertTrue(SecHinweis.isRulePossible("BRK-B"))
        assertFalse(SecHinweis.isRulePossible("SAP.DE"))
        assertFalse(SecHinweis.isRulePossible("EURUSD=X"))
        assertFalse(SecHinweis.isRulePossible("^GSPC"))
        assertFalse(SecHinweis.isRulePossible("BOND:US:2:20261118:4875"))
        assertFalse(SecHinweis.isRulePossible(""))
    }

    @Test fun secHosts() {
        for (h in listOf("www.sec.gov", "data.sec.gov", "efts.sec.gov", "sec.gov")) assertTrue(h, Browserkennung.isSecHost(h))
        assertFalse(Browserkennung.isSecHost("notsec.gov.example.com"))
    }
}
