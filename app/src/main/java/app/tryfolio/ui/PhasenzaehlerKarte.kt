package app.tryfolio.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.MarktzeichenSpeicher
import app.tryfolio.engine.Phasenzaehler
import app.tryfolio.engine.Phasenzaehler.Groesse
import app.tryfolio.engine.Phasenzaehler.Lage
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.phaseCounter

// [0.78] Phase counter in the overall outlook: a row with the state (fully, partly, not invested) and the number of
// positive indicators; a tap expands the indicators with value, previous year and date. Calculation in engine/Phasenzaehler.kt.
// Without enough data the card does not appear.
@Composable
// zurSaison: tap on the season row (season in the patterns of the past).
internal fun PhaseCounterCard(state: AppState, zurSaison: (() -> Unit)? = null) {
    val ergebnis by produceState(MarktzeichenSpeicher.phasen?.second) { value = runCatching { state.phaseCounter() }.getOrNull() ?: value }
    val e = ergebnis ?: return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    var offen by rememberSaveable { mutableStateOf(false) }
    var info by rememberSheetOpen("PhasenzaehlerKarte:info#1")
    if (info) MarketInfoSheet(S.ml("pz.titel"), S.ml("pz.regel")) { info = false }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 8.dp).animateContentSize(),
    ) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { offen = !offen }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    S.ml("pz.titel"), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.clickable(role = Role.Button) { info = true }.padding(vertical = 2.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(S.ml("pz.zahl", listOf(e.positiv.toString(), e.zeilen.size.toString())), style = MaterialTheme.typography.labelSmall, color = grau)
                    // One dot per indicator at a glance: green positive, red negative
                    Spacer(Modifier.width(8.dp))
                    for (z in e.zeilen) {
                        Box(Modifier.padding(end = 3.dp).size(7.dp).clip(CircleShape).background(if (z.positiv) signal.up else signal.down))
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                S.ml("pz.lage." + e.lage.name), style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false,
                color = when (e.lage) { Lage.VOLL -> signal.up; Lage.NICHT -> signal.down; else -> MaterialTheme.colorScheme.onSurface },
            )
            Spacer(Modifier.width(8.dp))
            ExpandArrow(offen)
        }
        if (offen) {
            for (z in e.zeilen) Row(
                Modifier.fillMaxWidth().then(if (z.groesse == Groesse.SAISON && zurSaison != null) Modifier.clickable(role = Role.Button, onClick = zurSaison) else Modifier)
                    .heightIn(min = 44.dp).padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrafficLightDot(if (z.positiv) AmpelZeichen.GUT else AmpelZeichen.KRITISCH, if (z.positiv) signal.up else signal.down)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(S.ml("pz." + z.groesse.name + "." + (if (z.positiv) "1" else "0")), style = MaterialTheme.typography.bodyMedium)
                    Text(phaseCounterSubtitle(z), style = MaterialTheme.typography.labelSmall, color = grau)
                }
                Spacer(Modifier.width(8.dp))
                // Relative interest rate: the change from the previous year, matching "gestiegen" (risen) or "gesunken" (fallen); the level is below
                Text(
                    if (z.groesse == Groesse.RELATIVZINS && z.vorjahr != null) Fmt.signedPoints(z.wert - z.vorjahr, 1) else phaseCounterValue(z.groesse, z.wert),
                    style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false,
                )
                if (z.groesse == Groesse.SAISON && zurSaison != null) {
                    Spacer(Modifier.width(8.dp))
                    ChevronRight()
                }
            }
            Text(
                S.infoErklaerung, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { info = true }.padding(vertical = 8.dp),
            )
        }
    }
}

// Value of an indicator: interest rates in percent, changes with sign, the season as a month.
private fun phaseCounterValue(g: Groesse, v: Double): String = when (g) {
    Groesse.RENDITE -> Fmt.pct(v, 2)
    Groesse.RELATIVZINS -> Fmt.signedPct(v, 1)
    Groesse.ZINSSTRUKTUR -> Fmt.signedPoints(v, 2)
    Groesse.SAISON -> java.time.YearMonth.of(2000, v.toInt().coerceIn(1, 12)).format(java.time.format.DateTimeFormatter.ofPattern("MMMM", I18n.locale))
    else -> Fmt.signedPct(v, 1)
}

private fun phaseCounterSubtitle(z: Phasenzaehler.Zeile): String {
    if (z.groesse == Groesse.SAISON) return S.ml("pz.saison")
    // Noon, so that the day is the same in every time zone
    val stand = Fmt.date(z.tag * 86_400_000L + 43_200_000L)
    val vor = z.vorjahr ?: return S.ml(if (z.groesse == Groesse.ZINSSTRUKTUR) "pz.stand" else "pz.jahr", listOf(stand))
    if (z.groesse == Groesse.RELATIVZINS) return app.tryfolio.i18n.Runde7eTexte.t("pz.rel", phaseCounterValue(z.groesse, z.wert), phaseCounterValue(z.groesse, vor), stand)
    return S.ml("pz.vorjahr", listOf(phaseCounterValue(z.groesse, vor), stand))
}
