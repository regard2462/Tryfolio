package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Test

// Periods in the review: offered according to history, start and end.
class Fassung077RueckblickZeitraeumeTest {
    private val tag = Zeitraum.TAG

    @Test fun shortHistoryOffersOnlyShortPeriodsAndMax() {
        // about ten months, like a security that has only been traded since January
        assertEquals(listOf(30, 91, 182, 0), RueckblickZeitraum.offerOf(290))
    }

    @Test fun longHistoryOffersEverything() {
        assertEquals(listOf(30, 91, 182, 365, 1096, 1826, 0), RueckblickZeitraum.offerOf(3650))
    }

    @Test fun maxIsAlwaysThere() {
        assertEquals(listOf(0), RueckblickZeitraum.offerOf(10))
        assertEquals(listOf(0), RueckblickZeitraum.offerOf(0))
    }

    @Test fun startFixedAndMax() {
        val jetzt = 1_000L * tag
        assertEquals(jetzt - 91 * tag, RueckblickZeitraum.startOf(0L, jetzt, 91, null))
        assertEquals(10 * tag, RueckblickZeitraum.startOf(10 * tag, jetzt, 0, null))
        assertEquals(10 * tag, RueckblickZeitraum.startOf(10 * tag, jetzt, 3650, null))
    }

    @Test fun fixedStartIsAtStartOfDay() {
        // 05:31 UTC: a price from midnight UTC (Tokyo) of the same calendar day still counts
        val jetzt = 1_000L * tag + 5 * 3_600_000L + 31 * 60_000L
        assertEquals((1_000L - 91) * tag, RueckblickZeitraum.startOf(0L, jetzt, 91, null))
    }

    @Test fun customStartNeverBeforeFirstPrice() {
        val jetzt = 1_000L * tag
        assertEquals(500 * tag, RueckblickZeitraum.startOf(100 * tag, jetzt, 91, 500))
        assertEquals(100 * tag, RueckblickZeitraum.startOf(100 * tag, jetzt, 91, 50))
    }

    @Test fun customEndIsDayCloseAtMostNow() {
        val jetzt = 1_000L * tag + 5 * 3_600_000L
        assertEquals(600 * tag + tag - 1, RueckblickZeitraum.endOf(jetzt, 600))
        assertEquals(jetzt, RueckblickZeitraum.endOf(jetzt, 1_000))
        assertEquals(jetzt, RueckblickZeitraum.endOf(jetzt, null))
    }
}
