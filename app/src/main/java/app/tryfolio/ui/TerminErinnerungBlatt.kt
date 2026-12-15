package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Alarmarten
import app.tryfolio.engine.Terminerinnerung
import app.tryfolio.i18n.Ereignis0112Texte
import app.tryfolio.i18n.S
import app.tryfolio.ui.umbruch.Text

// Die Glocke einer Terminzeile (Geschaeftszahlen, Ex-Dividende). Der erste Tipp richtet die Erinnerung mit dem Standardvorlauf
// ein und zeigt das Blatt zur Wahl des Vorlaufs, jeder weitere Tipp zeigt es wieder (Vorlauf aendern oder entfernen). Das Blatt
// liegt ueber dem Blatt oder der Seite, aus der die Glocke kam; beim Schliessen steht dieses wieder da.
// Rueckgabe: Aufruf mit Art der Glocke (Alarmarten.QUARTAL oder EXDIV) und Zeitpunkt des Termins.
@Composable
internal fun rememberTerminErinnerung(state: AppState, symbol: String, name: String): (String, Long) -> Unit {
    // Art und Zeitpunkt des offenen Blatts, "ART|ms"; ueberlebt das Drehen des Geraets
    var offen by rememberSaveable { mutableStateOf<String?>(null) }
    val konto by state.account.collectAsStateWithLifecycle()
    offen?.let { w ->
        val art = w.substringBefore('|')
        val ts = w.substringAfter('|').toLongOrNull() ?: 0L
        TerminErinnerungBlatt(state, symbol, name, art, ts) { offen = null }
    }
    return { art, ts ->
        if (Terminerinnerung.vorlauf(konto.alerts, symbol, art) == null) state.terminErinnerungSetzen(symbol, name, art, Terminerinnerung.STANDARD)
        offen = "$art|$ts"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TerminErinnerungBlatt(state: AppState, symbol: String, name: String, art: String, ts: Long, onDismiss: () -> Unit) {
    val konto by state.account.collectAsStateWithLifecycle()
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    val aktuell = Terminerinnerung.vorlauf(konto.alerts, symbol, art)
    val termin = ts / 86_400_000L
    val titel = if (art == Alarmarten.QUARTAL) S.eventEarnings else S.eventExDividend
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(Ereignis0112Texte.t("erin.titel"), style = MaterialTheme.typography.headlineLarge)
                NamenText(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(titel + "  " + Fmt.date(ts), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    Ereignis0112Texte.t(
                        "erin.uhr",
                        app.tryfolio.engine.AlarmEinstellung.lesen(einstellungen.alarmEinst).erinnerungMin.let { "%02d:%02d".format(it / 60, it % 60) },
                    ),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            Terminerinnerung.STUFEN.forEachIndexed { i, v ->
                MitTrenner(i > 0) {
                    ErinnerungsZeile(
                        Ereignis0112Texte.t("erin.v$v"), Fmt.date(Alarmarten.erinnerungsZeit(termin, v)), gewaehlt = aktuell == v,
                    ) { state.terminErinnerungSetzen(symbol, name, art, v) }
                }
            }
            if (aktuell != null) {
                Trennlinie()
                ErinnerungsZeile(Ereignis0112Texte.t("erin.weg"), null, gewaehlt = false) {
                    state.terminErinnerungEntfernen(symbol, art)
                    onDismiss()
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

// Zeile mit Haken vorn, Bezeichnung links und dem Tag der Mitteilung rechts.
@Composable
private fun ErinnerungsZeile(text: String, wert: String?, gewaehlt: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            if (gewaehlt) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        if (wert != null) Text(wert, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = false)
    }
}
