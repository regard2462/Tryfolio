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
import app.tryfolio.gruppeSchliessen
import app.tryfolio.data.Account
import app.tryfolio.data.Position
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.data.Valuation
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.StillhalterDepot
import app.tryfolio.i18n.S

// Verkaufte Optionen auf der Derivateseite (0.77): Position mit Praemie, Rueckkaufpreis und Bindung, darunter die Beine
// der zusammen angelegten Strategie mit dem Knopf, der sie zusammen schliesst.

// Art eines Handels: bei verkauften Optionen Verkauf zur Eroeffnung bzw. Rueckkauf.
fun handelsArt(t: Transaction): String =
    if (t.verkaufteOption && (t.type == TxType.BUY || t.type == TxType.SELL)) S.shGeschaeft(t.type == TxType.SELL) else S.txLabel(t.type)

// Name einer Position in Listen: verkaufte Optionen mit der Richtung davor.
// Mit Basiswert und Verfall: „Verkauft · GameStop Put 24,50 $ · 04. Dez.“
fun positionsName(p: Position): String {
    val d = p.derivative
    if (!p.verkauft || d == null) return p.name
    val basis = d.underlyingName.takeIf { it.isNotBlank() }?.let { kurzName(d.underlying, it) }
    val verfall = d.expiry.takeIf { it > 0 }?.let { Fmt.dayMonth(it) }
    return app.tryfolio.engine.Runde9bLogik.optionsName(S.shVerkauft, basis, p.name, verfall)
}

// Position einer verkauften Option. brief: aktueller Briefkurs je Stueck (Rueckkauf).
@Composable
internal fun StillhalterAbschnitt(account: Account, vp: ValuedPosition, brief: Double) {
    val signal = LocalSignal.current
    val p = vp.position
    val stueck = -p.qty
    SectionHeader(S.yourPosition)
    KeyValueRow(S.shVerkauft, "${Fmt.qty(stueck)} ${S.pieces}")
    KeyValueRow(S.shPraemie, Fmt.money(-vp.invested), hint = S.shJeStueck(Fmt.priceEuro(p.avgPrice * app.tryfolio.engine.KaufTagKurs.faktor(p))))
    if (brief > 0) KeyValueRow(S.shRueckkaufpreis, Fmt.money(brief * stueck), hint = S.shJeStueck(Fmt.priceEuro(brief)))
    KeyValueRow(S.value, Fmt.money(vp.value))
    KeyValueRow(S.result, "${Fmt.signedMoney(vp.profit)}  ${Fmt.signedPct(vp.profitPct)}", valueColor = signal.forChange(vp.profit))
    StillhalterDepot.bindung(account, p.derivative?.gruppe.orEmpty())?.let { b ->
        if (b.cash > 0.005) KeyValueRow(S.shBindung, Fmt.money(b.cash))
        if (b.stueck > 1e-9) KeyValueRow(S.shGebundeneAktien, "${Fmt.qty(b.stueck)} ${S.pieces}")
    }
}

// Die Beine der Strategie, zu der key gehoert; nichts, wenn die Position allein steht. Ein Tipp oeffnet ein Bein.
@Composable
internal fun StillhalterGruppe(state: AppState, account: Account, valuation: Valuation, key: String, onOpen: (String) -> Unit, onGeschlossen: () -> Unit) {
    val gruppe = account.positions.firstOrNull { it.key == key }?.derivative?.gruppe.orEmpty()
    val beine = valuation.positions.filter { gruppe.isNotBlank() && it.position.derivative?.gruppe == gruppe }
    if (beine.size < 2) return
    SectionHeader(S.shStrategie)
    beine.forEach { vp ->
        KeyValueRow(positionsName(vp.position), Fmt.money(vp.value), onClick = if (vp.key == key) null else { { onOpen(vp.key) } })
    }
    KeyValueRow(S.result, Fmt.signedMoney(beine.sumOf { it.profit }), valueColor = LocalSignal.current.forChange(beine.sumOf { it.profit }))
    var fragen by remember { mutableStateOf(false) }
    FloatingPill(S.shGruppeSchliessen, filled = false, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) { fragen = true }
    if (fragen) StillhalterBestaetigen(S.shGruppeSchliessen, { fragen = false }) { fragen = false; if (state.gruppeSchliessen(gruppe)) onGeschlossen() }
}

// Rueckfrage vor dem Schliessen: ein Tipp allein fuehrt kein Geschaeft aus.
@Composable
internal fun StillhalterBestaetigen(titel: String, onNein: () -> Unit, onJa: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onNein,
        title = { app.tryfolio.ui.umbruch.Text(titel) },
        confirmButton = { TextButton(onClick = onJa) { app.tryfolio.ui.umbruch.Text(titel) } },
        dismissButton = { TextButton(onClick = onNein) { app.tryfolio.ui.umbruch.Text(S.cancel) } },
    )
}
