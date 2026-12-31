package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.GdpNow
import app.tryfolio.gdpNow
import app.tryfolio.i18n.GdpNowTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S

private fun gdpNowText(key: String, vararg w: String): String = GdpNowTexte.text(I18n.lang == Lang.DE, key, w.toList())

private const val GN_TAG_MS = 86_400_000L

// Source of the line for the page's appendix (the series requires attribution)
internal fun gdpNowSource(s: GdpNow.Stand): QuelleLink =
    if (s.quelle == GdpNow.Quelle.ATLANTA) QuelleLink("© Federal Reserve Bank of Atlanta, GDPNow", app.tryfolio.engine.GdpNowAtlanta.SEITE)
    else fredSourceLink(GdpNow.REIHE)

// GDPNow as a line of the early signals in the outlook: quarter and estimate, one sentence on the state, the history of the
// estimate for the current quarter as a line, below it as-of date and the last estimate of the previous quarter. The
// explanation is behind the info icon. Without a response from the source the line is missing.
@Composable
internal fun GdpNowRow(state: AppState) {
    var stand by remember { mutableStateOf<GdpNow.Stand?>(null) }
    LaunchedEffect(Unit) { runCatching { state.gdpNow() }.getOrNull()?.let { stand = it } }
    val s = stand ?: return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val farbe = when (GdpNow.levelOf(s.wert)) {
        0 -> LocalSignal.current.down
        1 -> LocalSignal.current.warn
        else -> LocalSignal.current.up
    }
    var info by rememberSheetOpen("GdpNowZeile:info#1")
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        NameAndValue(gdpNowText("name", gdpNowText("quartal", s.nummer.toString(), s.jahr.toString())), Fmt.signedPct(s.wert, 1))
        Text(gdpNowText("satz." + GdpNow.levelOf(s.wert)), style = MaterialTheme.typography.bodySmall, color = farbe)
        val punkte = remember(s) { s.verlauf.map { (tag, w) -> tag * GN_TAG_MS + GN_TAG_MS / 2 to w } }
        // Baseline at zero as soon as the estimate was negative in the quarter, otherwise at the lowest value
        val tief = remember(punkte) { punkte.minOfOrNull { it.second } ?: 0.0 }
        if (punkte.size >= 2) FreeHistoryChart(punkte, schwelle = if (tief < 0) 0.0 else tief, wertText = { Fmt.signedPct(it, 1) }, schwelleGrund = MaterialTheme.colorScheme.background)
        Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { info = true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val vor = s.vorquartal?.let {
                val q = java.time.LocalDate.ofEpochDay(s.quartal).minusMonths(3)
                gdpNowText("vorquartal", gdpNowText("quartal", ((q.monthValue - 1) / 3 + 1).toString(), q.year.toString()), Fmt.signedPct(it, 1))
            }
            DotSeparatedText(
                listOfNotNull(gdpNowText("stand", Fmt.date(s.stand * GN_TAG_MS + GN_TAG_MS / 2)), vor).joinToString("  "),
                style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.weight(1f),
            )
        }
    }
    if (info) MarketInfoSheet(gdpNowText("info.titel"), gdpNowText("info")) { info = false }
}
