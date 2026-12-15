package app.tryfolio.ui

import androidx.compose.runtime.Composable
import app.tryfolio.data.ValuedPosition
import app.tryfolio.i18n.S
import kotlin.math.abs

// Hinweis, dass Hebelprodukte und Optionen in einer Rechnung fehlen (Umschichten, Risikobeitrag): so viel vom Depot ist es.
// Ohne Derivate steht nichts da.
@Composable
internal fun DerivateAusgelassen(positionen: List<ValuedPosition>) {
    val alle = positionen.sumOf { abs(it.value) }
    if (alle <= 0.0) return
    val anteil = positionen.filter { it.position.isDerivative }.sumOf { abs(it.value) } / alle
    if (anteil > 0.0005) ToolNote(S.szDerivate(Fmt.pct(anteil * 100, 0)))
}
