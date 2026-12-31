package app.tryfolio.engine

import app.tryfolio.ui.Fmt
import app.tryfolio.ui.VerlaufZeitraum
import app.tryfolio.ui.signedPointsGap
import app.tryfolio.ui.currentPeriodDays
import app.tryfolio.ui.ytdDays
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

// Version 5.93: portfolio history. Year to date in days and the gap to the benchmark in percentage points.
class Fassung593DepotverlaufTest {

    @Test fun yearToDateInDays() {
        assertEquals(1, ytdDays(LocalDate.of(2025, 1, 1)))
        assertEquals(60, ytdDays(LocalDate.of(2025, 3, 1)))
    }

    @Test fun daysPerPeriod() {
        assertEquals(60, VerlaufZeitraum.YTD.currentPeriodDays(LocalDate.of(2025, 3, 1)))
        assertEquals(91, VerlaufZeitraum.M3.currentPeriodDays())
        assertEquals(0, VerlaufZeitraum.MAX.currentPeriodDays())
    }

    @Test fun signedGap() {
        // Fmt.num follows the UI language, hence the comparison with the same source
        assertEquals("+" + Fmt.num(1.8, 1), signedPointsGap(1.84))
        assertEquals("−" + Fmt.num(0.3, 1), signedPointsGap(-0.3))
        assertEquals(Fmt.num(0.0, 1), signedPointsGap(0.01))
    }
}
