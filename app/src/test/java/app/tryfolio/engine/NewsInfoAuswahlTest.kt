package app.tryfolio.engine

import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Price line in tab Wichtigste (most important): older headlines also get type and stock.
class NewsInfoAuswahlTest {

    private fun e(i: Int, zeit: Long, titel: String = "Meldung $i") = Rss.Eintrag(titel, "https://x.example/$i", zeit)

    @Test
    fun olderImportantHeadlinesAreAdded() {
        val jetzt = 1_000_000_000_000L
        // 3000 items, one item per minute going back; the Tesla headline is 48 minutes old but lies behind 200 younger ones
        val alle = (0 until 3000).map { e(it, jetzt - it * 20_000L) }
        val tesla = e(9000, jetzt - 180 * 60_000L, "Wall Street: US-Börsen finden neuen Halt, Tesla-Aktie verliert weiter")
        val liste = alle + tesla
        // The old rule (200) left it out
        assertFalse(NewsInfoAuswahl.selectItems(liste, emptyList(), 200).any { it.id == tesla.id })
        // Via extra (headlines of the most important) it is always included
        assertTrue(NewsInfoAuswahl.selectItems(liste, listOf(tesla), 200).any { it.id == tesla.id })
        // And the new limit covers it even without extra
        assertTrue(NewsInfoAuswahl.selectItems(liste, emptyList()).any { it.id == tesla.id })
    }

    @Test
    fun withoutDuplicates() {
        val a = e(1, 10L)
        val r = NewsInfoAuswahl.selectItems(listOf(a, e(2, 5L)), listOf(a))
        assertEquals(2, r.size)
        assertEquals(listOf(a.id, "https://x.example/2"), r.map { it.id })
    }
}
