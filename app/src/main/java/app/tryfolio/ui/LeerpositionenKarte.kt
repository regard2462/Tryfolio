package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.ListenKern
import app.tryfolio.i18n.S
import app.tryfolio.market.Leerpositionen
import app.tryfolio.market.Politik

// Open short positions of a stock (since 5.8, Paris; since 5.9 also Stockholm and London): sum, change versus
// four weeks ago, history over one year and, where the list names them, the holders. Appears only if a list carries the
// stock.
@Composable
internal fun ShortPositionsCard(state: AppState, isin: String, kopf: Boolean = true) {
    val daten by state.leerpositionen.collectAsStateWithLifecycle()
    LaunchedEffect(isin) {
        for (land in Leerpositionen.LAENDER) {
            val d = runCatching { state.loadShortPositions(land, netz = false) }.getOrNull() ?: continue
            // Only for stocks that the list carries or could carry, fetch the list anew
            if (isin in d.titel || Leerpositionen.countryForIsin(isin) == land) runCatching { state.loadShortPositions(land) }
        }
    }
    val d = Leerpositionen.LAENDER.firstNotNullOfOrNull { land -> daten[land]?.takeIf { isin in it.titel } } ?: return
    val t = d.titel[isin] ?: return
    val signal = LocalSignal.current
    fun dayOf(iso: String) = Politik.dayOf(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso
    fun pct(v: Double) = Fmt.pct(v, 2)
    // Norway: the supervisor for short sales is not the exchange whose filings aufsicht("NO") names
    (if (d.land == "NO") NennQuellen.FINANSTILSYNET_SSR else NennQuellen.regulatorLink(d.land))?.let { ReportSources(it) }
    Column {
        if (kopf) SectionHeader(S.lpTitel)
        if (t.gesamt != null) {
            Text(if (t.gesamt > 0) S.lpTotal(pct(t.gesamt)) else S.lpKeine, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        } else if (t.positionen.isEmpty()) {
            Text(S.lpKeine, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        } else {
            Text(S.lpSum(pct(t.summe), t.positionen.size), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        val vor = t.verlauf.getOrNull(t.verlauf.size - 5)?.s
        if (vor != null) {
            val diff = t.summe - vor
            Text(
                S.lpChange((if (diff >= 0.005) "+" else if (diff <= -0.005) "−" else "±") + Fmt.num(kotlin.math.abs(diff), 2)),
                style = MaterialTheme.typography.bodySmall,
                color = when { diff > 0.005 -> signal.down; diff < -0.005 -> signal.up; else -> MaterialTheme.colorScheme.onSurfaceVariant },
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
        val punkte = remember(t) { t.verlauf.mapNotNull { p -> Politik.dayOf(p.t).takeIf { it > 0 }?.let { it to p.s } } }
        Column(Modifier.padding(horizontal = 20.dp)) {
            SinceLevelRow(punkte)
            FreeHistoryChart(punkte, 0.0)
        }
        if (t.positionen.isNotEmpty()) {
            val pl = t.positionen
            KeySection(
                S.lpLeerverkaeufer,
                KernZeile(listOf(KernTeil(S.corePositions(t.positionen.size))), KernTeil(pct(t.summe), umgekehrt = true)),
                merker = null, schluessel = "leerpositionen/$isin", gross = false, lohnt = ListenKern.isWorthNetting(pl.size),
            ) {
            pl.forEachIndexed { i, p ->
                if (i > 0) SeparatorLine()
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        NameText(p.h, style = MaterialTheme.typography.titleSmall)
                        Text(S.lpSince(dayOf(p.d)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(pct(p.r), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                }
            }
            }
        }
        Text(S.lpNote(d.land, dayOf(d.stand)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        NoteInfo(S.lpHint(d.land))
    }
}
