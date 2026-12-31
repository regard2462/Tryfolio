package app.tryfolio.ui

import kotlinx.coroutines.flow.first

import androidx.compose.runtime.snapshotFlow

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.ChartSprung
import app.tryfolio.i18n.S
import app.tryfolio.plattform.KnowledgeScreen
import app.tryfolio.plattform.BackGesture
import kotlinx.coroutines.CancellationException

// No tab bar: portfolio, cash and profile lie side by side on the home page (see HomeScreen).
// All subpages lie in their own stack above it, come from below and can be swiped away downwards.
// The home page stays composed, so that it is there immediately when swiping away and the page follows the finger.
// The stack spans the whole screen; each page keeps the system bars clear itself (PageFrame).
@Composable
fun AppNav(state: AppState) {
    // The lock screen lies over the app; pages and inputs below are preserved
    val gesperrt by state.gesperrt.collectAsStateWithLifecycle()
    // [0.86 return] Cards that come back after opening from the recent apps wait for unlocking
    androidx.compose.runtime.SideEffect { RueckkehrMemo.frei = !gesperrt }
    // Web pages open in the app's viewer (AppLinks, 0.68)
    AppLinks { androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        // When locked, the app stays composed but is unreachable for screen readers and keyboard
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxSize().then(if (gesperrt) Modifier.clearAndSetSemantics {}.focusProperties { canFocus = false } else Modifier),
        ) { AppNavContent(state) }
        if (gesperrt) LockOverlay(state)
    } }
}

@Composable
private fun AppNavContent(state: AppState) {
    val stapel = rememberPageStack()
    // [0.86 return] Remember the pages of the stack and rebuild them after opening from the recent apps
    LaunchedEffect(stapel) { for (r in RueckkehrMemo.takePendingRoutes()) if (stapel.leer || stapel.topEntry()?.route != r) stapel.openResource(r) }
    LaunchedEffect(stapel) {
        snapshotFlow { stapel.eintraege.filter { !it.geht && it.route != "guide" }.map { it.route } }.collect { RueckkehrMemo.reportRoutes(it) }
    }
    // Sheets of the home page come back after a page opened from them
    CompositionLocalProvider(LocalEbene provides stapel.heimEbene) { AppNavStack(state, stapel) }
}

@Composable
private fun AppNavStack(state: AppState, stapel: Seitenstapel) {
    val zustaende = rememberSaveableStateHolder()
    val snackbar = remember { SnackbarHostState() }
    val toast by state.toast.collectAsStateWithLifecycle()
    val saveError by state.store.error.collectAsStateWithLifecycle()
    var transfer by rememberSaveable { mutableStateOf<String?>(null) }
    val sperrArt by state.sperrArt.collectAsStateWithLifecycle()
    app.tryfolio.plattform.PreviewProtection(sperrArt != null)
    // Block screenshots in the whole app if set in the profile
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    app.tryfolio.plattform.ScreenshotProtection(einstellungen.screenshots == app.tryfolio.data.Bildschirmfotos.GESPERRT)
    var analytics by rememberSaveable { mutableStateOf(false) }
    // Page and tool of Analytics, so that the sheet comes back exactly the same after a page opened from it
    var analyticsSeite by rememberSaveable { mutableStateOf(0) }
    var analyticsWerkzeug by rememberSaveable { mutableStateOf<String?>(null) }
    val analyticsRueck = rememberReturnState()

    LaunchedEffect(toast) {
        // Confirmations with content (quantity, price, note on the order) stay for ten seconds and can be swiped away
        toast?.let {
            val lang = it.length > 30
            snackbar.showSnackbar(it, withDismissAction = lang, duration = if (lang) androidx.compose.material3.SnackbarDuration.Long else androidx.compose.material3.SnackbarDuration.Short)
            state.clearToast()
        }
    }
    // [0.78] Sync with the Flex report: process, preview and confirmation
    FlexSyncDialog(state) { stapel.openResource("zugaenge") }
    LaunchedEffect(saveError) {
        saveError?.let { snackbar.showSnackbar(S.error(it, "")) }
    }

    // „derivat:<id>“ opens the derivatives page (options from copy trading)
    val openInstrument: (String) -> Unit = { if (it.startsWith(SEITEN_PRAEFIX)) stapel.openResource(it.removePrefix(SEITEN_PRAEFIX)) else if (it.startsWith(WIRKUNG_PRAEFIX)) stapel.openResource("wirkung/" + it.removePrefix(WIRKUNG_PRAEFIX)) else if (it.startsWith(DERIVAT_ROUTE)) stapel.openResource("derivative/" + it.removePrefix(DERIVAT_ROUTE)) else stapel.openResource("instrument/$it") }
    val openDerivative: (String) -> Unit = { stapel.openResource("derivative/$it") }

    // Tap on a widget: open the page, with app lock only after unlocking
    val sprungziel by state.sprungziel.collectAsStateWithLifecycle()
    val gesperrt by state.gesperrt.collectAsStateWithLifecycle()
    LaunchedEffect(sprungziel, gesperrt) {
        val z = sprungziel ?: return@LaunchedEffect
        if (gesperrt) return@LaunchedEffect
        state.consumeJumpTarget()
        analytics = false
        analyticsRueck.forgetAll()
        // Analytics is a sheet above the home page, everything else a page of the stack
        // A widget tap starts fresh: close open pages, otherwise e.g. a country sheet (own window) stays above the target
        val oben = stapel.topEntry()
        stapel.offen.filter { it !== oben || it.route != z }.forEach { stapel.closeIt(it) }
        if (z == "depot") {
            // The home page (portfolio) lies under the stack and is visible after closing
        } else if (z == app.tryfolio.data.WidgetZiel.ANALYTICS) analytics = true
        // analytics/<Werkzeug>: Analytics with the tool opened (firm ranking, Portfolio Performance)
        else if (z.startsWith(app.tryfolio.data.WidgetZiel.ANALYTICS + "/")) { analytics = true; analyticsSeite = 2; analyticsWerkzeug = z.substringAfter('/'); reopenBundle(analyticsWerkzeug) }
        else if (z.startsWith("copytrading/")) { CopyStart.setTo(z); stapel.openResource("copytrading") }
        else if (oben?.route != z) stapel.openResource(z)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar, Modifier.navigationBarsPadding()) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().onSizeChanged { stapel.hoehe = it.height.toFloat() }) {
            // The home page always stays composed; when covered, it is not drawn. It keeps the system bars
            // clear and clips what protrudes above: the header scrolls away under the status bar instead of
            // into it.
            val startSichtbar = stapel.isShown(-1)
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (startSichtbar) 1f else 0f }
                    .then(if (stapel.leer) Modifier else Modifier.clearAndSetSemantics {})
                    .systemBarsPadding()
                    .clipToBounds(),
            ) {
                HomeScreen(
                    state = state,
                    onOpen = openInstrument,
                    onOpenDerivative = openDerivative,
                    onOpenActivity = { stapel.openResource("activity") },
                    onSearch = { stapel.openResource("search") },
                    onOpenOrders = { stapel.openResource("orders") },
                    onOpenImport = { stapel.openResource("import") },
                    onOpenNews = { stapel.openResource("news") },
                    onOpenCopy = { stapel.openResource(CopyRouten.START) },
                    onOpenPredict = { stapel.openResource(PmRouten.START) },
                    onOpenKnowledge = { stapel.openResource("knowledge") },
                    onOpenAnalytics = { analytics = true },
                    onOpenMaerkte = { stapel.openResource(MAERKTE_ROUTE) },
                    onOpenFinder = { stapel.openResource(AKTIENFINDER_ROUTE) },
                    onTransfer = { transfer = it },
                    onProfileNavigate = { dest ->
                        // From the profile as from the portfolio: Analytics as a sheet, everything else as a page from below
                        when (dest) {
                            "analytics" -> analytics = true
                            else -> stapel.openResource(dest)
                        }
                    },
                )
            }

            // Back (button or gesture of the system): the top page slides out. With preview it follows the
            // progress of the gesture; without preview it runs out as with the arrow. Registered after the home page
            // and before the pages: pages with their own back (import, quick guide, financial knowledge) take precedence, the
            // back of the home page (from the profile to the origin) only comes into play with an empty stack.
            BackGesture(enabled = !stapel.leer) { fortschritt ->
                val e = stapel.topEntry() ?: return@BackGesture
                try {
                    fortschritt.collect { stapel.previewOf(e, it) }
                    stapel.closeIt(e)
                } catch (abbruch: CancellationException) {
                    stapel.cancelPreview(e)
                }
            }

            // Below a page from a sheet of the home page, the image of the sheet lies ready and is only
            // drawn when the page moves. So the page follows the finger as soon as the gesture starts.
            if (stapel.heimBilder.isNotEmpty()) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (stapel.isUncovered(-1)) 1f else 0f }) {
                    stapel.heimBilder.forEach { (k, bild) -> key(k) { bild() } }
                }
            }

            val oberste = stapel.topEntry()
            val fokusManager = LocalFocusManager.current
            LaunchedEffect(oberste?.id, analytics, transfer) {
                fokusManager.clearFocus(force = true)
                TippRuecksetzer.trigger()
            }
            stapel.eintraege.forEachIndexed { index, eintrag ->
                key(eintrag.id) {
                    zustaende.SaveableStateProvider(eintrag.id) {
                        PageFrame(
                            eintrag = eintrag,
                            ebene = remember(eintrag) { stapel.holderLevel(eintrag) },
                            sichtbar = stapel.isShown(index),
                            oben = eintrag === oberste,
                            grund = MaterialTheme.colorScheme.background,
                        ) {
                            PageContent(
                                route = eintrag.route,
                                state = state,
                                oeffnen = { stapel.openResource(it) },
                                zurueck = { stapel.closeIt(eintrag) },
                                openInstrument = openInstrument,
                                openDerivative = openDerivative,
                                einzahlen = { transfer = "deposit" },
                            )
                        }
                    }
                    // Saved state of a page (scroll position, inputs) ends with it
                    DisposableEffect(Unit) {
                        onDispose { if (stapel.eintraege.none { it.id == eintrag.id }) zustaende.removeState(eintrag.id) }
                    }
                }
            }
        }
    }

    transfer?.let { initial ->
        TransferSheet(state = state, onDismiss = { transfer = null }, initial = initial.ifBlank { null })
    }
    // Urgent notes of the source bundle (since 5.92)
    SourceNoticeDialog()
    SourceConsentNote(state)
    LogoConsentNote(state)
    WatchlistChoiceDialog(state)
    val einstellungenAlter by state.settingsFlow.collectAsStateWithLifecycle()
    AppAgeDialog(!app.tryfolio.plattform.Plattform.aktualisierbar || einstellungenAlter.updateHinweis)
    if (analytics) {
        ReturnableSheet("analytics", analyticsRueck) { AnalyticsSheet(
            state,
            onDismiss = { analytics = false; analyticsSeite = 0; analyticsWerkzeug = null; analyticsRueck.forgetAll(); BlattMerker.forgetAll("analytics") },
            onOpen = { analyticsRueck.leave(); openInstrument(it) },
            seite = analyticsSeite, onSeite = { analyticsSeite = it },
            werkzeug = analyticsWerkzeug, onWerkzeug = { analyticsWerkzeug = it },
            sofort = analyticsRueck.sofort,
        ) }
        SheetSnapshot(analyticsRueck, "analytics") { AnalyticsPage(state, analyticsSeite, analyticsWerkzeug) }
    }
}

// Content of a page of the stack by its route (e.g. "instrument/AAPL").
@Composable
private fun PageContent(
    route: String,
    state: AppState,
    oeffnen: (String) -> Unit,
    zurueck: () -> Unit,
    openInstrument: (String) -> Unit,
    openDerivative: (String) -> Unit,
    einzahlen: () -> Unit,
) {
    if (requires13107(route)) {
        val s by state.settingsFlow.collectAsStateWithLifecycle()
        if (!s.ok13107) { Confirmation13107(state, zurueck); return }
    }
    when {
        route == "search" -> SearchScreen(state = state, onOpen = openInstrument, onBack = zurueck, onDiscover = oeffnen)
        // activity/handel: activity with the filter Handel
        route == "activity" || route == AKTIVITAET_HANDEL -> ActivityScreen(state = state, onOpen = openInstrument, onBack = zurueck, onOpenDerivative = openDerivative, onDeposit = einzahlen, startFilter = if (route == AKTIVITAET_HANDEL) 1 else 0)
        route == "plans" -> OrdersScreen(state, onBack = zurueck, onOpen = openInstrument, onOpenDerivative = openDerivative, onSearch = { oeffnen("search") }, startSeite = 1)
        route == "orders" -> OrdersScreen(state, onBack = zurueck, onOpen = openInstrument, onOpenDerivative = openDerivative, onSearch = { oeffnen("search") })
        route == "alerts" -> NotificationsScreen(state, onBack = zurueck, oeffnen = oeffnen)
        route == "tax" -> TaxScreen(state, onBack = zurueck)
        route == "documents" -> DocumentsScreen(state, onBack = zurueck)
        route == "import" -> ImportScreen(state, onBack = zurueck, onOpen = openInstrument)
        route == "knowledge" -> {
            LaunchedEffect(Unit) { runCatching { state.loadLearningExamples() } }
            KnowledgeScreen(onBack = zurueck)
        }
        // depotverlauf/verkaeufe: portfolio history at the section „Abgeschlossene Verkaeufe“
        route == "depotverlauf" || route == DEPOTVERLAUF_VERKAEUFE -> PortfolioHistoryScreen(state, onBack = zurueck, onOpen = openInstrument, startAbschnitt = if (route == DEPOTVERLAUF_VERKAEUFE) "markt" else null)
        route == "news" || route.startsWith("news/branche/") || route.startsWith("nachricht/") || route.startsWith("nachrichten/") -> NewsScreen(
            state, onBack = zurueck, onZugaenge = { oeffnen("zugaenge") }, onRueckblick = { oeffnen("rueckblick") },
            onOpen = { oeffnen("instrument/$it") }, startKennung = route.substringAfter("nachricht/", "").takeIf { route.startsWith("nachricht/") }?.ifBlank { null },
            startSammel = route.substringAfter("nachrichten/", "").takeIf { route.startsWith("nachrichten/") }?.ifBlank { null },
            onMitteilungen = { oeffnen(MITTEILUNGEN) }, oeffnen = oeffnen,
            startBranche = route.substringAfter("news/branche/", "").takeIf { route.startsWith("news/branche/") }?.ifBlank { null },
        )
        route == "zugaenge" -> AccessKeysScreen(state, onBack = zurueck, oeffnen = oeffnen)
        route == Anstossen.ROUTE -> ConnectSourcesScreen(state, onBack = zurueck, oeffnen = oeffnen)
        route == "sperre" -> LockSettingsScreen(state, onBack = zurueck)
        route == "screenshots" -> ScreenshotsScreen(state, onBack = zurueck)
        route == ERSCHEINUNGSBILD -> AppearanceScreen(state, onBack = zurueck)
        route == "widgets" -> WidgetsScreen(state, onBack = zurueck)
        route == "rueckblick" -> ReviewScreen(state, onBack = zurueck, onOpen = openInstrument)
        route == MITTEILUNGEN -> NotificationsScreen(state, onBack = zurueck, oeffnen = oeffnen)
        // Heatmap alone: target of the widgets „Schnellzugriff“ and „Heatmap“ (heatmap/<Quelle>/<Zeitraum>)
        route == "heatmap" || route.startsWith("heatmap/") -> {
            val teile = route.split('/')
            HeatmapScreen(
                state, onBack = zurueck, onOpen = openInstrument,
                startQuelle = teile.getOrNull(1)?.ifBlank { null }, startZeitraum = teile.getOrNull(2)?.toIntOrNull() ?: 0, oeffnen = oeffnen,
            )
        }
        route == MAERKTE_ROUTE -> MarketsScreen(state, onBack = zurueck, onOpen = openInstrument, oeffnen = oeffnen)
        // Targets of the category widgets: maerkte/<Reiter> (trends, movements, outlook)
        route.startsWith("$MAERKTE_ROUTE/") -> MarketsScreen(state, onBack = zurueck, onOpen = openInstrument, oeffnen = oeffnen, startReiter = route.substringAfter('/').substringBefore('/'), startAbschnitt = route.substringAfter('/').substringAfter('/', "").ifBlank { null })
        // Targets of the widgets „Stimmung“ (tab Stimmung) and „Globus“ (tab Globus)
        route == "marktphase" -> MarketsScreen(state, onBack = zurueck, onOpen = openInstrument, oeffnen = oeffnen, startReiter = "stimmung")
        route == "globus/engpaesse" -> MarketsScreen(state, onBack = zurueck, onOpen = openInstrument, oeffnen = oeffnen, startReiter = "globus", startEbene = "ENGPAESSE")
        route == "globus" -> MarketsScreen(state, onBack = zurueck, onOpen = openInstrument, oeffnen = oeffnen, startReiter = "globus")
        // [0.77] globus/<Ebene>[/<Abschnitt>]: layer of the globe (growth, inflation, chokepoints, ...), section below it (world situation)
        route.startsWith("globus/") -> route.split('/').let { t ->
            MarketsScreen(state, onBack = zurueck, onOpen = openInstrument, oeffnen = oeffnen, startReiter = "globus", startEbene = t.getOrNull(1), startAbschnitt = t.getOrNull(2))
        }
        // [0.73] Country sheet of a country (alpha-2), situation, impact network
        route.startsWith("land/") -> MarketsScreen(state, onBack = zurueck, onOpen = openInstrument, oeffnen = oeffnen, startReiter = "globus", startLand = route.removePrefix("land/"))
        route == "lagebild" -> MarketsScreen(state, onBack = zurueck, onOpen = openInstrument, oeffnen = oeffnen, startReiter = "lage")
        route == "wirkung" -> ImpactNetworkScreen(state, null, onBack = zurueck, onOpen = openInstrument, oeffnen = oeffnen)
        route.startsWith("wirkung/") -> ImpactNetworkScreen(state, route.removePrefix("wirkung/"), onBack = zurueck, onOpen = openInstrument, oeffnen = oeffnen)
        route == "netz" -> LinkagesScreen(state, null, onBack = zurueck, onOpen = openInstrument)
        route.startsWith("netz/") -> LinkagesScreen(state, route.removePrefix("netz/"), onBack = zurueck, onOpen = openInstrument)
        route == AKTIENFINDER_ROUTE -> StockFinderScreen(state, onBack = zurueck, onOpen = openInstrument, oeffnen = oeffnen)
        route == RADAR_ROUTE -> { remember(route) { openFinderRadar(); route }; StockFinderScreen(state, onBack = zurueck, onOpen = openInstrument, oeffnen = oeffnen) }
        route.startsWith("chart/") -> ChartSprung.readFrom(route).let { (kuerzel, muster) -> ProChartScreen(state, kuerzel, onBack = zurueck, sprung = muster) }
        route.startsWith("kennzahlvergleich/") -> MetricComparisonScreen(state, route.removePrefix("kennzahlvergleich/"), onBack = zurueck, onOpen = openInstrument)
        route == CopyRouten.START -> CopytradingScreen(state, onBack = zurueck, oeffnen = oeffnen)
        route == PmRouten.START -> PredictionScreen(state, onBack = zurueck, oeffnen = oeffnen)
        route.startsWith("pm-w/") -> PredictionScreen(state, onBack = zurueck, oeffnen = oeffnen, wert = PmRouten.assetSymbolFromRoute(route))
        route.startsWith("pm-e/") -> {
            val (quelle, id) = PmRouten.partsOf(route)
            PredictionEventScreen(state, quelle, id, onBack = zurueck)
        }
        route.startsWith("copy-k/") -> CongressPersonScreen(state, CopyRouten.keyOf(route), onBack = zurueck, onOpen = openInstrument)
        route.startsWith("copy-i/") -> InvestorScreen(state, route.removePrefix("copy-i/"), onBack = zurueck, onOpen = openInstrument)
        route.startsWith("copy-n/") -> SenatorScreen(state, CopyRouten.keyOf(route), onBack = zurueck, onOpen = openInstrument)
        route.startsWith("copy-r/") -> GovernmentScreen(state, route.removePrefix("copy-r/"), onBack = zurueck, onOpen = openInstrument, oeffnen = oeffnen)
        route.startsWith("copy-o/") -> OgePersonScreen(state, route.removePrefix("copy-o/"), onBack = zurueck, onOpen = openInstrument)
        route.startsWith(WEISHEIT_ROUTE) -> WisdomScreen(state, route.removePrefix(WEISHEIT_ROUTE), onBack = zurueck)
        route == "selbstabruf" -> SelfFetchScreen(state, onBack = zurueck)
        route == DATENQUELLEN -> DataSourcesScreen(state, onBack = zurueck, oeffnen = oeffnen)
        route == DATENSTAND -> DataStatusScreen(state, onBack = zurueck, oeffnen = oeffnen)
        route == LIZENZEN -> LicensesScreen(onBack = zurueck)
        route == DATENSCHUTZ -> PrivacyScreen(onBack = zurueck, oeffnen = oeffnen)
        route == FEHLERBERICHT -> ErrorReportScreen(state, onBack = zurueck)
        route == PROFIL_ERWEITERT || route == PROFIL_ERWEITERT_ZINS -> AdvancedProfileScreen(state, onBack = zurueck, zuZins = route == PROFIL_ERWEITERT_ZINS, oeffnen = oeffnen)
        route == CopyRouten.TRUTH -> TruthScreen(state, onBack = zurueck)
        route.startsWith("copy-v/") -> PortfolioComparisonScreen(state, route.removePrefix("copy-v/"), onBack = zurueck)
        route == CopyRouten.GLOCKEN -> NotificationsScreen(state, onBack = zurueck, zuGlocken = true, oeffnen = oeffnen)
        route == CopyRouten.KONGRESS_KAUFT -> CongressBuyingScreen(state, onBack = zurueck, onOpen = openInstrument)
        route == CopyRouten.RANGLISTE -> RankingScreen(state, onBack = zurueck, oeffnen = oeffnen)
        route == CopyRouten.KONGRESS_FLOW -> CongressFlowScreen(state, onBack = zurueck)
        route == CopyRouten.WIRKT_DAS -> DoesItWorkScreen(state, onBack = zurueck, oeffnen = oeffnen)
        route == CopyRouten.KONVERGENZ -> ConvergenceScreen(state, onBack = zurueck, oeffnen = oeffnen)
        route.startsWith("copy-ue/") -> CopyOverviewScreen(state, route.removePrefix("copy-ue/"), onBack = zurueck, onOpen = openInstrument)
        route.startsWith("copy-s/") -> StrategyScreen(state, route.removePrefix("copy-s/"), onBack = zurueck, onOpen = openInstrument)
        route == "guide" -> {
            val settings by state.settingsFlow.collectAsStateWithLifecycle()
            GuideScreen(initial = settings.ownerName, state = state) { zurueck() }
        }
        route.startsWith("instrument/" + app.tryfolio.engine.ImportAnleihen.PRAEFIX) -> OwnBondScreen(route.removePrefix("instrument/"), onBack = zurueck, state = state)
        route.startsWith("instrument/" + app.tryfolio.market.Symbols.ANLEIHE_PRAEFIX) -> BondScreen(state = state, symbol = route.removePrefix("instrument/"), onBack = zurueck)
        route.startsWith("instrument/") -> InstrumentScreen(state = state, symbol = route.removePrefix("instrument/"), onBack = zurueck, onOpenDerivative = openDerivative, onOpenRoute = oeffnen)
        route.startsWith("derivate/") -> {
            // derivate/L/SYMBOL or derivate/S/SYMBOL: derivatives overview, long or short preset
            val rest = route.removePrefix("derivate/")
            DerivativesPage(state, rest.substringAfter('/'), onBack = zurueck, onPick = openDerivative, initialLong = rest.substringBefore('/') != "S")
        }
        route.startsWith("derivative/") -> {
            val id = route.removePrefix("derivative/")
            DerivativeScreen(
                state = state, id = id, onBack = zurueck,
                onOpenUnderlying = { state.findDerivative(id)?.let { d -> openInstrument(d.underlying) } },
                onOpenDerivative = openDerivative,
            )
        }
        route.startsWith("discover/") -> DiscoverPage(route, state, onBack = zurueck, onOpen = openInstrument, oeffnen = oeffnen)
    }
}
