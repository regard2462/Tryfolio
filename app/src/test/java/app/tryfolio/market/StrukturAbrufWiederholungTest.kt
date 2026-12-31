package app.tryfolio.market

import app.tryfolio.engine.Struktur
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// The SEC search (13G and 13D) is repeated once after the pause on an error, other fetches are not.
class StrukturAbrufWiederholungTest {

    private class Netz(private val ausfaelle: Map<String, Int>) : StrukturNetz {
        val aufrufe = ArrayList<String>()
        override suspend fun sec(url: String): String? {
            aufrufe += url
            val bisher = aufrufe.count { it == url }
            if (bisher <= (ausfaelle.entries.firstOrNull { url.contains(it.key) }?.value ?: 0)) return null
            return when {
                url.contains("submissions") -> "{\"name\":\"Beispiel AG\",\"filings\":{\"recent\":{\"form\":[],\"accessionNumber\":[],\"primaryDocument\":[],\"filingDate\":[],\"items\":[]}}}"
                url.contains("search-index") -> "{\"hits\":{\"hits\":[]}}"
                else -> null
            }
        }
        override suspend fun fetchSecUntil(url: String, max: Long, genug: (String) -> Boolean): String? = null
        override suspend fun fetchWikiPage(url: String): String? = null
    }

    private class Speicher : FirmenSpeicher {
        private val dateien = HashMap<String, String>()
        init { dateien[StrukturAbruf.DATEI] = Struktur.serializeStructureFile(Struktur.Datei(mapOf("XYZ" to Struktur.Eintrag(0L, "1234", null)))) }
        override fun readFrom(name: String): String? = dateien[name]
        override fun writeOut(name: String, text: String) { dateien[name] = text }
    }

    private fun runOnce(netz: Netz, pausen: MutableList<Long>) = runBlocking {
        StrukturAbruf(netz, Speicher(), { 1_800_000_000_000L }, { pausen += it }).loadFrom("XYZ", "Beispiel AG", "", true, "de")
    }

    @Test
    fun searchErrorIsRetried() {
        val netz = Netz(mapOf("13G" to 1, "13D" to 1))
        val pausen = ArrayList<Long>()
        val e = runOnce(netz, pausen)!!
        val suchen = netz.aufrufe.filter { it.contains("search-index") }
        // Two requests per search: the error and the retry
        assertEquals(4, suchen.size)
        assertEquals(suchen[0], suchen[1])
        assertEquals(suchen[2], suchen[3])
        assertTrue("13G" in e.geprueft)
        assertTrue("13D" in e.geprueft)
        assertTrue(pausen.all { it == StrukturAbruf.PAUSE_MS })
    }

    @Test
    fun onlyOneRetry() {
        val netz = Netz(mapOf("search-index" to 5))
        val pausen = ArrayList<Long>()
        val e = runOnce(netz, pausen)
        // The second response is missing too: exactly two requests per search, nothing reported as checked
        assertEquals(4, netz.aufrufe.count { it.contains("search-index") })
        assertFalse(e != null && "13G" in e.geprueft)
        assertFalse(e != null && "13D" in e.geprueft)
    }

    @Test
    fun oneRequestPerSearchWithoutError() {
        val netz = Netz(emptyMap())
        runOnce(netz, ArrayList())
        assertEquals(2, netz.aufrufe.count { it.contains("search-index") })
    }
}
