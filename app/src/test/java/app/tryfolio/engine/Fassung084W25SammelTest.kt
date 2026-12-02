package app.tryfolio.engine

import app.tryfolio.data.WidgetZiel
import app.tryfolio.market.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Sammelmitteilung: der Tipp zeigt immer alle Schlagzeilen, bei 4, 19 und 60 gleich.
class Fassung084W25SammelTest {
    private fun liste(n: Int) = (1..n).map { Rss.Eintrag(titel = "Schlagzeile $it", link = "https://beispiel.test/a/$it?x=${it * 7919}", zeit = 1_000L * it, quelle = "Quelle ${it % 5}") }

    @Test
    fun alle_schlagzeilen_kommen_zurueck() {
        for (n in listOf(1, 4, 19, 20, 21, 60)) {
            val jetzt = 1_800_000_000_000L
            val l = liste(n)
            val marke = SammelMitteilung.marke(jetzt, "")
            val text = SammelMitteilung.hinzufuegen("", marke, l, jetzt)
            val zurueck = SammelMitteilung.lesen(text, marke)
            assertEquals("Anzahl bei $n", n, zurueck.size)
            assertEquals(l.map { it.titel }, zurueck.map { it.titel })
            assertEquals(l.map { it.link }, zurueck.map { it.link })
            // Das Ziel der Mitteilung bleibt kurz und gueltig, egal wie viele Schlagzeilen es sind
            val ziel = WidgetZiel.sammel(marke)
            assertTrue(ziel.length < 40)
            assertEquals(ziel, WidgetZiel.pruefen(ziel))
        }
    }

    @Test
    fun mehrere_mitteilungen_und_ablauf() {
        val t0 = 1_800_000_000_000L
        var text = ""
        val marken = ArrayList<String>()
        for (i in 0 until 8) {
            val m = SammelMitteilung.marke(t0 + i * 60_000L, text)
            text = SammelMitteilung.hinzufuegen(text, m, liste(19 + i), t0 + i * 60_000L)
            marken += m
        }
        // Die letzten sechs bleiben vollstaendig abrufbar, die beiden aeltesten fallen weg
        for (i in 2 until 8) assertEquals(19 + i, SammelMitteilung.lesen(text, marken[i]).size)
        assertTrue(SammelMitteilung.lesen(text, marken[0]).isEmpty())
        assertTrue(SammelMitteilung.lesen(text, marken[1]).isEmpty())
        // Nach vierzehn Tagen faellt eine Mitteilung beim naechsten Anlegen weg
        val spaeter = t0 + SammelMitteilung.GUELTIG_MS + 1_000_000L
        val m = SammelMitteilung.marke(spaeter, text)
        val neu = SammelMitteilung.hinzufuegen(text, m, liste(4), spaeter)
        assertEquals(4, SammelMitteilung.lesen(neu, m).size)
        assertTrue(SammelMitteilung.lesen(neu, marken[7]).isEmpty())
    }

    @Test
    fun gleiche_zeit_gibt_andere_marke_und_tabulatoren_stoeren_nicht() {
        val t = 1_800_000_000_000L
        val m1 = SammelMitteilung.marke(t, "")
        val text = SammelMitteilung.hinzufuegen("", m1, listOf(Rss.Eintrag(titel = "A\tB\nC", link = "https://x.test/1", zeit = 5, quelle = "Q\tR")), t)
        val m2 = SammelMitteilung.marke(t, text)
        assertTrue(m1 != m2)
        assertTrue(SammelMitteilung.markeGueltig(m2))
        assertEquals("A B C", SammelMitteilung.lesen(text, m1).single().titel)
        assertNull(WidgetZiel.pruefen("nachrichten/../x"))
        assertNull(WidgetZiel.pruefen("nachrichten/S1"))
        assertNotNull(WidgetZiel.pruefen("nachricht/abc,def"))
    }
}
