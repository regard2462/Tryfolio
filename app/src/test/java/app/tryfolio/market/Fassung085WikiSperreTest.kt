package app.tryfolio.market

import app.tryfolio.engine.Abrufgedaechtnis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung085WikiSperreTest {
    @Test fun wikimediaSperrenWerdenErkannt() {
        assertTrue(AbrufAblage.wikimediaSperre(MarketApi.WIKI_SPERRE))
        assertTrue(AbrufAblage.wikimediaSperre("firma:SAP"))
        assertTrue(AbrufAblage.wikimediaSperre("h:upload.wikimedia.org"))
        assertTrue(AbrufAblage.wikimediaSperre("u:www.wikidata.org/w/api.php"))
        assertFalse(AbrufAblage.wikimediaSperre("h:finance.yahoo.com"))
        assertFalse(AbrufAblage.wikimediaSperre("q:sec"))
    }

    @Test fun entfernenNimmtNurPassendeSperren() {
        val s = Abrufgedaechtnis.Speicher()
        val jetzt = 1_000_000L
        s.ablehnung("firma:SAP", 429, null, jetzt)
        s.ablehnung("h:finance.yahoo.com", 429, null, jetzt)
        assertEquals(1, s.entfernen(AbrufAblage::wikimediaSperre))
        assertFalse(s.gesperrt("firma:SAP", jetzt + 1))
        assertTrue(s.gesperrt("h:finance.yahoo.com", jetzt + 1))
    }
}
