package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import app.tryfolio.AppState
import app.tryfolio.engine.AtrAbstand
import app.tryfolio.i18n.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ATR over 20 days in percent of the price from the cached daily candles; 0 as long as nothing is there.
@Composable
internal fun rememberAtrProzent(state: AppState, symbol: String): Double {
    val atr by produceState(0.0, symbol) {
        val kerzen = state.dailyCloses(symbol)
        value = withContext(Dispatchers.Default) { AtrAbstand.prozent(kerzen) } ?: 0.0
    }
    return atr
}

// Stop price at a distance of two ATR; a tap takes over the distance into the position size calculation.
// Without ATR nothing appears. kurs: current price in euros.
@Composable
internal fun AtrStopp(state: AppState, symbol: String, kurs: Double, onWahl: (Double) -> Unit) {
    val faktor = AtrAbstand.FAKTOREN.first()
    val abstand = AtrAbstand.abstand(rememberAtrProzent(state, symbol), faktor) ?: return
    KeyValueRow(
        S.st("atr.stopp", listOf(faktor.toString())), Fmt.priceEuro(kurs * (1 - abstand / 100)),
        hint = S.st("atr.hinweis", listOf(Fmt.pct(abstand, 1))),
        onClick = { onWahl(abstand) },
    )
}
