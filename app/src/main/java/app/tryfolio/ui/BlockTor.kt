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

// Gate for expanded blocks with several loading cards (company, background, 0.81). Cards that finish
// later would otherwise briefly push the earlier ones down. As in DependenciesCard: when expanded there is first a
// line "wird geladen" (loading), then everything comes at once in a fixed order. After TOR_FRIST_MS what is there is shown; what
// still comes after that fits into its place in the same order.
// The cards themselves keep loading via their loading entries (empty entries), which come before the gate and are always
// composed; only their rows and the one-line cards are behind the gate.

internal const val TOR_FRIST_MS = 3_000L

// Short pause in which all cards create their loading state (they compose in the same pass).
private const val TOR_ANLAUF_MS = 250L

// Whether the block's gate is open. Reads the page state, therefore readable in the list and during composition.
internal fun SeitenMerker.isGateOpen(id: String): Boolean = zustand("tor/$id") { false }.value

// Loading entry of the gate: shows the line "wird geladen" until the gate is open. The waiting runs in the page scope
// and ends as soon as all named loading states (keys "…/geladen") are done, at the latest after the deadline.
// Loading states that do not exist in this block (card not composed) count as done.
@Composable
internal fun BlockGateLoader(merker: SeitenMerker, id: String, geladen: List<String>) {
    val tor = merker.zustand("tor/$id") { false }
    if (tor.value) return
    LaunchedEffect(merker, id) {
        // Without a page scope (preview, test) there is nothing to wait for
        if (merker.bereich == null) { tor.value = true; return@LaunchedEffect }
        merker.startOnce("tor/$id") {
            delay(TOR_ANLAUF_MS)
            withTimeoutOrNull(TOR_FRIST_MS - TOR_ANLAUF_MS) { snapshotFlow { geladen.all { merker.isLoadedOrMissing(it) } }.first { it } }
            tor.value = true
        }
    }
    Text(S.loading, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
}
