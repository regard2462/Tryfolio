package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.InsiderHistorie
import app.tryfolio.engine.InsiderSeltenheit
import app.tryfolio.engine.Uhr
import app.tryfolio.i18n.S
import app.tryfolio.market.Politik
import app.tryfolio.market.SecInsider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Rare insider purchases (0.77): list „Seltene Kaeufe“ (Rare purchases) in the Insider tab (last 30 days, rarest first, one statement
// per security) and the key message on the security page. The computation is in InsiderSeltenheit; the data reach as far
// as the stored state of the Form 4 filings, the statement says so.
internal class SeltenStand(val funde: List<InsiderSeltenheit.Fund>, val ende: String, val beginn: String, val mitHistorie: Boolean = false)

// Last day the insider data covers: their as-of date, at most today.
internal fun dataEndDay(d: SecInsider.Datei): String {
    val heute = Uhr.heute().toString()
    val letzte = d.stand.ifBlank { d.geschaefte.maxOfOrNull { it.f.ifBlank { it.d } } ?: heute }
    return minOf(heute, letzte)
}

// Statements on all companies, computed in the background; null without data or without rare purchases.
@Composable
internal fun rememberRareTrades(daten: SecInsider.Datei?): SeltenStand? {
    val s by produceState<SeltenStand?>(null, daten) {
        value = if (daten == null) null else withContext(Dispatchers.Default) {
            runCatching {
                val beginn = InsiderSeltenheit.startOf(daten.geschaefte) ?: return@runCatching null
                val ende = dataEndDay(daten)
                val funde = InsiderSeltenheit.bestPerCompany(InsiderSeltenheit.rarityFindings(daten.geschaefte, ende, beginn))
                SeltenStand(funde, ende, beginn).takeIf { funde.isNotEmpty() }
            }.getOrNull()
        }
    }
    return s
}

// Statements on one company (security page), rarest first; empty if nothing is rare.
internal fun rareTradesForSecurity(d: SecInsider.Datei, eigen: List<SecInsider.Geschaeft>): List<InsiderSeltenheit.Fund> {
    val beginn = InsiderSeltenheit.startOf(d.geschaefte) ?: return emptyList()
    return InsiderSeltenheit.findingsForCompany(eigen, dataEndDay(d), beginn)
}

private fun monthOf(iso: String): String = runCatching { Fmt.monthYear(java.time.YearMonth.parse(iso.take(7))) }.getOrDefault(iso)

private fun dayOf(iso: String): String = Politik.dayOf(iso).takeIf { it > 0 }?.let { Fmt.date(it) } ?: iso

internal fun rarityText(f: InsiderSeltenheit.Fund): String = S.skStatement(f.art.ordinal, f.monate, f.seitBeginn, f.zahl, Fmt.num(f.faktor, 1), f.seitJahr)

// Collapsed one line with the number of securities and the rarest, expanded one line per security. Each line is a
// LazyColumn item.
internal fun LazyListScope.rareSection(state: AppState, stand: SeltenStand?, offen: Boolean, umschalten: () -> Unit, oeffnen: (String) -> Unit, ladeLaeuft: Boolean = false) {
    // While the first load is running and there is no statement yet, the loading line stands in place of the card
    if (stand == null) {
        if (ladeLaeuft) item(key = "sk-laedt", contentType = "kern-text") { SectionHeader(S.skTitel); InsiderLoadingRow() }
        return
    }
    val erster = stand.funde.first()
    item(key = "sk-kopf", contentType = "kern-kopf") {
        WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.rareInsiderDefault(), Modifier.fillMaxWidth()) {
            KeySectionHeader(
                S.skTitel, KernZeile(listOf(KernTeil(S.skCore(stand.funde.size)), KernTeil(CopyRouten.name(erster.symbol, erster.name)))),
                offen, gross = false, onClick = umschalten,
            )
        }
    }
    if (!offen) return
    item(key = "sk-stand", contentType = "kern-text") {
        Text(
            S.skHeader(dayOf(stand.ende), if (stand.mitHistorie) stand.beginn.take(4) else monthOf(stand.beginn)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
    }
    // All securities the header names; the lines are individual LazyColumn items
    val sichtbar = stand.funde
    items(sichtbar.size, key = { "sk-" + sichtbar[it].symbol }, contentType = { "selten-zeile" }) { i -> WithDivider(i > 0) { RareRow(state, sichtbar[i], oeffnen) } }
}

// Name with ticker, below it the statement; on the right amount and day of the purchase.
@Composable
private fun RareRow(state: AppState, f: InsiderSeltenheit.Fund, oeffnen: (String) -> Unit) {
    val sym = CopyRouten.symbolFor(f.symbol)
    val name = CopyRouten.name(f.symbol, f.name)
    Row(
        Modifier.fillMaxWidth().clickable { oeffnen("instrument/$sym") }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InstrumentLogo(state, sym, name, size = 36)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            NameText(name, zusatz = " (${f.symbol})", style = MaterialTheme.typography.titleSmall)
            // The statement wraps, amount and day on the right stay on one line
            Text(rarityText(f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.compactDollar(f.betrag), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            Text(dayOf(f.tag), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
    }
}

// Key message on the security page in the insider section: per rare statement one line with day and amount below.
@Composable
internal fun RareSummary(funde: List<InsiderSeltenheit.Fund>) {
    if (funde.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        funde.forEach { f ->
            Text(rarityText(f), style = MaterialTheme.typography.bodyMedium)
            Text(
                dayOf(f.tag) + "  " + Fmt.compactDollar(f.betrag), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp),
            )
        }
    }
}
