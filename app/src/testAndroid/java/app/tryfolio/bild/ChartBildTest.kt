package app.tryfolio.bild

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.PriceChart
import app.tryfolio.ui.TAGES_MINDEST_ANTEIL
import app.tryfolio.ui.dayAxis
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.sin

/*
 * Intraday chart 1T (PriceChart with the time axis dayAxis) with a stored synthetic day series: prices at five-minute intervals
 * from 14:30 to 17:55 UTC, gap until 18:50 (missing prices), continuing until 20:30, plus two stragglers at 20:58 and 21:03 after the
 * close of trading (21:00). Fixed times, no randomness, no network.
 * Two images per variant: trading window still running (axis up to the end of the window) and day completed (axis ends at the last
 * contiguous section, the stragglers sit at the right edge).
 */
class ChartBildTest : BildTestBasis() {

    private val tag = LocalDate.of(2026, 3, 4)
    private fun zeit(h: Int, m: Int): Long = tag.atTime(h, m).toInstant(ZoneOffset.UTC).toEpochMilli()

    private val fensterStart = zeit(14, 30)
    private val fensterEnde = zeit(21, 0)

    private fun reihe(): List<Candle> {
        val l = ArrayList<Candle>()
        fun abschnitt(von: Long, bis: Long, i0: Int) {
            var t = von
            var i = i0
            while (t <= bis) {
                // Fixed curve: slow rise with two waves
                val p = 150.0 + 0.012 * i + 1.8 * sin(i / 9.0) + 0.7 * sin(i / 3.1)
                l.add(Candle(t, p, p + 0.2, p - 0.2, p))
                t += 5 * 60_000L
                i++
            }
        }
        abschnitt(zeit(14, 30), zeit(17, 55), 0)
        abschnitt(zeit(18, 50), zeit(20, 30), 40)
        // Stragglers after the close: prices close to the last regular price
        val letzter = l.last().close
        l.add(Candle(zeit(20, 58), letzter + 0.15, letzter + 0.15, letzter + 0.15, letzter + 0.15))
        l.add(Candle(zeit(21, 3), letzter + 0.3, letzter + 0.3, letzter + 0.3, letzter + 0.3))
        return l
    }

    @Composable
    private fun Chart(kerzen: List<Candle>, jetzt: Long, vortag: Double = kerzen.first().close) {
        val achse = dayAxis(Range.D1, fensterStart, fensterEnde, kerzen, jetzt)
        PriceChart(
            candles = kerzen,
            modifier = Modifier.fillMaxWidth().height(210.dp).padding(horizontal = 0.dp),
            baseline = vortag,
            domain = achse,
            preisText = { Fmt.num(it, 2) },
            padOben = 8.dp,
            mindestAnteil = TAGES_MINDEST_ANTEIL,
        )
    }

    @Test
    fun tagesChartLaeuft() {
        // Now 19:40: the day is running, only prices up to 19:40 are there
        val jetzt = zeit(19, 40)
        val kerzen = reihe().filter { it.t <= jetzt }
        aufnehmen("chart_1t_laeuft", Varianten.ohneSchrift) { Chart(kerzen, jetzt) }
    }

    @Test
    fun tagesChartAbgeschlossen() {
        val kerzen = reihe()
        aufnehmen("chart_1t_abgeschlossen", Varianten.ohneSchrift) { Chart(kerzen, zeit(23, 0)) }
    }

    @Test
    fun tagesChartRuhigerTag() {
        // Quiet day: fluctuation below 0.2 % around the previous close 150.00, the y axis shows at least plus minus 1 %
        val jetzt = zeit(20, 0)
        val kerzen = reihe().filter { it.t <= jetzt }.mapIndexed { i, c ->
            val p = 150.0 + 0.12 * sin(i / 9.0) + 0.05 * sin(i / 3.1)
            Candle(c.t, p, p + 0.02, p - 0.02, p)
        }
        aufnehmen("chart_1t_ruhig", Varianten.ohneSchrift) { Chart(kerzen, jetzt, vortag = 150.0) }
    }
}
