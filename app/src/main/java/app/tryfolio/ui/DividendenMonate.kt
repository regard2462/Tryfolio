package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

// Expected distributions per month (dividend calendar): one row per month with month name, bar and amount.
// The amount is always next to it, on one line and at full size, so that months can be read off and compared.
// The amount column is as wide as the longest amount so that all bars start and end at the same place.
// Months without a payment show "–" instead of a bar.
@Composable
// gewaehlt and onWahl: a tap on a month with a payment selects it (the list below then shows only its payments),
// a second tap removes the selection
internal fun DividendMonths(
    summen: List<Double>, monate: List<String>, farbe: Color, modifier: Modifier = Modifier,
    gewaehlt: Int? = null, onWahl: ((Int?) -> Unit)? = null,
) {
    if (summen.isEmpty()) return
    val hoechste = summen.max().takeIf { it > 0 } ?: return
    val messer = rememberTextMeasurer()
    val stil = MaterialTheme.typography.bodyMedium
    val texte = summen.map { if (it >= 0.005) Fmt.parseEuroAmount(it) else "–" }
    val monatBreite = with(LocalDensity.current) { monate.maxOf { messer.measure(it, MaterialTheme.typography.bodySmall, softWrap = false, maxLines = 1).size.width }.toDp() }
    val betragBreite = with(LocalDensity.current) { texte.maxOf { messer.measure(it, stil, softWrap = false, maxLines = 1).size.width }.toDp() }
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(modifier.padding(vertical = 6.dp)) {
        summen.forEachIndexed { i, summe ->
            val tippbar = onWahl != null && summe >= 0.005
            val gedaempft = gewaehlt != null && gewaehlt != i
            Row(
                Modifier.fillMaxWidth().then(if (tippbar) Modifier.clickable { onWahl?.invoke(if (gewaehlt == i) null else i) } else Modifier)
                    .alpha(if (gedaempft) 0.45f else 1f).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(monate[i], style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, modifier = Modifier.width(monatBreite))
                Box(Modifier.weight(1f).height(10.dp).barFor(bahn)) {
                    if (summe >= 0.005) Box(Modifier.widthIn(min = 10.dp).fillMaxWidth((summe / hoechste).toFloat().coerceIn(0f, 1f)).height(10.dp).barFor(farbe))
                }
                Text(
                    texte[i], style = stil, textAlign = TextAlign.End, maxLines = 1, softWrap = false,
                    color = if (summe >= 0.005) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(betragBreite),
                )
            }
        }
    }
}
