package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.Risikobeitrag
import app.tryfolio.i18n.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

// At most this many securities in the risk contribution (one price fetch each).
private const val RB_MAX = 20

// Proposal with equal risk share for rebalancing: weight per position key (share). Rebalancing
// applies it once and then resets it.
internal var risikoVorschlag by mutableStateOf<Map<String, Double>?>(null)

// Result with the securities included (symbol, name) and the number of positions left out.
private class RbStand(val werte: List<Pair<String, String>>, val ergebnis: Risikobeitrag.Ergebnis?, val fehlend: Int)

// One row per symbol (symbol, name, value), the largest first.
private fun riskGroups(items: List<ValuedPosition>) =
    items.filter { !it.position.isDerivative && it.value > 0 }.groupBy { it.position.symbol }
        .map { (s, l) -> Triple(s, l.first().position.name, l.sumOf { it.value }) }.sortedByDescending { it.third }

private suspend fun loadRiskContributions(state: AppState, gruppen: List<Triple<String, String, Double>>): RbStand {
    val auswahl = gruppen.take(RB_MAX)
    val reihen = coroutineScope { auswahl.map { g -> async { state.positionTotalReturn(g.first) } }.awaitAll() }
    val since = System.currentTimeMillis() - 365L * 86_400_000L
    // Securities with too short a price series are dropped, otherwise hardly a common day would remain
    val mit = auswahl.indices.filter { i -> reihen[i].count { it.t >= since } >= 120 }
    val e = if (mit.size < 2) null else withContext(Dispatchers.Default) {
        Risikobeitrag.calculate(mit.map { auswahl[it].third }, mit.map { reihen[it] }, since)
    }
    return RbStand(mit.map { auswahl[it].first to auswahl[it].second }, e, gruppen.size - mit.size)
}

// Weight per position key from the parity proposal p: per symbol the share of the included part, positions
// not included keep their current weight. Null without a portfolio value.
private fun riskSuggestionFrom(items: List<ValuedPosition>, gruppen: List<Triple<String, String, Double>>, werte: List<Pair<String, String>>, p: DoubleArray): Map<String, Double>? {
    val gesamt = items.filter { !it.position.isDerivative && it.value > 0 }.sumOf { it.value }
    if (gesamt <= 0) return null
    val eingerechnet = werte.map { it.first }.toSet()
    val teil = gruppen.filter { it.first in eingerechnet }.sumOf { it.third } / gesamt
    val vorschlag = HashMap<String, Double>()
    items.filter { !it.position.isDerivative && it.value > 0 }.forEach { vp ->
        val i = werte.indexOfFirst { it.first == vp.position.symbol }
        vorschlag[vp.key] = if (i < 0) vp.value / gesamt else {
            val symbolWert = gruppen.first { it.first == vp.position.symbol }.third
            p[i] * teil * vp.value / symbolWert
        }
    }
    return vorschlag
}

// Proposal with equal risk share for the selection in rebalancing; null if the prices are insufficient.
internal suspend fun riskParityWeights(state: AppState, items: List<ValuedPosition>): Map<String, Double>? {
    val gruppen = riskGroups(items)
    if (gruppen.size < 2) return null
    val st = loadRiskContributions(state, gruppen)
    val p = st.ergebnis?.paritaet ?: return null
    return riskSuggestionFrom(items, gruppen, st.werte, p)
}

// Risk contribution per position in the diversification: weight against share of volatility as a bar, one sentence on the
// most conspicuous position and the proposal with equal risk share, which can be taken over into rebalancing.
@Composable
internal fun RiskContributionPart(state: AppState, items: List<ValuedPosition>, onUmschichten: () -> Unit) {
    val signal = LocalSignal.current
    // One row per symbol (several positions of the same security together), the largest first
    val gruppen = riskGroups(items)
    if (gruppen.size < 2) return
    SectionHeader(S.rskTitel)
    DerivativesOmitted(portfolioValuation(state).positions)
    var stand by remember { mutableStateOf<RbStand?>(null) }
    LaunchedEffect(gruppen.joinToString("|") { it.first }) {
        stand = null
        stand = loadRiskContributions(state, gruppen)
    }
    val st = stand ?: run { ToolNote(S.rskLaden); return }
    val e = st.ergebnis ?: run { ToolNote(S.rskOhneDaten); return }
    Spacer(Modifier.height(4.dp))
    KeyValueRow(S.rskPortfolioVolatility(Fmt.pct(e.schwankung * 100, 1)), "")
    val satz = Risikobeitrag.isNotable(e)?.let { i ->
        S.rskSentence(st.werte[i].second, Fmt.pct(e.gewichte[i] * 100, 0), Fmt.pct(e.risiko[i] * 100, 0))
    } ?: S.rskAusgeglichen
    Text(satz, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
    val farbeGewicht = AnteilsFarben.sequenceOf(0)
    val farbeRisiko = AnteilsFarben.sequenceOf(2)
    ChartLegend(listOf(S.rskGewicht to farbeGewicht, S.rskRisiko to farbeRisiko))
    // Sorted by risk share; a negative share (hedging position) shows an empty bar
    e.risiko.indices.sortedByDescending { e.risiko[it] }.forEach { i ->
        WeightRiskRow(st.werte[i].second, e.gewichte[i], e.risiko[i], farbeGewicht, farbeRisiko)
    }
    if (st.fehlend > 0) ToolNote(S.rskNotIncluded(st.fehlend))
    NoteInfo(S.rskHinweis)

    // Proposal with equal risk share
    val p = e.paritaet ?: return
    var offen by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(S.rskParitaetTitel, style = MaterialTheme.typography.titleSmall, color = signal.link, modifier = Modifier.weight(1f))
        ExpandArrow(offen, color = signal.link)
    }
    if (!offen) return
    ToolNote(S.rskParitaetText)
    p.indices.sortedByDescending { p[it] }.forEach { i ->
        KeyValueRow(st.werte[i].second, app.tryfolio.i18n.RegelTexte.text(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, "auf", Fmt.pct(e.gewichte[i] * 100, 1), Fmt.pct(p[i] * 100, 1)))
    }
    NoteInfo(S.rskWarnung, kurz = infoNoteText("annahmen"))
    ActionLineWide(S.rskUebernehmen) {
        val vorschlag = riskSuggestionFrom(items, gruppen, st.werte, p) ?: return@ActionLineWide
        risikoVorschlag = vorschlag
        onUmschichten()
    }
}

// Name, below it two thin bars on top of each other: weight and share of volatility, each with the value on the right in a fixed column.
@Composable
private fun WeightRiskRow(name: String, gewicht: Double, risiko: Double, farbeGewicht: Color, farbeRisiko: Color) {
    val spur = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp)) {
        NameText(name, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium)
        listOf(gewicht to farbeGewicht, risiko to farbeRisiko).forEach { (anteil, farbe) ->
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.weight(1f).height(5.dp)) {
                    val r = CornerRadius(size.height / 2, size.height / 2)
                    drawRoundRect(spur, cornerRadius = r)
                    val w = (size.width * anteil.coerceIn(0.0, 1.0)).toFloat()
                    if (w > 0f) drawRoundRect(farbe, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = r)
                }
                Text(
                    Fmt.pct(anteil * 100, 0), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(48.dp), maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
            }
        }
    }
}
