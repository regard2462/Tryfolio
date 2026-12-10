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

// [0912, Punkt 31] Zusatzzeilen aus der lokalen Ablage der Versionsstaende. Der heutige Stand wird beim Zeigen aufgenommen,
// der Rueckblick liest nur Staende von frueheren Tagen. Ohne passenden Stand (nicht lange genug benutzt, Wert gleich) erscheint nichts.

internal fun versionsHeute(): Long = Versionsstaende.tagVon(System.currentTimeMillis())

// Nimmt den heutigen Wert auf (einmal je Wert und Tag) und gibt die Zeile "vor n Tagen <Wert>" oder null
@Composable
internal fun versionsRueck(state: AppState, schluessel: String, jetzt: Double?, gezeigt: (Double) -> String): Versionsstaende.Rueck? =
    versionsRueck(state.market.versionen, schluessel, jetzt, gezeigt)

@Composable
internal fun versionsRueck(speicher: VersionsSpeicher, schluessel: String, jetzt: Double?, gezeigt: (Double) -> String): Versionsstaende.Rueck? {
    val heute = versionsHeute()
    val rueck = remember(schluessel, jetzt, heute) { jetzt?.let { j -> Versionsstaende.rueckZeile(speicher.staende(schluessel), heute, j, gezeigt) } }
    LaunchedEffect(schluessel, jetzt, heute) { if (jetzt != null) speicher.aufnehmen(schluessel, heute, jetzt) }
    return rueck
}

// Nimmt den Wert auf und gibt die Revision "von a auf b", wenn sich der Wert fuer denselben Zeitraum geaendert hat
@Composable
internal fun versionsRevision(state: AppState, schluessel: String, jetzt: Double?, gezeigt: (Double) -> String): Versionsstaende.Revision? =
    versionsRevision(state.market.versionen, schluessel, jetzt, gezeigt)

@Composable
internal fun versionsRevision(speicher: VersionsSpeicher, schluessel: String, jetzt: Double?, gezeigt: (Double) -> String): Versionsstaende.Revision? {
    val heute = versionsHeute()
    LaunchedEffect(schluessel, jetzt, heute) { if (jetzt != null) speicher.aufnehmen(schluessel, heute, jetzt) }
    return remember(schluessel, jetzt, heute) {
        if (jetzt == null) null else {
            // Der heutige Wert zaehlt schon mit, auch wenn er noch nicht aufgenommen ist
            val l = Versionsstaende.aufnehmen(speicher.staende(schluessel), heute, jetzt)
            Versionsstaende.revision(l, heute, gezeigt)
        }
    }
}

// Eine graue Zeile unter einer bestehenden Zeile (Kursziel, Makrowert)
@Composable
internal fun VersionsText(text: String, modifier: Modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}
