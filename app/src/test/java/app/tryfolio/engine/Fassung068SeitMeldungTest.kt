// Tests on the move since the filing (0.68): market, filing day, classification and calculation.
package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class Fassung068SeitMeldungTest {
    private val eps = 1e-9

    private fun k(tag: LocalDate, close: Double) =
        Candle(tag.toEpochDay() * 86_400_000L + 72_000_000L, close, close, close, close)

    private val d2 = LocalDate.of(2026, 11, 2)
    private val d3 = LocalDate.of(2026, 11, 3)
    private val d4 = LocalDate.of(2026, 11, 4)
    private val d5 = LocalDate.of(2026, 11, 5)

    @Test
    fun marketAssignment() {
        assertEquals("CL=F", SeitMeldung.marketOf("rohoel"))
        assertEquals("NG=F", SeitMeldung.marketOf("gas_us"))
        assertEquals("TTF=F", SeitMeldung.marketOf("gas_eu"))
        assertEquals("ZC=F", SeitMeldung.marketOf("duerre"))
        assertEquals("ZW=F", SeitMeldung.marketOf("duerre", "ZW=F"))
        assertEquals("JETS", SeitMeldung.marketOf("fluggaeste"))
        assertNull(SeitMeldung.marketOf("erstantraege"))
        assertNull(SeitMeldung.marketOf("spr"))
    }

    @Test
    fun comparisonIndex() {
        assertEquals("SPY", SeitMeldung.comparisonOf("fluggaeste"))
        assertNull(SeitMeldung.comparisonOf("rohoel"))
    }

    @Test
    fun filingDateCalculation() {
        assertEquals(
            LocalDate.of(2026, 11, 4).toEpochDay(),
            SeitMeldung.filingDay("rohoel", LocalDate.of(2026, 10, 30).toEpochDay())
        )
        assertEquals(
            LocalDate.of(2026, 10, 29).toEpochDay(),
            SeitMeldung.filingDay("gas_us", LocalDate.of(2026, 10, 23).toEpochDay())
        )
        val stand = LocalDate.of(2026, 10, 27).toEpochDay()
        assertEquals(stand + 2, SeitMeldung.filingDay("duerre", stand))
        assertEquals(stand + 1, SeitMeldung.filingDay("gas_eu", stand))
    }

    @Test
    fun classificationCases() {
        assertEquals(SeitMeldung.Lauf.MIT, SeitMeldung.classify(0.02, 1))
        assertEquals(SeitMeldung.Lauf.GEGEN, SeitMeldung.classify(-0.02, 1))
        assertEquals(SeitMeldung.Lauf.KAUM, SeitMeldung.classify(0.005, 1))
        assertEquals(SeitMeldung.Lauf.MIT, SeitMeldung.classify(-0.02, -1))
        assertEquals(SeitMeldung.Lauf.OFFEN, SeitMeldung.classify(0.03, 0))
    }

    @Test
    fun computeWithBaseBeforeFilingDay() {
        val kurse = listOf(k(d2, 100.0), k(d3, 101.0), k(d4, 103.0), k(d5, 104.0))
        val e = SeitMeldung.calculate("CL=F", kurse, null, d4.toEpochDay(), 1)
        assertNotNull(e)
        assertEquals(104.0 / 101.0 - 1, e!!.bewegung!!, eps)
        assertEquals(2, e.tage)
        assertEquals(SeitMeldung.Lauf.MIT, e.lauf)
        assertEquals("CL=F", e.markt)
        assertEquals(d4.toEpochDay(), e.ab)
    }

    @Test
    fun computeWithoutTradingDay() {
        val kurse = listOf(k(d2, 100.0), k(d3, 101.0))
        val e = SeitMeldung.calculate("CL=F", kurse, null, d4.toEpochDay(), 1)
        assertNotNull(e)
        assertNull(e!!.bewegung)
        assertNull(e.lauf)
        assertEquals(0, e.tage)
    }

    @Test
    fun computeEmpty() {
        assertNull(SeitMeldung.calculate("CL=F", emptyList(), null, d4.toEpochDay(), 1))
    }

    @Test
    fun computeOnlyCandlesFromFilingDay() {
        val kurse = listOf(k(d4, 103.0), k(d5, 104.0))
        assertNull(SeitMeldung.calculate("CL=F", kurse, null, d4.toEpochDay(), 1))
    }

    @Test
    fun computeWithIndex() {
        val kurse = listOf(k(d2, 100.0), k(d3, 101.0), k(d4, 103.0), k(d5, 104.0))
        val index = listOf(k(d2, 100.0), k(d3, 100.0), k(d4, 102.0), k(d5, 102.0))
        val e = SeitMeldung.calculate("JETS", kurse, index, d4.toEpochDay(), 1)
        assertNotNull(e)
        assertEquals((104.0 / 101.0) / (102.0 / 100.0) - 1, e!!.bewegung!!, eps)
    }
}
