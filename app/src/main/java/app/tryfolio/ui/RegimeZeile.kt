package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Branchenphase
import app.tryfolio.engine.Makroregime
import app.tryfolio.i18n.RegimeTexte
import app.tryfolio.makroregimeBranchen
import app.tryfolio.ui.umbruch.Text

internal fun regimeName(r: Makroregime.Regime): String = RegimeTexte.t(
    when (r) {
        Makroregime.Regime.AUFSCHWUNG -> "regime.aufschwung"
        Makroregime.Regime.UEBERHITZUNG -> "regime.ueberhitzung"
        Makroregime.Regime.STAGFLATION -> "regime.stagflation"
        Makroregime.Regime.ABSCHWUNG -> "regime.abschwung"
    },
)

internal fun regimeMonat(m: java.time.YearMonth): String = "%02d.%d".format(m.monthValue, m.year)

internal fun regimeUnterzeile(l: Makroregime.Lage): String = RegimeTexte.t(
    "regime.unter",
    RegimeTexte.t(if (l.wachstumSteigt) "regime.wachstumSteigt" else "regime.wachstumFaellt"),
    RegimeTexte.t(if (l.inflationSteigt) "regime.inflationSteigt" else "regime.inflationFaellt"),
)

// Zeile Makro-Regime bei der Branchenphase einer Region: Regime und Richtungen, aufgeklappt die Branchen, die in frueheren Monaten
// desselben Regimes vorn und hinten lagen (aus den Kursen der Branchen-ETFs dieser Region). Berechnet wird erst beim Aufklappen.
@Composable
internal fun RegimeZeile(state: AppState, region: String, liste: List<Branchenphase.Eintrag>, lage: Makroregime.Lage, englisch: Boolean) {
    var auf by androidx.compose.runtime.saveable.rememberSaveable("regime-$region") { mutableStateOf(false) }
    var z by remember(region, lage.regime) { mutableStateOf<Makroregime.Zuordnung?>(null) }
    var fertig by remember(region, lage.regime) { mutableStateOf(false) }
    if (auf) LaunchedEffect(region, lage.regime) {
        z = runCatching { state.makroregimeBranchen(region, lage.regime) }.getOrNull()
        fertig = true
    }
    RegimeInhalt(liste, lage, z, fertig, auf, englisch) { auf = !auf }
}

@Composable
internal fun RegimeInhalt(
    liste: List<Branchenphase.Eintrag>, lage: Makroregime.Lage, zuordnung: Makroregime.Zuordnung?, fertig: Boolean, auf: Boolean,
    englisch: Boolean, onClick: () -> Unit,
) {
    AufklappZeile(RegimeTexte.t("regime.titel", regimeName(lage.regime)), regimeUnterzeile(lage), auf, onClick)
    if (!auf) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.padding(horizontal = 20.dp)) {
        Text(RegimeTexte.t("regime.erklaerung", regimeMonat(lage.monat)), style = MaterialTheme.typography.bodySmall, color = grau)
        KeyValueRow(RegimeTexte.t("regime.inflation"), Fmt.pct(lage.inflation, 1))
        val zu = zuordnung
        when {
            !fertig -> Text(RegimeTexte.t("regime.lade"), style = MaterialTheme.typography.bodySmall, color = grau)
            zu == null -> Text(RegimeTexte.t("regime.wenig"), style = MaterialTheme.typography.bodySmall, color = grau)
            else -> {
                Spacer(Modifier.height(6.dp))
                Text(RegimeTexte.t("regime.vorn"), style = MaterialTheme.typography.labelMedium)
                for (w in zu.vorn) KeyValueRow(Branchenphase.name(liste, w.symbol, englisch), RegimeTexte.t("regime.proMonat", Fmt.signedPct(w.ueberrendite, 1)))
                Spacer(Modifier.height(6.dp))
                Text(RegimeTexte.t("regime.hinten"), style = MaterialTheme.typography.labelMedium)
                for (w in zu.hinten) KeyValueRow(Branchenphase.name(liste, w.symbol, englisch), RegimeTexte.t("regime.proMonat", Fmt.signedPct(w.ueberrendite, 1)))
                Spacer(Modifier.height(6.dp))
                Text(RegimeTexte.t("regime.basis", zu.monate, regimeMonat(zu.seit)), style = MaterialTheme.typography.bodySmall, color = grau)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
