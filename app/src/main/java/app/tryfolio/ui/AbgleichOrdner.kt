package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Backup
import app.tryfolio.data.BackupHuelle
import app.tryfolio.engine.AbgleichFehler
import app.tryfolio.engine.AbgleichStand
import app.tryfolio.i18n.Abgleich0912Texte
import app.tryfolio.i18n.S
import app.tryfolio.plattform.AbgleichPlattform
import app.tryfolio.plattform.Plattform
import app.tryfolio.plattform.rememberSyncFolderPicker
import app.tryfolio.plattform.rememberTextSaver
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Encrypted export and sync via a folder (0.88): dialogs of the rows in the data settings.

private fun t(key: String, vararg w: String) = Abgleich0912Texte.t(key, *w)

// Password field with show and hide. The caller requires at least 8 characters.
@Composable
private fun PasswordField(wert: String, label: String, onChange: (String) -> Unit) {
    var zeigen by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = wert,
        onValueChange = { onChange(it.take(200)) },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (zeigen) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        trailingIcon = { TextButton(onClick = { zeigen = !zeigen }) { Text(if (zeigen) t("exp.verbergen") else t("exp.zeigen")) } },
        shape = RoundedCornerShape(Radius.field),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

// Export with a choice: encrypted with password or, as before, without. Returns the function that opens the choice. On platforms without
// encryption (iOS) the export starts right away without a choice. Encryption computes in the background, only then the
// file dialog opens with the finished text.
@Composable
fun rememberExportWithChoice(state: AppState, fertig: (text: String, ok: Boolean) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    var vorbereitet by remember { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf(false) }
    var rechnet by remember { mutableStateOf(false) }
    // The text is always prepared before the file dialog (starten) and written from there into the file. A cancelled
    // dialog never reads it; the next export replaces it before its dialog opens.
    val speichern = rememberTextSaver(inhalt = { (vorbereitet ?: "").also { vorbereitet = null } }, fertig = fertig)
    fun startUp(dateiname: String, text: String) { vorbereitet = text; speichern(dateiname) }

    if (dialog) {
        var pw by remember { mutableStateOf("") }
        var pw2 by remember { mutableStateOf("") }
        val gueltig = pw.length >= 8 && pw == pw2
        AlertDialog(
            onDismissRequest = { if (!rechnet) dialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(t("exp.titel")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(t("exp.text"), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    PasswordField(pw, t("exp.passwort")) { pw = it }
                    PasswordField(pw2, t("exp.wiederholen")) { pw2 = it }
                    Text(t("exp.regel"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (pw2.isNotEmpty() && pw != pw2) {
                        Spacer(Modifier.height(4.dp))
                        Text(t("exp.ungleich"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(12.dp))
                    if (rechnet) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.padding(end = 12.dp))
                            Text(t("exp.rechnet"))
                        }
                    } else {
                        FloatingPill(t("exp.verschluesselt"), enabled = gueltig, modifier = Modifier.fillMaxWidth()) {
                            rechnet = true
                            vorbereitet = null
                            scope.launch {
                                val klar = runCatching { state.exportJson() }.getOrNull()
                                val text = klar?.let { k -> withContext(Dispatchers.Default) { BackupHuelle.encrypt(k, pw) } }
                                rechnet = false
                                dialog = false
                                if (text == null) fertig("", false) else startUp(Backup.fileName().replace(".json", "-verschluesselt.json"), text)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = {
                            dialog = false
                            vorbereitet = null
                            scope.launch {
                                val klar = runCatching { state.exportJson() }.getOrNull()
                                if (klar == null) fertig("", false) else startUp(Backup.fileName(), klar)
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text(t("exp.klar")) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(enabled = !rechnet, onClick = { dialog = false }) { Text(S.cancel) } },
        )
    }
    return {
        vorbereitet = null
        if (BackupHuelle.verfuegbar) dialog = true else scope.launch {
            val klar = runCatching { state.exportJson() }.getOrNull()
            if (klar == null) fertig("", false) else startUp(Backup.fileName(), klar)
        }
    }
}

// Password prompt for an encrypted file. onKlar receives the decrypted text.
@Composable
fun ImportPasswordDialog(roh: String, onKlar: (String) -> Unit, onZu: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var meldung by remember { mutableStateOf<String?>(null) }
    var rechnet by remember { mutableStateOf(false) }
    val oeffnen = {
        rechnet = true
        meldung = null
        scope.launch {
            val e = withContext(Dispatchers.Default) { BackupHuelle.openResource(roh, pw) }
            rechnet = false
            when (e) {
                is BackupHuelle.Ergebnis.Klartext -> onKlar(e.text)
                BackupHuelle.Ergebnis.FalschesPasswort -> meldung = t("imp.falsch")
                BackupHuelle.Ergebnis.Beschaedigt -> meldung = t("imp.beschaedigt")
                BackupHuelle.Ergebnis.NichtVerfuegbar -> meldung = t("imp.ios")
            }
        }
        Unit
    }
    AlertDialog(
        onDismissRequest = { if (!rechnet) onZu() },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(Radius.card),
        title = { Text(t("imp.titel")) },
        text = {
            Column {
                Text(t("imp.text"), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                PasswordField(pw, t("exp.passwort")) { pw = it; meldung = null }
                meldung?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                if (rechnet) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.padding(end = 12.dp))
                        Text(t("imp.rechnet"))
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = !rechnet && pw.isNotEmpty(), onClick = { oeffnen() }) { Text(t("imp.oeffnen")) } },
        dismissButton = { TextButton(enabled = !rechnet, onClick = onZu) { Text(S.cancel) } },
    )
}

// Row of the data settings: the second line shows the state
fun syncLineText(s: AbgleichStand): String = when {
    !s.eingerichtet -> t("ab.zeile.aus")
    s.fehler != null && s.fehler.art != AbgleichFehler.Art.UNVOLLSTAENDIG -> t("ab.zeile.fehler")
    s.letzter > 0 -> t("ab.zeile.an", Fmt.dateTime(s.letzter))
    else -> t("ab.zeile.nie")
}

private fun tradeErrorText(f: AbgleichFehler): String = when (f.art) {
    AbgleichFehler.Art.PASSWORT -> t("ab.f.passwort", f.detail)
    AbgleichFehler.Art.ORDNER -> t("ab.f.ordner")
    AbgleichFehler.Art.KONFLIKT -> t("ab.f.konflikt", f.detail)
    AbgleichFehler.Art.GESPERRT -> t("ab.f.gesperrt")
    AbgleichFehler.Art.TRESOR -> t("ab.f.tresor")
    AbgleichFehler.Art.UNVOLLSTAENDIG -> if (f.detail == "1") t("ab.f.unvollstaendig.eins") else t("ab.f.unvollstaendig.n", f.detail)
    AbgleichFehler.Art.FEHLER -> t("ab.f.fehler")
}

@Composable
private fun SyncStateRow(name: String, wert: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(wert, style = MaterialTheme.typography.bodyMedium)
    }
}

// Sheet "Abgleich ueber Ordner": set up, state, sync now, end.
@Composable
fun SyncDialog(state: AppState, onZu: () -> Unit) {
    val lauf = state.abgleich
    val stand by lauf.stand.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var verweis by remember { mutableStateOf("") }
    var anzeige by remember { mutableStateOf("") }
    var geraet by remember { mutableStateOf(stand.geraetName.ifBlank { if (Plattform.desktop) t("ab.geraet.desktop") else t("ab.geraet.handy") }) }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var bearbeiten by remember { mutableStateOf(false) }
    var tresorFehler by remember { mutableStateOf(false) }
    val waehlen = rememberSyncFolderPicker { v, a -> verweis = v; anzeige = a }
    val einrichten = !stand.eingerichtet || bearbeiten
    val gueltig = verweis.isNotBlank() && pw.length >= 8 && pw == pw2 && geraet.isNotBlank()

    AlertDialog(
        onDismissRequest = onZu,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(Radius.card),
        title = { Text(t("ab.titel")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!AbgleichPlattform.verfuegbar) {
                    Text(t("imp.ios"), style = MaterialTheme.typography.bodyMedium)
                    return@Column
                }
                if (einrichten) {
                    TextButton(onClick = waehlen) { Text(if (verweis.isBlank()) t("ab.ordner") else t("ab.ordner.aendern")) }
                    Text(
                        if (verweis.isBlank()) (stand.anzeige.ifBlank { t("ab.ordner.keiner") }) else anzeige,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = geraet, onValueChange = { geraet = it.take(40) }, label = { Text(t("ab.geraet")) }, singleLine = true,
                        shape = RoundedCornerShape(Radius.field), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    )
                    PasswordField(pw, t("ab.passwort")) { pw = it }
                    PasswordField(pw2, t("exp.wiederholen")) { pw2 = it }
                    Text(t("exp.regel"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (pw2.isNotEmpty() && pw != pw2) Text(t("exp.ungleich"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    if (tresorFehler) Text(t("ab.tresor.fehler"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(12.dp))
                    FloatingPill(t("ab.einrichten"), enabled = gueltig, modifier = Modifier.fillMaxWidth()) {
                        scope.launch {
                            val ok = withContext(Dispatchers.Default) { lauf.setUp(verweis, anzeige, pw, geraet) }
                            tresorFehler = !ok
                            if (ok) { bearbeiten = false; pw = ""; pw2 = ""; verweis = ""; launch { lauf.reconcile() } }
                        }
                    }
                } else {
                    SyncStateRow(t("ab.z.ordner"), stand.anzeige)
                    SyncStateRow(t("ab.z.geraet"), stand.geraetName)
                    SyncStateRow(t("ab.z.letzter"), if (stand.letzter > 0) Fmt.dateTime(stand.letzter) else t("ab.nie"))
                    if (stand.letztesGeraet.isNotBlank()) SyncStateRow(t("ab.z.von"), stand.letztesGeraet)
                    SyncStateRow(t("ab.z.andere"), stand.andere.toString())
                    stand.fehler?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(tradeErrorText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(12.dp))
                    if (stand.laeuft) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.padding(end = 12.dp))
                            Text(t("ab.laeuft"))
                        }
                    } else {
                        FloatingPill(t("ab.jetzt"), modifier = Modifier.fillMaxWidth()) { scope.launch { lauf.reconcile() } }
                    }
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = { verweis = ""; anzeige = ""; pw = ""; pw2 = ""; bearbeiten = true }, modifier = Modifier.fillMaxWidth()) { Text(t("ab.speichern")) }
                    TextButton(onClick = { scope.launch { lauf.endIt() } }, modifier = Modifier.fillMaxWidth()) {
                        Text(t("ab.beenden"), color = MaterialTheme.colorScheme.error)
                    }
                    Text(t("ab.beenden.hinweis"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(12.dp))
                var offen by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().clickable { offen = !offen }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t("ab.anleitung.titel"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    ExpandArrow(offen)
                }
                if (offen) Text(t("ab.anleitung"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = onZu) { Text(t("ab.schliessen")) } },
    )
}
