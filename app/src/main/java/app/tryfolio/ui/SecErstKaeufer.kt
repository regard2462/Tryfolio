package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.Sec0712Texte
import app.tryfolio.market.Politik
import app.tryfolio.market.SecErst
import app.tryfolio.market.SecInsider
import app.tryfolio.ui.umbruch.Text
import java.time.LocalDate
import java.time.ZoneOffset

// Rows for the insider display of a US stock [0.88], in the expanded header of the filings: who is buying right now (insiders and filers of a
// Schedule 13D in the last 90 days) and new insiders per Form 3. The data of Form 3 and 13D come with the other
// filings of the issuer (AppState.loadSecForms, card „Form 144 und Schedule 13“ of the page).
private fun dayText(iso: String): String = Politik.dayOf(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso

@Composable
internal fun SecFirstBuyerRows(state: AppState, symbol: String, firma: String, eigen: List<SecInsider.Geschaeft>) {
    val alle by state.secFormen.collectAsStateWithLifecycle()
    val geld = rememberInsiderMoney(state)
    val s = alle[symbol]
    val heute = remember { LocalDate.now(ZoneOffset.UTC) }
    val neue = remember(s) { SecErst.newEntries(s, SecErst.newSinceDate(heute)).take(5) }
    val kaeufer = remember(eigen, s) { SecErst.topBuyers(eigen, s?.halter.orEmpty(), firma, heute.minusDays(SecErst.KAEUFER_TAGE.toLong()).toString()) }
    if (neue.isEmpty() && kaeufer.leer) { WhoBuysExtraRows(state, symbol); return }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        if (!kaeufer.leer) {
            Text(Sec0712Texte.t("kauft.kopf"), style = MaterialTheme.typography.labelLarge, color = grau)
            if (kaeufer.insider.isNotEmpty()) {
                val teile = kaeufer.insider.take(3).map { it.name + " (" + geld.text(it.wert, "USD").first + ")" }
                val mehr = kaeufer.insider.size - 3
                Text(
                    Sec0712Texte.t("kauft.insider", teile.joinToString(", ") + if (mehr > 0) " " + Sec0712Texte.t("kauft.mehr", mehr.toString()) else ""),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (kaeufer.aktiv.isNotEmpty()) {
                Text(
                    Sec0712Texte.t("kauft.aktiv", kaeufer.aktiv.take(2).joinToString(", ") { it.name + " (" + Fmt.pct(it.anteil, 1) + ")" }),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (neue.isNotEmpty()) {
            Text(Sec0712Texte.t("erst.kopf"), style = MaterialTheme.typography.labelLarge, color = grau, modifier = Modifier.padding(top = if (kaeufer.leer) 0.dp else 8.dp))
            neue.forEach { e ->
                Text(e.p, style = MaterialTheme.typography.bodyMedium)
                DotSeparatedRow(
                    listOfNotNull(
                        Sec0712Texte.t("erst.rolle." + e.rolle).takeIf { it.isNotBlank() }, dayText(e.tag),
                        if (e.n > 0) Sec0712Texte.t("erst.stueck", Fmt.compact(e.n)) else null,
                    ),
                    style = MaterialTheme.typography.bodySmall, color = grau,
                )
            }
        }
    }
    WhoBuysExtraRows(state, symbol)
}

// Below a filing (Form 4) of a person newly reported via Form 3 in the last months: the initial filing.
@Composable
internal fun FirstBuyMark(state: AppState, symbol: String, g: SecInsider.Geschaeft) {
    val alle by state.secFormen.collectAsStateWithLifecycle()
    val s = alle[symbol] ?: return
    val e = remember(s, g.p) { SecErst.firstFilingForPerson(s, g.p, SecErst.newSinceDate(LocalDate.now(ZoneOffset.UTC))) } ?: return
    Text(
        Sec0712Texte.t("erst.marke", dayText(e.tag)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
    )
}
