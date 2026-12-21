package app.tryfolio.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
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
import app.tryfolio.engine.Enso
import app.tryfolio.i18n.S

// El Nino and La Nina as a row of the early signals in the outlook: state according to NOAA, below it the core statement (which
// commodity prices the current phase typically supports or pressures). Expanded: explanation and per commodity the direction
// with reason; without a current phase both lists.
@Composable
internal fun EnsoRow(state: AppState, oeffnen: ((String) -> Unit)? = null) {
    var status by remember { mutableStateOf<Enso.Status?>(null) }
    LaunchedEffect(Unit) { status = runCatching { state.ensoStatus() }.getOrNull() }
    val st = status ?: return
    val phase = Enso.phase(st.zustand)
    var auf by rememberSaveable { mutableStateOf(false) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Column(Modifier.fillMaxWidth().clickable { auf = !auf }.padding(horizontal = 20.dp, vertical = 8.dp)) {
            NameAndValue(S.ensoTitel, S.ensoStateText(st.zustand))
            val liste = if (phase > 0) Enso.WIRKUNG_NINO else if (phase < 0) Enso.WIRKUNG_NINA else emptyList()
            val kern = if (phase == 0) S.ensoKernNeutral else S.ensoCore(
                liste.filter { it.richtung > 0 }.joinToString(", ") { S.ensoEffectName(it.schluessel) },
                liste.filter { it.richtung < 0 }.joinToString(", ") { S.ensoEffectName(it.schluessel) },
            )
            Text(kern, style = MaterialTheme.typography.bodySmall, color = grau)
        }
        if (auf) {
            Text(S.ensoKurz, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp))
            if (phase >= 0) EnsoList(S.ensoBeiNino.takeIf { phase == 0 }, 1, Enso.WIRKUNG_NINO)
            if (phase <= 0) EnsoList(S.ensoBeiNina.takeIf { phase == 0 }, -1, Enso.WIRKUNG_NINA)
            Text(S.ensoMuster, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 2.dp, bottom = 8.dp))
            // Index, strength, consequences and affected securities are in the world situation of the globe
            if (oeffnen != null) LinkText(S.weltlageTitel, Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp)) { oeffnen("globus/engpaesse/weltlage") }
        }
    }
}

@Composable
private fun EnsoList(kopf: String?, phase: Int, liste: List<Enso.Wirkung>) {
    if (kopf != null) IntermediateHeading(kopf)
    for (w in liste) {
        // Direction as a drawn triangle with a word, reason as a short line below the commodity
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
            Column(Modifier.weight(1f)) {
                RowTitle(S.ensoEffectName(w.schluessel))
                Text(S.ensoEffectReason(phase, w.schluessel), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            ChangeValue(w.richtung.toDouble(), if (w.richtung > 0) S.ensoBullish else S.ensoBearish, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
