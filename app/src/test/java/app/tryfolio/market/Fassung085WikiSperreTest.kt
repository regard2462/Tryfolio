package app.tryfolio.market

import app.tryfolio.engine.Abrufgedaechtnis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung085WikiSperreTest {
    @Test fun wikimediaBlocksAreRecognized() {
        assertTrue(AbrufAblage.isWikimediaLock(MarketApi.WIKI_SPERRE))
        assertTrue(AbrufAblage.isWikimediaLock("firma:SAP"))
        assertTrue(AbrufAblage.isWikimediaLock("h:upload.wikimedia.org"))
        assertTrue(AbrufAblage.isWikimediaLock("u:www.wikidata.org/w/api.php"))
        assertFalse(AbrufAblage.isWikimediaLock("h:finance.yahoo.com"))
        assertFalse(AbrufAblage.isWikimediaLock("q:sec"))
    }

    @Test fun removingTakesOnlyMatchingBlocks() {
        val s = Abrufgedaechtnis.Speicher()
        val jetzt = 1_000_000L
        s.rejectionOf("firma:SAP", 429, null, jetzt)
        s.rejectionOf("h:finance.yahoo.com", 429, null, jetzt)
        assertEquals(1, s.removeEntry(AbrufAblage::isWikimediaLock))
        assertFalse(s.isBlocked("firma:SAP", jetzt + 1))
        assertTrue(s.isBlocked("h:finance.yahoo.com", jetzt + 1))
    }
}
