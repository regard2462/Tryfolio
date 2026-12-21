package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Konvergenz
import app.tryfolio.i18n.S
import app.tryfolio.market.Gesamt13f
import app.tryfolio.market.Politik
import app.tryfolio.market.SecInsider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Convergence (0.77): stocks where at least two of three groups are buying (insiders, Congress, funds). The calculation
// is in engine/Konvergenz.kt; here the app's data is gathered and displayed.
internal object KonvergenzDaten {

    class Ergebnis(val zeilen: List<Konvergenz.Zeile>, val fenster: Konvergenz.Fenster, val fonds: Gesamt13f.Datei?)

    // Insider data as on the insider pages (with fetch if a contact address is there), Congress trades without prices
    // (six hours in memory), 13F overall picture from the bundle.
    suspend fun loadFrom(state: AppState): Ergebnis? = withContext(Dispatchers.Default) {
        val sec = state.loadSecInsiders()
        if (sec.geschaefte.isEmpty()) return@withContext null
        val f = convergenceWindowFor(sec)
        val handel = runCatching { state.tradesOfCongress() }.getOrDefault(emptyList())
        val g13 = Gesamt13f.aktuell
        val zeilen = Konvergenz.listOfItems(
            Konvergenz.insiderBuyers(sec.geschaefte, f.ab, f.bis), Konvergenz.congressBuyers(handel, f.abMs, f.bisMs), Konvergenz.fundBuyers(g13),
        )
        Ergebnis(zeilen, f, g13)
    }

    fun convergenceWindowFor(sec: SecInsider.Datei): Konvergenz.Fenster = Konvergenz.windowOf(java.time.LocalDate.parse(dataEndDay(sec)))

    // Number of representatives with a purchase in the window for a ticker
    suspend fun congressCountFor(state: AppState, symbol: String, f: Konvergenz.Fenster): Int = withContext(Dispatchers.Default) {
        val k = Konvergenz.tickerOf(symbol)
        Konvergenz.congressBuyers(runCatching { state.tradesOfCongress() }.getOrDefault(emptyList()).filter { Konvergenz.tickerOf(it.symbol) == k }, f.abMs, f.bisMs)[k] ?: 0
    }
}

@Composable
fun ConvergenceScreen(state: AppState, onBack: () -> Unit, oeffnen: (String) -> Unit) {
    isCatalogReady()
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    var fertig by remember { mutableStateOf(false) }
    val daten by produceState<KonvergenzDaten.Ergebnis?>(null) {
        value = runCatching { KonvergenzDaten.loadFrom(state) }.getOrNull()
        fertig = true
    }
    val drei = remember(daten) { daten?.zeilen?.filter { it.gruppen == 3 }.orEmpty() }
    val zwei = remember(daten) { daten?.zeilen?.filter { it.gruppen == 2 }.orEmpty() }
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item(key = "kopf") { WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.convergenceCard(), Modifier.fillMaxWidth()) { ScreenHeader(S.konTitel, null, onBack) } }
        val d = daten
        if (d == null) {
            item(key = "laedt") { if (!fertig) CopyLoading() else EmptyHint(S.kvLeer) }
        } else {
            item(key = "erkl", contentType = "text") {
                Text(
                    S.kvExplanation(Fmt.date(Politik.dayOf(d.fenster.bis)), d.fonds?.let { shortQuarterLabel(it.stichtag) } ?: "–"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
            if (d.zeilen.isEmpty()) item(key = "leer") { EmptyHint(S.kvLeer) }
            if (drei.isNotEmpty()) {
                item(key = "drei-kopf", contentType = "kopf") { SectionHeader(S.kvDrei) }
                items(drei.size, key = { "d-" + drei[it].symbol }, contentType = { "kv-zeile" }) { i -> WithDivider(i > 0) { ConvergenceRow(state, drei[i], oeffnen) } }
            }
            if (zwei.isNotEmpty()) {
                item(key = "zwei-kopf", contentType = "kopf") { SectionHeader(S.kvZwei) }
                items(zwei.size, key = { "z-" + zwei[it].symbol }, contentType = { "kv-zeile" }) { i -> WithDivider(i > 0) { ConvergenceRow(state, zwei[i], oeffnen) } }
            }
        }
        item(key = "fuss") { Spacer(Modifier.height(32.dp)) }
    }
}

// Name with ticker, below it the three badges (dot filled: group is buying, with the number of buyers).
@Composable
private fun ConvergenceRow(state: AppState, z: Konvergenz.Zeile, oeffnen: (String) -> Unit) {
    val sym = CopyRouten.symbolFor(z.symbol)
    val name = CopyRouten.name(z.symbol, z.name)
    Row(
        Modifier.fillMaxWidth().clickable { oeffnen("instrument/$sym") }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InstrumentLogo(state, sym, name, size = 36)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            NameText(name, zusatz = " (${z.symbol})", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Marke(S.kvInsider, z.insider)
                Marke(S.kvKongress, z.kongress)
                Marke(S.kvFonds, z.fonds)
            }
        }
    }
}

// Small badge: filled dot, name and number of buyers in the buy colour if the group is buying; otherwise ring and name
// muted, without a number.
@Composable
private fun Marke(gruppe: String, zahl: Int) {
    val erfuellt = zahl > 0
    val name = if (erfuellt) gruppe + "\u00A0" + Fmt.num(zahl.toDouble(), 0) else gruppe
    val grau = MaterialTheme.colorScheme.outline
    // Buying groups in the buy colour, non-buying ones as a ring
    val kauf = LocalSignal.current.up
    Row(verticalAlignment = Alignment.CenterVertically) {
        Spacer(
            Modifier.size(8.dp).clip(CircleShape).then(if (erfuellt) Modifier.background(kauf) else Modifier.border(1.dp, grau, CircleShape)),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            name, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false,
            // muted against the name above
            color = if (erfuellt) kauf else grau,
        )
    }
}

// Core statement on the security page (under „Einschätzungen im Überblick“): if the security is on the convergence list, one row with the
// buying groups and the number of their buyers, below it counting method and window (the Insider and Congress rows
// below count net buyers and trades); a tap opens the list. Congress is only read if
// insiders or funds are buying.
@Composable
internal fun ConvergenceSummary(state: AppState, symbol: String, oeffnen: () -> Unit) {
    val sec by state.sec.collectAsStateWithLifecycle()
    // On the security's page the window reaches up to today; if the insider data is older, the row states its date
    val heute = remember { app.tryfolio.engine.Uhr.heute() }
    val bis = remember(sec) { sec?.let { Konvergenz.windowOf(heute).bis } }
    val datenBis = remember(sec, symbol) { sec?.let { app.tryfolio.engine.Signale.outdatedAsOf(it.spanFor(symbol).first, heute) } }
    val zeile by produceState<Konvergenz.Zeile?>(null, symbol, sec) {
        val d = sec ?: return@produceState
        value = withContext(Dispatchers.Default) {
            runCatching {
                val f = Konvergenz.windowOf(heute)
                val k = Konvergenz.tickerOf(symbol)
                val fonds = Gesamt13f.forItem(Gesamt13f.aktuell, symbol)
                val i = Konvergenz.insiderBuyers(d.geschaefte.filter { Konvergenz.tickerOf(it.k) == k }, f.ab, f.bis)[k]?.first ?: 0
                if (i == 0 && Konvergenz.fundsOf(fonds) == 0) return@runCatching null
                Konvergenz.referencesFor(symbol, d.geschaefte, KonvergenzDaten.congressCountFor(state, symbol, f), fonds, f)
            }.getOrNull()
        }
    }
    val z = zeile ?: return
    fun markOf(gruppe: String, n: Int) = if (n > 0) gruppe + "\u00A0" + Fmt.num(n.toDouble(), 0) else null
    Column(Modifier.fillMaxWidth().clickable(onClick = oeffnen).padding(horizontal = 20.dp, vertical = 6.dp)) {
        DotSeparatedText(
            listOfNotNull(S.konTitel, markOf(S.kvInsider, z.insider), markOf(S.kvKongress, z.kongress), markOf(S.kvFonds, z.fonds)).joinToString("  "),
            style = MaterialTheme.typography.bodySmall,
        )
        bis?.let {
            Text(S.kvWindowUntil(Konvergenz.TAGE, Fmt.date(Politik.dayOf(it))), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        datenBis?.let {
            Text(S.insAsOf(Fmt.date(Politik.dayOf(it))), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
