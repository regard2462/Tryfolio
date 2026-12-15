package app.tryfolio.market

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream

// Fassung 0.82: Ausblick im Quartalszahlen-Blatt. Auswahl der Saetze und Verhalten ohne SEC-Zugang.
class Fassung082AusblickBlattTest {
    @Test
    fun hoechstensVierSaetzeSichtbar() {
        val s = (1..6).map { "Revenue is expected to be \$$it billion." }
        assertEquals(s.take(4), AusblickBlatt.sichtbar(s))
        assertEquals(2, AusblickBlatt.sichtbar(listOf("A is expected to be 1%.", " ", "A is expected to be 1%.", "B is expected to be 2%.")).size)
        assertTrue(AusblickBlatt.sichtbar(emptyList()).isEmpty())
        // Wortlaut bleibt unveraendert, nichts wird abgeschnitten
        val lang = "Revenue is expected to be \$130.0 billion, plus or minus 3%. ".repeat(5).trim()
        assertEquals(lang, AusblickBlatt.sichtbar(listOf(lang)).single())
    }

    private class Netz : FirmenAbruf {
        var abrufe = 0
        override suspend fun sec(url: String): String? { abrufe++; return null }
        override suspend fun secStrom(url: String, lesen: (InputStream) -> Xbrl.Gelesen): Xbrl.Gelesen? { abrufe++; return null }
        override suspend fun gleif(url: String): String? = null
    }

    private class Platte : FirmenSpeicher {
        override fun lesen(name: String): String? = null
        override fun schreiben(name: String, text: String) {}
    }

    @Test
    fun ohneSecZugangKommtNullUndKeinAbruf() = runBlocking {
        val netz = Netz()
        val d = Firmenberichte(netz, Platte(), { 1_000_000_000_000L }, { })
        assertNull(d.ausblick("NVDA", false))
        // auch mit Kontakt, aber ohne gespeicherten Stand der Firma (CIK): kein Abruf, kein Abschnitt
        assertNull(d.ausblick("MSFT", true))
        assertEquals(0, netz.abrufe)
    }

    @Test
    fun textprobeLiefertSaetzeMitDatum() {
        val html = "<html><body><p>Outlook</p><p>Revenue is expected to be \$130.0 billion, plus or minus 3%. " +
            "Gross margins are expected to be 74.8% and 75.0%, respectively, plus or minus 50 basis points.</p></body></html>"
        val f = Ausblick.lesen(html, "2026-11-17")!!
        assertEquals("2026-11-17", f.datum)
        assertTrue(f.saetze.toString(), f.saetze.isNotEmpty())
        assertTrue(AusblickBlatt.sichtbar(f.saetze).size <= 4)
    }
}
