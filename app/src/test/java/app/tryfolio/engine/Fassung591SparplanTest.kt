package app.tryfolio.engine

import app.tryfolio.data.PlanInterval
import app.tryfolio.data.SavingsPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class Fassung591SparplanTest {
    private val zone = ZoneId.systemDefault()
    private fun at(date: String, hour: Int = 12): Long = LocalDate.parse(date).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Test fun selectableDaysPerInterval() {
        assertEquals(listOf(2, 9, 16, 23), SparplanVorgabe.daysOf(PlanInterval.MONTHLY))
        assertEquals(listOf(2, 16), SparplanVorgabe.daysOf(PlanInterval.QUARTERLY))
        assertTrue(SparplanVorgabe.daysOf(PlanInterval.WEEKLY).isEmpty())
        assertTrue(SparplanVorgabe.daysOf(PlanInterval.BIWEEKLY).isEmpty())
    }

    @Test fun defaultIsSelectable() {
        PlanInterval.entries.filter { SparplanVorgabe.daysOf(it).isNotEmpty() }.forEach {
            assertTrue(SparplanVorgabe.TAG in SparplanVorgabe.daysOf(it))
        }
        assertEquals(-1, SparplanVorgabe.UHRZEIT)
    }

    @Test fun dayAfterIntervalChange() {
        // The 9th is not selectable for quarterly, the 16th is
        assertEquals(2, SparplanVorgabe.validDayFor(PlanInterval.QUARTERLY, 9))
        assertEquals(16, SparplanVorgabe.validDayFor(PlanInterval.QUARTERLY, 16))
        assertEquals(23, SparplanVorgabe.validDayFor(PlanInterval.MONTHLY, 23))
        assertEquals(2, SparplanVorgabe.validDayFor(PlanInterval.WEEKLY, 16))
    }

    @Test fun defaultPlanRunsOnTheSecond() {
        val plan = SavingsPlan("p", "SAP.DE", "SAP", 50.0, SparplanVorgabe.TAG, createdAt = at("2026-02-10"), uhrzeit = SparplanVorgabe.UHRZEIT)
        val naechste = Trading.nextExecution(plan, at("2026-02-20"))
        assertEquals(LocalDate.parse("2026-03-02"), java.time.Instant.ofEpochMilli(naechste).atZone(zone).toLocalDate())
    }
}
