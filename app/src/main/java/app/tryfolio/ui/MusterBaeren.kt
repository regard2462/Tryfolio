package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Baerenmaerkte
import app.tryfolio.i18n.S

// Bear markets of the S&P 500 (row in the „Muster der Vergangenheit“ (patterns of the past) section, ui/MusterVergangenheit.kt): core line with
// today's distance to the high and the mean of all declines from 20 %. Expanded, each row is a decline with start,
// depth (as bar and number), months to the low and to recovery; at the top today's distance on the same scale.
@Composable
internal fun BaerZeile(state: AppState, b: Baerenmaerkte.Bild, auf: Boolean, onClick: () -> Unit) {
    // Today's distance to the high from the market phase (percent, at most 0); without a price the value is left out
    var vomHoch by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(Unit) { vomHoch = runCatching { state.marktphase() }.getOrNull()?.firstOrNull { it.schluessel == "sp500" }?.vomHoch }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    MusterZeile(
        S.vmBaerName, vomHoch?.let { Fmt.signedPct(it, 1) }.orEmpty(),
        S.vmBaerSatz(b.liste.size, b.vonJahr, Fmt.num(b.mittelTiefe, 0), Baerenmaerkte.monate(b.mittelBisTief)), auf, onClick,
    ) {
        val max = remember(b) { b.liste.maxOf { it.tiefe } }
        BaerTabelle(S.vmBaerBeginn, null, max, S.vmBaerTiefe, S.vmBaerTief, S.vmBaerErholt, kopf = true)
        vomHoch?.let { BaerTabelle(S.vmBaerJetzt, -it, max, Fmt.signedPct(it, 1), "", "", jetzt = true) }
        for (x in b.liste.asReversed()) {
            val d = java.time.LocalDate.ofEpochDay(x.hoch.toLong())
            BaerTabelle(
                "%02d/%d".format(d.monthValue, d.year), x.tiefe, max, Fmt.signedPct(-x.tiefe, 1),
                Baerenmaerkte.monate(x.bisTief).toString(), x.bisErholt?.let { Baerenmaerkte.monate(it).toString() } ?: S.vmBaerOffen,
            )
        }
        Text(S.vmBaerEinheit, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 4.dp))
    }
}

// One table row: start, bar of the depth on the common scale, depth, months to the low, months to recovery.
// The number columns have fixed widths so nothing wraps; the bar takes the rest.
@Composable
private fun BaerTabelle(
    beginn: String, tiefe: Double?, max: Double, tiefeText: String, bisTief: String, bisErholt: String, kopf: Boolean = false, jetzt: Boolean = false,
) {
    val stil = if (kopf) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall
    val farbe = if (kopf) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    val balken = if (jetzt) MaterialTheme.colorScheme.primary else LocalSignal.current.down.copy(alpha = 0.7f)
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(beginn, Modifier.width(60.dp), style = stil, color = farbe, maxLines = 1, softWrap = false)
        Box(Modifier.weight(1f).height(8.dp)) {
            if (tiefe != null && max > 0) Box(
                Modifier.fillMaxWidth((tiefe / max).toFloat().coerceIn(0.01f, 1f)).height(8.dp).clip(RoundedCornerShape(2.dp)).background(balken),
            )
        }
        Text(tiefeText, Modifier.width(68.dp), style = stil, color = farbe, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
        Text(bisTief, Modifier.width(44.dp), style = stil, color = farbe, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
        Text(bisErholt, Modifier.width(64.dp), style = stil, color = farbe, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
    }
}
