package app.tryfolio.engine

import app.tryfolio.ui.Fmt
import app.tryfolio.ui.VerlaufZeitraum
import app.tryfolio.ui.punkteVorzeichen
import app.tryfolio.ui.tageAktuell
import app.tryfolio.ui.ytdTage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

// Version 5.93: portfolio history. Year to date in days and the gap to the benchmark in percentage points.
class Fassung593DepotverlaufTest {

    @Test fun jahrBisHeuteInTagen() {
        assertEquals(1, ytdTage(LocalDate.of(2025, 1, 1)))
        assertEquals(60, ytdTage(LocalDate.of(2025, 3, 1)))
    }

    @Test fun tageJeZeitraum() {
        assertEquals(60, VerlaufZeitraum.YTD.tageAktuell(LocalDate.of(2025, 3, 1)))
        assertEquals(91, VerlaufZeitraum.M3.tageAktuell())
        assertEquals(0, VerlaufZeitraum.MAX.tageAktuell())
    }

    @Test fun abstandMitVorzeichen() {
        // Fmt.num follows the UI language, hence the comparison with the same source
        assertEquals("+" + Fmt.num(1.8, 1), punkteVorzeichen(1.84))
        assertEquals("−" + Fmt.num(0.3, 1), punkteVorzeichen(-0.3))
        assertEquals(Fmt.num(0.0, 1), punkteVorzeichen(0.01))
    }
}
