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

// Tax overview: tax ID, tax allowance (Freistellungsauftrag) (activate and manage), loss offset pots,
// withheld taxes, annual tax certificate.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaxScreen(state: AppState, onBack: () -> Unit) {
    val account by state.account.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var editAllowance by rememberSheetOpen("TaxScreen:editAllowance#1")
    var editTaxId by remember { mutableStateOf(false) }
    var doc by remember { mutableStateOf<Documents.Document?>(null) }
    // Tax of the country of residence; Germany keeps the page with tax allowance (Freistellungsauftrag) and pots
    val regel = remember(settings.land, settings.steuerSatz) { countryTaxRule(settings.land, settings.steuerSatz) }
    val valuation by state.valuation.collectAsStateWithLifecycle()
    var eigenerSatz by rememberSheetOpen("TaxScreen:eigenerSatz#1")
    var steuerHinweise by rememberSheetOpen("TaxScreen:steuerHinweise#1")
    val year = Steuerland.yearOfMonthIndex(app.tryfolio.engine.Uhr.nowValue(), regel)
    val tax = Tax.forYear(account.tax, System.currentTimeMillis(), regel)
    // [0.90] In a foreign currency every tax at the rate of its day and the year's gains as gains in this currency
    // (VerkaufTagKurs); euro display and calculation of the tax stay in euros. The rate state is read too, so that a history
    // loaded late recomputes the rows.
    Fmt.kaufkursStand
    val imJahr: (Long) -> Boolean = { Steuerland.yearOfMonthIndex(it, regel) == year }
    val taxInYear = app.tryfolio.engine.VerkaufTagKurs.displayTaxes(account.transactions, imJahr)
    val kursGewinne = app.tryfolio.engine.VerkaufTagKurs.displayGains(tax.gainsStocks, account.transactions) { imJahr(it.ts) }
    val ertraegeJahr = app.tryfolio.engine.VerkaufTagKurs.displayIncome(tax.gainsGeneral, account.transactions, imJahr)
    val topfAktien = app.tryfolio.engine.VerkaufTagKurs.displayStockPot(tax.lossPotStocks, account.transactions, imJahr)
    val topfSonstige = app.tryfolio.engine.VerkaufTagKurs.displayOtherPot(tax.lossPotGeneral, account.transactions, imJahr)
    val topfLand = app.tryfolio.engine.VerkaufTagKurs.displayLossPot(tax.lossPotStocks + tax.lossPotGeneral, account.transactions) { imJahr(it.ts) }
    // Hiding the account balance also applies to the amounts of this page (898)
    val verdeckt = settings.hideBalances
    val eu: (Double) -> String = { if (verdeckt) "•••• " + Fmt.symbol else Fmt.parseEuroAmount(it) }

    val liste = rememberLazyListState()
    val dismiss = rememberSwipeDownDismiss(onBack)
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item {
            ScreenHeader(S.taxes, null, onBack)
            Spacer(Modifier.height(18.dp))

            // Tax allowance (Freistellungsauftrag) as a card
            if (regel.istDe) Column(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.card))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
            ) {
                Text(S.allowanceTitle, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (settings.allowance <= 0) {
                    Text(S.allowanceNotSetTitle, style = MaterialTheme.typography.headlineSmall)
                } else {
                    Text(Fmt.fixedEuro(settings.allowance), style = MaterialTheme.typography.headlineSmall)
                    // Used portion of the allowance as a bar
                    val verbraucht = (tax.allowanceUsed / settings.allowance).coerceIn(0.0, 1.0)
                    val spur = MaterialTheme.colorScheme.surfaceContainerHigh
                    val balken = AnteilsFarben.sequenceOf(0)
                    Canvas(Modifier.fillMaxWidth().padding(top = 10.dp).height(6.dp)) {
                        val r = CornerRadius(size.height / 2, size.height / 2)
                        drawRoundRect(spur, cornerRadius = r)
                        val w = (size.width * verbraucht).toFloat()
                        if (w > 0f) drawRoundRect(balken, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = r)
                    }
                    Text(
                        S.allowanceUsed(Fmt.fixedEuro(tax.allowanceUsed), year, Fmt.fixedEuro((settings.allowance - tax.allowanceUsed).coerceAtLeast(0.0))),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                FloatingPill(label = if (settings.allowance <= 0) S.activate else S.manage, modifier = Modifier.fillMaxWidth()) { editAllowance = true }
            }
        }

        if (!regel.istDe) {
            item(key = "land", contentType = "land") {
                CountryTaxSection(regel, valuation.securities) { eigenerSatz = true }
            }
            item(key = "stand", contentType = "stand") {
                SectionHeader(S.taxOverviewYear(year))
                val heute = app.tryfolio.engine.Uhr.heute().year
                // For a year without its own entry the app computes with the most recent known year
                if (!regel.generisch && Steuerland.isEstimated(regel.code, heute)) {
                    val mit = Steuerland.entryFor(regel.code, heute)?.first ?: heute
                    Text(S.taxValuesEstimated(heute, mit), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                }
                CountryTaxStatus(regel, tax, taxInYear, verdeckt, kursGewinne, ertraegeJahr, topfLand)
                Spacer(Modifier.height(8.dp))
                SourcesAppendix(taxSources(regel))
                Spacer(Modifier.height(40.dp))
            }
        }

        if (regel.istDe) item {
            SectionHeader(S.taxOverviewYear(year))
            KeyValueRow(S.taxRate, S.taxRateValue(Fmt.pct(Tax.RATE * 100, 3)))
            // For a year without its own tax values the app computes with the most recent known year
            if (app.tryfolio.engine.Steuerwerte.isEstimated(year)) {
                val mit = app.tryfolio.engine.Steuerwerte.let { s -> s.aktiv.jahre.keys.mapNotNull { it.toIntOrNull() }.filter { it < year }.maxOrNull() ?: s.latestCommonYear() }
                Text(S.taxValuesEstimated(year, mit), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            KeyValueRow(S.taxWithheld, eu(taxInYear))
            // Imported sales whose file states no taxes: say honestly what is not included
            val uebernommen = account.transactions.filter { it.via.startsWith("IMPORT") }
            if (uebernommen.any { it.type == app.tryfolio.data.TxType.SELL && it.tag == "SELL" } &&
                uebernommen.none { it.tax != 0.0 || it.type == app.tryfolio.data.TxType.TAX }) {
                Text(S.taxImportOhneSteuer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            KeyValueRow(S.realizedStockGains, eu(app.tryfolio.engine.VerkaufTagKurs.displayStockGains(tax.gainsStocks, account.transactions) { Steuerland.yearOfMonthIndex(it, regel) == year }), hint = app.tryfolio.i18n.Runde6Texte.t("steuer.topf"))
            KeyValueRow(S.otherIncome, eu(tax.gainsGeneral))
            KeyValueRow(S.lossPotStocks, eu(topfAktien))
            KeyValueRow(S.lossPotGeneral, eu(topfSonstige))
            if (tax.privateGains != 0.0) KeyValueRow(S.privateGains, eu(tax.privateGains))
            // Foreign currencies (0.80): private sale transaction like crypto, with an exemption limit. The row is always there, even with 0,00 EUR.
            KeyValueRow(app.tryfolio.i18n.DevisenTexte.t("dev.steuer"), eu(tax.devisenGains), hint = app.tryfolio.i18n.DevisenTexte.t("dev.freigrenze"))
            // Explanations of the calculation (loss offsetting, partial exemption, crypto, foreign currencies) behind a tappable row with an arrow
            ActionLineWide(app.tryfolio.i18n.Runde6Texte.t("steuer.hinweise")) { steuerHinweise = true }
        }

        item(key = "kostenbasis", contentType = "kostenbasis") {
            val deutsch = I18n.lang == Lang.DE
            val aktiv = settings.kostenbasisMethode
            SectionHeader(if (deutsch) "Kostenbasis bei Verkäufen" else "Cost basis method")
            ChipFlow(vertical = 6.dp) {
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
            TaxOptimizerCard(
                account = account,
                positionen = valuation.positions,
                freibetragGesamt = settings.allowance,
                methode = settings.kostenbasisMethode,
                verdeckt = verdeckt || settings.prozentModus,
            )
        }

        if (regel.istDe) item(key = "vorabpauschale", contentType = "vorabpauschale") {
            VorabpauschaleCard(state, account, valuation.positions, settings.allowance, eu)
        }

        if (regel.istDe) item(key = "quellensteuer", contentType = "quellensteuer") {
            WithholdingTaxCard(state, valuation.positions, eu)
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
    if (steuerHinweise) MarketInfoSheet(S.taxes, S.taxNote + "\n• " + app.tryfolio.i18n.DevisenTexte.t("dev.de")) { steuerHinweise = false }
    if (eigenerSatz) TaxRateSheet(regel, onDismiss = { eigenerSatz = false }) { v -> state.setTaxRate(v); eigenerSatz = false }
    doc?.let { DocumentSheet(if (settings.hideBalances) Documents.maskedDocument(it, Fmt.symbol) else it, onDismiss = { doc = null }) }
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
            AmountText("${displayAmount(input)}\u00A0€", style = MaterialTheme.typography.displayLarge, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Statutory values from the maintained tax values: single person and couple
                listOf(0.0 to S.none, Tax.MAX_ALLOWANCE to S.allowanceSingle, Tax.MAX_ALLOWANCE_JOINT to S.allowanceJoint).forEach { (p, name) ->
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(Radius.chip)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { input = if (p == 0.0) "" else p.toInt().toString() }.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                            if (p != 0.0) Text(Fmt.fixedEuro(p, 0), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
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
