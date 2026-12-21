package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.DepotVerwaltung085
import app.tryfolio.createPortfolio085
import app.tryfolio.deletePortfolio085
import app.tryfolio.renamePortfolio085
import app.tryfolio.switchPortfolio085
import app.tryfolio.i18n.Ausbau085Texte
import app.tryfolio.i18n.S
import kotlinx.coroutines.launch

// Management and quick switching of several separate portfolios (e.g. real portfolio and paper portfolio).
@Composable
fun PortfolioSwitcherDialog(
    state: AppState,
    onDismiss: () -> Unit,
) {
    val verzeichnis by state.store.depotVerzeichnis.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var neuOffen by remember { mutableStateOf(false) }
    var umbenennenZiel by remember { mutableStateOf<DepotVerwaltung085.Eintrag?>(null) }
    var loeschenZiel by remember { mutableStateOf<DepotVerwaltung085.Eintrag?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(Radius.card),
        title = { Text(Ausbau085Texte.t("depot.titel")) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    Ausbau085Texte.t("depot.hinweis"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                for (e in verzeichnis.eintraege) {
                    val aktiv = e.id == verzeichnis.aktiv
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (aktiv) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer)
                            .clickable {
                                if (!aktiv) scope.launch { state.switchPortfolio085(e.id); onDismiss() }
                                else onDismiss()
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name, style = MaterialTheme.typography.bodyMedium)
                            if (aktiv) {
                                Text(Ausbau085Texte.t("depot.aktuell"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Row {
                            TextButton(onClick = { umbenennenZiel = e }) { Text(Ausbau085Texte.t("depot.umbenennen")) }
                            if (e.id != DepotVerwaltung085.HAUPT_ID) {
                                TextButton(onClick = { loeschenZiel = e }) { Text(Ausbau085Texte.t("depot.loeschen"), color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { neuOffen = true }) { Text(Ausbau085Texte.t("depot.neu")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(S.cancel) }
        },
    )

    if (neuOffen) {
        var name by remember { mutableStateOf(Ausbau085Texte.t("depot.nameVorgabe")) }
        var startgeld by remember { mutableStateOf("0") }
        AlertDialog(
            onDismissRequest = { neuOffen = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(Ausbau085Texte.t("depot.neu")) },
            text = {
                Column {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(Ausbau085Texte.t("depot.name")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = startgeld,
                        onValueChange = { startgeld = it },
                        label = { Text(Ausbau085Texte.t("depot.startgeld")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank() && (startgeld.isBlank() || parseAmountText(startgeld) != null),
                    onClick = {
                        val geld = parseAmountText(startgeld) ?: 0.0
                        scope.launch {
                            state.createPortfolio085(name, geld)
                            neuOffen = false
                            onDismiss()
                        }
                    },
                ) { Text(S.save) }
            },
            dismissButton = { TextButton(onClick = { neuOffen = false }) { Text(S.cancel) } },
        )
    }

    umbenennenZiel?.let { ziel ->
        var name by remember(ziel.id) { mutableStateOf(ziel.name) }
        AlertDialog(
            onDismissRequest = { umbenennenZiel = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(Ausbau085Texte.t("depot.umbenennen")) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(Ausbau085Texte.t("depot.name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        scope.launch {
                            state.renamePortfolio085(ziel.id, name)
                            umbenennenZiel = null
                        }
                    },
                ) { Text(S.save) }
            },
            dismissButton = { TextButton(onClick = { umbenennenZiel = null }) { Text(S.cancel) } },
        )
    }

    loeschenZiel?.let { ziel ->
        AlertDialog(
            onDismissRequest = { loeschenZiel = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(Ausbau085Texte.t("depot.loeschen")) },
            text = { Text(Ausbau085Texte.t("depot.loeschenFrage", ziel.name)) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        state.deletePortfolio085(ziel.id)
                        loeschenZiel = null
                    }
                }) { Text(Ausbau085Texte.t("depot.loeschen"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { loeschenZiel = null }) { Text(S.cancel) } },
        )
    }
}
