package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.WerKauft0912
import app.tryfolio.i18n.WerKauft0912Texte
import app.tryfolio.market.Handelnde
import app.tryfolio.market.Politik
import app.tryfolio.ui.umbruch.Text

// "Who is buying right now", part 2 (09.12.2026): below the rows on insiders and 13D filers the app's well-known investors (13F, new
// and additional purchases in the last quarter) and the politicians with purchases in the last 90 days. The data comes from "Wer handelt den
// Wert" (HandelndeLader), the calculation is in engine/WerKauft0912.kt. Without hits the space stays empty.
private const val NAMEN = 3

@Composable
internal fun WhoBuysExtraRows(state: AppState, symbol: String) {
    if (symbol.isBlank()) return
    val z by produceState<WerKauft0912.Zusatz?>(null, symbol) {
        value = runCatching { WerKauft0912.summarize(HandelndeLader.loadFrom(state, symbol).eintraege, System.currentTimeMillis()) }.getOrNull()
    }
    val s = z ?: return
    if (s.leer) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        if (s.fonds.isNotEmpty()) {
            Text(
                WerKauft0912Texte.t("fonds.titel", Politik.dayOf(s.stichtag).takeIf { it > 0 }?.let { Fmt.date(it) } ?: s.stichtag),
                style = MaterialTheme.typography.labelLarge, color = grau,
            )
            s.fonds.take(NAMEN).forEach { f ->
                Text(f.name, style = MaterialTheme.typography.bodyMedium)
                DotSeparatedRow(listOf(WerKauft0912Texte.t(if (f.neu) "fonds.neu" else "fonds.mehr")), style = MaterialTheme.typography.bodySmall, color = grau)
            }
            moreRow(s.fonds.size, grau)
        }
        if (s.politiker.isNotEmpty()) {
            Text(WerKauft0912Texte.t("pol.titel"), style = MaterialTheme.typography.labelLarge, color = grau, modifier = Modifier.padding(top = if (s.fonds.isEmpty()) 0.dp else 8.dp))
            s.politiker.take(NAMEN).forEach { p ->
                Text(p.name, style = MaterialTheme.typography.bodyMedium)
                DotSeparatedRow(listOf(groupFor(p.gruppe), Fmt.compactDollar(p.summe)), style = MaterialTheme.typography.bodySmall, color = grau)
            }
            moreRow(s.politiker.size, grau)
        }
    }
}

@Composable
private fun moreRow(gesamt: Int, farbe: androidx.compose.ui.graphics.Color) {
    if (gesamt > NAMEN) Text(WerKauft0912Texte.t("mehr", (gesamt - NAMEN).toString()), style = MaterialTheme.typography.bodySmall, color = farbe)
}

private fun groupFor(g: Handelnde.Gruppe): String = WerKauft0912Texte.t(
    when (g) { Handelnde.Gruppe.HAUS -> "pol.haus"; Handelnde.Gruppe.SENAT -> "pol.senat"; else -> "pol.regierung" },
)
