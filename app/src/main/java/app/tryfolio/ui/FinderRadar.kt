package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.RadarSpeicher
import app.tryfolio.RadarStand
import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.Radar
import app.tryfolio.i18n.S
import app.tryfolio.plattform.mouseSwipe
import app.tryfolio.loadRadar
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneOffset

// Radar view in the stock finder (5.93): the radar's hints, in the circle the stock finder's points. Three pages via
// pill: all hints, mentions, Wikipedia. Attention does not change the points, it is only shown;
// explanation and note on the circle collapsed (0.68).
@Composable
internal fun FinderRadarView(
    state: AppState, ergebnisse: List<Aktienfinder.Ergebnis>, nur: Set<String>?,
    stand: RadarStand?, onStand: (RadarStand) -> Unit, onOpen: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var laedt by remember { mutableStateOf<Float?>(null) }
    var offen by remember { mutableStateOf<String?>(null) }
    var zeigen by remember { mutableIntStateOf(20) }
    val heute = LocalDate.now(ZoneOffset.UTC).toEpochDay()
    val punkte = remember(ergebnisse) { ergebnisse.associate { it.symbol to it.gesamt } }

    fun loadFrom() {
        if (laedt != null) return
        laedt = 0f
        scope.launch {
            runCatching { state.loadRadar { laedt = it } }.getOrNull()?.let(onStand)
            laedt = null
        }
    }
    LaunchedEffect(Unit) {
        val s = stand
        if (s == null || System.currentTimeMillis() - s.am > RadarSpeicher.FRISCH_MS) loadFrom()
    }

    val f = laedt
    if (f != null) {
        LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp))
        Text(S.radLaedt, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    } else if (stand == null) {
        Spacer(Modifier.height(8.dp))
        ActionLineWide(S.radStart) { loadFrom() }
    }
    if (stand != null) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(S.radAsOf(Fmt.relative(stand.am)), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.weight(1f))
        if (laedt == null) Text(
            S.radNeu, style = MaterialTheme.typography.labelSmall, color = LocalSignal.current.link,
            modifier = Modifier.textClick(12.dp, 0.dp) { loadFrom() }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
        )
    }

    // Three pages via pill: all hints, mentions, Wikipedia. On page change collapse and start further up.
    val pager = rememberPagerState { 3 }
    TrackingTabs(3, pager, titel = { i -> when (i) { 0 -> S.afRadarAlle; 1 -> S.afRadarErwaehnungen; else -> S.afRadarWikipedia } }) { i ->
        scope.launch { pager.animateScrollToPage(i) }
    }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { zeigen = 20; offen = null } }
    HorizontalPager(state = pager, verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().mouseSwipe(pager)) { seite ->
        Column(Modifier.fillMaxWidth()) {
            val st = stand ?: return@Column
            val arten = when (seite) { 1 -> setOf(Radar.Art.ERWAEHNUNGEN); 2 -> setOf(Radar.Art.WIKIPEDIA); else -> null }
            val liste = Radar.filterItems(st.treffer, arten, nur)
            if (liste.isEmpty() && laedt == null) EmptyHint(S.radKeine)
            // Number of hints: how many are shown and how many there are
            if (liste.size > 20) Text(
                app.tryfolio.i18n.Runde8cTexte.t("radar.zaehler", minOf(zeigen, liste.size).toString(), liste.size.toString()),
                style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp),
            )
            liste.take(zeigen).forEachIndexed { i, t ->
                if (i > 0) SeparatorLine()
                RadarRow(state, t, punkte[t.symbol], st.namen[t.symbol] ?: t.symbol, heute, offen == t.symbol, { offen = if (offen == t.symbol) null else t.symbol }, onOpen)
            }
            if (liste.size > zeigen) ActionLineWide(S.afShowMore(minOf(20, liste.size - zeigen))) { zeigen += 20 }
        }
    }

    // [UI-21] The footer follows only once the radar is loaded
    if (stand != null) ExpandableExplanation(S.afRadarHinweis + "\n\n" + S.radErklaerung, Modifier.padding(top = 16.dp), titel = S.radSoRechnet)
}
