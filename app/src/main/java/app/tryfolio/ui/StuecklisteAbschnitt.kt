package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.PortfolioTools
import app.tryfolio.engine.Stueckliste
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.StuecklisteTexte
import kotlin.math.abs

// Bill of quantities (Stueckliste): orders in euros as purchasable quantities (engine/Stueckliste.kt), collapsed below the orders
// of rebalancing and below the suggested portfolio.

private fun stText(key: String, vararg w: String): String = StuecklisteTexte.text(I18n.lang == Lang.DE, key, w.toList())

// Below rebalancing: trades in the order of items, orders under klein do not count.
@Composable
internal fun BillOfMaterialsRebalance(items: List<ValuedPosition>, trades: List<PortfolioTools.Trade>, klein: Double, onOpen: (String) -> Unit) {
    if (trades.none { abs(it.amount) >= klein }) return
    ExpandableSection("umschichten-stuecke", stText("titel"), stText("info")) {
        var bruch by rememberSaveable { mutableStateOf(false) }
        LabeledSwitchRow(stText("bruch"), bruch) { bruch = it }
        val posten = items.mapIndexedNotNull { i, vp ->
            val t = trades.getOrNull(i) ?: return@mapIndexedNotNull null
            if (abs(t.amount) < klein) null else Stueckliste.Posten(vp.key, vp.price, t.amount, vp.qty)
        }
        val e = remember(posten, bruch) { Stueckliste.calculateIt(posten, bruch) }
        BillOfMaterialsRows(e, items.associate { it.key to (it.position.name to it.position.symbol) }, bruch, onOpen)
    }
}

// Below a portfolio of weights: choose the amount, prices from the app's loaded prices (euros).
// werte: ticker, name, weight.
@Composable
internal fun BillOfMaterialsWeights(state: AppState, werte: List<Triple<String, String, Double>>, onOpen: (String) -> Unit) {
    if (werte.isEmpty()) return
    ExpandableSection("gewichte-stuecke", stText("titel"), stText("info")) {
        // Choice in round numbers of the display currency; betrag is the euro equivalent
        var betrag by rememberSaveable { mutableDoubleStateOf(Fmt.eurosFromInput(10_000.0)) }
        var bruch by rememberSaveable { mutableStateOf(false) }
        ToolChoice(stText("betrag"), listOf(1_000.0, 5_000.0, 10_000.0, 25_000.0, 50_000.0, 100_000.0).map { Fmt.rounded(it, 0) to Fmt.eurosFromInput(it) }, betrag) { betrag = it }
        LabeledSwitchRow(stText("bruch"), bruch) { bruch = it }
        // Prices in euros, fetched only on expanding
        val kurse by produceState<Map<String, Double>?>(null, werte.map { it.first }) {
            value = runCatching { state.market.snapshot(werte.map { it.first }) }.getOrDefault(emptyMap()).mapValues { it.value.price }
        }
        val geladen = kurse
        if (geladen == null) { EmptyState(app.tryfolio.i18n.S.toolLoading); return@ExpandableSection }
        val mitKurs = werte.mapNotNull { (s, _, g) -> geladen[s]?.takeIf { it.isFinite() && it > 0 }?.let { Triple(s, it, g) } }
        if (mitKurs.isEmpty()) { EmptyState(stText("ohneKurs")); return@ExpandableSection }
        val e = remember(mitKurs, betrag, bruch) { Stueckliste.basketFromWeights(mitKurs, betrag, bruch) }
        BillOfMaterialsRows(e, werte.associate { it.first to (it.second to it.first) }, bruch, onOpen)
        if (mitKurs.size < werte.size) EmptyState(stText("fehlend", (werte.size - mitKurs.size).toString()))
    }
}

@Composable
private fun BillOfMaterialsRows(e: Stueckliste.Ergebnis, namen: Map<String, Pair<String, String>>, bruch: Boolean, onOpen: (String) -> Unit) {
    val signal = LocalSignal.current
    if (e.zeilen.isEmpty()) { EmptyState(stText("leer")); return }
    fun countOf(n: Double) = if (bruch) Fmt.qty(abs(n)) else Fmt.num(abs(n), 0)
    e.zeilen.sortedByDescending { abs(it.betrag) }.forEach { z ->
        val (name, symbol) = namen[z.key] ?: (z.key to z.key)
        KeyValueRow(
            name, stText(if (z.stuecke > 0) "kauf" else "verkauf", countOf(z.stuecke)),
            valueColor = if (z.stuecke > 0) signal.up else signal.down, onClick = { onOpen(symbol) },
            hint = stText("je", Fmt.parseEuroAmount(z.preis), Fmt.parseEuroAmount(abs(z.betrag), 0)),
        )
    }
    val kauf = e.zeilen.filter { it.stuecke > 0 }.sumOf { it.betrag }
    val verkauf = -e.zeilen.filter { it.stuecke < 0 }.sumOf { it.betrag }
    if (kauf > 0) KeyValueRow(stText("summeKauf"), Fmt.parseEuroAmount(kauf))
    if (verkauf > 0) KeyValueRow(stText("summeVerkauf"), Fmt.parseEuroAmount(verkauf))
    KeyValueRow(stText("rest"), Fmt.parseEuroAmount(e.rest), hint = stText("restHinweis"))
}
