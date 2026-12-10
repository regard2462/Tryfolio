package app.tryfolio.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.i18n.S
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

// Tor fuer aufgeklappte Bloecke mit mehreren ladenden Karten (Unternehmen, Hintergrund, 0.81). Karten, die spaeter fertig
// werden, schoeben sonst die frueheren kurz nach unten. Wie in AbhaengigkeitenKarte: Aufgeklappt steht zuerst eine
// Zeile "wird geladen", dann kommt alles auf einmal in fester Reihenfolge. Nach TOR_FRIST_MS steht, was da ist; was
// danach noch kommt, ordnet sich an seinem Platz in derselben Reihenfolge ein.
// Die Karten selbst laden weiter ueber ihre Ladeeintraege (leere Eintraege), die vor dem Tor stehen und immer
// aufgebaut sind; nur ihre Zeilen und die einzeiligen Karten stehen hinter dem Tor.

internal const val TOR_FRIST_MS = 3_000L

// Kurze Pause, in der alle Karten ihren Ladezustand anlegen (sie bauen im selben Durchgang auf).
private const val TOR_ANLAUF_MS = 250L

// Ob das Tor des Blocks offen ist. Liest den Zustand der Seite, daher in der Liste und im Aufbau lesbar.
internal fun SeitenMerker.torOffen(id: String): Boolean = zustand("tor/$id") { false }.value

// Lade-Eintrag des Tors: zeigt die Zeile "wird geladen", bis das Tor offen ist. Das Warten laeuft im Bereich der Seite
// und endet, sobald alle genannten Ladezustaende (Schluessel "…/geladen") fertig sind, spaetestens nach der Frist.
// Ladezustaende, die es in diesem Block nicht gibt (Karte nicht aufgebaut), zaehlen als fertig.
@Composable
internal fun BlockTorLader(merker: SeitenMerker, id: String, geladen: List<String>) {
    val tor = merker.zustand("tor/$id") { false }
    if (tor.value) return
    LaunchedEffect(merker, id) {
        // Ohne Bereich der Seite (Vorschau, Test) gibt es nichts abzuwarten
        if (merker.bereich == null) { tor.value = true; return@LaunchedEffect }
        merker.starte("tor/$id") {
            delay(TOR_ANLAUF_MS)
            withTimeoutOrNull(TOR_FRIST_MS - TOR_ANLAUF_MS) { snapshotFlow { geladen.all { merker.geladenOderFehlt(it) } }.first { it } }
            tor.value = true
        }
    }
    Text(S.loading, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
}
