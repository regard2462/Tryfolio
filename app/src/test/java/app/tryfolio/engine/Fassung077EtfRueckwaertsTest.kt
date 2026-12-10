package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Rueckwaertssuche "In welchen ETFs steckt die Aktie" aus den Positionen der ETFs (die App holt sie selbst, Fassung085EtfAbrufTest).
class Fassung077EtfRueckwaertsTest {
    private val probe = """{"stand":"2026-11-11","tiefe":10,"etfs":[["A.DE","Anbieter Eins"],["B.DE","Anbieter Zwei"],["C.DE","Anbieter Drei"]],
        |"aktien":{"AAA":[[0,5.5],[2,9.1],[1,7.0]],"BRK-B":[[1,3.2]],"LEER":[[7,1.0]]}}""".trimMargin()

    @Test fun sortiertNachGewichtGroessteZuerst() {
        val d = EtfRueckwaerts.lesen(probe)!!
        val t = EtfRueckwaerts.finden(d, "AAA")
        assertEquals(listOf("C.DE", "B.DE", "A.DE"), t.map { it.etf })
        assertEquals(9.1, t.first().gewicht, 1e-9)
        assertEquals("Anbieter Drei", t.first().name)
    }

    @Test fun klasseMitPunktFindetBindestrich() {
        val d = EtfRueckwaerts.lesen(probe)!!
        assertEquals(1, EtfRueckwaerts.finden(d, "BRK.B").size)
        assertEquals(1, EtfRueckwaerts.finden(d, "brk-b").size)
    }

    @Test fun unbekannteAktieUndUngueltigerEtfIndexGebenNichts() {
        val d = EtfRueckwaerts.lesen(probe)!!
        assertTrue(EtfRueckwaerts.finden(d, "ZZZ").isEmpty())
        assertTrue(EtfRueckwaerts.finden(d, "LEER").isEmpty())
    }

    @Test fun ungueltigeDateiGibtNull() {
        assertNull(EtfRueckwaerts.lesen("{}"))
        assertNull(EtfRueckwaerts.lesen("kaputt"))
        assertNull(EtfRueckwaerts.lesen("""{"stand":"gestern","etfs":[],"aktien":{}}"""))
    }

    @Test fun datenAusDenPositionenDerEtfs() {
        val d = EtfRueckwaerts.aus(
            listOf(
                EtfRueckwaerts.Bestand("A.DE", "Anbieter Eins", listOf("AAA" to 5.5, "BRK-B" to 1.0)),
                EtfRueckwaerts.Bestand("B.DE", "Anbieter Zwei", listOf("AAA" to 7.0, "NULL" to 0.0)),
            ),
            "2026-11-28",
        )!!
        assertEquals(2, d.tiefe)
        assertEquals("2026-11-28", d.stand)
        assertEquals(listOf("B.DE", "A.DE"), EtfRueckwaerts.finden(d, "aaa").map { it.etf })
        assertEquals(1, EtfRueckwaerts.finden(d, "BRK.B").size)
        assertTrue(EtfRueckwaerts.finden(d, "NULL").isEmpty())
        assertNull(EtfRueckwaerts.aus(emptyList(), "2026-11-28"))
        assertNull(EtfRueckwaerts.aus(listOf(EtfRueckwaerts.Bestand("A.DE", "Eins", emptyList())), "2026-11-28"))
    }
}
