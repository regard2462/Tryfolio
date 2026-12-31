package app.tryfolio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.EntdeckenGruppen
import app.tryfolio.engine.HeatmapSortierung
import app.tryfolio.i18n.MarktDaten0812Texte as T
import app.tryfolio.market.Catalog
import app.tryfolio.plattform.horizontalMouseScroll
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

// Addition from the round of 08.12.2026: sorting within a sector of the heatmap,
// discovery groups in the empty search.

// Sorting of the securities of a tapped sector in the heatmap: market capitalisation, winners, losers, contribution (the first three).
// Compact, so the heatmap area above keeps its space; the explanation of the contribution is behind a tap.
@Composable
internal fun SectorSorting(werte: List<HeatmapSortierung.Wert>, onOpen: (String) -> Unit) {
    if (werte.isEmpty()) return
    var art by rememberSaveable { mutableStateOf(HeatmapSortierung.Art.BOERSENWERT) }
    val liste = remember(werte, art) { HeatmapSortierung.sortHeatmapValues(werte, art, 3) }
    val summe = remember(werte) { werte.sumOf { it.gewicht } }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HeatmapSortierung.Art.entries.forEach { a ->
                Chip(T.t("hm." + a.name.lowercase()), art == a) { art = a }
            }
        }
        if (liste.isEmpty()) Text(T.t("hm.leer"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        liste.forEach { w ->
            val beitrag = art == HeatmapSortierung.Art.BEITRAG
            val wert = if (beitrag) HeatmapSortierung.contributionOf(w, summe) else w.aenderung
            val farbe = wert?.let { if (it > 0) LocalSignal.current.up else if (it < 0) LocalSignal.current.down else null }
            val text = wert?.let { if (beitrag) Fmt.signedPoints(it, 2) else Fmt.signedPct(it, 1) } ?: "–"
            if (beitrag) ExplainableValue(abbreviatedName(w.symbol, w.name), text, farbe, T.t("hm.info"))
            else KeyValueRow(abbreviatedName(w.symbol, w.name), text, valueColor = farbe, onClick = { onOpen(w.symbol) })
        }
    }
}

// Discovery groups in the empty search: a tap on a group expands its securities with price
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiscoverBlock(state: AppState, onOpen: (String) -> Unit) {
    var offen by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth()) {
        SectionHeader(T.t("ent.titel"))
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EntdeckenGruppen.GRUPPEN.forEach { g -> Chip(T.t("ent." + g.schluessel), offen == g.schluessel) { offen = if (offen == g.schluessel) null else g.schluessel } }
        }
        val gruppe = EntdeckenGruppen.GRUPPEN.firstOrNull { it.schluessel == offen }
        if (gruppe != null) {
            val snapshot = rememberSnapshot(state, gruppe.symbole)
            val katalog = remember { Catalog.get() }
            gruppe.symbole.forEachIndexed { i, s ->
                val q = snapshot[s]
                val name = katalog.aktien.firstOrNull { it.s == s }?.n ?: s
                AssetRow(
                    state = state, trenner = i > 0, symbol = s, name = name,
                    change = q?.changePct, changeText = q?.let { Fmt.pct(kotlin.math.abs(it.changePct)) }, onClick = { onOpen(s) },
                )
            }
        }
    }
}
