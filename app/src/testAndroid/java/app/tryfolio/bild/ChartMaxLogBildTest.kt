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
 * Kurschart mit Zeitraum Max: lange Reihe (40 Jahre, Wochenkurse, Anstieg auf das Hundertfache) mit logarithmischer Achse
 * samt Fadenkreuz, dieselbe Reihe linear zum Vergleich und eine kurze Reihe (6 Jahre), die linear bleibt. Feste Werte, kein Netz.
 */
class ChartMaxLogBildTest : BildTestBasis() {

    private val woche = 7L * 86_400_000L
    private val start = 0L

    private fun reihe(jahre: Int): List<Candle> {
        val n = jahre * 52
        return (0..n).map { i ->
            val y = i / 52.0
            val p = 0.8 * exp(0.115 * y) * (1.0 + 0.12 * sin(i / 17.0) + 0.05 * sin(i / 4.3))
            Candle(start + i * woche, p, p, p, p)
        }
    }

    @Composable
    private fun Chart(kerzen: List<Candle>, log: Boolean, fadenkreuz: Boolean) {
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
    fun maxVierzigJahreLogarithmisch() {
        val k = reihe(40)
        check(PreisSkala.logAktiv(Range.MAX, k))
        aufnehmen("chart_max_log", Varianten.ohneSchrift) { Chart(k, log = true, fadenkreuz = true) }
    }

    @Test
    fun maxVierzigJahreLinearZumVergleich() {
        val k = reihe(40)
        aufnehmen("chart_max_log_linear", Varianten.ohneSchrift) { Chart(k, log = false, fadenkreuz = false) }
    }

    @Test
    fun maxSechsJahreBleibtLinear() {
        val k = reihe(6)
        check(!PreisSkala.logAktiv(Range.MAX, k))
        aufnehmen("chart_max_kurz", Varianten.ohneSchrift) { Chart(k, log = PreisSkala.logAktiv(Range.MAX, k), fadenkreuz = false) }
    }
}
