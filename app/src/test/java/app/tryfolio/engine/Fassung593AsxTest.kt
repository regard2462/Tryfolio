package app.tryfolio.engine

import app.tryfolio.market.EuInsider
import app.tryfolio.market.InsiderQuellen
import app.tryfolio.market.InsiderWelt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.93: Australia (ASX) only via the PDF reader (parseAsxFiling) and the assignment of imported reports; holen
// returns an empty list without network fetch.
class Fassung593AsxTest {

    // Network fake: counts every call and delivers nothing
    private object ZaehlNetz : InsiderQuellen.Netz {
        var aufrufe = 0
        override suspend fun text(url: String, kopf: Map<String, String>, json: String?): String? { aufrufe++; return null }
        override suspend fun bytes(url: String): ByteArray? { aufrufe++; return null }
    }

    @Test fun australiaWithoutRequest() = runBlocking {
        val e = InsiderWelt.fetchOrGet(ZaehlNetz, "BHP.AX", "AU000000BHP4", "BHP Group", java.time.LocalDate.of(2026, 10, 23))
        assertNotNull(e)
        assertEquals("AU", e!!.first)
        assertTrue(e.second.isEmpty())
        assertEquals(0, ZaehlNetz.aufrufe)
    }

    @Test fun assignmentStays() {
        assertEquals("AU" to "BHP", InsiderWelt.placeOffset("BHP.AX", ""))
        val g = EuInsider.Geschaeft(e = "BHP Group Limited", isin = "", p = "X", d = "2026-10-21")
        assertTrue(InsiderWelt.fitsTo(g, "AU", "BHP", "", "BHP Group Ltd"))
    }
}
