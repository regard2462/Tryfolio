package app.tryfolio.engine

import app.tryfolio.data.WidgetZiel
import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// bundled notification: tapping always shows all headlines, the same with 4, 19 and 60.
class Fassung084W25SammelTest {
    private fun listOfItems(n: Int) = (1..n).map { Rss.Eintrag(titel = "Schlagzeile $it", link = "https://beispiel.test/a/$it?x=${it * 7919}", zeit = 1_000L * it, quelle = "Quelle ${it % 5}") }

    @Test
    fun all_headlines_come_back() {
        for (n in listOf(1, 4, 19, 20, 21, 60)) {
            val jetzt = 1_800_000_000_000L
            val l = listOfItems(n)
            val marke = SammelMitteilung.markOf(jetzt, "")
            val text = SammelMitteilung.addLogEntry("", marke, l, jetzt)
            val zurueck = SammelMitteilung.readFrom(text, marke)
            assertEquals("Anzahl bei $n", n, zurueck.size)
            assertEquals(l.map { it.titel }, zurueck.map { it.titel })
            assertEquals(l.map { it.link }, zurueck.map { it.link })
            // the target of the notification stays short and valid, however many headlines there are
            val ziel = WidgetZiel.digestLink(marke)
            assertTrue(ziel.length < 40)
            assertEquals(ziel, WidgetZiel.verify(ziel))
        }
    }

    @Test
    fun several_announcements_and_expiry() {
        val t0 = 1_800_000_000_000L
        var text = ""
        val marken = ArrayList<String>()
        for (i in 0 until 8) {
            val m = SammelMitteilung.markOf(t0 + i * 60_000L, text)
            text = SammelMitteilung.addLogEntry(text, m, listOfItems(19 + i), t0 + i * 60_000L)
            marken += m
        }
        // the last six stay fully retrievable, the two oldest are dropped
        for (i in 2 until 8) assertEquals(19 + i, SammelMitteilung.readFrom(text, marken[i]).size)
        assertTrue(SammelMitteilung.readFrom(text, marken[0]).isEmpty())
        assertTrue(SammelMitteilung.readFrom(text, marken[1]).isEmpty())
        // after fourteen days a notification is dropped at the next creation
        val spaeter = t0 + SammelMitteilung.GUELTIG_MS + 1_000_000L
        val m = SammelMitteilung.markOf(spaeter, text)
        val neu = SammelMitteilung.addLogEntry(text, m, listOfItems(4), spaeter)
        assertEquals(4, SammelMitteilung.readFrom(neu, m).size)
        assertTrue(SammelMitteilung.readFrom(neu, marken[7]).isEmpty())
    }

    @Test
    fun same_time_gives_other_mark_and_tabs_do_not_interfere() {
        val t = 1_800_000_000_000L
        val m1 = SammelMitteilung.markOf(t, "")
        val text = SammelMitteilung.addLogEntry("", m1, listOf(Rss.Eintrag(titel = "A\tB\nC", link = "https://x.test/1", zeit = 5, quelle = "Q\tR")), t)
        val m2 = SammelMitteilung.markOf(t, text)
        assertTrue(m1 != m2)
        assertTrue(SammelMitteilung.isMarkerValid(m2))
        assertEquals("A B C", SammelMitteilung.readFrom(text, m1).single().titel)
        assertNull(WidgetZiel.verify("nachrichten/../x"))
        assertNull(WidgetZiel.verify("nachrichten/S1"))
        assertNotNull(WidgetZiel.verify("nachricht/abc,def"))
    }
}
