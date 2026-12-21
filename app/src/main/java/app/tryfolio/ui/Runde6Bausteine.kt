package app.tryfolio.ui

import androidx.compose.runtime.Composable
import app.tryfolio.data.ValuedPosition
import app.tryfolio.i18n.S
import kotlin.math.abs

// Note that leveraged products and options are missing from a calculation (rebalancing, risk contribution): this much of the portfolio it is.
// Without derivatives nothing is shown.
@Composable
internal fun DerivativesOmitted(positionen: List<ValuedPosition>) {
    val alle = positionen.sumOf { abs(it.value) }
    if (alle <= 0.0) return
    val anteil = positionen.filter { it.position.isDerivative }.sumOf { abs(it.value) } / alle
    if (anteil > 0.0005) ToolNote(S.szDerivatives(Fmt.pct(anteil * 100, 0)))
}
