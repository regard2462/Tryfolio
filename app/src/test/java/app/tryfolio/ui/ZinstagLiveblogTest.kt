package app.tryfolio.ui

import app.tryfolio.engine.TradeCalendar
import app.tryfolio.market.NasdaqKalender
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// The live blog in the calendar appears only on the day of a Fed or ECB rate decision, and only if that day is today
class ZinstagLiveblogTest {
    private val tag = LocalDate.of(2026, 12, 17)

    private fun macroOf(art: TradeCalendar.MakroArt) =
        TradeCalendar.Makro(tag, art, NasdaqKalender.Wirtschaftstermin(tag.toEpochDay(), 810, "Euro Zone", "ECB Interest Rate Decision", null, null, null))

    @Test
    fun onlyOnRateDecisionDay() {
        assertTrue(isRateDecisionToday(listOf(macroOf(TradeCalendar.MakroArt.EZB)), tag, tag))
        assertTrue(isRateDecisionToday(listOf(macroOf(TradeCalendar.MakroArt.CPI), macroOf(TradeCalendar.MakroArt.FED)), tag, tag))
        // another day, only inflation data, no event
        assertFalse(isRateDecisionToday(listOf(macroOf(TradeCalendar.MakroArt.EZB)), tag, tag.minusDays(1)))
        assertFalse(isRateDecisionToday(listOf(macroOf(TradeCalendar.MakroArt.CPI)), tag, tag))
        assertFalse(isRateDecisionToday(emptyList(), tag, tag))
    }
}
