package app.tryfolio.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.docs.Documents
import app.tryfolio.engine.KostenbasisMethode
import app.tryfolio.engine.Steuerland
import app.tryfolio.engine.Tax
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

// Steuerübersicht: Steuer-ID, Freistellungsauftrag (Aktivieren und Verwalten), Verlustverrechnungstoepfe,
// einbehaltene Steuern, Jahressteuerbescheinigung.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaxScreen(state: AppState, onBack: () -> Unit) {
    val account by state.account.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editAllowance by rememberBlattOffen("TaxScreen:editAllowance#1")
    var editTaxId by remember { mutableStateOf(false) }
    var doc by remember { mutableStateOf<Documents.Document?>(null) }
    // Steuer des Wohnsitzlandes; Deutschland behaelt die Seite mit Freistellungsauftrag und Toepfen
    val regel = remember(settings.land, settings.steuerSatz) { steuerRegel(settings.land, settings.steuerSatz) }
    val valuation by state.valuation.collectAsStateWithLifecycle()
    var eigenerSatz by rememberBlattOffen("TaxScreen:eigenerSatz#1")
    var steuerHinweise by rememberBlattOffen("TaxScreen:steuerHinweise#1")
    val year = Steuerland.jahrVon(app.tryfolio.engine.Uhr.jetzt(), regel)
    val tax = Tax.forYear(account.tax, System.currentTimeMillis(), regel)
    // [0.90] In einer Fremdwaehrung jede Steuer mit dem Kurs ihres Tages und die Gewinne des Jahres als Gewinn in dieser Waehrung
    // (VerkaufTagKurs); Euro-Anzeige und Berechnung der Steuer bleiben in Euro. Kurs-Stand liest mit, damit ein spaet geladener
    // Verlauf die Zeilen neu rechnet.
    Fmt.kaufkursStand
    val imJahr: (Long) -> Boolean = { Steuerland.jahrVon(it, regel) == year }
    val taxInYear = app.tryfolio.engine.VerkaufTagKurs.steuernAnzeige(account.transactions, imJahr)
    val kursGewinne = app.tryfolio.engine.VerkaufTagKurs.gewinneAnzeige(tax.gainsStocks, account.transactions) { imJahr(it.ts) }
    val ertraegeJahr = app.tryfolio.engine.VerkaufTagKurs.ertraegeAnzeige(tax.gainsGeneral, account.transactions, imJahr)
    val topfAktien = app.tryfolio.engine.VerkaufTagKurs.aktientopfAnzeige(tax.lossPotStocks, account.transactions, imJahr)
    val topfSonstige = app.tryfolio.engine.VerkaufTagKurs.sonstigertopfAnzeige(tax.lossPotGeneral, account.transactions, imJahr)
    val topfLand = app.tryfolio.engine.VerkaufTagKurs.topfAnzeige(tax.lossPotStocks + tax.lossPotGeneral, account.transactions) { imJahr(it.ts) }
    // Kontostand ausblenden gilt auch für die Beträge dieser Seite (898)
    val verdeckt = settings.hideBalances
    val eu: (Double) -> String = { if (verdeckt) "•••• " + Fmt.symbol else Fmt.euro(it) }

    val liste = rememberLazyListState()
    val dismiss = rememberSwipeDownDismiss(onBack)
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item {
            ScreenHeader(S.taxes, null, onBack)
            Spacer(Modifier.height(18.dp))

            // Freistellungsauftrag als Karte
            if (regel.istDe) Column(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.card))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
            ) {
                Text(S.allowanceTitle, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (settings.allowance <= 0) {
                    Text(S.allowanceNotSetTitle, style = MaterialTheme.typography.headlineSmall)
                } else {
                    Text(Fmt.euroFest(settings.allowance), style = MaterialTheme.typography.headlineSmall)
                    // Verbrauchter Anteil des Freibetrags als Balken
                    val verbraucht = (tax.allowanceUsed / settings.allowance).coerceIn(0.0, 1.0)
                    val spur = MaterialTheme.colorScheme.surfaceContainerHigh
                    val balken = AnteilsFarben.folge(0)
                    Canvas(Modifier.fillMaxWidth().padding(top = 10.dp).height(6.dp)) {
                        val r = CornerRadius(size.height / 2, size.height / 2)
                        drawRoundRect(spur, cornerRadius = r)
                        val w = (size.width * verbraucht).toFloat()
                        if (w > 0f) drawRoundRect(balken, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = r)
                    }
                    Text(
                        S.allowanceUsed(Fmt.euroFest(tax.allowanceUsed), year, Fmt.euroFest((settings.allowance - tax.allowanceUsed).coerceAtLeast(0.0))),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                FloatingPill(label = if (settings.allowance <= 0) S.activate else S.manage, modifier = Modifier.fillMaxWidth()) { editAllowance = true }
            }
        }

        if (!regel.istDe) {
            item(key = "land", contentType = "land") {
                LandSteuerAbschnitt(regel, valuation.securities) { eigenerSatz = true }
            }
            item(key = "stand", contentType = "stand") {
                SectionHeader(S.taxOverviewYear(year))
                val heute = app.tryfolio.engine.Uhr.heute().year
                // Fuer ein Jahr ohne eigenen Eintrag rechnet die App mit dem juengsten bekannten Jahr
                if (!regel.generisch && Steuerland.geschaetzt(regel.code, heute)) {
                    val mit = Steuerland.eintrag(regel.code, heute)?.first ?: heute
                    Text(S.taxWerteGeschaetzt(heute, mit), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                }
                LandSteuerStand(regel, tax, taxInYear, verdeckt, kursGewinne, ertraegeJahr, topfLand)
                Spacer(Modifier.height(8.dp))
                QuellenAnhang(steuerQuellen(regel))
                Spacer(Modifier.height(40.dp))
            }
        }

        if (regel.istDe) item {
            SectionHeader(S.taxOverviewYear(year))
            KeyValueRow(S.taxRate, S.taxRateValue(Fmt.pct(Tax.RATE * 100, 3)))
            // Fuer ein Jahr ohne eigene Steuerwerte rechnet die App mit dem juengsten bekannten Jahr
            if (app.tryfolio.engine.Steuerwerte.geschaetzt(year)) {
                val mit = app.tryfolio.engine.Steuerwerte.let { s -> s.aktiv.jahre.keys.mapNotNull { it.toIntOrNull() }.filter { it < year }.maxOrNull() ?: s.letztesJahr() }
                Text(S.taxWerteGeschaetzt(year, mit), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            KeyValueRow(S.taxWithheld, eu(taxInYear))
            // Uebernommene Verkaeufe, deren Datei keine Steuern nennt: ehrlich sagen, was nicht eingerechnet ist
            val uebernommen = account.transactions.filter { it.via.startsWith("IMPORT") }
            if (uebernommen.any { it.type == app.tryfolio.data.TxType.SELL && it.tag == "SELL" } &&
                uebernommen.none { it.tax != 0.0 || it.type == app.tryfolio.data.TxType.TAX }) {
                Text(S.taxImportOhneSteuer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            KeyValueRow(S.realizedStockGains, eu(app.tryfolio.engine.VerkaufTagKurs.aktiengewinneAnzeige(tax.gainsStocks, account.transactions) { Steuerland.jahrVon(it, regel) == year }), hint = app.tryfolio.i18n.Runde6Texte.t("steuer.topf"))
            KeyValueRow(S.otherIncome, eu(tax.gainsGeneral))
            KeyValueRow(S.lossPotStocks, eu(topfAktien))
            KeyValueRow(S.lossPotGeneral, eu(topfSonstige))
            if (tax.privateGains != 0.0) KeyValueRow(S.privateGains, eu(tax.privateGains))
            // Devisen (0.80): privates Veraeusserungsgeschaeft wie Krypto, mit Freigrenze. Die Zeile steht immer da, auch mit 0,00 EUR.
            KeyValueRow(app.tryfolio.i18n.DevisenTexte.t("dev.steuer"), eu(tax.devisenGains), hint = app.tryfolio.i18n.DevisenTexte.t("dev.freigrenze"))
            // Erklaerungen zur Rechnung (Verlustverrechnung, Teilfreistellung, Krypto, Devisen) hinter einer antippbaren Zeile mit Pfeil
            ActionLineWide(app.tryfolio.i18n.Runde6Texte.t("steuer.hinweise")) { steuerHinweise = true }
        }

        item(key = "kostenbasis", contentType = "kostenbasis") {
            val deutsch = I18n.lang == Lang.DE
            val aktiv = settings.kostenbasisMethode
            SectionHeader(if (deutsch) "Kostenbasis bei Verkäufen" else "Cost basis method")
            ChipFluss(vertical = 6.dp) {
                KostenbasisMethode.entries.forEach { methode ->
                    val label = when (methode) {
                        KostenbasisMethode.FIFO -> "FIFO"
                        KostenbasisMethode.LIFO -> "LIFO"
                        KostenbasisMethode.HIFO -> "HIFO"
                        KostenbasisMethode.DURCHSCHNITT -> if (deutsch) "Schnitt" else "Average"
                    }
                    Chip(label = label, active = aktiv == methode) {
                        scope.launch { state.settings.update { it.copy(kostenbasis = methode.name) } }
                    }
                }
            }
            val erklaerung = when (aktiv) {
                KostenbasisMethode.FIFO -> when {
                    deutsch && regel.code == "DE" -> "Zuerst gekaufte Anteile werden zuerst verkauft (in Deutschland vorgeschrieben)."
                    deutsch -> "Zuerst gekaufte Anteile werden zuerst verkauft (Standard)."
                    regel.code == "DE" -> "Oldest purchased shares are sold first (required in Germany)."
                    else -> "Oldest purchased shares are sold first (default)."
                }
                KostenbasisMethode.LIFO -> if (deutsch) "Zuletzt gekaufte Anteile werden zuerst verkauft." else "Most recently purchased shares are sold first."
                KostenbasisMethode.HIFO -> if (deutsch) "Anteile mit dem höchsten Kaufkurs werden zuerst verkauft." else "Shares with the highest purchase price are sold first."
                KostenbasisMethode.DURCHSCHNITT -> if (deutsch) "Gewichteter Durchschnittskurs aller vorhandenen Anteile." else "Weighted average purchase price across all shares."
            }
            Text(
                erklaerung,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        if (regel.istDe) item(key = "steuer-optimierer", contentType = "optimierer") {
            SteuerOptimiererKarte(
                account = account,
                positionen = valuation.positions,
                freibetragGesamt = settings.allowance,
                methode = settings.kostenbasisMethode,
                verdeckt = verdeckt || settings.prozentModus,
            )
        }

        if (regel.istDe) item(key = "vorabpauschale", contentType = "vorabpauschale") {
            VorabpauschaleKarte(state, account, valuation.positions, settings.allowance, eu)
        }

        if (regel.istDe) item(key = "quellensteuer", contentType = "quellensteuer") {
            QuellensteuerKarte(state, valuation.positions, eu)
        }

        if (regel.istDe) item {
            SectionHeader(S.taxData)
            KeyValueRow(S.taxId, settings.taxId.ifBlank { S.notSet })
            ActionLineWide(S.editTaxId) { editTaxId = true }
            KeyValueRow(S.churchTax, S.notModelled)
        }

        if (regel.istDe) item {
            SectionHeader(S.documents)
            ActionLineWide(S.taxCertificate(year)) { doc = Documents.taxCertificate(account, year, settings.allowance, settings.ownerName) }
            Spacer(Modifier.height(40.dp))
        }
    }

    if (editAllowance) {
        AllowanceSheet(
            current = settings.allowance,
            onDismiss = { editAllowance = false },
            onSave = { v -> scope.launch { state.settings.update { it.copy(allowance = v) } }; editAllowance = false },
        )
    }
    if (editTaxId) {
        var text by remember { mutableStateOf(settings.taxId) }
        AlertDialog(
            onDismissRequest = { editTaxId = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.taxId) },
            text = {
                OutlinedTextField(
                    value = text, onValueChange = { text = it.filter { c -> c.isDigit() }.take(11) },
                    singleLine = true, shape = RoundedCornerShape(Radius.field),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = { TextButton(onClick = { scope.launch { state.settings.update { it.copy(taxId = text) } }; editTaxId = false }) { Text(S.save) } },
            dismissButton = { TextButton(onClick = { editTaxId = false }) { Text(S.cancel) } },
        )
    }
    if (steuerHinweise) MarktInfoBlatt(S.taxes, S.taxNote + "\n• " + app.tryfolio.i18n.DevisenTexte.t("dev.de")) { steuerHinweise = false }
    if (eigenerSatz) SatzBlatt(regel, onDismiss = { eigenerSatz = false }) { v -> state.steuerSatzSetzen(v); eigenerSatz = false }
    doc?.let { DocumentSheet(if (settings.hideBalances) Documents.verdeckt(it, Fmt.symbol) else it, onDismiss = { doc = null }) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllowanceSheet(current: Double, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var input by remember { mutableStateOf(if (current > 0) current.toInt().toString() else "") }
    val v = parseAmount(input)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text(S.allowanceTitle, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(20.dp))
            BetragText("${displayAmount(input)}\u00A0€", style = MaterialTheme.typography.displayLarge, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Gesetzliche Werte aus den gepflegten Steuerwerten: Einzelperson und Paar
                listOf(0.0 to S.none, Tax.MAX_ALLOWANCE to S.allowanceSingle, Tax.MAX_ALLOWANCE_JOINT to S.allowanceJoint).forEach { (p, name) ->
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(Radius.chip)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { input = if (p == 0.0) "" else p.toInt().toString() }.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                            if (p != 0.0) Text(Fmt.euroFest(p, 0), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Keypad(allowDecimal = false, onDigit = { input = appendDigit(input, it) }, onBackspace = { input = input.dropLast(1) })
            Spacer(Modifier.height(16.dp))
            FloatingPill(label = S.save, enabled = v in 0.0..Tax.MAX_ALLOWANCE_JOINT, modifier = Modifier.fillMaxWidth()) { onSave(v) }
        }
    }
}
