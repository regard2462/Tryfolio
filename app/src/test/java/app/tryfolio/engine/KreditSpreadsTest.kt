package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Credit spreads by rating class (0.88): address, rows, source attribution.
class KreditSpreadsTest {

    @Test
    fun urlAndSource() {
        val a = KreditSpreads.addressFrom(KreditSpreads.BBB, java.time.LocalDate.of(2026, 11, 23))
        assertEquals("https://fred.stlouisfed.org/graph/fredgraph.csv?id=BAMLC0A4CBBB&cosd=2026-11-23", a)
        assertTrue(FredRegeln.isFred(a))
        assertEquals("BAMLC0A4CBBB", FredRegeln.seriesIdFromUrl(a))
        for ((_, id) in KreditSpreads.KLASSEN) assertEquals("ICE Data Indices, LLC", FredRegeln.seriesOwner(id))
        assertEquals("ICE Data Indices, LLC, BAMLH0A3HYC, abgerufen über FRED, Federal Reserve Bank of St. Louis", FredRegeln.seriesCitation(KreditSpreads.CCC, true))
    }

    @Test
    fun rowsInCreditRatingOrder() {
        val z = KreditSpreads.linesFor(2.9, mapOf(KreditSpreads.AAA to 0.48, KreditSpreads.BBB to 1.18, KreditSpreads.CCC to 13.58))
        assertEquals(listOf("aaa", "bbb", "hy", "ccc"), z.map { it.first })
        assertEquals(listOf(0.48, 1.18, 2.9, 13.58), z.map { it.second })
        // if a series is missing, its row is missing; without any additional series there is no single row
        assertEquals(listOf("bbb", "hy"), KreditSpreads.linesFor(2.9, mapOf(KreditSpreads.BBB to 1.18)).map { it.first })
        assertTrue(KreditSpreads.linesFor(2.9, emptyMap()).isEmpty())
    }

    @Test
    fun lastValueFromFredCsv() {
        val r = Fruehindikatoren.parseFredSeries("observation_date,BAMLC0A1CAAA\n2026-12-02,0.47\n2026-12-03,0.46\n2026-12-04,0.48\n2026-12-05,\n")
        assertEquals(0.48, KreditSpreads.lastValueOf(r.map { it.first * 86_400_000L to it.second })!!, 1e-9)
        assertNull(KreditSpreads.lastValueOf(emptyList()))
    }
}
