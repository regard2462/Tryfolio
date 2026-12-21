package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.PortfolioPerformance
import app.tryfolio.engine.Trading
import app.tryfolio.i18n.S
import app.tryfolio.plattform.Plattform
import app.tryfolio.plattform.rememberRawFileOpener
import app.tryfolio.plattform.rememberTextSaver
import kotlinx.coroutines.launch

// Route of the „Erweitert“ (advanced) subpage in the profile.
const val PROFIL_ERWEITERT = "profil-erweitert"

// The same page, opened at the „Zinsen auf Cash“ (interest on cash) section (row in the profile).
const val PROFIL_ERWEITERT_ZINS = "profil-erweitert/zins"

// ISO date of the ECB series ("2026-09-16") in the notation of the language; unknown formats are left as they are.
private fun isoDateText(iso: String): String = runCatching {
    // Noon instead of midnight, so that the device's time zone does not shift the calendar day
    java.time.LocalDate.parse(iso).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
}.getOrNull()?.let { Fmt.date(it) } ?: iso

// Selectable custom interest rates in basis points.
private val ZINS_BPS = listOf(0, 100, 150, 200, 250, 300, 400)

// „Erweitert“ (advanced) subpage of the profile: trading costs, price fetching, custom interest rate, registry data and export for
// Portfolio Performance. Rarely needed, therefore not on the profile page itself; the settings are the same.
@Composable
fun AdvancedProfileScreen(state: AppState, onBack: () -> Unit, zuZins: Boolean = false, oeffnen: (String) -> Unit) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val error by state.market.error.collectAsStateWithLifecycle()
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val account by state.account.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val scope = rememberCoroutineScope()
    var editRate by remember { mutableStateOf(false) }
    var depotsOffen by remember { mutableStateOf(false) }
    var meldung by remember { mutableStateOf<String?>(null) }

    // Take over self-downloaded registry data (BSE, Consob, converted SEDI reports)
    val registerImport = rememberRawFileOpener { _, daten ->
        scope.launch { state.showToast(if (daten == null) S.imUnbekannt else state.registerImport(daten)) }
    }
    // Bookings for Portfolio Performance, in the language of the app
    val ppSichern = rememberTextSaver(
        inhalt = { PortfolioPerformance.csv(state.account.value, state::isinFor, settings.sprache == Lang.DE) },
        mime = "text/csv",
    ) { _, ok -> meldung = if (ok) S.ppDone(PortfolioPerformance.countOf(state.account.value)) else S.exportFailed }

    // All bookings with tax and withholding tax as CSV
    val buchungenSichern = rememberTextSaver(
        inhalt = { app.tryfolio.engine.BuchungenCsv.csv(state.account.value, state::isinFor, settings.sprache == Lang.DE) },
        mime = "text/csv",
    ) { _, ok -> meldung = if (ok) app.tryfolio.i18n.Steuer0912Texte.t("csv.fertig", app.tryfolio.engine.BuchungenCsv.countOf(state.account.value).toString()) else S.exportFailed }

    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberScrollState()
    val zinsStelle = remember { BringIntoViewRequester() }
    LaunchedEffect(zuZins) { if (zuZins) { kotlinx.coroutines.delay(300); runCatching { zinsStelle.bringIntoView() } } }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { liste.value == 0 }.verticalScroll(liste)) {
        ScreenHeader(S.profilErweitert, null, onBack)

        // Spreads and third-party costs when trading
        SectionHeader(S.erwHandel)
        KeyValueRow(S.spreadStocks, "${settings.spreadStockBps} bp (${Fmt.pct(settings.spreadStockBps / 100.0)})")
        BpsRow(listOf(0, 10, 20, 50, 100), settings.spreadStockBps) { bp -> scope.launch { state.settings.update { it.copy(spreadStockBps = bp) } } }
        KeyValueRow(S.spreadDerivatives, "${settings.spreadDerivativeBps} bp (${Fmt.pct(settings.spreadDerivativeBps / 100.0)})")
        BpsRow(listOf(0, 25, 50, 100, 200), settings.spreadDerivativeBps) { bp -> scope.launch { state.settings.update { it.copy(spreadDerivativeBps = bp) } } }
        ExpandableText(S.spreadHint, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        KeyValueRow(S.fee, Fmt.parseEuroAmount(Trading.FEE))

        // Price fetching: interval, sources, state
        if (Plattform.kursabruf) {
            SectionHeader(S.erwKurse)
            KeyValueRow(S.refreshEvery, S.everySeconds(settings.refreshSeconds))
            BpsRow(listOf(5, 15, 30, 60), settings.refreshSeconds, suffix = " s") { s -> scope.launch { state.settings.update { it.copy(refreshSeconds = s) } } }
            KeyValueRow(
                S.status,
                if (error != null) S.statusLimited else if (quotes.isEmpty()) S.toolLoading else S.statusConnected,
                valueColor = if (error == null && quotes.isNotEmpty()) signal.up else MaterialTheme.colorScheme.error,
            )
            // Reason for „eingeschränkt“ (restricted) and a response to the tap (913)
            error?.let { code ->
                Text(
                    app.tryfolio.i18n.Runde8aTexte.t(if (code == "UNREACHABLE" || code == "FX_MISSING") "kz.$code" else "kz.sonst"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )
            }
            ActionLineWide(S.refreshNow) {
                scope.launch {
                    runCatching { state.market.refresh() }
                    state.showToast(app.tryfolio.i18n.Runde8aTexte.t(if (state.market.error.value == null) "kz.fertig" else "kz.fehler"))
                }
            }
        }

        // Interest on cash: applicable rate, coupling to the ECB deposit rate, custom rate. A choice decouples the interest
        // from the ECB policy rate. The profile only has a row with the applicable rate.
        Column(Modifier.bringIntoViewRequester(zinsStelle)) {
            SectionHeader(S.interestOnCash)
            KeyValueRow(S.wlZinssatz, "${Fmt.pct(settings.interestPct)} ${S.perAnnum}")
            ToggleRow(S.interestAuto, settings.interestAuto) { v ->
                scope.launch { state.settings.update { it.copy(interestAuto = v) }; if (v) state.refreshEcb(force = true) }
            }
            Text(
                if (settings.ecbBps > 0) S.ecbRate(Fmt.pct(settings.ecbBps / 100.0), isoDateText(settings.ecbSince)) else S.ecbNotLoaded,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (settings.interestAuto) ExpandableText(S.erwZinsAuto, Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            // With active ECB coupling the custom rate does not apply: a dash instead of a value that looks like a second interest rate
            KeyValueRow(S.customRate, if (settings.interestAuto) "–" else "${Fmt.pct(settings.interestBps / 100.0)} ${S.perAnnum}", onClick = { editRate = true })
            BpsRow(ZINS_BPS, if (settings.interestAuto) -1 else settings.interestBps,
                labels = ZINS_BPS.map { Fmt.num(it / 100.0, if (it % 100 == 0) 0 else 2) + " %" }) { bps ->
                scope.launch { state.settings.update { it.copy(interestBps = bps, interestAuto = false) } }
            }
            KeyValueRow(S.accruedThisMonth, if (settings.hideBalances) "•••• " + Fmt.symbol else Fmt.parseEuroAmount(account.interestAccrued))
        }

        // [0.90] Cost of capital of the valuation models: equity risk premium and persistence of the excess return in residual income
        Column {
            SectionHeader(app.tryfolio.i18n.Bewertung086Texte.t("set.titel"))
            ToggleRow(
                app.tryfolio.i18n.Bewertung086Texte.t("set.erp.titel"), settings.erpDamodaran,
                hint = app.tryfolio.i18n.Bewertung086Texte.t("set.erp.unter"),
            ) { v -> scope.launch { state.settings.update { it.copy(erpDamodaran = v) } } }
            KeyValueRow(app.tryfolio.i18n.Bewertung086Texte.t("set.omega.titel"), "${settings.residualBleibtProzent} %", hint = app.tryfolio.i18n.Bewertung086Texte.t("set.omega.unter"))
            BpsRow(listOf(80, 90, 100), settings.residualBleibtProzent, labels = listOf("80 %", "90 %", "100 %")) { v ->
                scope.launch { state.settings.update { it.copy(residualBleibtProzent = v) } }
            }
            // [0.90] Target yield of the Bazin price ceiling
            KeyValueRow(app.tryfolio.i18n.Bewertung090Texte.t("set.bazin.titel"), "${settings.bazinZielProzent} %", hint = app.tryfolio.i18n.Bewertung090Texte.t("set.bazin.unter"))
            BpsRow(listOf(5, 6, 7, 8), settings.bazinZielProzent, labels = listOf("5 %", "6 %", "7 %", "8 %")) { v ->
                scope.launch { state.settings.update { it.copy(bazinZielProzent = v) } }
            }
            // [0.90] Deduct stock-based compensation (SBC) from the free cash flow of the models: automatic, always or never
            KeyValueRow(app.tryfolio.i18n.Bewertung090Texte.t("set.sbc.titel"), app.tryfolio.i18n.Bewertung090Texte.t("set.sbc.wert" + settings.sbcModus), hint = app.tryfolio.i18n.Bewertung090Texte.t("set.sbc.unter"))
            BpsRow(listOf(0, 1, 2), settings.sbcModus, labels = listOf(app.tryfolio.i18n.Bewertung090Texte.t("set.sbc.wert0"), app.tryfolio.i18n.Bewertung090Texte.t("set.sbc.wert1"), app.tryfolio.i18n.Bewertung090Texte.t("set.sbc.wert2"))) { v ->
                scope.launch { state.settings.update { it.copy(sbcModus = v) } }
            }
        }

        // [0.85] Multiple portfolios, percent mode, storage and cache management and Wi-Fi-only option
        StorageAndOptionsSection(state) { depotsOffen = true }

        // Self-fetched registry data and where it is available
        SectionHeader(S.erwRegister)
        NavRow(S.imTitel, S.imUntertitel) { registerImport() }
        NavRow(S.saTitel, S.saUntertitel) { oeffnen("selbstabruf") }
        NavRow(S.dqTitel, app.tryfolio.i18n.DatenstandTexte.t("dq.unter")) { oeffnen(DATENQUELLEN) }
        NavRow(app.tryfolio.i18n.DatenstandTexte.t("titel"), app.tryfolio.i18n.DatenstandTexte.t("unter")) { oeffnen(DATENSTAND) }

        SectionHeader(S.erwPp)
        val ppZeilen = remember(account.transactions) { PortfolioPerformance.countOf(account) }
        NavRow(S.ppExport, S.ppExportSub(ppZeilen)) {
            ppSichern("tryfolio-portfolio-performance-" + java.time.LocalDate.now() + ".csv")
        }
        val csvZeilen = remember(account.transactions) { app.tryfolio.engine.BuchungenCsv.countOf(account) }
        NavRow(app.tryfolio.i18n.Steuer0912Texte.t("csv.titel"), app.tryfolio.i18n.Steuer0912Texte.t("csv.unter", csvZeilen.toString())) {
            buchungenSichern("tryfolio-buchungen-mit-steuer-" + java.time.LocalDate.now() + ".csv")
        }
        ExpandableText(app.tryfolio.i18n.Steuer0912Texte.t("csv.hinweis"), Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        ExpandableText(S.ppHinweis, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        val uri = appLinks()
        Text(
            S.ppSeite, style = MaterialTheme.typography.labelMedium, color = signal.link,
            modifier = Modifier.padding(horizontal = 12.dp).textClick(8.dp) { runCatching { uri.openUri("https://www.portfolio-performance.info/") } }.padding(8.dp),
        )
        Spacer(Modifier.height(40.dp))
    }

    if (editRate) {
        // Start at the applicable rate, not at the last stored custom one (914)
        var text by remember { mutableStateOf(Fmt.num(settings.interestPct, 2)) }
        val parsed = parseAmountText(text)
        val valid = parsed != null && parsed >= 0 && parsed <= 20
        AlertDialog(
            onDismissRequest = { editRate = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.customRate) },
            text = {
                OutlinedTextField(
                    value = text, onValueChange = { text = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(6) },
                    label = { Text(S.enterRate) }, singleLine = true, shape = RoundedCornerShape(Radius.field), isError = !valid,
                    supportingText = { Text(app.tryfolio.i18n.Runde8aTexte.t("zs.grenze")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), suffix = { Text("%") },
                )
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    scope.launch { state.settings.update { it.copy(interestBps = kotlin.math.round(parsed!! * 100).toInt(), interestAuto = false) } }
                    editRate = false
                }) { Text(S.save) }
            },
            dismissButton = { TextButton(onClick = { editRate = false }) { Text(S.cancel) } },
        )
    }

    if (depotsOffen) {
        PortfolioSwitcherDialog(state) { depotsOffen = false }
    }

    meldung?.let { msg ->
        AlertDialog(
            onDismissRequest = { meldung = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.exportTitle) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { meldung = null }) { Text(S.ok) } },
        )
    }
}
