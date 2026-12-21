package app.tryfolio.engine

import app.tryfolio.engine.TradeCalendar.MakroArt
import app.tryfolio.market.NasdaqKalender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

// Fixed dates of the trading calendar: Fed, ECB, CPI (2026 and 2027) and exchange days (closed, shortened).
class KalenderTermineTest {

    private fun d(j: Int, m: Int, t: Int) = LocalDate.of(j, m, t)
    private fun monthOf(ym: YearMonth, art: MakroArt) = KalenderTermine.MAKRO.filter { YearMonth.from(it.datum) == ym && it.art == art }.map { it.datum }

    @Test
    fun fedDatesMatchTheFomcCalendar() {
        assertEquals(8, KalenderTermine.FED.count { it.year == 2026 })
        assertEquals(8, KalenderTermine.FED.count { it.year == 2027 })
        assertEquals(listOf(d(2026, 12, 9)), monthOf(YearMonth.of(2026, 12), MakroArt.FED))
        assertEquals(listOf(d(2026, 10, 28)), monthOf(YearMonth.of(2026, 10), MakroArt.FED))
        assertEquals(listOf(d(2027, 6, 9)), monthOf(YearMonth.of(2027, 6), MakroArt.FED))
        assertTrue(monthOf(YearMonth.of(2026, 11), MakroArt.FED).isEmpty())
    }

    @Test
    fun ecbAndCpiDates() {
        assertEquals(listOf(d(2026, 12, 17)), monthOf(YearMonth.of(2026, 12), MakroArt.EZB))
        assertEquals(listOf(d(2027, 2, 4)), monthOf(YearMonth.of(2027, 2), MakroArt.EZB))
        assertEquals(8, KalenderTermine.EZB.count { it.year == 2027 })
        assertEquals(12, KalenderTermine.CPI.count { it.year == 2026 })
        assertEquals(12, KalenderTermine.CPI.count { it.year == 2027 })
        assertEquals(listOf(d(2026, 11, 10)), monthOf(YearMonth.of(2026, 11), MakroArt.CPI))
        assertEquals(listOf(d(2026, 12, 10)), monthOf(YearMonth.of(2026, 12), MakroArt.CPI))
    }

    @Test
    fun monthFilterAndWeekdays() {
        val nov = KalenderTermine.MAKRO.filter { YearMonth.from(it.datum) == YearMonth.of(2026, 11) }
        assertEquals(listOf(d(2026, 11, 5), d(2026, 11, 10)), nov.map { it.datum })
        val dez = KalenderTermine.MAKRO.filter { YearMonth.from(it.datum) == YearMonth.of(2026, 12) }
        // Fed 9th, CPI and SNB 10th, ECB and BoE 17th, BoJ 18th (BoE, BoJ, SNB since 0.90)
        assertEquals(listOf(d(2026, 12, 9), d(2026, 12, 10), d(2026, 12, 10), d(2026, 12, 17), d(2026, 12, 17), d(2026, 12, 18)), dez.map { it.datum })
        KalenderTermine.MAKRO.forEach {
            assertFalse(it.datum.toString(), it.datum.dayOfWeek == DayOfWeek.SATURDAY || it.datum.dayOfWeek == DayOfWeek.SUNDAY)
            assertEquals(it.art, TradeCalendar.macroKind(it.termin))
        }
    }

    @Test
    fun networkEntriesWinOverFixedOnes() {
        val netz = TradeCalendar.Makro(d(2026, 11, 10), MakroArt.CPI, NasdaqKalender.Wirtschaftstermin(d(2026, 11, 10).toEpochDay(), 510, "United States", "CPI (YoY)", "3.0%", "3.1%", "3.0%"))
        val alle = KalenderTermine.withFixedEvents(listOf(netz))
        assertEquals(1, alle.count { it.datum == d(2026, 11, 10) && it.art == MakroArt.CPI })
        assertEquals("CPI (YoY)", alle.first { it.datum == d(2026, 11, 10) && it.art == MakroArt.CPI }.termin.name)
        assertEquals(KalenderTermine.MAKRO.size, KalenderTermine.withFixedEvents(emptyList()).size)
    }

    @Test
    fun thanksgiving2026ClosesTheUsOnly() {
        assertEquals(listOf("US"), KalenderTermine.closedExchanges(d(2026, 11, 26), emptySet()))
        assertEquals(listOf("US"), KalenderTermine.closedExchanges(d(2026, 11, 26), setOf("US", "DE")))
        assertTrue(KalenderTermine.isNotable(d(2026, 11, 26), emptySet()))
        assertEquals(listOf("US"), KalenderTermine.shortForm(d(2026, 11, 27), emptySet()))
        assertTrue(KalenderTermine.closedExchanges(d(2026, 11, 27), emptySet()).isEmpty())
        assertEquals("Thanksgiving", KalenderTermine.jumpTrigger("US", d(2026, 11, 26), true))
    }

    @Test
    fun december2026ForXetraAndNyse() {
        // 24.12.: Xetra closed, NYSE until 13:00; 25.12. both closed; 30.12. Xetra shortened; 31.12. Xetra closed, NYSE normal
        assertEquals(listOf("DE"), KalenderTermine.closedExchanges(d(2026, 12, 24), emptySet()))
        assertEquals(listOf("US"), KalenderTermine.shortForm(d(2026, 12, 24), emptySet()))
        assertEquals(listOf("US", "DE"), KalenderTermine.closedExchanges(d(2026, 12, 25), emptySet()))
        assertTrue(KalenderTermine.closedExchanges(d(2026, 12, 26), emptySet()).isEmpty())
        assertEquals(listOf("DE"), KalenderTermine.shortForm(d(2026, 12, 30), emptySet()))
        assertEquals(listOf("DE"), KalenderTermine.closedExchanges(d(2026, 12, 31), emptySet()))
        assertTrue(KalenderTermine.shortForm(d(2026, 12, 31), emptySet()).isEmpty())
    }

    @Test
    fun holidays2026And2027() {
        assertEquals(listOf("US"), KalenderTermine.closedExchanges(d(2026, 7, 3), emptySet()))
        assertEquals(listOf("US", "DE"), KalenderTermine.closedExchanges(d(2027, 3, 26), emptySet()))
        assertEquals(listOf("DE"), KalenderTermine.closedExchanges(d(2027, 3, 29), emptySet()))
        assertEquals(listOf("US"), KalenderTermine.closedExchanges(d(2027, 6, 18), emptySet()))
        assertEquals(listOf("US"), KalenderTermine.closedExchanges(d(2027, 7, 5), emptySet()))
        assertEquals(listOf("US"), KalenderTermine.closedExchanges(d(2027, 11, 25), emptySet()))
        assertEquals(listOf("US"), KalenderTermine.shortForm(d(2027, 11, 26), emptySet()))
        assertEquals(listOf("US", "DE"), KalenderTermine.closedExchanges(d(2027, 12, 24), emptySet()))
        assertEquals(listOf("DE"), KalenderTermine.closedExchanges(d(2027, 12, 31), emptySet()))
        assertTrue(KalenderTermine.closedExchanges(d(2027, 5, 1), emptySet()).isEmpty())
        assertTrue(KalenderTermine.closedExchanges(d(2026, 12, 26), emptySet()).isEmpty())
    }

    @Test
    fun heldCountriesAreAdded() {
        assertEquals(listOf("US", "DE", "GB"), KalenderTermine.relevantExchanges(setOf("GB", "XX")))
        assertEquals(listOf("GB"), KalenderTermine.closedExchanges(d(2026, 8, 31), setOf("GB")))
        assertTrue(KalenderTermine.closedExchanges(d(2026, 8, 31), emptySet()).isEmpty())
    }

    @Test
    fun calendarSpanReachesTheFixedDates() {
        val zone = ZoneId.of("Europe/Berlin")
        val s = TradeCalendar.spreadOf(emptyList(), emptyList(), YearMonth.of(2026, 11), zone)
        assertEquals(YearMonth.of(2026, 11), s.start)
        assertEquals(YearMonth.of(2027, 11), s.endInclusive)
        assertEquals(YearMonth.of(2027, 12), TradeCalendar.spreadOf(emptyList(), emptyList(), YearMonth.of(2027, 5), zone).endInclusive)
        assertEquals(YearMonth.of(2028, 3), TradeCalendar.spreadOf(emptyList(), emptyList(), YearMonth.of(2028, 3), zone).endInclusive)
    }
}
