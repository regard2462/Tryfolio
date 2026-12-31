package app.tryfolio.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.closeGroup
import app.tryfolio.data.Account
import app.tryfolio.data.Position
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.data.Valuation
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.StillhalterDepot
import app.tryfolio.i18n.S

// Sold options on the derivatives page (0.77): position with premium, buyback price and commitment, below it the legs
// of the strategy opened together with the button that closes them together.

// Kind of a trade: for sold options, sale to open or buyback.
fun tradeKindLabel(t: Transaction): String =
    if (t.verkaufteOption && (t.type == TxType.BUY || t.type == TxType.SELL)) S.shTrade(t.type == TxType.SELL) else S.txLabel(t.type)

// Name of a position in lists: sold options with the direction in front.
// With underlying and expiry: „Verkauft · GameStop Put 24,50 $ · 04. Dez.“
fun positionDisplayName(p: Position): String {
    val d = p.derivative
    if (!p.verkauft || d == null) return p.name
    val basis = d.underlyingName.takeIf { it.isNotBlank() }?.let { abbreviatedName(d.underlying, it) }
    val verfall = d.expiry.takeIf { it > 0 }?.let { Fmt.dayMonth(it) }
    return app.tryfolio.engine.Runde9bLogik.optionDisplayName(S.shVerkauft, basis, p.name, verfall)
}

// Position of a sold option. brief: current ask price per unit (buyback).
@Composable
internal fun OptionWriterSection(account: Account, vp: ValuedPosition, brief: Double) {
    val signal = LocalSignal.current
    val p = vp.position
    val stueck = -p.qty
    SectionHeader(S.yourPosition)
    KeyValueRow(S.shVerkauft, "${Fmt.qty(stueck)} ${S.pieces}")
    KeyValueRow(S.shPraemie, Fmt.money(-vp.invested), hint = S.shPerShare(Fmt.priceEuro(p.avgPrice * app.tryfolio.engine.KaufTagKurs.factorOf(p))))
    if (brief > 0) KeyValueRow(S.shRueckkaufpreis, Fmt.money(brief * stueck), hint = S.shPerShare(Fmt.priceEuro(brief)))
    KeyValueRow(S.value, Fmt.money(vp.value))
    KeyValueRow(S.result, "${Fmt.signedMoney(vp.profit)}  ${Fmt.signedPct(vp.profitPct)}", valueColor = signal.forChange(vp.profit))
    StillhalterDepot.averageLink(account, p.derivative?.gruppe.orEmpty())?.let { b ->
        if (b.cash > 0.005) KeyValueRow(S.shBindung, Fmt.money(b.cash))
        if (b.stueck > 1e-9) KeyValueRow(S.shGebundeneAktien, "${Fmt.qty(b.stueck)} ${S.pieces}")
    }
}

// The legs of the strategy that key belongs to; nothing if the position stands alone. A tap opens a leg.
@Composable
internal fun OptionWriterGroup(state: AppState, account: Account, valuation: Valuation, key: String, onOpen: (String) -> Unit, onGeschlossen: () -> Unit) {
    val gruppe = account.positions.firstOrNull { it.key == key }?.derivative?.gruppe.orEmpty()
    val beine = valuation.positions.filter { gruppe.isNotBlank() && it.position.derivative?.gruppe == gruppe }
    if (beine.size < 2) return
    SectionHeader(S.shStrategie)
    beine.forEach { vp ->
        KeyValueRow(positionDisplayName(vp.position), Fmt.money(vp.value), onClick = if (vp.key == key) null else { { onOpen(vp.key) } })
    }
    KeyValueRow(S.result, Fmt.signedMoney(beine.sumOf { it.profit }), valueColor = LocalSignal.current.forChange(beine.sumOf { it.profit }))
    var fragen by remember { mutableStateOf(false) }
    FloatingPill(S.shGruppeSchliessen, filled = false, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) { fragen = true }
    if (fragen) OptionWriterConfirm(S.shGruppeSchliessen, { fragen = false }) { fragen = false; if (state.closeGroup(gruppe)) onGeschlossen() }
}

// Confirmation before closing: a single tap alone executes no trade.
@Composable
internal fun OptionWriterConfirm(titel: String, onNein: () -> Unit, onJa: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onNein,
        title = { app.tryfolio.ui.umbruch.Text(titel) },
        confirmButton = { TextButton(onClick = onJa) { app.tryfolio.ui.umbruch.Text(titel) } },
        dismissButton = { TextButton(onClick = onNein) { app.tryfolio.ui.umbruch.Text(S.cancel) } },
    )
}
