package app.tryfolio.ui

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.NOTIZ_MAX
import app.tryfolio.i18n.Runde2Texte
import app.tryfolio.i18n.S
import kotlinx.coroutines.launch

// Eigene Notiz zu einem Wert (seit 5.4), etwa warum man ihn gekauft hat oder beobachtet. Leer gespeichert loescht sie.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotizSheet(state: AppState, symbol: String, name: String, onDismiss: () -> Unit) {
    val account by state.account.collectAsStateWithLifecycle()
    val bisher = account.notizen[symbol].orEmpty()
    var text by remember { mutableStateOf(bisher) }
    // Am Strich nach oben gezogen nimmt das Blatt die volle Hoehe ein, das Textfeld waechst mit
    var gross by rememberSaveable { mutableStateOf(false) }
    val zustand = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // Das Feld ist sofort aktiv, die Tastatur steht beim Oeffnen da
    val fokus = remember { androidx.compose.ui.focus.FocusRequester() }
    val tastatur = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(150)
        runCatching { fokus.requestFocus(); tastatur?.show() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = zustand,
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        dragHandle = {
            Box(
                Modifier.fillMaxWidth().pointerInput(gross) {
                    var weg = 0f
                    detectVerticalDragGestures(
                        onDragStart = { weg = 0f },
                        onVerticalDrag = { change, d -> change.consume(); weg += d },
                        onDragEnd = {
                            val schwelle = 24.dp.toPx()
                            if (weg < -schwelle) gross = true
                            else if (weg > schwelle) {
                                if (gross) gross = false else scope.launch { zustand.hide() }.invokeOnCompletion { onDismiss() }
                            }
                        },
                    )
                },
                contentAlignment = Alignment.Center,
            ) { BottomSheetDefaults.DragHandle() }
        },
    ) {
        val rahmen = if (gross) Modifier.fillMaxHeight().imePadding() else Modifier.verticalScroll(rememberScrollState())
        Column(rahmen.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InstrumentLogo(state, symbol, name, size = 36)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(S.notiz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    NamenText(name, style = MaterialTheme.typography.titleMedium)
                }
            }
            Text(
                Runde2Texte.t("nz.ort"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(NOTIZ_MAX) },
                shape = RoundedCornerShape(Radius.field),
                modifier = (if (gross) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth().heightIn(min = 140.dp)).focusRequester(fokus),
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (bisher.isNotBlank()) FloatingPill(label = S.notizLoeschen, filled = false, modifier = Modifier.weight(1f)) {
                    state.notizSetzen(symbol, "")
                    onDismiss()
                }
                FloatingPill(label = S.save, enabled = text.trim() != bisher.trim(), modifier = Modifier.weight(1f)) {
                    state.notizSetzen(symbol, text)
                    onDismiss()
                }
            }
        }
    }
}
