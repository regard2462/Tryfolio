package app.tryfolio.market

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream

// Version 0.82: outlook in the quarterly figures sheet. Selection of the sentences and behaviour without SEC access.
class Fassung082AusblickBlattTest {
    @Test
    fun atMostFourSentencesVisible() {
        val s = (1..6).map { "Revenue is expected to be \$$it billion." }
        assertEquals(s.take(4), AusblickBlatt.isShown(s))
        assertEquals(2, AusblickBlatt.isShown(listOf("A is expected to be 1%.", " ", "A is expected to be 1%.", "B is expected to be 2%.")).size)
        assertTrue(AusblickBlatt.isShown(emptyList()).isEmpty())
        // Wording stays unchanged, nothing is cut off
        val lang = "Revenue is expected to be \$130.0 billion, plus or minus 3%. ".repeat(5).trim()
        assertEquals(lang, AusblickBlatt.isShown(listOf(lang)).single())
    }

    private class Netz : FirmenAbruf {
        var abrufe = 0
        override suspend fun sec(url: String): String? { abrufe++; return null }
        override suspend fun secStream(url: String, lesen: (InputStream) -> Xbrl.Gelesen): Xbrl.Gelesen? { abrufe++; return null }
        override suspend fun fetchGleif(url: String): String? = null
    }

    private class Platte : FirmenSpeicher {
        override fun readFrom(name: String): String? = null
        override fun writeOut(name: String, text: String) {}
    }

    @Test
    fun nullAndNoFetchWithoutSecAccess() = runBlocking {
        val netz = Netz()
        val d = Firmenberichte(netz, Platte(), { 1_000_000_000_000L }, { })
        assertNull(d.outlookCard("NVDA", false))
        // even with contact but without stored state of the company (CIK): no fetch, no section
        assertNull(d.outlookCard("MSFT", true))
        assertEquals(0, netz.abrufe)
    }

    @Test
    fun textSampleYieldsDatedSentences() {
        val html = "<html><body><p>Outlook</p><p>Revenue is expected to be \$130.0 billion, plus or minus 3%. " +
            "Gross margins are expected to be 74.8% and 75.0%, respectively, plus or minus 50 basis points.</p></body></html>"
        val f = Ausblick.readFrom(html, "2026-11-17")!!
        assertEquals("2026-11-17", f.datum)
        assertTrue(f.saetze.toString(), f.saetze.isNotEmpty())
        assertTrue(AusblickBlatt.isShown(f.saetze).size <= 4)
    }
}
