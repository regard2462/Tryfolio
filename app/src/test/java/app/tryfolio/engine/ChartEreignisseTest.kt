package app.tryfolio.engine

import app.tryfolio.engine.ChartEreignisse.Art
import app.tryfolio.engine.ChartEreignisse.Ereignis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

// Event markers in the chart: bundling, jump detection and mapping plus or minus one trading day (weekend).
class ChartEreignisseTest {

    // 120 trading days from Monday, 5 January 2026, without weekends
    private val tage: LongArray = generateSequence(LocalDate.of(2026, 1, 5)) { it.plusDays(1) }
        .filter { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }.take(120).map { it.toEpochDay() }.toList().toLongArray()

    private fun dayOf(s: String) = LocalDate.parse(s).toEpochDay()
    private fun index(s: String) = tage.indexOf(dayOf(s))
    private fun e(s: String, art: Art, titel: String = art.name, bekannt: String = s) = Ereignis(dayOf(s), art, titel, bekannt = dayOf(bekannt))

    // calm series: daily changes alternate between +0.4 % and -0.4 %
    private fun calmCandleSeries(n: Int = tage.size): DoubleArray {
        val a = DoubleArray(n)
        var k = 100.0
        for (i in 0 until n) { if (i > 0) k *= if (i % 2 == 0) 1.004 else 0.996; a[i] = k }
        return a
    }

    @Test fun tradingIndexPutsWeekendOnMonday() {
        assertEquals(index("2026-02-09"), ChartEreignisse.tradingIndex(dayOf("2026-02-07"), tage))
        assertEquals(index("2026-02-09"), ChartEreignisse.tradingIndex(dayOf("2026-02-08"), tage))
        assertEquals(index("2026-02-06"), ChartEreignisse.tradingIndex(dayOf("2026-02-06"), tage))
    }

    @Test fun tradingIndexOutsidePeriod() {
        assertEquals(-1, ChartEreignisse.tradingIndex(dayOf("2026-01-02"), tage))
        assertEquals(-1, ChartEreignisse.tradingIndex(tage.last() + 1, tage))
        assertEquals(-1, ChartEreignisse.tradingIndex(dayOf("2026-02-09"), LongArray(0)))
    }

    @Test fun sameDaysStandTogether() {
        val m = ChartEreignisse.groupByIndex(listOf(e("2026-02-09", Art.ZAHLEN), e("2026-02-08", Art.WARNZEICHEN), e("2026-02-10", Art.DIVIDENDE)), tage)
        assertEquals(listOf(index("2026-02-09"), index("2026-02-10")), m.keys.toList())
        assertEquals(2, m.getValue(index("2026-02-09")).size)
    }

    @Test fun bundlingMergesNearbyDays() {
        val roh = listOf(
            e("2026-02-09", Art.ZAHLEN), e("2026-02-10", Art.INSIDER_KAUF), e("2026-02-11", Art.WARNZEICHEN),
            e("2026-04-01", Art.ANALYST_HOCH), e("2026-05-04", Art.DIVIDENDE),
        )
        val proIndex = ChartEreignisse.groupByIndex(roh, tage)
        // 4 pixels per trading day: three consecutive days (8 pixels) stay below 14 pixels and become one marker
        val gruppen = ChartEreignisse.bundle(proIndex, { it * 4f }, 14f)
        assertEquals(3, gruppen.size)
        assertEquals(3, gruppen[0].ereignisse.size)
        assertTrue(gruppen[0].mehrere)
        assertEquals(Art.ZAHLEN, gruppen[0].art)
        assertEquals(1, gruppen[1].ereignisse.size)
        assertTrue(gruppen[0].x < gruppen[1].x && gruppen[1].x < gruppen[2].x)
    }

    @Test fun bundlingKeepsDistantDaysSeparate() {
        val roh = listOf(e("2026-02-09", Art.ZAHLEN), e("2026-02-12", Art.INSIDER_KAUF), e("2026-02-17", Art.ANALYST_HOCH))
        val gruppen = ChartEreignisse.bundle(ChartEreignisse.groupByIndex(roh, tage), { it * 20f }, 14f)
        assertEquals(3, gruppen.size)
        assertTrue(gruppen.none { it.mehrere })
    }

    @Test fun bundlingWithoutEvents() {
        assertTrue(ChartEreignisse.bundle(emptyMap(), { it * 4f }, 14f).isEmpty())
    }

    @Test fun jumpIsDetected() {
        val k = calmCandleSeries()
        val i = index("2026-03-25")
        for (j in i until k.size) k[j] *= 1.08
        val s = ChartEreignisse.detectJumps(tage, k)
        assertEquals(listOf(i), s.map { it.index })
        assertTrue(s[0].aenderung > 0.07)
        assertTrue(s[0].vielfaches > ChartEreignisse.SPRUNG_FAKTOR)
    }

    @Test fun calmSeriesHasNoJump() {
        assertTrue(ChartEreignisse.detectJumps(tage, calmCandleSeries()).isEmpty())
    }

    @Test fun moveWithinUsualFluctuationIsNoJump() {
        // restless series with volatility around 2 %: a move of just under 4 % lies below 2.5 volatilities
        val k = DoubleArray(tage.size)
        var x = 100.0
        for (i in k.indices) { if (i > 0) x *= if (i % 2 == 0) 1.02 else 0.98; k[i] = x }
        val i = index("2026-03-25")
        for (j in i until k.size) k[j] *= 1.06
        // Daily change on the jump day about 3.9 %, the threshold is 2.5 times 2 % = 5 %
        assertTrue(ChartEreignisse.detectJumps(tage, k).none { it.index == i })
    }

    @Test fun tooLittlePriorHistoryReportsNothing() {
        val kurz = tage.copyOf(15)
        val k = calmCandleSeries(15)
        k[14] = k[13] * 1.2
        assertTrue(ChartEreignisse.detectJumps(kurz, k).isEmpty())
        // a jump right after the first days does not yet have 20 days of lead
        val k2 = calmCandleSeries()
        for (j in 10 until k2.size) k2[j] *= 1.2
        assertTrue(ChartEreignisse.detectJumps(tage, k2).none { it.index == 10 })
    }

    @Test fun weeklyAndMinuteCandlesHaveNoJump() {
        val woche = LongArray(80) { tage[0] + it * 7L }
        val k = calmCandleSeries(80); k[60] *= 1.3
        assertTrue(ChartEreignisse.detectJumps(woche, k).isEmpty())
        val minuten = LongArray(120) { tage[0] + it / 30 }
        assertTrue(ChartEreignisse.detectJumps(minuten, DoubleArray(120) { i -> 100.0 + (i % 2) + (if (i == 100) 20.0 else 0.0) }).isEmpty())
    }

    @Test fun assignmentOnSameDay() {
        val i = index("2026-03-25")
        val s = ChartEreignisse.Sprung(i, 0.08, 6.0)
        val z = e("2026-03-25", Art.ZAHLEN)
        assertEquals(listOf(z), ChartEreignisse.jumpTrigger(s, tage, listOf(z)))
    }

    @Test fun assignmentOverWeekendBeforeMonday() {
        // Jump on Monday, 9 February: a filing on the Friday before (after market close) and on Sunday count, Thursday does not
        val s = ChartEreignisse.Sprung(index("2026-02-09"), -0.1, 7.0)
        val freitag = e("2026-02-06", Art.WARNZEICHEN, "freitag")
        val sonntag = e("2026-02-08", Art.ZAHLEN, "sonntag")
        val donnerstag = e("2026-02-05", Art.ANALYST_RUNTER, "donnerstag")
        val r = ChartEreignisse.jumpTrigger(s, tage, listOf(donnerstag, freitag, sonntag))
        assertEquals(listOf("sonntag", "freitag"), r.map { it.titel })
    }

    @Test fun assignmentOnNextTradingDayAfterFriday() {
        // Jump on Friday: an event on Saturday stands on Monday, the next trading day, and fits
        val s = ChartEreignisse.Sprung(index("2026-02-06"), 0.09, 5.0)
        assertEquals(1, ChartEreignisse.jumpTrigger(s, tage, listOf(e("2026-02-07", Art.ZAHLEN))).size)
        // Jump on Thursday: an event on Friday is the following day and fits
        val s2 = ChartEreignisse.Sprung(index("2026-02-05"), 0.09, 5.0)
        assertEquals(1, ChartEreignisse.jumpTrigger(s2, tage, listOf(e("2026-02-06", Art.ZAHLEN))).size)
        // Jump on Thursday, event on Saturday (trading day Monday): two trading days later, too far
        assertTrue(ChartEreignisse.jumpTrigger(s2, tage, listOf(e("2026-02-07", Art.ZAHLEN))).isEmpty())
    }

    @Test fun filingDateCountsForAssignment() {
        // Transaction on Friday, reported on Tuesday: the move on Tuesday fits, the one on Friday does not
        val ins = e("2026-02-06", Art.INSIDER_KAUF, "kauf", bekannt = "2026-02-10")
        assertEquals(1, ChartEreignisse.jumpTrigger(ChartEreignisse.Sprung(index("2026-02-10"), 0.05, 4.0), tage, listOf(ins)).size)
        assertTrue(ChartEreignisse.jumpTrigger(ChartEreignisse.Sprung(index("2026-02-06"), 0.05, 4.0), tage, listOf(ins)).isEmpty())
    }

    @Test fun dividendAndSplitAreNoTrigger() {
        val s = ChartEreignisse.Sprung(index("2026-03-25"), -0.06, 4.0)
        assertTrue(ChartEreignisse.jumpTrigger(s, tage, listOf(e("2026-03-25", Art.DIVIDENDE), e("2026-03-25", Art.SPLIT))).isEmpty())
    }

    @Test fun orderSameDayBeforePreviousBeforeNextDay() {
        val s = ChartEreignisse.Sprung(index("2026-03-25"), 0.08, 6.0)
        val folge = e("2026-03-26", Art.ZAHLEN, "folge")
        val vor = e("2026-03-24", Art.ZAHLEN, "vor")
        val gleich = e("2026-03-25", Art.ANALYST_HOCH, "gleich")
        assertEquals(listOf("gleich", "vor", "folge"), ChartEreignisse.jumpTrigger(s, tage, listOf(folge, vor, gleich)).map { it.titel })
    }

    @Test fun noTriggerWithoutMatchingEvent() {
        val k = calmCandleSeries()
        val i = index("2026-03-25")
        for (j in i until k.size) k[j] *= 1.08
        assertTrue(ChartEreignisse.jumpTriggers(tage, k, listOf(e("2026-01-20", Art.ZAHLEN))).isEmpty())
        assertTrue(ChartEreignisse.jumpTriggers(tage, k, emptyList()).isEmpty())
        val m = ChartEreignisse.jumpTriggers(tage, k, listOf(e("2026-03-24", Art.ZAHLEN, "zahlen"), e("2026-01-20", Art.ZAHLEN)))
        assertEquals(listOf(i), m.keys.toList())
        assertEquals("zahlen", m.getValue(i).second.single().titel)
    }

    @Test fun nearestGroupOnlyWithinReach() {
        val proIndex = mapOf(0 to listOf(e("2026-01-05", Art.ZAHLEN)), 10 to listOf(e("2026-01-19", Art.DIVIDENDE)), 11 to listOf(e("2026-01-20", Art.SPLIT)))
        val gruppen = ChartEreignisse.bundle(proIndex, { it * 20f }, 30f)
        assertEquals(2, gruppen.size)
        assertEquals(listOf(0), ChartEreignisse.nearestGroup(gruppen, 6f, 20f)?.indizes)
        assertEquals(listOf(10, 11), ChartEreignisse.nearestGroup(gruppen, 200f, 20f)?.indizes)
        assertEquals(listOf(10, 11), ChartEreignisse.nearestGroup(gruppen, 230f, 20f)?.indizes)
        // too far from every marker: the tap applies to the chart
        assertEquals(null, ChartEreignisse.nearestGroup(gruppen, 100f, 20f))
        assertEquals(null, ChartEreignisse.nearestGroup(emptyList(), 100f, 20f))
    }
}
