package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Account
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.Optionsanalyse
import app.tryfolio.engine.Optionszeile
import app.tryfolio.engine.RollHelfer
import app.tryfolio.engine.StillhalterDepot
import app.tryfolio.i18n.S
import app.tryfolio.rollOption
import kotlin.math.abs

// Rolling a sold put under pressure (0.78), on the position's page: price against strike, below it per
// proposal from the option chain the new put with net premium and new premium, when in the money also the covered call for
// the case of assignment. The chain is fetched only when the price is near the strike or below it. Rolling is done
// in one go (buyback and new sale, both or neither); legs of a strategy are only displayed.
@Composable
internal fun RollHelperSection(state: AppState, account: Account, vp: ValuedPosition, onGerollt: () -> Unit) {
    val p = vp.position
    val d = p.derivative ?: return
    if (!d.verkauft || d.kind != DerivativeKind.PUT || d.isKnockedOut || d.ratio != 1.0) return
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val q = quotes[d.underlying] ?: return
    if (q.nativeCurrency != d.ccy) return
    val unterDruck = RollHelfer.assignmentPressure(q.nativePrice, d.strike) != RollHelfer.Druck.KEINER
    var kette by remember(d.id) { mutableStateOf<Pair<Double, List<Optionsanalyse.Kontrakt>>?>(null) }
    LaunchedEffect(d.id, unterDruck) {
        if (!unterDruck || kette != null) return@LaunchedEffect
        val jetzt = System.currentTimeMillis()
        val basis = StillhalterKetten.karte[d.underlying]?.takeIf { jetzt - it.first < StillhalterKetten.FRIST_MS }?.second
            ?: runCatching { state.market.optionChain(d.underlying) }.getOrNull()?.also { StillhalterKetten.karte[d.underlying] = System.currentTimeMillis() to it }
            ?: return@LaunchedEffect
        // For securities with weekly options the chain does not reach the new term: reload the missing dates
        val termine = runCatching { state.market.optionExpiries(d.underlying) }.getOrNull().orEmpty()
        val fehlend = RollHelfer.missingExpiries(termine, basis.second.mapTo(HashSet()) { it.verfall }, d.expiry / 86_400_000L, jetzt / 1000)
        val dazu = fehlend.flatMap { t -> runCatching { state.market.optionsAtExpiry(d.underlying, t) }.getOrNull().orEmpty() }
        kette = basis.first to (basis.second + dazu)
    }
    val k = kette ?: return
    if (!unterDruck) return
    // If the sold contract is missing from the chain, the portfolio's ask price in the trading currency applies
    val ersatz = state.bidAsk(d.underlying, d).second.let { if (q.fx > 0 && it > 0) it / q.fx else null }
    val e = remember(k, d.id, ersatz != null) {
        RollHelfer.calculateIt(k.first, d.strike, d.expiry / 86_400_000L, k.second, System.currentTimeMillis() / 1000, ersatz)
    } ?: return
    val allein = StillhalterDepot.groupFor(account, d.gruppe).size <= 1
    fun priceFor(v: Double) = Fmt.price(v, d.ccy)
    fun finePriceText(v: Double) = Fmt.priceWithDecimals(v, d.ccy, Optionszeile.premiumDecimals(v))
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var wahl by remember(d.id) { mutableStateOf<RollHelfer.Vorschlag?>(null) }

    SectionHeader(S.rhTitel)
    KeyValueRow(S.rhPressure(e.druck == RollHelfer.Druck.IM_GELD), priceFor(k.first))
    if (e.vorschlaege.isEmpty()) {
        Text(S.rhKeine, style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    }
    e.vorschlaege.forEach { v ->
        Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            ContractTitle(false, priceFor(v.kontrakt.strike), v.kontrakt.verfall * 1000, zusatz = S.opDays(v.tage))
            ValuePairs(
                listOf(
                    WertPaar(if (v.netto >= 0) S.rhGutschrift else S.rhKosten, finePriceText(abs(v.netto)), warnung = v.netto < 0),
                    WertPaar(S.rhNeuePraemie, finePriceText(v.praemie)),
                ),
                Modifier.padding(top = 4.dp),
            )
            if (allein) Box(Modifier.padding(horizontal = 20.dp).heightIn(min = 48.dp).textClick(0.dp) { wahl = v }, contentAlignment = Alignment.CenterStart) {
                Text(S.rhRollen, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link)
            }
        }
    }
    e.call?.let { c ->
        IntermediateHeading(S.rhNachAndienung)
        ContractTitle(true, priceFor(c.strike), c.verfall * 1000)
        ValuePairs(listOf(WertPaar(S.slPraemie, finePriceText(c.geld))), Modifier.padding(top = 4.dp))
    }
    wahl?.let { v ->
        AlertDialog(
            onDismissRequest = { wahl = null },
            title = { Text(S.rhRollen) },
            text = { Text(S.rhQuestion(priceFor(d.strike), priceFor(v.kontrakt.strike), Fmt.date(v.kontrakt.verfall * 1000))) },
            confirmButton = { TextButton(onClick = { wahl = null; if (state.rollOption(p.key, v.kontrakt, k.first)) onGerollt() }) { Text(S.rhRollen) } },
            dismissButton = { TextButton(onClick = { wahl = null }) { Text(S.cancel) } },
        )
    }
}
