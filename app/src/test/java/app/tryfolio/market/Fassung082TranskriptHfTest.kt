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
    fun klassengattungenFindenDieselbeDatei() {
        for (s in listOf("BRK-B", "BRK.B", "brk-b", "BRKB", " BRK B ")) {
            val p = runBlocking { testQuelle.lesen(s) }
            assertNotNull(s, p)
            assertEquals("2026-08-01", p!!.datum)
            assertEquals(TranskripteHf.QUELLE, p.quelle)
        }
        assertNull(runBlocking { testQuelle.lesen("ZZZZ") })
        assertNull(runBlocking { testQuelle.lesen("") })
        assertEquals("2026-08-01", testQuelle.stand())
        assertEquals(2, testQuelle.alle("BRK.B").size)
    }

    @Test
    fun absaetzeMitRolleUndFragerunde() {
        val a = runBlocking { testQuelle.lesen("BRK-B") }!!.absaetze
        assertEquals(listOf("Operator", "Jane Roe", "John Doe", "Operator", "Alex Analyst", "John Doe"), a.map { it.sprecher })
        assertEquals("Vice President, Investor Relations", a[1].rolle)
        // The announcement is still among the prepared remarks, the question round begins after it
        assertEquals(listOf(0, 0, 0, 0, 1, 1), a.map { it.teil.ordinal })
        assertTrue(runBlocking { testQuelle.lesen("BRK-B") }!!.hatFragen)
    }

    @Test
    fun fehlerhafteDateiGibtNichts() {
        val kaputt = TranskripteHf.Quelle { "kein gzip".toByteArray() }
        assertNull(runBlocking { kaputt.lesen("AAPL") })
        assertTrue(TranskripteHf.lesen("{\"t\":[{\"d\":\"x\"}]}").isEmpty())
        assertTrue(TranskripteHf.lesen("kein json").isEmpty())
        assertEquals("", TranskripteHf.Quelle { null }.stand())
    }

    @Test
    fun auswahlNachDatum() {
        val a = listOf(Transkripte.Absatz("A B", "", "Text", Transkripte.Teil.VORBEREITET))
        val hf = Transkripte.Protokoll("2026-08-01", a, TranskripteHf.QUELLE)
        // SEC on the day of the call or a few days after: the dataset (with question round) applies
        assertEquals(TranskripteHf.QUELLE, Transkripte.waehlen(listOf(hf), Transkripte.Protokoll("2026-08-01", a))!!.quelle)
        assertEquals(TranskripteHf.QUELLE, Transkripte.waehlen(listOf(hf), Transkripte.Protokoll("2026-08-05", a))!!.quelle)
        // SEC considerably newer: the quarter is missing in the dataset
        assertEquals(Transkripte.QUELLE_SEC, Transkripte.waehlen(listOf(hf), Transkripte.Protokoll("2026-11-05", a))!!.quelle)
        // SEC older, without SEC, without dataset
        assertEquals(TranskripteHf.QUELLE, Transkripte.waehlen(listOf(hf), Transkripte.Protokoll("2026-05-05", a))!!.quelle)
        assertEquals(TranskripteHf.QUELLE, Transkripte.waehlen(listOf(hf), null)!!.quelle)
        assertEquals(Transkripte.QUELLE_SEC, Transkripte.waehlen(listOf(null), Transkripte.Protokoll("2026-05-05", a))!!.quelle)
    }

    @Test
    fun anmeldungEinmalig() {
        TranskripteHf.anmelden(); TranskripteHf.anmelden()
        assertEquals(1, Transkripte.weitereQuellen.count { it === TranskripteHf.quelle })
    }
}
