package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.createStrategy
import app.tryfolio.previewStrategy
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.MarketHours
import app.tryfolio.engine.StillhalterDepot
import app.tryfolio.engine.Optionsrechner.Art
import app.tryfolio.engine.OptionsrechnerPlan
import app.tryfolio.engine.OptionsrechnerPlan.Teil
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S

// Strategy into the portfolio in one go: per leg a row with units and price (bought at the ask, sold at the bid),
// below it cost or proceeds and the collateral for sold options. Booked via StillhalterDepot with the
// same checks and fees as a single trade, all legs or none. If the shares of a covered
// call are already in the portfolio, they are only reserved.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OptionsBuySheet(state: AppState, symbol: String, name: String, ccy: String, teile: List<Teil>, spot: Double = 0.0, onDismiss: () -> Unit) {
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val konto by state.account.collectAsStateWithLifecycle()
    val jetzt = remember(teile) { System.currentTimeMillis() }
    val gruppe = remember(teile) { if (OptionsrechnerPlan.isGrouped(teile)) OptionsrechnerPlan.groupFor(jetzt) else "" }
    val scheine = remember(teile) { teile.map { if (it.art == Art.AKTIE) null else OptionsrechnerPlan.warrantFrom(symbol, name, ccy, it, jetzt, spot, gruppe) } }
    LaunchedEffect(scheine) { state.registerDerivatives(scheine.filterNotNull()) }
    // Re-read prices when they move: sold at the bid, bought at the ask
    val preise = remember(teile, quotes) { scheine.mapIndexed { i, d -> state.bidAsk(symbol, d).let { if (teile[i].verkauft) it.first else it.second } } }
    val liste = remember(teile, scheine) {
        teile.indices.map { i ->
            val d = scheine[i]
            AppState.KaufTeil(d?.id ?: symbol, if (d == null) name else Derivatives.label(d, I18n.locale), symbol, teile[i].stueck.toDouble(), d)
        }
    }
    // Preview with the current portfolio: shares bought, collateral, missing cover or missing funds
    val vorschau = remember(liste, quotes, konto) { state.previewStrategy(liste, gruppe) }
    val aktienVorher = konto.positions.firstOrNull { it.key == symbol && it.derivative == null }?.qty ?: 0.0
    val aktienGekauft = if (vorschau.ok) (vorschau.account.positions.firstOrNull { it.key == symbol && it.derivative == null }?.qty ?: 0.0) - aktienVorher else null
    val bindung = if (vorschau.ok && gruppe.isNotBlank()) StillhalterDepot.averageLink(vorschau.account, gruppe) else null
    // Outside trading hours: hint as in the buy sheet, the button is inactive
    val offen = remember(teile, quotes) { scheine.all { state.marketOpen(symbol, it) } }
    val mitVerkauf = teile.any { it.verkauft }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetStateFor(false),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Text(if (mitVerkauf) S.shStrategie else S.buy, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 8.dp))
            var netto = 0.0
            teile.forEachIndexed { i, t ->
                val d = scheine[i]
                // Stock leg: only what is not already free in the portfolio is bought
                val stueck = if (d == null) aktienGekauft ?: t.stueck.toDouble() else kotlin.math.abs(t.stueck.toDouble())
                val betrag = preise[i] * stueck
                netto += if (t.verkauft) -betrag else betrag
                val kauf = S.orBuyHint(Fmt.num(stueck, 0), Fmt.priceEuro(preise[i]), d?.let { Fmt.dayMonth(it.expiry) }.orEmpty())
                val hint = when {
                    d != null || stueck >= t.stueck - 1e-9 -> kauf
                    stueck <= 1e-9 -> S.shOnlyTiedUp(Fmt.num(t.stueck.toDouble(), 0))
                    else -> kauf + "  " + S.shOnlyTiedUp(Fmt.num(t.stueck - stueck, 0))
                }
                KeyValueRow(
                    label = d?.let { (if (t.verkauft) S.orVerkauf + "  " else "") + Derivatives.label(it, I18n.locale) } ?: name,
                    value = if (t.verkauft) "+" + Fmt.parseEuroAmount(betrag) else Fmt.parseEuroAmount(betrag),
                    hint = hint,
                )
            }
            KeyValueRow(if (netto >= 0) S.orKosten else S.orErloes, Fmt.parseEuroAmount(kotlin.math.abs(netto)))
            bindung?.let { b ->
                if (b.cash > 0.005) KeyValueRow(S.shBindung, Fmt.parseEuroAmount(b.cash))
                if (b.stueck > 1e-9) KeyValueRow(S.shGebundeneAktien, "${Fmt.num(b.stueck, 0)} ${S.pieces}")
            }
            val meldung = when {
                !offen -> hoursLabel(MarketHours.status(null, true)).ifBlank { S.closed }
                !vorschau.ok -> S.error(vorschau.error.orEmpty(), if (vorschau.extra != 0.0) Fmt.parseEuroAmount(vorschau.extra) else "")
                else -> null
            }
            meldung?.let {
                Text(
                    it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp),
                )
            }
            FloatingPill(
                label = if (mitVerkauf) S.orAusfuehren else S.buy, plus = true, enabled = offen && vorschau.ok && preise.all { it > 0 },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                if (state.createStrategy(liste, gruppe)) onDismiss()
            }
        }
    }
}
