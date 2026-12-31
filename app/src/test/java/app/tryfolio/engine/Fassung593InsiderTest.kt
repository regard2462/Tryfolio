package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class Fassung593InsiderTest {
    @Test fun fromDayOneYear() {
        assertEquals("2024-03-01", InsiderBetraege.fromDay(LocalDate.of(2025, 3, 1)))
    }

    @Test fun fromDayNinetyDays() {
        assertEquals("2024-12-01", InsiderBetraege.fromDay(LocalDate.of(2025, 3, 1), 90))
    }

    @Test fun fromDayAcrossLeapYear() {
        assertEquals("2023-03-02", InsiderBetraege.fromDay(LocalDate.of(2024, 3, 1)))
    }

    @Test fun sumOnlyInTargetCurrency() {
        assertEquals(12.5, InsiderBetraege.totalOf(listOf(10.0 to "EUR", 5.0 to "USD", 2.5 to "EUR"), "EUR"), 1e-9)
    }

    @Test fun emptySum() {
        assertEquals(0.0, InsiderBetraege.totalOf(emptyList(), "EUR"), 1e-9)
    }

    @Test fun sumWithoutMatchingCurrency() {
        assertEquals(0.0, InsiderBetraege.totalOf(listOf(5.0 to "USD"), "EUR"), 1e-9)
    }
}
