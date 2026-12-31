package app.tryfolio.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.engine.Kostenverlauf
import app.tryfolio.engine.RueckgangPhase
import app.tryfolio.engine.Wiederanlage
import app.tryfolio.i18n.AuswertungTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Symbols
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId
import kotlin.math.abs

// Evaluations in Analytics (0.81) that are added to existing pages: drawdown phase below the underwater chart,
// costs per year and reinvestment at the end of the performance. Calculation in engine/DepotAuswertung.kt, Kostenverlauf.kt and
// Wiederanlage.kt, texts in i18n/AuswertungTexte.kt.

internal fun analysisText(k: String, vararg w: String): String =
    AuswertungTexte.text(I18n.lang == app.tryfolio.data.Lang.DE, k, w.toList())

// Largest drawdown with drawdown in percent, start at the high, low and recovery
@Composable
internal fun DrawdownPhaseRows(reihe: List<Pair<Long, Double>>) {
    val p = remember(reihe) { RueckgangPhase.largestPhase(reihe) } ?: return
    val signal = LocalSignal.current
    KeyValueRow(analysisText("rg.tiefe"), Fmt.signedPct(p.tiefe * 100.0, 1), valueColor = signal.down)
    KeyValueRow(analysisText("rg.beginn"), Fmt.date(p.beginn))
    KeyValueRow(analysisText("rg.tief"), Fmt.date(p.tief), hint = analysisText("rg.dauer", p.tageBisTief.toString()))
    KeyValueRow(analysisText("rg.erholt"), p.erholt?.let { Fmt.date(it) } ?: analysisText("rg.nochNicht"), valueColor = if (p.erholt == null) signal.warn else signal.up)
}

// ------------------------------------------------------------------------------------------------ Costs per year

// Collapsed below the performance: per year a stacked bar of order fees, spread and ETF costs, on the right the
// total. Spread and ETF costs are estimated (see Kostenverlauf).
@Composable
internal fun YearlyCostSection(state: AppState, txs: List<Transaction>) {
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    val symbole = remember(txs.size) {
        txs.filter { (it.type == TxType.BUY || it.type == TxType.SELL) && it.derivative == null && Symbols.typeOf(it.symbol) == AssetType.ETF }
            .map { it.symbol }.distinct()
    }
    val ter by produceState(emptyMap<String, Double>(), symbole) { value = if (symbole.isEmpty()) emptyMap() else etfCosts(state, symbole) }
    val bewertung = portfolioValuation(state)
    val e = remember(txs.size, einstellungen.spreadStockBps, einstellungen.spreadDerivativeBps, ter, bewertung.securities) {
        Kostenverlauf.calculateIt(
            txs, einstellungen.spreadStockBps.toDouble(), einstellungen.spreadDerivativeBps.toDouble(), ter,
            bewertung.positions.associate { it.key to it.value }, System.currentTimeMillis(), ZoneId.systemDefault(),
        )
    }
    if (e.jahre.isEmpty()) return
    ExpandableSection("kosten-jahre", analysisText("ko.titel"), analysisText("ko.info"), Fmt.parseEuroAmount(e.summe, 0) to MaterialTheme.colorScheme.onSurface) {
        val farben = listOf(AnteilsFarben.sequenceOf(0), AnteilsFarben.sequenceOf(1), AnteilsFarben.sequenceOf(2))
        val groesst = e.jahre.maxOf { it.summe }.coerceAtLeast(0.01)
        e.jahre.forEach { j ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(j.jahr.toString(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(Fmt.parseEuroAmount(j.summe, 2), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
                }
                StackedBar(listOf(j.order, j.spread, j.fonds), farben, groesst)
            }
        }
        Spacer(Modifier.height(4.dp))
        // Legend with totals per type, name on the left, amount on the right
        listOf("ko.order" to e.order, "ko.spread" to e.spread, "ko.fonds" to e.fonds).forEachIndexed { i, (k, v) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(10.dp).height(10.dp).barFor(farben[i]))
                Spacer(Modifier.width(8.dp))
                Text(analysisText(k), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(Fmt.parseEuroAmount(v, 2), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
            }
        }
        KeyValueRow(analysisText("ko.summe"), Fmt.parseEuroAmount(e.summe, 2))
        Text(analysisText("ko.geschaetzt"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    }
}

// A bar of several parts in the scale of maximal; round ends via barRect
@Composable
private fun StackedBar(teile: List<Double>, farben: List<Color>, maximal: Double) {
    val spur = MaterialTheme.colorScheme.surfaceContainerHigh
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().padding(top = 4.dp).height(8.dp)) {
        barRect(spur, Offset.Zero, size)
        var x = 0f
        teile.forEachIndexed { i, t ->
            val w = (size.width * (t / maximal)).toFloat()
            if (w > 0.5f) barRect(farben[i], Offset(x, 0f), Size(w.coerceAtLeast(size.height), size.height))
            x += w
        }
    }
}

// ------------------------------------------------------------------------------------------------ Reinvestment

// Collapsed below the performance: difference between reinvested dividends and dividends as cash balance, as a
// course in euros. Retrospective, hypothetical.
@Composable
internal fun ReinvestmentSection(state: AppState, txs: List<Transaction>) {
    val bewertung = portfolioValuation(state)
    val schluessel = txs.count { it.type == TxType.DIVIDEND }.toString() + "#" + bewertung.positions.joinToString("|") { it.key }
    val ergebnis by produceState<Teil<Wiederanlage.Ergebnis>>(Teil(false, null), schluessel) {
        val dividenden = txs.filter { it.type == TxType.DIVIDEND }
        if (dividenden.isEmpty()) { value = Teil(true, null); return@produceState }
        val gehalten = bewertung.positions.filter { it.value > 0 }
        val symbole = gehalten.map { it.position.symbol }.distinct()
        val kurse = HashMap<String, List<Pair<Long, Double>>>()
        for (s in symbole) {
            val tage = rethrowCancellation { state.dailyCloses(s) }.getOrNull().orEmpty().map { it.t to it.close }.sortedBy { it.first }
            if (tage.isNotEmpty()) kurse[s] = tage
        }
        val jetzt = gehalten.associate { it.position.symbol to (state.quotes.value[it.position.symbol]?.price ?: 0.0) }
        value = Teil(true, withContext(Dispatchers.Default) {
            Wiederanlage.calculateIt(txs, gehalten.map { it.key }.toSet(), kurse, jetzt, System.currentTimeMillis())
        })
    }
    val e = ergebnis.wert
    if (!ergebnis.fertig || e == null) return
    val signal = LocalSignal.current
    ExpandableSection(
        "wiederanlage", analysisText("wa.titel"), analysisText("wa.info"),
        Fmt.signedEuro(e.unterschied) to signal.forChange(e.unterschied),
    ) {
        KeyValueRow(analysisText("wa.mit"), Fmt.parseEuroAmount(e.mit, 2))
        KeyValueRow(analysisText("wa.ohne"), Fmt.parseEuroAmount(e.ohne, 2))
        KeyValueRow(
            analysisText("wa.unterschied"), Fmt.signedEuro(e.unterschied), valueColor = signal.forChange(e.unterschied),
            hint = e.aufschlag?.let { analysisText("wa.aufschlag", Fmt.signedPct(it * 100.0, 1)) },
        )
        HistoryDiagram(e.verlauf, signal.forChange(e.unterschied), { Fmt.signedEuro(it) }, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), fuellen = true)
        val zusatz = buildList {
            add(analysisText("wa.hist"))
            if (e.ausgelassen > 0) add(analysisText("wa.ausgelassen", e.ausgelassen.toString()))
        }.joinToString(PUNKT)
        Text(zusatz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    }
}
