package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Haeuserliste
import app.tryfolio.i18n.S
import app.tryfolio.market.Daten
import app.tryfolio.plattform.horizontalMouseScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

// [0.77] Ranking of analyst firms by hit rate (file analysten/haeuser.json): as a tool and as an
// expandable section in a stock's analyst sheet. The measure is factual: share of ratings after which the stock
// moved in the direction of the rating against its index, and the mean lead.

// File read, once per program run.
internal object HaeuserBestand {
    private var gelesen = false
    private var liste: Haeuserliste.Liste? = null

    @Synchronized
    fun fetchOrGet(): Haeuserliste.Liste? {
        if (!gelesen) {
            liste = runCatching { Haeuserliste.readFrom(Daten.text("analysten/haeuser.json")) }.getOrNull()
            gelesen = true
        }
        return liste
    }

    @Synchronized
    fun brokerListReadiness(): Pair<Boolean, Haeuserliste.Liste?> = gelesen to liste
}

// Read the list in the background; first element: reading finished.
@Composable
internal fun rememberBrokerList(): Pair<Boolean, Haeuserliste.Liste?> {
    val stand by produceState(HaeuserBestand.brokerListReadiness()) {
        value = withContext(Dispatchers.Default) { HaeuserBestand.fetchOrGet() }.let { true to it }
    }
    return stand
}

// Line of a firm: rank and name, hit rate, bar (stroke at 50 %), number of ratings and lead.
@Composable
internal fun BrokerRankRow(rang: Int, h: Haeuserliste.Haus, sortierung: Haeuserliste.Sortierung = Haeuserliste.Sortierung.TREFFER) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // Sorted by "Gesichert" (Secured): the secured value is the main number, the hit rate is small next to the ratings
    val gesichert = sortierung == Haeuserliste.Sortierung.GESICHERT
    val haupt = if (gesichert) Haeuserliste.confidenceAdjustedRate(h) else h.quote
    Column(Modifier.fillMaxWidth().alpha(if (rang == 0) 0.55f else 1f).padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (rang == 0) "–" else rang.toString(), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.width(28.dp))
            Text(h.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(Fmt.pct(haupt * 100, 0), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            // Above the chance mark of 50 % subtly green, below it subtly red
            val signal = LocalSignal.current
            Box(Modifier.fillMaxWidth(haupt.toFloat().coerceIn(0f, 1f)).fillMaxHeight().barFor((if (haupt >= 0.5) signal.up else signal.down).copy(alpha = 0.8f)))
            Box(Modifier.align(Alignment.Center).width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.background))
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val urteile = S.hrRatings(Fmt.num(h.urteile.toDouble(), 0)) + (if (rang == 0) " (" + app.tryfolio.i18n.Runde6Texte.t("haus.duenn", Haeuserliste.MIN_BELASTBAR.toString()) + ")" else "")
            Text(if (gesichert) S.hrRatingsHits(urteile, Fmt.pct(h.quote * 100, 0)) else urteile, style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
            Text(S.hrVorsprung, style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(6.dp))
            ChangeValue(h.vorsprung, Fmt.pct(abs(h.vorsprung), 1), style = MaterialTheme.typography.bodySmall)
        }
    }
}

// Line with as-of date and period of the data.
@Composable
private fun SyncStateRow(l: Haeuserliste.Liste) {
    val von = Haeuserliste.timeOf(l.von)?.let { Fmt.date(it) }
    val bis = Haeuserliste.timeOf(l.bis)?.let { Fmt.date(it) }
    val stand = Haeuserliste.timeOf(l.stand)?.let { Fmt.date(it) }
    DotSeparatedText(
        S.hrAsOf(stand.orEmpty(), von.orEmpty(), bis.orEmpty(), l.aktien, l.urteile),
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
}

// Lines of the ranking, collapsed from the limit.
@Composable
private fun BrokerRows(l: Haeuserliste.Liste, zuerst: Int, schluessel: String, sortierung: Haeuserliste.Sortierung = Haeuserliste.Sortierung.TREFFER) {
    var alle by rememberSaveable(schluessel) { mutableStateOf(false) }
    val geordnet = remember(l, sortierung) {
        Haeuserliste.reliableFirst(if (sortierung == Haeuserliste.Sortierung.TREFFER) l.haeuser else Haeuserliste.sortiert(l.haeuser, sortierung))
    }
    val sichtbar = if (alle) geordnet else geordnet.take(zuerst)
    sichtbar.forEachIndexed { i, h ->
        if (i > 0) SeparatorLine()
        // Without enough ratings no rank: the line is grey at the end
        BrokerRankRow(if (h.urteile >= Haeuserliste.MIN_BELASTBAR) i + 1 else 0, h, sortierung)
    }
    if (l.haeuser.size > zuerst) {
        Text(
            if (alle) S.less else S.bbAll(l.haeuser.size), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link,
            modifier = Modifier.textClick(20.dp) { alle = !alle }.padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}

// Tool: all firms from the minimum number of ratings.
@Composable
internal fun BrokerRankingTool(state: AppState) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val (fertig, liste) = rememberBrokerList()
    val l = liste
    if (l == null) {
        ToolNote(if (fertig) S.hrKeine else S.anLaedt)
        return
    }
    MarketInfoHeader(S.hrTrefferTitel, S.hrInfo(l.minUrteile))
    val sortierung = Haeuserliste.Sortierung.von(settings.haeuserSortierung)
    SyncStateRow(l)
    // Number of firms on the left, on the right the sort selector as in the watchlist: a tap opens the menu
    var sortMenue by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(S.hrCount(l.haeuser.size), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
        Spacer(Modifier.weight(1f))
        Box {
            Row(
                Modifier
                    .textClick(4.dp, role = androidx.compose.ui.semantics.Role.Button) { sortMenue = true }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(S.hrSorting(sortierung.name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                Spacer(Modifier.width(6.dp))
                ChevronDown(width = 10.dp)
            }
            androidx.compose.material3.DropdownMenu(
                expanded = sortMenue, onDismissRequest = { sortMenue = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Haeuserliste.Sortierung.entries.forEach { s ->
                    DropdownMenuItem(
                        text = { Text(S.hrSorting(s.name)) },
                        trailingIcon = if (s == sortierung) { { CheckMark(size = 15.dp) } } else null,
                        onClick = { sortMenue = false; scope.launch { state.settings.update { it.copy(haeuserSortierung = s.name) } } },
                    )
                }
            }
        }
    }
    BrokerRows(l, 10, "hr-tool", sortierung)
}

// Section in the analyst sheet: collapsed one line with number of firms and range of the hit rate.
@Composable
internal fun BrokerRankingSection(l: Haeuserliste.Liste) {
    var offen by rememberSaveable { mutableStateOf(false) }
    val unter = S.hrSubtitle(l.haeuser.size, Fmt.pct(l.haeuser.minOf { it.quote } * 100, 0), Fmt.pct(l.haeuser.maxOf { it.quote } * 100, 0))
    ExpandHeader(S.hrTitel, unter, offen) { offen = !offen }
    if (!offen) return
    SyncStateRow(l)
    BrokerRows(l, 5, "hr-blatt")
}
