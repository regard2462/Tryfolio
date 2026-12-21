package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Credit spreads by rating class (0.88): address, rows, source attribution.
class KreditSpreadsTest {

    @Test
    fun adresseUndQuelle() {
        val a = KreditSpreads.adresse(KreditSpreads.BBB, java.time.LocalDate.of(2026, 11, 23))
        assertEquals("https://fred.stlouisfed.org/graph/fredgraph.csv?id=BAMLC0A4CBBB&cosd=2026-11-23", a)
        assertTrue(FredRegeln.istFred(a))
        assertEquals("BAMLC0A4CBBB", FredRegeln.reiheAus(a))
        for ((_, id) in KreditSpreads.KLASSEN) assertEquals("ICE Data Indices, LLC", FredRegeln.eigentuemer(id))
        assertEquals("ICE Data Indices, LLC, BAMLH0A3HYC, abgerufen über FRED, Federal Reserve Bank of St. Louis", FredRegeln.zitat(KreditSpreads.CCC, true))
    }

    @Test
    fun zeilenInReihenfolgeDerBonitaet() {
        val z = KreditSpreads.zeilen(2.9, mapOf(KreditSpreads.AAA to 0.48, KreditSpreads.BBB to 1.18, KreditSpreads.CCC to 13.58))
        assertEquals(listOf("aaa", "bbb", "hy", "ccc"), z.map { it.first })
        assertEquals(listOf(0.48, 1.18, 2.9, 13.58), z.map { it.second })
        // if a series is missing, its row is missing; without any additional series there is no single row
        assertEquals(listOf("bbb", "hy"), KreditSpreads.zeilen(2.9, mapOf(KreditSpreads.BBB to 1.18)).map { it.first })
        assertTrue(KreditSpreads.zeilen(2.9, emptyMap()).isEmpty())
    }

    @Test
    fun letzterWertAusFredCsv() {
        val r = Fruehindikatoren.fredLesen("observation_date,BAMLC0A1CAAA\n2026-12-02,0.47\n2026-12-03,0.46\n2026-12-04,0.48\n2026-12-05,\n")
        assertEquals(0.48, KreditSpreads.letzter(r.map { it.first * 86_400_000L to it.second })!!, 1e-9)
        assertNull(KreditSpreads.letzter(emptyList()))
    }
}
