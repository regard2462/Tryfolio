package app.tryfolio.engine

import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Kurszeile im Reiter Wichtigste: Auch ältere Köpfe bekommen Art und Aktie.
class NewsInfoAuswahlTest {

    private fun e(i: Int, zeit: Long, titel: String = "Meldung $i") = Rss.Eintrag(titel, "https://x.example/$i", zeit)

    @Test
    fun aeltereWichtigeKoepfeKommenDazu() {
        val jetzt = 1_000_000_000_000L
        // 3000 Meldungen, eine Meldung pro Minute rückwärts; der Tesla-Kopf ist 48 Minuten alt, liegt aber nach 200 jüngeren
        val alle = (0 until 3000).map { e(it, jetzt - it * 20_000L) }
        val tesla = e(9000, jetzt - 180 * 60_000L, "Wall Street: US-Börsen finden neuen Halt, Tesla-Aktie verliert weiter")
        val liste = alle + tesla
        // Die alte Regel (200) ließ ihn aus
        assertFalse(NewsInfoAuswahl.auswaehlen(liste, emptyList(), 200).any { it.id == tesla.id })
        // Über extra (Köpfe der Wichtigsten) ist er immer dabei
        assertTrue(NewsInfoAuswahl.auswaehlen(liste, listOf(tesla), 200).any { it.id == tesla.id })
        // Und die neue Grenze deckt ihn auch ohne extra ab
        assertTrue(NewsInfoAuswahl.auswaehlen(liste, emptyList()).any { it.id == tesla.id })
    }

    @Test
    fun ohneDubletten() {
        val a = e(1, 10L)
        val r = NewsInfoAuswahl.auswaehlen(listOf(a, e(2, 5L)), listOf(a))
        assertEquals(2, r.size)
        assertEquals(listOf(a.id, "https://x.example/2"), r.map { it.id })
    }
}
