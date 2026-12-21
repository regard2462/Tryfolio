package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import kotlinx.coroutines.launch

// Pages with reports by US representatives, senators and government members (since 5.94): under 5 U.S.C. 13107
// they must not be used commercially. Before the first fetch the user confirms this once.
internal fun braucht13107(route: String): Boolean =
    route == CopyRouten.START || route == CopyRouten.KONGRESS_KAUFT || route == CopyRouten.RANGLISTE || route == CopyRouten.KONGRESS_FLOW || route == CopyRouten.WIRKT_DAS || route == CopyRouten.KONVERGENZ ||
        listOf("copy-k/", "copy-n/", "copy-r/", "copy-o/").any { route.startsWith(it) }

@Composable
internal fun Bestaetigung13107(state: AppState, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ScreenHeader(S.b13107Titel, null, onBack)
        // The buttons are at the bottom edge, the text scrolls above them (round 9a, E1 2001)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        // First what copytrading is, then the notice briefly; the legal text is behind "Mehr"
        Text(Verstaendnis081Texte.t("cp.was"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        Text(Verstaendnis081Texte.t("cp.hinweis"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        var gesetz by remember { mutableStateOf(false) }
        // The closing sentence is already in the notice above and is not repeated under „Mehr“
        if (gesetz) Text(S.b13107Text.substringBefore("\n\n"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        TextButton(onClick = { gesetz = !gesetz }, modifier = Modifier.padding(horizontal = 12.dp)) { Text(if (gesetz) S.less else S.more) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onBack) { Text(S.b13107Zurueck) }
            TextButton(onClick = { scope.launch { state.bestaetige13107() } }) { Text(S.b13107Ok) }
        }
    }
}
