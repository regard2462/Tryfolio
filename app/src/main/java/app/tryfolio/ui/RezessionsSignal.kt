package app.tryfolio.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.NyFedMessung
import app.tryfolio.engine.RezessionNyFed
import app.tryfolio.engine.WarnRueckblick
import app.tryfolio.i18n.S
import app.tryfolio.nyFedRecession
import app.tryfolio.knownNyFedRecession

// Recession probability of the New York Fed from the yield curve, as a row of the early signals in the outlook: name and value
// (probability of a US recession in twelve months), one sentence with the month it applies to. Expanded the
// history as it was seen at the time (with recession bands), the hit record from the data and the date.
@Composable
internal fun NyFedRow(state: AppState) {
    var reihe by remember { mutableStateOf(knownNyFedRecession()) }
    LaunchedEffect(Unit) { runCatching { state.nyFedRecession() }.getOrNull()?.let { reihe = it } }
    val r = reihe ?: return
    val jetzt = remember(r) { RezessionNyFed.currentOne(r) } ?: return
    val (monat, wert) = jetzt
    var auf by rememberSaveable { mutableStateOf(false) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val farbe = when (RezessionNyFed.levelOf(wert)) {
        0 -> LocalSignal.current.up
        1 -> LocalSignal.current.warn
        else -> LocalSignal.current.down
    }
    Column(Modifier.fillMaxWidth().clickable { auf = !auf }.animateContentSize().padding(horizontal = 20.dp, vertical = 8.dp)) {
        NameAndValue(S.nyName, Fmt.num(wert, 0) + " %")
        Text(S.nySentence(RezessionNyFed.levelOf(wert), Fmt.monthYear(java.time.YearMonth.of(RezessionNyFed.yearFor(monat), RezessionNyFed.monthOfYear(monat)))), style = MaterialTheme.typography.bodySmall, color = farbe)
        // Direction for stocks with the measured strength, as for the other early signals
        TendencyRow(remember(wert) { NyFedMessung.situationOf(wert) }, Modifier.padding(top = 2.dp), outlookStrength(NyFedMessung.SCHLUESSEL))
        val verlauf = remember(r) { RezessionNyFed.seenMarkers(r) }
        SinceLevelRow(verlauf, vollstaendig = true)
        if (auf) {
            Spacer(Modifier.height(6.dp))
            FreeHistoryChart(verlauf, RezessionNyFed.SCHWELLE, wertText = { Fmt.num(it, 0) + " %" }, zeitText = { nyFedMonthFromMillis(it) })
            remember(r) { RezessionNyFed.balanceOf(r) }?.let { b ->
                Text(
                    S.nyRecord(Fmt.num(b.schwelle, 0), b.treffer, b.von, b.fehlalarme, b.abJahr), style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            remember(r) { NyFedMessung.marketDrawdowns(r, NyFedMessung.runningHighs(WarnRueckblick.datei)) }?.let { m ->
                Text(
                    S.nyDrops(Fmt.num(m.schwelle, 0), m.treffer, m.von, m.abJahr, Fmt.num(m.grund * 100, 0)),
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp),
                )
            }
            var erklaerung by rememberSheetOpen("RezessionsSignal:erklaerung#1")
            Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { erklaerung = true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.nyAsOf(nyFedMonthText(r.stand)), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.weight(1f))
            }
            if (erklaerung) MarketInfoSheet(S.nyName, S.nyErklaerung) { erklaerung = false }
        }
    }
}

// Month as „10/2027“ (month number of the series)
private fun nyFedMonthText(m: Int): String = "%02d/%d".format(RezessionNyFed.monthOfYear(m), RezessionNyFed.yearFor(m))

// Time in ms as „10/2027“
private fun nyFedMonthFromMillis(ms: Long): String = java.time.LocalDate.ofEpochDay(ms / 86_400_000L).let { "%02d/%d".format(it.monthValue, it.year) }
