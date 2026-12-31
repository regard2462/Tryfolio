package app.tryfolio.bild

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import app.tryfolio.engine.TagesAchse
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.PriceChart
import app.tryfolio.ui.PriceChartMargin
import app.tryfolio.ui.TAGES_MINDEST_ANTEIL
import app.tryfolio.ui.dayAxis
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.sin

/*
 * Intraday chart 1T of an exchange with a lunch break (made-up prices at two-minute intervals, sessions 9:00 to 11:30 and 12:30 to 15:30
 * Tokyo local time). ohnePause shows the axis with the break as free space (line interrupted), withHalt the compressed axis with a
 * continuous line.
 */
class HandelspauseBildTest : BildTestBasis() {
    private val zone = ZoneId.of("Asia/Tokyo")
    private val tag = LocalDate.of(2026, 11, 4)
    private fun timeOf(h: Int, m: Int): Long = tag.atTime(LocalTime.of(h, m)).atZone(zone).toInstant().toEpochMilli()

    private fun seriesOf(): List<Candle> {
        val l = ArrayList<Candle>()
        var i = 0
        for ((von, bis) in listOf(timeOf(9, 0) to timeOf(11, 30), timeOf(12, 30) to timeOf(15, 30))) {
            var t = von
            while (t <= bis) {
                val p = 1500.0 + 0.2 * i + 14 * sin(i / 14.0) + 5 * sin(i / 3.3)
                l.add(Candle(t, p, p, p, p)); t += 2 * 60_000L; i++
            }
        }
        return l
    }

    @Composable
    private fun ChartScene(achse: TagesAchse?, kerzen: List<Candle>) {
        androidx.compose.foundation.layout.Column {
            PriceChart(
                candles = kerzen, modifier = Modifier.fillMaxWidth().height(210.dp), baseline = kerzen.first().close, domain = achse,
                preisText = { Fmt.num(it, 2) }, padOben = 8.dp, mindestAnteil = TAGES_MINDEST_ANTEIL,
            )
            PriceChartMargin(kerzen, domain = achse)
        }
    }

    @Test
    fun withoutHalt() {
        val k = seriesOf()
        val a = dayAxis(Range.D1, timeOf(9, 0), timeOf(15, 30), k, timeOf(18, 0), null)
        capture("chart_1t_pause_ohne", Varianten.ohneSchrift) { ChartScene(a, k) }
    }

    @Test
    fun withHalt() {
        val k = seriesOf()
        val a = dayAxis(Range.D1, timeOf(9, 0), timeOf(15, 30), k, timeOf(18, 0), "9064.T")
        capture("chart_1t_pause_mit", Varianten.ohneSchrift) { ChartScene(a, k) }
    }
}
