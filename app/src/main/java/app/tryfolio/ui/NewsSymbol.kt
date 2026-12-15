package app.tryfolio.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState

// Symbol in der Kopfzeile der Nachrichten: ein Tipp fuehrt aus, langes Druecken nennt die Funktion als Meldung (ersetzt den
// Tooltip, den es auf Touchgeraeten nicht gibt).
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NewsSymbol(beschriftung: String, state: AppState, onClick: () -> Unit, inhalt: @Composable () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = { state.showToast(beschriftung) }),
        contentAlignment = Alignment.Center,
    ) { inhalt() }
}
