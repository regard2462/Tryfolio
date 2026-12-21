package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Reverse search "which ETFs hold the stock" from the positions of the ETFs (the app fetches them itself, Fassung085EtfAbrufTest).
class Fassung077EtfRueckwaertsTest {
    private val probe = """{"stand":"2026-11-11","tiefe":10,"etfs":[["A.DE","Anbieter Eins"],["B.DE","Anbieter Zwei"],["C.DE","Anbieter Drei"]],
        |"aktien":{"AAA":[[0,5.5],[2,9.1],[1,7.0]],"BRK-B":[[1,3.2]],"LEER":[[7,1.0]]}}""".trimMargin()

    @Test fun sortedByWeightLargestFirst() {
        val d = EtfRueckwaerts.readFrom(probe)!!
        val t = EtfRueckwaerts.findHits(d, "AAA")
        assertEquals(listOf("C.DE", "B.DE", "A.DE"), t.map { it.etf })
        assertEquals(9.1, t.first().gewicht, 1e-9)
        assertEquals("Anbieter Drei", t.first().name)
    }

    @Test fun shareClassWithDotFindsHyphen() {
        val d = EtfRueckwaerts.readFrom(probe)!!
        assertEquals(1, EtfRueckwaerts.findHits(d, "BRK.B").size)
        assertEquals(1, EtfRueckwaerts.findHits(d, "brk-b").size)
    }

    @Test fun unknownStockAndInvalidEtfIndexGiveNothing() {
        val d = EtfRueckwaerts.readFrom(probe)!!
        assertTrue(EtfRueckwaerts.findHits(d, "ZZZ").isEmpty())
        assertTrue(EtfRueckwaerts.findHits(d, "LEER").isEmpty())
    }

    @Test fun invalidFileGivesNull() {
        assertNull(EtfRueckwaerts.readFrom("{}"))
        assertNull(EtfRueckwaerts.readFrom("kaputt"))
        assertNull(EtfRueckwaerts.readFrom("""{"stand":"gestern","etfs":[],"aktien":{}}"""))
    }

    @Test fun dataFromEtfHoldings() {
        val d = EtfRueckwaerts.aus(
            listOf(
                EtfRueckwaerts.Bestand("A.DE", "Anbieter Eins", listOf("AAA" to 5.5, "BRK-B" to 1.0)),
                EtfRueckwaerts.Bestand("B.DE", "Anbieter Zwei", listOf("AAA" to 7.0, "NULL" to 0.0)),
            ),
            "2026-11-28",
        )!!
        assertEquals(2, d.tiefe)
        assertEquals("2026-11-28", d.stand)
        assertEquals(listOf("B.DE", "A.DE"), EtfRueckwaerts.findHits(d, "aaa").map { it.etf })
        assertEquals(1, EtfRueckwaerts.findHits(d, "BRK.B").size)
        assertTrue(EtfRueckwaerts.findHits(d, "NULL").isEmpty())
        assertNull(EtfRueckwaerts.aus(emptyList(), "2026-11-28"))
        assertNull(EtfRueckwaerts.aus(listOf(EtfRueckwaerts.Bestand("A.DE", "Eins", emptyList())), "2026-11-28"))
    }
}
