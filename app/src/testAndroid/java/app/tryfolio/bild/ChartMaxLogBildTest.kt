package app.tryfolio.bild

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import app.tryfolio.engine.PreisSkala
import app.tryfolio.ui.ChartCrosshair
import app.tryfolio.ui.Fmt
import app.tryfolio.ui.LocalSignal
import app.tryfolio.ui.PriceChart
import org.junit.Test
import kotlin.math.exp
import kotlin.math.sin

/*
 * Price chart with period Max: long series (40 years, weekly prices, rise to a hundredfold) with a logarithmic axis
 * including crosshair, the same series linear for comparison and a short series (6 years) that stays linear. Fixed values, no network.
 */
class ChartMaxLogBildTest : BildTestBasis() {

    private val woche = 7L * 86_400_000L
    private val start = 0L

    private fun seriesOf(jahre: Int): List<Candle> {
        val n = jahre * 52
        return (0..n).map { i ->
            val y = i / 52.0
            val p = 0.8 * exp(0.115 * y) * (1.0 + 0.12 * sin(i / 17.0) + 0.05 * sin(i / 4.3))
            Candle(start + i * woche, p, p, p, p)
        }
    }

    @Composable
    private fun ChartScene(kerzen: List<Candle>, log: Boolean, fadenkreuz: Boolean) {
        val signal = LocalSignal.current
        Box(Modifier.fillMaxWidth().height(210.dp)) {
            PriceChart(
                candles = kerzen,
                modifier = Modifier.fillMaxWidth().height(210.dp),
                preisText = { Fmt.num(it, 2) },
                padOben = 8.dp,
                logSkala = log,
                onLogTipp = {},
            )
            if (fadenkreuz) ChartCrosshair(
                candles = kerzen,
                selected = kerzen[kerzen.size / 2],
                color = signal.line,
                modifier = Modifier.fillMaxWidth().height(210.dp),
                padOben = 8.dp,
                logSkala = log,
            )
        }
    }

    @Test
    fun maxFortyYearsLogarithmic() {
        val k = seriesOf(40)
        check(PreisSkala.isLogScaleActive(Range.MAX, k))
        capture("chart_max_log", Varianten.ohneSchrift) { ChartScene(k, log = true, fadenkreuz = true) }
    }

    @Test
    fun maxFortyYearsLinearForComparison() {
        val k = seriesOf(40)
        capture("chart_max_log_linear", Varianten.ohneSchrift) { ChartScene(k, log = false, fadenkreuz = false) }
    }

    @Test
    fun maxSixYearsStaysLinear() {
        val k = seriesOf(6)
        check(!PreisSkala.isLogScaleActive(Range.MAX, k))
        capture("chart_max_kurz", Varianten.ohneSchrift) { ChartScene(k, log = PreisSkala.isLogScaleActive(Range.MAX, k), fadenkreuz = false) }
    }
}
