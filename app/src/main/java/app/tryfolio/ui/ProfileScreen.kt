package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Backup
import app.tryfolio.data.Lang
import app.tryfolio.engine.Trading
import app.tryfolio.i18n.S
import app.tryfolio.plattform.Plattform
import app.tryfolio.plattform.rememberTextOpener
import app.tryfolio.plattform.rememberTextSaver
import kotlinx.coroutines.launch

// Profile: header with profile circle and wealth, below it all areas as rows.
// Subpages come as a sheet from below. avatarShown reports whether the home page has reached the profile
// completely; until then it shows the moving profile circle itself (see HomePage).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    state: AppState,
    onOpen: (String) -> Unit,
    onNavigate: (String) -> Unit = {},
    onTransfer: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    avatarShown: () -> Boolean = { true },
) {
    val account by state.account.collectAsStateWithLifecycle()
    val valuation by state.valuation.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val scope = rememberCoroutineScope()

    var showReset by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf(false) }
    val hide = settings.hideBalances

    var exportDone by remember { mutableStateOf<String?>(null) }
    var abgleichOffen by remember { mutableStateOf(false) }
    // Save and import via the platform's file dialog (Android: document picker, desktop: file dialog)
    val exportieren = rememberExportWithChoice(state) { text, ok ->
        exportDone = if (ok) state.exportMessage(text.length / 1024 + 1) else S.exportFailed
    }
    val importieren = rememberPortfolioImport(state)

    // The profile is the third page of the home screen (see HomeScreen). A swipe from left to right or the
    // back gesture (desktop: Escape) lead back to where you came from.
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), state = listState) {
        item {
            Row(
                Modifier.padding(start = HomePage.AVATAR_START, end = 20.dp, top = HomePage.AVATAR_TOP_LARGE),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProfileAvatar(
                    initial = settings.ownerName.take(1).ifBlank { "T" }.uppercase(),
                    modifier = Modifier.graphicsLayer { alpha = if (avatarShown()) 1f else 0f },
                ) { editName = true }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f).clickable { editName = true }) {
                    Text(settings.ownerName.ifBlank { S.yourProfile }, style = MaterialTheme.typography.headlineSmall)
                    Text(S.practiceSince(Fmt.date(account.createdAt)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(18.dp))
            Box(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.card))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
            ) {
                Column {
                    Text(S.totalWealth, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (hide) "•••••• " + Fmt.symbol else Fmt.money(valuation.total), style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.currencySwitch(state))
                    Spacer(Modifier.height(10.dp))
                    // Three columns; with a large system font fewer columns, so that no value and no word wraps
                    AdaptiveGrid(spalten = 3, abstandX = 0.dp, abstandY = 8.dp) {
                        Column {
                            Text(S.securities, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(if (hide) "•••• " + Fmt.symbol else Fmt.money(valuation.securities).nonBreaking(), style = MaterialTheme.typography.titleSmall)
                        }
                        Column {
                            Text(S.cash, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(if (hide) "•••• " + Fmt.symbol else Fmt.money(valuation.cash).nonBreaking(), style = MaterialTheme.typography.titleSmall)
                        }
                        Column {
                            Text(S.result, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                if (hide) "••••" else Fmt.signedPct(valuation.profitPct).nonBreaking(),
                                style = MaterialTheme.typography.titleSmall,
                                color = if (hide) MaterialTheme.colorScheme.onSurface else signal.forChange(valuation.profit),
                            )
                        }
                    }
                    // Open bets count toward total wealth: they are listed as their own part so that the sum adds up
                    if (valuation.wetten > 0.005) {
                        Spacer(Modifier.height(10.dp))
                        Text(S.pmOpenBets, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(if (hide) "•••• " + Fmt.symbol else Fmt.money(valuation.wetten), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }

        // Search and data sources directly below the value overview
        item(key = "suche") { SettingsSearch(onNavigate) }
        item(key = "datenquellen") {
            val gesundheit by app.tryfolio.market.Quellen.gesundheit.collectAsStateWithLifecycle()
            val aus by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
            val (an, gesamt) = activeSourceCount(settings, aus, gesundheit, System.currentTimeMillis())
            NavRow(S.dqTitel, app.tryfolio.i18n.QuellenGruppenTexte.t("anzahl", an.toString(), gesamt.toString())) { onNavigate(DATENQUELLEN) }
        }

        // Language and appearance right below the value overview, not only after the settings
        item {
            SectionHeader(S.language)
            SegmentRow(
                listOf(S.languageSystem, S.languageGerman, S.languageEnglish),
                selected = if (settings.languageAuto) 0 else if (settings.language == Lang.DE) 1 else 2,
            ) { i ->
                when (i) {
                    0 -> state.setLanguage(Lang.system(), auto = true)
                    1 -> state.setLanguage(Lang.DE)
                    else -> state.setLanguage(Lang.EN)
                }
            }
            NavRow(S.appearance, S.esSubtitle(designName(settings.appearance), settings.logosFarbig, settings.logoRund)) { onNavigate(ERSCHEINUNGSBILD) }
        }

        // Only what is not already on the home page: orders, savings plans, Analytics, Copytrading and import
        // are tiles, activity, statistics and transfers are in the Cash tab (since 5.92).
        item {
            SectionHeader(S.portfolio)
            NavRow(S.documents) { onNavigate("documents") }
            val stRegel = countryTaxRule(settings.land, settings.steuerSatz)
            NavRow(
                S.taxOverview,
                if (!stRegel.istDe) taxRuleSummary(stRegel)
                else if (settings.allowance > 0) S.allowanceSet(Fmt.fixedEuro(settings.allowance, 0)) else S.allowanceNotSet,
            ) { onNavigate("tax") }
            // Interest on cash is set under Erweitert (advanced); here the applicable rate is shown
            NavRow(S.interestOnCash, "${Fmt.pct(settings.interestPct)} ${S.perAnnum}") { onNavigate(PROFIL_ERWEITERT_ZINS) }
            if (isReinvestmentPossible(state)) {
                ToggleRow(S.wlGlobal, settings.divWiederanlage, S.wlGlobalHinweis) { v -> scope.launch { state.settings.update { it.copy(divWiederanlage = v) } } }
            }
            val geld = { v: Double -> if (hide) "•••• " + Fmt.symbol else Fmt.parseEuroAmount(v) }
            // The app books in euros: in another display currency the number moves with the rate, the euro amount does not
            // [0.90] In a foreign currency with the rate of the booking day (VerkaufTagKurs), not with today's
            Fmt.kaufkursStand
            val zahlen = app.tryfolio.engine.VerkaufTagKurs.expectedPayments(account)
            val gebuchtHinweis = if (Fmt.anzeigeWaehrung != "EUR" && !hide) app.tryfolio.i18n.Runde6Texte.t("gebucht", Fmt.fixedEuro(account.deposited)) else null
            KeyValueRow(S.deposited, geld(zahlen.eingezahlt), hint = gebuchtHinweis)
            if (account.transferredIn > 0) KeyValueRow(S.transferredIn, geld(zahlen.uebernommen))
            KeyValueRow(S.withdrawn, geld(zahlen.ausgezahlt))
        }

        // Everyday settings first: notifications, language, appearance, country and currency. Technical matters like
        // spreads and price fetching are on the advanced subpage, keys under Daten (data). The level of the
        // news notifications and all bells are on the Mitteilungen (notifications) page.
        item {
            SectionHeader(S.profilEinstellungen)
            // Notifications by type on their own page (0.68)
            if (Plattform.mitteilungen) NavRow(
                S.notifications,
                S.mtProfile(settings.notifications, app.tryfolio.engine.Mitteilungsarten.activeOnes(settings, Plattform.aktualisierbar), app.tryfolio.engine.Mitteilungsarten.kindsOf(Plattform.aktualisierbar).size),
            ) { onNavigate(MITTEILUNGEN) }
            // Daily and weekly review
            val rueckblicke by state.rueckblicke.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { state.loadDailyReviews() }
            NavRow(S.rbTitel, reviewProfileLine(rueckblicke?.tage?.size ?: 0, settings)) { onNavigate("rueckblick") }
        }

        // Country, currency and trading hours; which currency is currently displayed
        item { RegionSection(state) }

        item {
            SectionHeader(S.profilSicherheit)
            val sperrArt by state.sperrArt.collectAsStateWithLifecycle()
            NavRow(S.sperreTitel, S.lockStatus(sperrArt)) { onNavigate("sperre") }
            ToggleRow(S.svAusEinstellung, !settings.suchverlaufAus) { v -> state.setSearchHistoryOff(!v) }
            ToggleRow(S.hideBalances, settings.hideBalances) { v -> scope.launch { state.settings.update { it.copy(hideBalances = v) } } }
            // Shaking needs the phone's motion sensor
            if (Plattform.schuetteln) ToggleRow(S.shakeToHide, settings.shakeToHide) { v -> scope.launch { state.settings.update { it.copy(shakeToHide = v) } } }
            if (app.tryfolio.plattform.bildschutzMoeglich) NavRow(S.screenshotsTitel, S.screenshotsOption(settings.screenshots)) { onNavigate("screenshots") }
        }

        item {
            SectionHeader(S.profilDaten)
            NavRow(S.exportPortfolio, S.exportNotizen) { exportieren() }
            NavRow(S.importPortfolio) { importieren() }
            // [0.88] Sync of devices via a folder (ui/AbgleichOrdner.kt)
            if (app.tryfolio.plattform.AbgleichPlattform.verfuegbar) {
                val abStand by state.abgleich.stand.collectAsStateWithLifecycle()
                NavRow(app.tryfolio.i18n.Abgleich0912Texte.t("ab.zeile"), syncLineText(abStand)) { abgleichOffen = true }
            }
            if (Plattform.kursabruf) NavRow(S.zgTitle, S.zgProfileSubtitle(listOf(settings.keyGuardian, settings.keyFinnhub, settings.keyAlphaVantage, settings.keyEodhd, settings.keyMassive, settings.keyTiingo, settings.keyTwelveData, settings.keyDart, settings.keyDeepl, settings.keyRedditId, settings.keyFec, settings.keyUspto, settings.keyDol, settings.keyAgsi, settings.keyEntsoe, settings.keyMetaculus, settings.polyAdresse, settings.keyCourtListener, settings.bskyAppPasswort, settings.keyFinraId, settings.keyErklaerer, settings.flexToken).count { it.isNotBlank() })) {
                onNavigate("zugaenge")
            }
            if (app.tryfolio.plattform.Widgets.verfuegbar) NavRow(S.widgetsTitel) { onNavigate("widgets") }
            // Spreads, price fetching, custom interest rate, registry data and export for Portfolio Performance
            NavRow(S.profilErweitert, S.erwUntertitel) { onNavigate(PROFIL_ERWEITERT) }
        }

        item {
            SectionHeader(S.aboutTitle)
            ExpandableText(S.aboutText, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            NavRow(S.guideTitle) { onNavigate("guide") }
            NavRow(S.lizenzenTitel) { onNavigate(LIZENZEN) }
            NavRow(app.tryfolio.i18n.DatenschutzTexte.text(app.tryfolio.i18n.I18n.lang == Lang.DE, "titel")) { onNavigate(DATENSCHUTZ) }
            KeyValueRow(S.version, app.tryfolio.market.Aktualisierung.FASSUNG)
            CoffeeRow()
            val neu = settings.updateFassung
            if (Plattform.aktualisierbar && settings.updateLink.isNotBlank() &&
                app.tryfolio.market.Aktualisierung.isNewerVersion(neu, app.tryfolio.market.Aktualisierung.FASSUNG)
            ) {
                val uri = appLinks()
                NavRow(S.updRowTitle(neu)) { runCatching { uri.openUri(settings.updateLink) } }
            } else {
                // Old version: even without a response from GitHub and on iOS
                val monate = app.tryfolio.market.Aktualisierung.ageMonthsSince(app.tryfolio.engine.Uhr.nowValue())
                if (app.tryfolio.market.Aktualisierung.ageLevel(monate) > 0) {
                    val uri = appLinks()
                    NavRow(S.staleLine(monate)) { runCatching { uri.openUri(app.tryfolio.market.Quellen.link("releases", "https://github.com/regard2462/Tryfolio/releases")) } }
                }
            }
            // Error report: inconspicuous last row of the About section, also reachable via the settings search
            ErrorReportRow { onNavigate(FEHLERBERICHT) }
            // Reset is set apart in its own group; the dialog asks before deleting
            Spacer(Modifier.height(28.dp))
            SectionHeader(S.reset)
            ActionLineWide(S.resetDepot, danger = true) { showReset = true }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.resetTitle) },
            text = { Text(S.resetText(Fmt.parseEuroAmount(Trading.startingCapital(account), 0))) },
            confirmButton = { TextButton(onClick = { state.reset(Trading.startingCapital(account)); showReset = false }) { Text(S.reset) } },
            dismissButton = { TextButton(onClick = { showReset = false }) { Text(S.cancel) } },
        )
    }

    if (editName) {
        var text by remember { mutableStateOf(settings.ownerName) }
        AlertDialog(
            onDismissRequest = { editName = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.personalData) },
            text = { OutlinedTextField(value = text, onValueChange = { text = it.take(40) }, label = { Text(S.firstName) }, singleLine = true, shape = RoundedCornerShape(Radius.field)) },
            confirmButton = { TextButton(onClick = { scope.launch { state.settings.update { it.copy(ownerName = text.trim()) } }; editName = false }) { Text(S.save) } },
            dismissButton = { TextButton(onClick = { editName = false }) { Text(S.cancel) } },
        )
    }


    if (abgleichOffen) SyncDialog(state) { abgleichOffen = false }
    exportDone?.let { msg ->
        AlertDialog(
            onDismissRequest = { exportDone = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.exportTitle) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { exportDone = null }) { Text(S.ok) } },
        )
    }

}

// Page for supporting the app on Buy Me a Coffee.
const val KAFFEE_LINK = "https://buymeacoffee.com/regard2462"

// Row with a drawn coffee cup on a yellow background; opens the page in the browser.
@Composable
private fun CoffeeRow() {
    val uri = appLinks()
    Row(
        Modifier.fillMaxWidth().clickable { runCatching { uri.openUri(KAFFEE_LINK) } }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(36.dp)) {
            val dunkel = androidx.compose.ui.graphics.Color(0xFF1A1A1A)
            drawCircle(androidx.compose.ui.graphics.Color(0xFFFFDD00))
            val w = size.width
            val strich = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.07f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            // Cup
            drawRoundRect(dunkel, topLeft = androidx.compose.ui.geometry.Offset(w * 0.26f, w * 0.42f),
                size = androidx.compose.ui.geometry.Size(w * 0.38f, w * 0.32f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.08f))
            // Handle
            drawArc(dunkel, startAngle = -90f, sweepAngle = 180f, useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(w * 0.56f, w * 0.47f), size = androidx.compose.ui.geometry.Size(w * 0.18f, w * 0.18f), style = strich)
            // Steam
            drawLine(dunkel, androidx.compose.ui.geometry.Offset(w * 0.38f, w * 0.24f), androidx.compose.ui.geometry.Offset(w * 0.38f, w * 0.34f), strokeWidth = w * 0.06f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(dunkel, androidx.compose.ui.geometry.Offset(w * 0.50f, w * 0.22f), androidx.compose.ui.geometry.Offset(w * 0.50f, w * 0.34f), strokeWidth = w * 0.06f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(S.kaffeeTitel, style = MaterialTheme.typography.titleSmall)
        }
    }
}
