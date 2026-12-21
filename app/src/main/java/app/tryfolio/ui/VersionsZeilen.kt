package app.tryfolio.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Versionsstaende
import app.tryfolio.market.VersionsSpeicher
import app.tryfolio.i18n.Versionen0912Texte as VT

// [0912, item 31] Additional lines from the local store of version states. Today's state is recorded on display,
// the review reads only states from earlier days. Without a suitable state (not used long enough, value equal) nothing appears.

internal fun versionToday(): Long = Versionsstaende.dayFrom(System.currentTimeMillis())

// Records today's value (once per value and day) and returns the line "vor n Tagen <Wert>" or null
@Composable
internal fun versionLookback(state: AppState, schluessel: String, jetzt: Double?, gezeigt: (Double) -> String): Versionsstaende.Rueck? =
    versionLookback(state.market.versionen, schluessel, jetzt, gezeigt)

@Composable
internal fun versionLookback(speicher: VersionsSpeicher, schluessel: String, jetzt: Double?, gezeigt: (Double) -> String): Versionsstaende.Rueck? {
    val heute = versionToday()
    val rueck = remember(schluessel, jetzt, heute) { jetzt?.let { j -> Versionsstaende.lookbackLine(speicher.cumulativeLevels(schluessel), heute, j, gezeigt) } }
    LaunchedEffect(schluessel, jetzt, heute) { if (jetzt != null) speicher.capture(schluessel, heute, jetzt) }
    return rueck
}

// Records the value and returns the revision "von a auf b" if the value for the same period has changed
@Composable
internal fun versionRevision(state: AppState, schluessel: String, jetzt: Double?, gezeigt: (Double) -> String): Versionsstaende.Revision? =
    versionRevision(state.market.versionen, schluessel, jetzt, gezeigt)

@Composable
internal fun versionRevision(speicher: VersionsSpeicher, schluessel: String, jetzt: Double?, gezeigt: (Double) -> String): Versionsstaende.Revision? {
    val heute = versionToday()
    LaunchedEffect(schluessel, jetzt, heute) { if (jetzt != null) speicher.capture(schluessel, heute, jetzt) }
    return remember(schluessel, jetzt, heute) {
        if (jetzt == null) null else {
            // Today's value already counts, even if it has not been recorded yet
            val l = Versionsstaende.capture(speicher.cumulativeLevels(schluessel), heute, jetzt)
            Versionsstaende.revisionPercent(l, heute, gezeigt)
        }
    }
}

// A gray line below an existing row (price target, macro value)
@Composable
internal fun VersionNoteText(text: String, modifier: Modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}
