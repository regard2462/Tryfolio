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
import app.tryfolio.engine.SektorUebersicht
import app.tryfolio.i18n.MarktDaten0812Texte as T
import app.tryfolio.market.Catalog
import app.tryfolio.plattform.horizontalScrollMaus
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

// Zusatz aus der Runde vom 08.12.2026: Sektoren der SPDR-ETFs unter Maerkte, Sortierung im Sektor der Heatmap,
// Entdeckungsgruppen in der leeren Suche.

// Heute und 7 Tage der elf Sektoren, nach heute geordnet; ein Tipp oeffnet den ETF. Ohne Kurse fehlt der Block.
@Composable
internal fun SektorLeisteBlock(state: AppState, onOpen: (String) -> Unit) {
    var heute by remember { mutableStateOf(emptyMap<String, Double>()) }
    var woche by remember { mutableStateOf(emptyMap<String, Double>()) }
    LaunchedEffect(Unit) {
        while (true) {
            val symbole = SektorUebersicht.SEKTOREN.map { it.symbol }
            val q = runCatching { state.market.snapshot(symbole, 150_000L) }.getOrDefault(emptyMap())
            if (q.isNotEmpty()) heute = q.mapValues { it.value.changePct }
            if (woche.isEmpty()) {
                val w = runCatching {
                    coroutineScope { symbole.map { s -> async { SektorUebersicht.wochenAenderung(state.dailyCloses(s))?.let { s to it } } }.awaitAll().filterNotNull().toMap() }
                }.getOrDefault(emptyMap())
                if (w.isNotEmpty()) woche = w
            }
            delay(if (heute.isEmpty()) 6_000L else 120_000L)
        }
    }
    val zeilen = SektorUebersicht.SEKTOREN.filter { it.symbol in heute }.sortedByDescending { heute[it.symbol] }
    // Ein leerer Eintrag der Liste braucht eine Mindesthoehe: ohne sie schiebt die Liste ihn aus dem Bild, bevor die Kurse da sind, und er laedt nie
    if (zeilen.isEmpty()) { Spacer(Modifier.height(1.dp)); return }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.Bottom) {
            Text(T.t("sek.titel"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(T.t("sek.heute"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.width(SEKTOR_SPALTE), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            Text(T.t("sek.woche"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.width(SEKTOR_SPALTE), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
        zeilen.forEachIndexed { i, s ->
            MitTrenner(i > 0) {
                Row(Modifier.fillMaxWidth().zeilenKlick { onOpen(s.symbol) }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(T.t("sek." + s.schluessel), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
                    SektorWert(heute[s.symbol])
                    SektorWert(woche[s.symbol])
                }
            }
        }
        Text(T.t("sek.quelle"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    }
}

private val SEKTOR_SPALTE = 92.dp

@Composable
private fun SektorWert(v: Double?) {
    Box(Modifier.width(SEKTOR_SPALTE), contentAlignment = Alignment.CenterEnd) {
        if (v == null) Text("–", style = MaterialTheme.typography.bodyMedium)
        else MetricValue(v, Fmt.signedPct(v, 1), style = MaterialTheme.typography.bodyMedium)
    }
}

// Sortierung der Werte eines angetippten Sektors in der Heatmap: Boersenwert, Gewinner, Verlierer, Beitrag (die ersten drei).
// Kompakt, damit die Flaeche der Heatmap darueber ihren Platz behaelt; die Erklaerung des Beitrags steht hinter einem Tipp.
@Composable
internal fun SektorSortierung(werte: List<HeatmapSortierung.Wert>, onOpen: (String) -> Unit) {
    if (werte.isEmpty()) return
    var art by rememberSaveable { mutableStateOf(HeatmapSortierung.Art.BOERSENWERT) }
    val liste = remember(werte, art) { HeatmapSortierung.sortieren(werte, art, 3) }
    val summe = remember(werte) { werte.sumOf { it.gewicht } }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HeatmapSortierung.Art.entries.forEach { a ->
                Chip(T.t("hm." + a.name.lowercase()), art == a) { art = a }
            }
        }
        if (liste.isEmpty()) Text(T.t("hm.leer"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        liste.forEach { w ->
            val beitrag = art == HeatmapSortierung.Art.BEITRAG
            val wert = if (beitrag) HeatmapSortierung.beitrag(w, summe) else w.aenderung
            val farbe = wert?.let { if (it > 0) LocalSignal.current.up else if (it < 0) LocalSignal.current.down else null }
            val text = wert?.let { if (beitrag) Fmt.signedPunkte(it, 2) else Fmt.signedPct(it, 1) } ?: "–"
            if (beitrag) ErklaerWert(kurzName(w.symbol, w.name), text, farbe, T.t("hm.info"))
            else KeyValueRow(kurzName(w.symbol, w.name), text, valueColor = farbe, onClick = { onOpen(w.symbol) })
        }
    }
}

// Entdeckungsgruppen in der leeren Suche: ein Tipp auf eine Gruppe klappt ihre Werte mit Kurs auf
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EntdeckenBlock(state: AppState, onOpen: (String) -> Unit) {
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
