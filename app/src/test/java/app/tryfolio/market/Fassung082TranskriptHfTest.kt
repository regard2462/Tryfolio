package app.tryfolio.market

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Transcripts from the dataset defeatbeta/yahoo-finance-data, one file per security in the loaded package (reading: TranskripteHf).
class Fassung082TranskriptHfTest {
    private val testQuelle = TranskripteHf.Quelle { name -> javaClass.classLoader.getResourceAsStream("transkripte-hf/$name")?.use { it.readBytes() } }

    @Test
    fun shareClassesFindSameFile() {
        for (s in listOf("BRK-B", "BRK.B", "brk-b", "BRKB", " BRK B ")) {
            val p = runBlocking { testQuelle.readFrom(s) }
            assertNotNull(s, p)
            assertEquals("2026-08-01", p!!.datum)
            assertEquals(TranskripteHf.QUELLE, p.quelle)
        }
        assertNull(runBlocking { testQuelle.readFrom("ZZZZ") })
        assertNull(runBlocking { testQuelle.readFrom("") })
        assertEquals("2026-08-01", testQuelle.stateOf())
        assertEquals(2, testQuelle.allOf("BRK.B").size)
    }

    @Test
    fun paragraphsWithRoleAndQandA() {
        val a = runBlocking { testQuelle.readFrom("BRK-B") }!!.absaetze
        assertEquals(listOf("Operator", "Jane Roe", "John Doe", "Operator", "Alex Analyst", "John Doe"), a.map { it.sprecher })
        assertEquals("Vice President, Investor Relations", a[1].rolle)
        // The announcement is still among the prepared remarks, the question round begins after it
        assertEquals(listOf(0, 0, 0, 0, 1, 1), a.map { it.teil.ordinal })
        assertTrue(runBlocking { testQuelle.readFrom("BRK-B") }!!.hatFragen)
    }

    @Test
    fun faultyFileGivesNothing() {
        val kaputt = TranskripteHf.Quelle { "kein gzip".toByteArray() }
        assertNull(runBlocking { kaputt.readFrom("AAPL") })
        assertTrue(TranskripteHf.readFrom("{\"t\":[{\"d\":\"x\"}]}").isEmpty())
        assertTrue(TranskripteHf.readFrom("kein json").isEmpty())
        assertEquals("", TranskripteHf.Quelle { null }.stateOf())
    }

    @Test
    fun selectionByDate() {
        val a = listOf(Transkripte.Absatz("A B", "", "Text", Transkripte.Teil.VORBEREITET))
        val hf = Transkripte.Protokoll("2026-08-01", a, TranskripteHf.QUELLE)
        // SEC on the day of the call or a few days after: the dataset (with question round) applies
        assertEquals(TranskripteHf.QUELLE, Transkripte.pickFrom(listOf(hf), Transkripte.Protokoll("2026-08-01", a))!!.quelle)
        assertEquals(TranskripteHf.QUELLE, Transkripte.pickFrom(listOf(hf), Transkripte.Protokoll("2026-08-05", a))!!.quelle)
        // SEC considerably newer: the quarter is missing in the dataset
        assertEquals(Transkripte.QUELLE_SEC, Transkripte.pickFrom(listOf(hf), Transkripte.Protokoll("2026-11-05", a))!!.quelle)
        // SEC older, without SEC, without dataset
        assertEquals(TranskripteHf.QUELLE, Transkripte.pickFrom(listOf(hf), Transkripte.Protokoll("2026-05-05", a))!!.quelle)
        assertEquals(TranskripteHf.QUELLE, Transkripte.pickFrom(listOf(hf), null)!!.quelle)
        assertEquals(Transkripte.QUELLE_SEC, Transkripte.pickFrom(listOf(null), Transkripte.Protokoll("2026-05-05", a))!!.quelle)
    }

    @Test
    fun oneTimeLogin() {
        TranskripteHf.signIn(); TranskripteHf.signIn()
        assertEquals(1, Transkripte.weitereQuellen.count { it === TranskripteHf.quelle })
    }
}
