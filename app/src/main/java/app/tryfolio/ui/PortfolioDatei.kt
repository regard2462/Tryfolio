package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Backup
import app.tryfolio.engine.BrokerExport
import app.tryfolio.engine.TradeRepublicImport
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.plattform.rememberTextOpener
import app.tryfolio.plattform.rememberMultiFileOpener
import kotlinx.coroutines.launch

// Reads a portfolio file (JSON from „Portfolio exportieren“ (export portfolio)) or CSV exports of brokers, see BrokerExport.
// Returns the function that opens the picker, it draws the dialogs itself.
@Composable
fun rememberPortfolioImport(state: AppState): () -> Unit {
    val scope = rememberCoroutineScope()
    var fehler by remember { mutableStateOf<String?>(null) }
    var vorschau by remember { mutableStateOf<Pair<String, Backup.Payload>?>(null) }
    var trLaeuft by remember { mutableStateOf(false) }
    var trVorschau by remember { mutableStateOf<TradeRepublicImport.Ergebnis?>(null) }
    var wahl by remember { mutableStateOf(false) }
    var verschluesselt by remember { mutableStateOf<String?>(null) }
    // Process the text of the file further (after decrypting with the plain text)
    val verarbeiten: (String?) -> Unit = verarbeiten@{ text ->
        if (text == null) { fehler = S.importNotReadable; return@verarbeiten }
        // Export of a broker: assign securities, then preview
        if (BrokerExport.recognize(text) != null) {
            trLaeuft = true
            scope.launch {
                val e = runCatching { state.readBrokerExport(text) }.getOrNull()
                trLaeuft = false
                if (e == null) fehler = S.importNotReadable else trVorschau = e
            }
            return@verarbeiten
        }
        when (val parsed = Backup.parse(text)) {
            // Neither a backup nor a known export: say which exports the app reads
            is Backup.Outcome.Error -> fehler = if (text.trimStart('\uFEFF').trimStart().startsWith("{")) S.importError(parsed.code, parsed.extra)
                else S.importUnknown(BrokerExport.namen.joinToString(", "))
            is Backup.Outcome.Ok -> vorschau = text to parsed.payload
        }
    }
    val oeffnen = rememberTextOpener { text ->
        // Encrypted backup: continue only after the password (not yet available on iOS)
        if (text != null && app.tryfolio.data.BackupHuelle.isEncryptedText(text)) {
            if (app.tryfolio.data.BackupHuelle.verfuegbar) verschluesselt = text else fehler = app.tryfolio.i18n.Abgleich0912Texte.t("imp.ios")
        } else verarbeiten(text)
    }
    verschluesselt?.let { roh -> ImportPasswordDialog(roh, onKlar = { klar -> verschluesselt = null; verarbeiten(klar) }, onZu = { verschluesselt = null }) }

    // Several PDFs on Android and desktop, on iOS one
    val pdfOeffnen = rememberMultiFileOpener { dateien ->
        val lesbar = dateien.mapNotNull { it.second?.takeIf { d -> d.isNotEmpty() } }
        if (lesbar.isEmpty()) { fehler = S.importNotReadable; return@rememberMultiFileOpener }
        trLaeuft = true
        scope.launch {
            val e = runCatching { state.readBrokerPdf(lesbar, unlesbar = dateien.size - lesbar.size) }.getOrNull()
            trLaeuft = false
            if (e == null) {
                fehler = if (I18n.lang == app.tryfolio.data.Lang.DE) {
                    "PDF-Abrechnung nicht erkannt. Unterstützt werden Kauf und Verkauf bei ${app.tryfolio.engine.BrokerPdfImport.unterstuetzteBroker}."
                } else {
                    "PDF statement not recognized. Buys and sells are supported for ${app.tryfolio.engine.BrokerPdfImport.unterstuetzteBroker}."
                }
            } else {
                trVorschau = e
            }
        }
    }

    fehler?.let { msg ->
        AlertDialog(
            onDismissRequest = { fehler = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.importFailedTitle) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { fehler = null }) { Text(S.ok) } },
        )
    }

    if (trLaeuft) {
        AlertDialog(
            onDismissRequest = {},
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.importPortfolio) },
            text = {
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.padding(end = 16.dp))
                    Text(S.trImportLaedt)
                }
            },
            confirmButton = {},
        )
    }

    trVorschau?.let { e ->
        val k = e.konto
        // Do not book a negative balance: if deposits are missing, the respective takeover stays blocked
        val guthabenNachErsetzen = k.cash
        val guthabenNachZusammen = (e.ergaenzung ?: app.tryfolio.engine.Zusammenfuehren.mergedAccounts(state.account.value, k)).cash
        AlertDialog(
            onDismissRequest = { trVorschau = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.trImportTitle(e.quelle)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(S.trImportPeriod(Fmt.date(e.von), Fmt.date(e.bis), e.zeilen), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    ImportCounts(k.cash, k.positions.size, 0, k.transactions.size)
                    if (k.positions.isNotEmpty()) {
                        var positionenAuf by remember { mutableStateOf(false) }
                        androidx.compose.foundation.layout.Row(
                            Modifier.fillMaxWidth().clickable { positionenAuf = !positionenAuf }.padding(top = 6.dp, bottom = 2.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            Text(S.corePositions(k.positions.size), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            ExpandArrow(positionenAuf)
                        }
                        if (positionenAuf) Text(k.positions.joinToString("\n") { "${it.name}: ${Fmt.qty(it.qty)}" }, style = MaterialTheme.typography.bodySmall)
                    }
                    if (e.ohneKurs.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(S.trImportWithoutPrice(e.ohneKurs.joinToString(", ") { "${it.first} (${Fmt.qty(it.second)})" }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (e.ungelesen > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(if (e.quelle.endsWith(" PDF")) S.trImportPdfPending(e.ungelesen) else S.trImportUnparsed(e.ungelesen, e.ungelesenBeispiele.joinToString(", ")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (e.ohneWechselkurs > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(S.trImportExchangeRate(e.ohneWechselkurs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (e.ungeprueft) {
                        Spacer(Modifier.height(8.dp))
                        Text(S.trImportUnchecked(e.quelle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (e.ueberGrenze > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(S.trImportOverLimit(e.ueberGrenze, app.tryfolio.engine.Trading.MAX_BUCHUNGEN), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (guthabenNachZusammen < -0.005) {
                        Spacer(Modifier.height(8.dp))
                        Text(S.trImportNegativeBalance(Fmt.parseEuroAmount(minOf(guthabenNachZusammen, guthabenNachErsetzen)), e.quelle == BrokerExport.Format.DEGIRO.anzeige), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    } else if (guthabenNachErsetzen < -0.005) {
                        // Only Replace is blocked: merging works, the portfolio's balance covers the booking
                        Spacer(Modifier.height(8.dp))
                        Text(S.trImportReplaceBlocked(Fmt.parseEuroAmount(guthabenNachErsetzen)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (e.bekannt > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(S.trImportKnown(e.bekannt, e.zeilen), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (e.ohneKauf.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(S.trImportWithoutBuy(e.ohneKauf.joinToString(", ")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(8.dp))
                    ExpandableText(if (e.quelle == BrokerExport.Format.TRADE_REPUBLIC.anzeige) S.trImportHinweis else S.brokerImportHinweis, flaeche = MaterialTheme.colorScheme.surfaceContainer)
                    Spacer(Modifier.height(8.dp))
                    Text(S.importChoice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                androidx.compose.foundation.layout.Row {
                    TextButton(enabled = guthabenNachZusammen >= -0.005, onClick = { state.applyBrokerImport(e, zusammenfuehren = true); trVorschau = null }) { Text(S.importMerge) }
                    TextButton(enabled = guthabenNachErsetzen >= -0.005, onClick = { state.applyBrokerImport(e, zusammenfuehren = false); trVorschau = null }) { Text(S.importReplace, color = MaterialTheme.colorScheme.error) }
                }
            },
            dismissButton = { TextButton(onClick = { trVorschau = null }) { Text(S.cancel) } },
        )
    }

    vorschau?.let { (text, payload) ->
        AlertDialog(
            onDismissRequest = { vorschau = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.importTitle) },
            text = {
                Column {
                    Text(S.exportedAt(Fmt.dateTime(payload.exportedAt)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    ImportCounts(payload.account.cash, payload.account.positions.size, payload.account.plans.size, payload.account.transactions.size)
                    Spacer(Modifier.height(8.dp))
                    Text(S.importChoice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            // Replace or add to the current portfolio
            confirmButton = {
                androidx.compose.foundation.layout.Row {
                    TextButton(onClick = { scope.launch { state.importJson(text, zusammenfuehren = true)?.let { fehler = it } }; vorschau = null }) { Text(S.importMerge) }
                    TextButton(onClick = { scope.launch { state.importJson(text)?.let { fehler = it } }; vorschau = null }) { Text(S.importReplace, color = MaterialTheme.colorScheme.error) }
                }
            },
            dismissButton = { TextButton(onClick = { vorschau = null }) { Text(S.cancel) } },
        )
    }
    if (wahl) {
        AlertDialog(
            onDismissRequest = { wahl = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.importPortfolio) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ImportChoiceRow(S.importWahlSicherung, S.importWahlSicherungText) { wahl = false; oeffnen() }
                    ImportChoiceRow(S.importWahlBroker, S.importChoiceBrokerText(BrokerExport.namen.joinToString(", "))) { wahl = false; oeffnen() }
                    val deutsch = I18n.lang == app.tryfolio.data.Lang.DE
                    ImportChoiceRow(
                        if (deutsch) "Broker-PDF (Abrechnung)" else "Broker PDF (statement)",
                        app.tryfolio.engine.BrokerPdfImport.unterstuetzteBroker + if (deutsch) " (Datei lokal gelesen, unbekannte ISIN online zugeordnet)" else " (file read locally, unknown ISINs matched online)",
                    ) { wahl = false; pdfOeffnen() }
                    // [0.78] Reconciliation with the Flex report; flow and preview in ui/FlexAbgleich.kt
                    if (app.tryfolio.plattform.Plattform.kursabruf) ImportChoiceRow(S.flex("zeile"), S.flex("zeile.unter")) { wahl = false; state.flex.startUp() }
                    Spacer(Modifier.height(8.dp))
                    ExpandableText(S.importWahlAnleitung, nachZeile = true, flaeche = MaterialTheme.colorScheme.surfaceContainer)
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { wahl = false }) { Text(S.cancel) } },
        )
    }
    return { wahl = true }
}

// Numbers of a file as rows with the value on the right instead of one line with dot separators.
@Composable
private fun ImportCounts(guthaben: Double, positionen: Int, plaene: Int, buchungen: Int) {
    val zeilen = listOfNotNull(
        S.cash to Fmt.parseEuroAmount(guthaben),
        S.positions to Fmt.num(positionen.toDouble(), 0),
        if (plaene > 0) S.savingsPlans to Fmt.num(plaene.toDouble(), 0) else null,
        S.transactions to Fmt.num(buchungen.toDouble(), 0),
    )
    Column(Modifier.fillMaxWidth()) {
        zeilen.forEach { (name, wert) ->
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Text(wert, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun ImportChoiceRow(titel: String, text: String, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.field)).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        ChevronRight()
    }
}
