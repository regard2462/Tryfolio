package app.tryfolio.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.engine.Markttechnik
import app.tryfolio.i18n.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Trend from highs and lows (0.78): core line below the advanced chart and stop suggestion in the
// position size.

// State of the trend on the left, the break marker on the right; computed on the shown candles like the lines in the chart.
@Composable
internal fun TrendRow(kerzen: List<Candle>) {
    if (kerzen.size < 2) return
    val la = remember(kerzen) { Markttechnik.situationOf(kerzen.map { it.high }, kerzen.map { it.low }, kerzen.map { it.close }) }
    val marke = la.marke
    if (marke == null) {
        Text(
            S.mtStateText(la.zustand.name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        )
    } else KeyValueRow(S.mtStateText(la.zustand.name), S.mtMark(la.zustand.name, Fmt.priceEuro(marke)))
}

// Last correction low of a running uptrend as a stop price; a tap takes the distance into the calculation.
// Without an uptrend nothing appears. kurs: current price in euros.
@Composable
internal fun TrendStop(state: AppState, symbol: String, kurs: Double, onWahl: (Double) -> Unit) {
    val stopp by produceState<Markttechnik.Stopp?>(null, symbol) {
        val l = state.dailyCloses(symbol).filter { it.close.isFinite() && it.close > 0 }.sortedBy { it.t }
        value = withContext(Dispatchers.Default) {
            // If high and low are missing, the closing price counts
            Markttechnik.suggestedStop(
                l.map { if (it.high > 0 && it.high.isFinite()) maxOf(it.high, it.close) else it.close },
                l.map { if (it.low > 0 && it.low.isFinite()) minOf(it.low, it.close) else it.close },
                l.map { it.close },
            )
        }
    }
    val s = stopp ?: return
    if (!(s.abstandPct > 0 && s.abstandPct < 100)) return
    KeyValueRow(
        S.mtStopp, Fmt.priceEuro(kurs * (1 - s.abstandPct / 100)), hint = S.mtStopNote(Fmt.pct(s.abstandPct, 1)),
        onClick = { onWahl(s.abstandPct) },
    )
}
