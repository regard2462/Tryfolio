package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.FlexLauf
import app.tryfolio.data.Settings
import app.tryfolio.engine.FlexAbgleich
import app.tryfolio.engine.FlexAbruf
import app.tryfolio.i18n.S
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Ids of token and query number of the Flex report in AppState.setApiKey (0.78).
const val FLEX_TOKEN = "flex_token"
const val FLEX_ABFRAGE = "flex_abfrage"

// Access to the Flex report of Interactive Brokers: token, query number, sync at start. The instructions are
// behind the info icon.
@Composable
internal fun FlexAccess(state: AppState, s: Settings) {
    val scope = rememberCoroutineScope()
    var info by rememberSheetOpen("FlexAbgleich:info#1")
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { info = true }.padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(S.flex("name"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        }
        Text(S.flex("zweck"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
        FlexInputField(s.flexToken, S.flex("token"), verdeckt = true, gueltig = { FlexAbruf.isTokenValid(it) }) { state.setApiKey(FLEX_TOKEN, it) }
        FlexInputField(s.flexAbfrage, S.flex("abfrage"), verdeckt = false, gueltig = { FlexAbruf.isQueryNumberValid(it) }) { state.setApiKey(FLEX_ABFRAGE, it) }
        LabeledSwitchRow(S.flex("beimStart"), s.flexBeimStart) { an -> scope.launch { state.settings.update { it.copy(flexBeimStart = an) } } }
        if (s.flexToken.isNotBlank() && s.flexAbfrage.isNotBlank()) Text(
            S.flex("jetzt"), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { state.flex.startUp() }.padding(8.dp),
        )
    }
    if (info) MarketInfoSheet(S.flex("anleitung.titel"), S.flex("anleitung") + "\n\n" + S.flex("punkte")) { info = false }
}

// Input field that saves shortly after typing; only values in valid form.
@Composable
private fun FlexInputField(gespeichert: String, titel: String, verdeckt: Boolean, gueltig: (String) -> Boolean, speichern: (String) -> Unit) {
    var eingabe by remember { mutableStateOf(gespeichert) }
    var zeigen by remember { mutableStateOf(!verdeckt) }
    val ok = eingabe.isBlank() || gueltig(eingabe)
    LaunchedEffect(eingabe) {
        if (eingabe.trim() == gespeichert || !ok) return@LaunchedEffect
        delay(700)
        speichern(eingabe)
    }
    OutlinedTextField(
        value = eingabe,
        onValueChange = { eingabe = it.trim().take(120) },
        label = { Text(titel) },
        singleLine = true,
        visualTransformation = if (zeigen) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = if (verdeckt) KeyboardType.Password else KeyboardType.Number),
        trailingIcon = if (verdeckt) { { TextButton(onClick = { zeigen = !zeigen }) { Text(if (zeigen) S.zgHide else S.zgShow) } } } else null,
        shape = RoundedCornerShape(Radius.field),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
    )
    if (!ok) Text(S.flex("formFalsch"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
}

// Flow of the sync across all pages: loading, message, preview with the differences and confirmation.
@Composable
internal fun FlexSyncDialog(state: AppState, zuZugaengen: () -> Unit) {
    val stand by state.flex.stand.collectAsStateWithLifecycle()
    val zu = { state.flex.closeIt() }
    when (val st = stand) {
        FlexLauf.Stand.Ruht -> {}
        FlexLauf.Stand.Laedt -> AlertDialog(
            onDismissRequest = {},
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.flex("titel")) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.padding(end = 16.dp))
                    Text(S.flex("laedt"))
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = zu) { Text(S.cancel) } },
        )
        FlexLauf.Stand.OhneZugang -> {
            var info by rememberSheetOpen("FlexAbgleich:info#2")
            AlertDialog(
                onDismissRequest = zu,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(Radius.card),
                title = { Text(S.flex("titel")) },
                text = {
                    Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { info = true }, verticalAlignment = Alignment.CenterVertically) {
                        Text(S.flex("ohneZugang"), modifier = Modifier.weight(1f))
                    }
                },
                confirmButton = { TextButton(onClick = { zu(); zuZugaengen() }) { Text(S.flex("zugaenge")) } },
                dismissButton = { TextButton(onClick = zu) { Text(S.cancel) } },
            )
            if (info) MarketInfoSheet(S.flex("anleitung.titel"), S.flex("anleitung")) { info = false }
        }
        is FlexLauf.Stand.Meldung -> AlertDialog(
            onDismissRequest = zu,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.flex("titel")) },
            text = { Text(st.text) },
            confirmButton = { TextButton(onClick = zu) { Text(S.ok) } },
        )
        is FlexLauf.Stand.Vorschau -> FlexPreview(st, onUebernehmen = { state.flex.takeOver() }, onZu = zu)
    }
}

// Key message in one sentence: number of new, changed and removed positions, otherwise of new bookings.
internal fun flexSummarySentence(p: FlexAbgleich.Plan): String {
    val teile = FlexAbgleich.Art.entries.mapNotNull { a -> p.unterschiede.count { it.art == a }.takeIf { it > 0 }?.let { S.flex("n." + a.name, listOf(it.toString())) } }
    return when {
        teile.isNotEmpty() -> teile.joinToString(", ")
        p.buchungen > 0 -> S.flex("n.buchungen", listOf(Fmt.num(p.buchungen.toDouble(), 0)))
        else -> S.flex("gleich")
    }
}

@Composable
private fun FlexPreview(v: FlexLauf.Stand.Vorschau, onUebernehmen: () -> Unit, onZu: () -> Unit) {
    val p = v.plan
    val signal = LocalSignal.current
    val kern = remember(p) { flexSummarySentence(p) }
    // Long lists: few lines, the rest behind "Mehr" (More)
    var alle by remember(p) { mutableStateOf(false) }
    val sichtbar = if (alle || p.unterschiede.size <= ZEILEN_ZU + 1) p.unterschiede else p.unterschiede.take(ZEILEN_ZU)
    val linie = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    AlertDialog(
        onDismissRequest = onZu,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(Radius.card),
        title = { Text(S.flex("titel")) },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                item(key = "kern") {
                    Column {
                        if (v.hinweis.isNotBlank()) Text(v.hinweis, style = MaterialTheme.typography.bodySmall, color = signal.warn, modifier = Modifier.padding(bottom = 6.dp))
                        Text(kern, style = MaterialTheme.typography.titleMedium)
                        if (p.von > 0 && p.bis > 0) Text(S.flex("zeitraum", listOf(Fmt.date(p.von), Fmt.date(p.bis))), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                        // Shares new, changed, removed as bars in the signal colors
                        if (p.unterschiede.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 8.dp).height(6.dp).clip(RoundedCornerShape(3.dp))) {
                            FlexAbgleich.Art.entries.forEach { a ->
                                val n = p.unterschiede.count { it.art == a }
                                if (n > 0) Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(
                                    when (a) { FlexAbgleich.Art.NEU -> signal.up; FlexAbgleich.Art.ENTFAELLT -> signal.down; else -> signal.warn }))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                items(sichtbar, key = { it.art.name + it.key }, contentType = { "u" }) { u ->
                    val farbe = when (u.art) { FlexAbgleich.Art.NEU -> signal.up; FlexAbgleich.Art.ENTFAELLT -> signal.down; else -> signal.warn }
                    SeparatorLine(Modifier, thickness = 1.5.dp, color = linie)
                    FlexRow(
                        u.name.ifBlank { u.key },
                        S.flex("art." + u.art.name) + if (u.art == FlexAbgleich.Art.NEU) "" else ", " + S.flex("vorher", listOf(Fmt.qty(u.vorher))),
                        Fmt.qty(u.nachher), farbe,
                    )
                }
                if (sichtbar.size < p.unterschiede.size) item(key = "mehr") {
                    Text(S.more + " (" + (p.unterschiede.size - sichtbar.size) + ")", style = MaterialTheme.typography.labelMedium, color = signal.link,
                        modifier = Modifier.textClick(8.dp) { alle = true }.padding(vertical = 8.dp))
                }
                item(key = "zahlen") {
                    Column {
                        SeparatorLine(Modifier, thickness = 1.5.dp, color = linie)
                        Spacer(Modifier.height(6.dp))
                        if (p.buchungen > 0) FlexRow(S.flex("buchungen"), null, Fmt.num(p.buchungen.toDouble(), 0))
                        if (p.bekannt > 0) FlexRow(S.flex("bekannt"), null, Fmt.num(p.bekannt.toDouble(), 0))
                        if (p.einzahlung > 0) FlexRow(S.flex("einzahlung"), null, Fmt.parseEuroAmount(p.einzahlung))
                        p.bargeld?.let { FlexRow(S.flex("bargeld"), null, Fmt.parseEuroAmount(it)) }
                    }
                }
                item(key = "hinweise") {
                    Column {
                        val fehler = MaterialTheme.colorScheme.error
                        val klein = MaterialTheme.typography.bodySmall
                        if (p.offen.isNotEmpty()) ExpandableText(S.flex("offen", listOf(p.offen.joinToString(", ") { "${it.name} (${Fmt.qty(it.stueck)})" })), Modifier.padding(top = 8.dp), color = fehler, flaeche = MaterialTheme.colorScheme.surfaceContainer)
                        if (p.ohnePositionen) Text(S.flex("ohnePositionen"), style = klein, color = fehler, modifier = Modifier.padding(top = 8.dp))
                        if (p.ohneKauf.isNotEmpty()) Text(S.trImportWithoutBuy(p.ohneKauf.joinToString(", ")), style = klein, color = fehler, modifier = Modifier.padding(top = 8.dp))
                        if (p.ungelesen > 0) Text(S.flex("ungelesen", listOf(Fmt.num(p.ungelesen.toDouble(), 0))), style = klein, color = fehler, modifier = Modifier.padding(top = 8.dp))
                        if (p.ohneWechselkurs > 0) Text(S.trImportExchangeRate(p.ohneWechselkurs), style = klein, color = fehler, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        },
        confirmButton = { if (!p.leer) TextButton(onClick = onUebernehmen) { Text(S.flex("uebernehmen")) } else TextButton(onClick = onZu) { Text(S.ok) } },
        dismissButton = { if (!p.leer) TextButton(onClick = onZu) { Text(S.cancel) } },
    )
}

private const val ZEILEN_ZU = 6

// Label on the left (wraps), addition small below, value on the right on one line.
@Composable
private fun FlexRow(name: String, zusatz: String?, wert: String, farbe: Color = MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            if (zusatz != null) Text(zusatz, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Text(wert, style = MaterialTheme.typography.bodyMedium, color = farbe, maxLines = 1, softWrap = false)
    }
}
