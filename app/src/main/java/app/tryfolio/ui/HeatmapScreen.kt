package app.tryfolio.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import app.tryfolio.plattform.mouseSwipe
import kotlinx.coroutines.launch
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.mutableFloatStateOf
import app.tryfolio.plattform.BackButtonHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.HeatmapQuelle
import app.tryfolio.engine.Treemap
import app.tryfolio.data.Range
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.unit.Constraints
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import kotlinx.coroutines.delay
import kotlin.math.abs
import app.tryfolio.engine.HeatmapBeschriftung
import app.tryfolio.engine.HeatmapGruppenName
import app.tryfolio.engine.HeatmapZoomLage
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n

// Indices in the heatmap's selection, in this order, as far as the catalog knows their members.
private val HEATMAP_INDIZES = listOf(
    "DAX", "MDAX", "TECDAX", "SDAX", "SP500", "NDX", "DJIA", "ESTX50", "FTSE100", "CAC40", "SMI", "AEX", "IBEX35",
    "FTSEMIB", "ATX", "OMXS30", "OMXC25", "OMXH25", "OBX", "NIKKEI225",
)

// Indices of the heatmap that the catalog knows, those of the chosen country first (also for the widget's setting).
fun heatmapIndexList(): List<String> {
    val vorhanden = Catalog.get().aktien.flatMapTo(HashSet()) { it.x }
    return app.tryfolio.engine.HeatmapLand.putInOrder(HEATMAP_INDIZES.filter { it in vorhanden }, app.tryfolio.engine.Regionen.aktuell)
}

// Periods of the heatmap (since 5.92) as for the portfolio chart, in calendar days like Branchentrends.ZEITRAEUME; also for the widget.
val HEATMAP_ZEITRAEUME = listOf(Range.D1, Range.W1, Range.M1, Range.M3, Range.M6, Range.Y1)

// Heatmap: area by market value (portfolio by position value, watchlist equal size), color by the change in the
// chosen period (1D to 1Y). Selection: whole stock market, portfolio, watchlist and the indices of the catalog, optionally
// grouped by sector or world region. startQuelle and startZeitraum: the selection with which a tap on the
// widget opens the page.
@Composable
fun HeatmapScreen(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit, startQuelle: String? = null, startZeitraum: Int = 0, oeffnen: (String) -> Unit = {}) {
    val quellen = heatmapSources(state)
    // Portfolio, watchlist and indices are pages to swipe between; the pills show where one is
    var gemerkt by rememberSaveable { mutableStateOf(startQuelle ?: HeatmapQuelle.MARKT) }
    var startOffen by rememberSaveable { mutableStateOf(startQuelle) }
    var gruppiert by rememberSaveable { mutableStateOf(HeatmapGruppe.KEINE) }
    var zeitraum by rememberSaveable { mutableIntStateOf(startZeitraum.coerceIn(0, HEATMAP_ZEITRAEUME.size - 1)) }
    val pager = rememberPagerState(initialPage = quellen.indexOf(gemerkt).coerceAtLeast(0)) { quellen.size }
    val scope = rememberCoroutineScope()
    // Jump to the source from the widget as soon as it is in the selection
    LaunchedEffect(quellen) {
        val z = startOffen ?: return@LaunchedEffect
        val i = quellen.indexOf(z)
        if (i >= 0) { pager.scrollToPage(i); startOffen = null }
    }
    // If the user swipes themselves, their own choice applies
    LaunchedEffect(pager) { snapshotFlow { pager.isScrollInProgress }.collect { if (it) startOffen = null } }
    LaunchedEffect(pager, quellen) { snapshotFlow { pager.currentPage }.collect { i -> if (startOffen == null) quellen.getOrNull(i)?.let { gemerkt = it } } }
    val dismiss = rememberSwipeDownDismiss(onBack)
    // Sources whose area is currently zoomed in; only there does dragging belong to the heatmap
    val gezoomt = remember { mutableStateMapOf<String, Boolean>() }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss)) {
        var bildOffen by remember { mutableStateOf(false) }
        var gross by rememberSaveable { mutableStateOf(false) }
        val rueck = rememberReturnState()
        ScreenHeader(S.heatmap, null, onBack, trailing = {
            // Heatmap as image: the chosen page in the chosen period and with the chosen grouping
            ImageExportButton(app.tryfolio.i18n.BildVorschauTexte.t("heat.knopf")) { bildOffen = true }
            HeatmapFullscreenButton { gross = true }
        })
        if (gross && !rueck.wartet) HeatmapFullscreen(
            state, quellen.getOrElse(pager.currentPage) { HeatmapQuelle.MARKT }, gruppiert, zeitraum,
            onOpen = { rueck.leave(); onOpen(it) }, oeffnen = { rueck.leave(); oeffnen(it) }, onZu = { gross = false; rueck.forgetAll() },
        )
        if (bildOffen) ImageExportDialog(
            schluessel = null, onZu = { bildOffen = false }, onFehler = { state.showToast(S.exportFailed) },
            createExport = {
                val q = quellen.getOrElse(pager.currentPage) { HeatmapQuelle.MARKT }
                heatmapExportPage(state, q, S.heatmap + "  " + heatmapSourceTitle(q), zeitraum, gruppiert)
            },
        )
        // The white pill glides along when swiping, the bar scrolls along
        val wm = rememberTabWidgetMenu(state) { i -> quellen.getOrNull(i)?.let { app.tryfolio.data.WidgetVorgabe.heatmapFor(it, zeitraum) } }
        TrackingTabs(
            quellen.size, pager,
            titel = { i -> heatmapSourceTitle(quellen[i]) },
            modifier = Modifier.padding(vertical = 6.dp),
            langDruecken = wm.langDruecken, menue = { i -> wm.openTabMenu(i) },
        ) { scope.launch { pager.animateScrollToPage(it) } }
        GroupPills(gruppiert) { gruppiert = it }
        PeriodChoice(zeitraum) { zeitraum = it }
        HorizontalPager(state = pager, beyondViewportPageCount = 1, modifier = Modifier.fillMaxWidth().weight(1f).swipeLock { gezoomt[quellen.getOrNull(pager.currentPage)] == true }.mouseSwipe(pager), key = { quellen.getOrElse(it) { "$it" } }) { i ->
            HeatmapPage(state, quellen[i], gruppiert, zeitraum, onOpen, oeffnen) { gezoomt[quellen[i]] = it }
        }
        HeatmapLegend(zeitraum, Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 20.dp))
    }
}

// Button next to the image export: opens the heatmap in full screen (as for the stock finder's quadrant).
@Composable
private fun HeatmapFullscreenButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            Icons.Filled.OpenInFull, if (I18n.lang == Lang.DE) "Vollbild" else "Full screen",
            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp),
        )
    }
}

// Full screen: the heatmap of the chosen source with grouping and period of the page, with zoom and panning; a tap
// on a tile opens the stock. In landscape it fills the whole width.
@Composable
private fun HeatmapFullscreen(
    state: AppState, quelle: String, gruppiert: String, zeitraum: Int,
    onOpen: (String) -> Unit, oeffnen: (String) -> Unit, onZu: () -> Unit,
) {
    Dialog(onDismissRequest = onZu, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onZu) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
                    Text(
                        S.heatmap + "  " + heatmapSourceTitle(quelle), style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    HeatmapPage(state, quelle, gruppiert, zeitraum, onOpen, oeffnen, mitBeitrag = false) {}
                }
                HeatmapLegend(zeitraum, Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 8.dp))
            }
        }
    }
}

// Period as for the portfolio chart, without its own heading.
@Composable
private fun PeriodChoice(zeitraum: Int, onWahl: (Int) -> Unit) {
    RangeSelector(
        HEATMAP_ZEITRAEUME, selected = HEATMAP_ZEITRAEUME.getOrNull(zeitraum),
        onSelect = { r -> onWahl(HEATMAP_ZEITRAEUME.indexOf(r).coerceAtLeast(0)) },
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}

@Composable
private fun heatmapSources(state: AppState): List<String> {
    val account = state.account.collectAsStateWithLifecycle()
    val valuation = state.valuation.collectAsStateWithLifecycle()
    val indizes = remember { heatmapIndexList() }
    // Prices change the valuation continuously; it is only rebuilt when portfolio or watchlist gain or lose entries
    val hatDepot by remember { derivedStateOf { valuation.value.positions.any { !it.position.isDerivative } } }
    val hatWatchlist by remember { derivedStateOf { account.value.watchlist.isNotEmpty() } }
    return remember(hatDepot, hatWatchlist, indizes) {
        buildList {
            add(HeatmapQuelle.MARKT)
            if (hatDepot) add(HeatmapQuelle.DEPOT)
            if (hatWatchlist) add(HeatmapQuelle.WATCHLIST)
            addAll(indizes)
        }
    }
}

// Name of a source of the heatmap, also for the widget.
fun heatmapSourceTitle(q: String): String = when (q) {
    HeatmapQuelle.MARKT -> S.heatmapMarkt; HeatmapQuelle.DEPOT -> S.heatmapDepot; HeatmapQuelle.WATCHLIST -> S.watchlist
    else -> Catalog.indexName(q)
}

// Heatmap as a tab of the Markets page; the neighboring source is preloaded. Sources switch only by tapping the tab,
// a swipe goes to the page's pager (to the neighboring Globe tab, 0.69).
@Composable
fun HeatmapTab(state: AppState, onOpen: (String) -> Unit, oeffnen: (String) -> Unit = {}, aktiv: Boolean = true) {
    val quellen = heatmapSources(state)
    var gemerkt by rememberSaveable { mutableStateOf(HeatmapQuelle.MARKT) }
    var gruppiert by rememberSaveable { mutableStateOf(HeatmapGruppe.KEINE) }
    var zeitraum by rememberSaveable { mutableIntStateOf(0) }
    val pager = rememberPagerState(initialPage = quellen.indexOf(gemerkt).coerceAtLeast(0)) { quellen.size }
    val scope = rememberCoroutineScope()
    val gezoomt = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(pager, quellen) { snapshotFlow { pager.currentPage }.collect { i -> quellen.getOrNull(i)?.let { gemerkt = it } } }
    Column(Modifier.fillMaxSize()) {
        val wm = rememberTabWidgetMenu(state) { i -> quellen.getOrNull(i)?.let { app.tryfolio.data.WidgetVorgabe.heatmapFor(it, zeitraum) } }
        TrackingTabs(quellen.size, pager, titel = { i -> heatmapSourceTitle(quellen[i]) }, modifier = Modifier.padding(vertical = 6.dp), langDruecken = wm.langDruecken, menue = { i -> wm.openTabMenu(i) }) {
            scope.launch { pager.animateScrollToPage(it) }
        }
        // Heatmap as image also in the tab of the Markets page (finding 1001 of the first night test)
        var bildOffen by remember { mutableStateOf(false) }
        // Full screen: the same heatmap on the whole screen; after an opened stock it comes back (Wiederkehr)
        var gross by rememberSaveable { mutableStateOf(false) }
        val rueck = rememberReturnState()
        GroupPills(gruppiert, ende = {
            ImageExportButton(app.tryfolio.i18n.BildVorschauTexte.t("heat.knopf")) { bildOffen = true }
            HeatmapFullscreenButton { gross = true }
        }) { gruppiert = it }
        if (gross && !rueck.wartet) HeatmapFullscreen(
            state, quellen.getOrElse(pager.currentPage) { HeatmapQuelle.MARKT }, gruppiert, zeitraum,
            onOpen = { rueck.leave(); onOpen(it) }, oeffnen = { rueck.leave(); oeffnen(it) }, onZu = { gross = false; rueck.forgetAll() },
        )
        if (bildOffen) ImageExportDialog(
            schluessel = null, onZu = { bildOffen = false }, onFehler = { state.showToast(S.exportFailed) },
            createExport = {
                val q = quellen.getOrElse(pager.currentPage) { HeatmapQuelle.MARKT }
                heatmapExportPage(state, q, S.heatmap + "  " + heatmapSourceTitle(q), zeitraum, gruppiert)
            },
        )
        PeriodChoice(zeitraum) { zeitraum = it }
        HorizontalPager(state = pager, beyondViewportPageCount = 1, userScrollEnabled = false, modifier = Modifier.fillMaxWidth().weight(1f).swipeLock { gezoomt[quellen.getOrNull(pager.currentPage)] == true }, key = { quellen.getOrElse(it) { "$it" } }) { i ->
            HeatmapPage(state, quellen[i], gruppiert, zeitraum, onOpen, oeffnen, aktiv = aktiv) { gezoomt[quellen[i]] = it }
        }
        HeatmapLegend(zeitraum, Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 20.dp))
    }
}

// A source of the heatmap: counter and tiles; anew every two minutes while the page is visible. AppState computes
// longer periods from daily closing prices and remembers them for half an hour.
@Composable
private fun HeatmapPage(state: AppState, quelle: String, gruppiert: String, zeitraum: Int, onOpen: (String) -> Unit, oeffnen: (String) -> Unit, mitBeitrag: Boolean = true, aktiv: Boolean = true, onZoom: (Boolean) -> Unit) {
    var werte by remember(quelle, zeitraum) { mutableStateOf<List<AppState.HeatmapWert>?>(null) }
    val tage = app.tryfolio.engine.Branchentrends.ZEITRAEUME.getOrElse(zeitraum) { 1 }
    // Network back or "Erneut versuchen" (Try again): reload immediately instead of staying in the error state until the period changes
    val netzNeu by state.market.netzZaehler.collectAsStateWithLifecycle()
    var nochmal by remember(quelle, zeitraum) { mutableIntStateOf(0) }
    // Loading and refreshing pause while the page is not in front (aktiv); on return it loads immediately if the
    // data is older than two minutes, otherwise only at the full deadline.
    var stand by remember(quelle, zeitraum, netzNeu, nochmal) { mutableStateOf(0L) }
    LaunchedEffect(quelle, zeitraum, netzNeu, nochmal, aktiv) {
        if (!aktiv) return@LaunchedEffect
        while (true) {
            val frist = if (werte.isNullOrEmpty()) 15_000L else 120_000L
            val alter = System.currentTimeMillis() - stand
            if (werte == null || alter >= frist) {
                werte = state.heatmapFor(quelle, tage)
                stand = System.currentTimeMillis()
            }
            // Empty: ask again after a short time, not only after two minutes
            delay((if (werte.isNullOrEmpty()) 15_000L else 120_000L) - (System.currentTimeMillis() - stand).coerceIn(0L, 119_000L))
        }
    }
    // Large view (5.94): a tapped sector or region alone, back with the button or the back button
    var fokus by remember(quelle, gruppiert) { mutableStateOf<Pair<String, String>?>(null) }
    BackButtonHandler(enabled = fokus != null) { fokus = null }
    val alle = werte
    val liste = fokus?.let { (schluessel, _) -> alle?.filter { heatmapGroupKey(it, gruppiert) == schluessel } } ?: alle
    Column(Modifier.fillMaxSize()) {
        fokus?.let { (_, titel) ->
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { fokus = null }.padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChevronRight(color = LocalSignal.current.link, modifier = Modifier.rotate(180f))
                Spacer(Modifier.width(4.dp))
                Text(S.heatmapAlle, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link, maxLines = 1, softWrap = false)
                Spacer(Modifier.width(10.dp))
                NameText(titel, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            }
        }
        // Tiles without a reference price are grey like 0 %: one sentence says how many there are and why
        if (liste != null && liste.isNotEmpty()) {
            val ohne = app.tryfolio.engine.Runde12.unchangedCount(liste.map { it.aenderung })
            // The yellow sentence "Kein Kurs bei x von y Werten" (No price for x of y securities) is dropped, the tiles without a price stay grey (22.11.)
        }
        if (liste != null && liste.isNotEmpty()) {
            val steigen = liste.count { (it.aenderung ?: 0.0) > 0 }
            val fallen = liste.count { (it.aenderung ?: 0.0) < 0 }
            val sig = LocalSignal.current
            val grau = MaterialTheme.colorScheme.onSurfaceVariant
            Row(Modifier.padding(horizontal = 20.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                DirectionTriangle(1.0, color = sig.up)
                Spacer(Modifier.width(4.dp))
                Text(S.heatmapRising(steigen), style = MaterialTheme.typography.bodySmall, color = sig.up, maxLines = 1, softWrap = false)
                Spacer(Modifier.width(14.dp))
                DirectionTriangle(-1.0, color = sig.down)
                Spacer(Modifier.width(4.dp))
                Text(S.heatmapFalling(fallen), style = MaterialTheme.typography.bodySmall, color = sig.down, maxLines = 1, softWrap = false)
            }
        } else {
            // Space of the Rising/Falling line kept free from the start, so that the area does not slide down while loading
            Spacer(Modifier.height(24.dp))
        }
        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            when {
                liste == null -> CircularProgressIndicator()
                liste.isEmpty() -> NoPricesNote(state, oeffnen, S.heatmapLeer, erneut = { werte = null; nochmal++ })
                else -> HeatmapSurface(
                    liste, if (fokus != null) HeatmapGruppe.KEINE else gruppiert, HeatmapBeschriftung.VOLL_PROZENT.getOrElse(zeitraum) { 3.0 }, onOpen,
                    onGruppe = { schluessel, titel -> fokus = schluessel to titel }, modifier = Modifier.fillMaxSize(), state = state, onZoom = onZoom,
                )
            }
        }
        if (liste != null && fokus == null && mitBeitrag) IndexContributionCard(state, quelle, liste, onOpen)
        // [0812] In the tapped sector: sorting by market value, winners, losers and contribution
        if (liste != null && fokus != null) SectorSorting(remember(liste) { liste.map { app.tryfolio.engine.HeatmapSortierung.Wert(it.symbol, it.name, it.gewicht, it.aenderung) } }, onOpen)
    }
}

// Key of a security's group: sector or region.
private fun heatmapGroupKey(w: AppState.HeatmapWert, gruppiert: String): String =
    if (gruppiert == HeatmapGruppe.REGION) w.region else w.branche

// Highest zoom and the levels for which the labels are reset (in between the next smaller one applies).
private const val MAX_ZOOM = 8f
private val ZOOM_STUFEN = listOf(1f, 1.5f, 2f, 3f, 4f, 6f, 8f)

// Grouping of the areas: none, by sector or by world region.
private object HeatmapGruppe {
    const val KEINE = ""
    const val BRANCHE = "BRANCHE"
    const val REGION = "REGION"
}

// Two pills, at most one active; a second tap removes the grouping.
@Composable
private fun GroupPills(gruppiert: String, ende: (@Composable () -> Unit)? = null, onWahl: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = if (ende != null) 8.dp else 20.dp).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        // Both pills side by side; with large system font the line can be pushed sideways like the sources above
        val pillenRoll = rememberScrollState()
        Row(Modifier.weight(1f).edgeFade(pillenRoll).horizontalScroll(pillenRoll), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            GroupPill(S.heatmapBranchen, gruppiert == HeatmapGruppe.BRANCHE) {
                onWahl(if (gruppiert == HeatmapGruppe.BRANCHE) HeatmapGruppe.KEINE else HeatmapGruppe.BRANCHE)
            }
            GroupPill(S.heatmapRegionen, gruppiert == HeatmapGruppe.REGION) {
                onWahl(if (gruppiert == HeatmapGruppe.REGION) HeatmapGruppe.KEINE else HeatmapGruppe.REGION)
            }
        }
        if (ende != null) ende()
    }
}

// Same size and font as the pills of the sources above (tab bar: titleSmall, 18 and 11 dp inner padding).
@Composable
private fun GroupPill(label: String, aktiv: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(Radius.chip)).background(selectionChipBackground(aktiv))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 11.dp),
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = selectionChipTextColor(aktiv), maxLines = 1, softWrap = false)
    }
}

// r is in the layout scale of the zoom level (HeatmapZoomLage); g is the group of the tile, -1 without groups
private class Kachel(val wert: AppState.HeatmapWert, val r: Treemap.Rechteck, val g: Int)
// oben: distance from the start of the group to the tiles in pixels (border plus header line)
private class Gruppe(val schluessel: String, val name: String, val kurz: String, val r: Treemap.Rechteck, val kopf: TextLayoutResult?, val oben: Float)

// Areas for all securities; grouped, first the sectors or regions, within them the securities below a header line. kopf
// returns for name, short form, width and height of the group the set header line or null if no name fits
// completely; such groups get their name as soon as the zoom level allows it (layout per level).
private fun arrange(
    werte: List<AppState.HeatmapWert>, gruppiert: String, w: Float, h: Float, rand: Float,
    kopf: (String, String, Float, Float) -> TextLayoutResult?,
): Pair<List<Kachel>, List<Gruppe>> {
    if (gruppiert == HeatmapGruppe.KEINE) return Treemap.arrange(werte.map { it.gewicht }, w, h).mapIndexed { i, r -> Kachel(werte[i], r, -1) } to emptyList()
    val nachRegion = gruppiert == HeatmapGruppe.REGION
    val branchen = werte.groupBy { if (nachRegion) it.region else it.branche }.entries.sortedByDescending { e -> e.value.sumOf { it.gewicht } }
    val flaechen = Treemap.arrange(branchen.map { e -> e.value.sumOf { it.gewicht } }, w, h)
    val kacheln = ArrayList<Kachel>()
    val gruppen = ArrayList<Gruppe>()
    branchen.forEachIndexed { i, (branche, mitglieder) ->
        val g = flaechen[i]
        val titel = when {
            branche.isBlank() || branche == "GLOBAL" -> S.heatmapOhneBranche
            nachRegion && branche == "KRYPTO" -> S.ptGroup("CRYPTO")
            nachRegion -> S.regionName(branche)
            else -> S.industryName(branche)
        }
        val kurz = when {
            branche.isBlank() || branche == "GLOBAL" -> titel
            nachRegion && branche == "KRYPTO" -> titel
            nachRegion -> S.regionShort(branche)
            else -> S.industryShort(branche)
        }
        // The header line with the sector's name only where a name fits completely
        val gesetzt = kopf(titel, kurz, g.w, g.h)
        val oben = gesetzt?.let { it.size.height + 2 * rand } ?: 0f
        val innen = Treemap.Rechteck(g.x + rand, g.y + rand + oben, (g.w - 2 * rand).coerceAtLeast(0f), (g.h - 2 * rand - oben).coerceAtLeast(0f))
        gruppen += Gruppe(branche, titel, kurz, g, gesetzt, rand + oben)
        Treemap.arrange(mitglieder.map { it.gewicht }, innen.w, innen.h, innen.x, innen.y).forEachIndexed { k, r -> kacheln += Kachel(mitglieder[k], r, i) }
    }
    return kacheln to gruppen
}

// Heatmap colors: in the light and in the sepia mode the same strong green and red tones as in the dark one,
// neutral a medium grey instead of the light area, so that the tiles do not turn pale.
internal class HeatFarben(val hoch: Color, val runter: Color, val neutral: Color)

@Composable
internal fun heatColors(): HeatFarben {
    val signal = LocalSignal.current
    return if (signal.dark) HeatFarben(signal.up, signal.down, MaterialTheme.colorScheme.surfaceContainerHighest)
    else HeatFarben(Color(0xFF02CA50), Color(0xFFFF3D47), if (signal.sepia) Color(0xFF7D7366) else Color(0xFF7A8088))
}

// Color by change: neutral around zero, then increasingly green or red, full from voll percent (as in the widget).
private fun tileColor(aenderung: Double?, hoch: Color, runter: Color, neutral: Color, voll: Double = 3.0): Color =
    Color(HeatmapBeschriftung.colorFor(aenderung, voll, hoch.toArgb(), runter.toArgb(), neutral.toArgb()))

// kgv: third line below the change, only where it fits completely
private class Beschriftung(val name: TextLayoutResult?, val prozent: TextLayoutResult?, val kgv: TextLayoutResult? = null)

@Composable
private fun HeatmapSurface(
    werte: List<AppState.HeatmapWert>, gruppiert: String, voll: Double, onOpen: (String) -> Unit,
    onGruppe: (String, String) -> Unit, modifier: Modifier, state: AppState, onZoom: (Boolean) -> Unit,
) {
    // Long press on a tile: menu with watchlist and widget at the finger position
    var menue by remember { mutableStateOf<Pair<String, Offset>?>(null) }
    val haptik = androidx.compose.ui.platform.LocalHapticFeedback.current
    val signal = LocalSignal.current
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    val heat = heatColors()
    val kopfFarbe = MaterialTheme.colorScheme.onSurfaceVariant
    BoxWithConstraints(modifier) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val kopf = with(dichte) { 16.dp.toPx() }
        val rand = with(dichte) { 1.5.dp.toPx() }
        val luecke = with(dichte) { 1.dp.toPx() }
        // Candidates for the name of a group, preferred first; measuring happens only when the sequence is read
        fun heatmapNameCandidates(titel: String, kurz: String, platz: Float): Sequence<HeatmapGruppenName.Kandidat<TextLayoutResult>> = sequence {
            if (platz <= 0f) return@sequence
            fun fitsOneLine(t: String, form: HeatmapGruppenName.Form, gr: androidx.compose.ui.unit.TextUnit) =
                messer.measure(t, TextStyle(fontSize = gr, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false).let {
                    HeatmapGruppenName.Kandidat(form, gr.value, it.size.width.toFloat(), it.size.height.toFloat(), 1, it)
                }
            val groessen = listOf(10.sp, 9.sp, 8.sp)
            for (gr in groessen) yield(fitsOneLine(titel, HeatmapGruppenName.Form.VOLL, gr))
            if (HeatmapGruppenName.needsShortName(titel, kurz)) for (gr in groessen) yield(fitsOneLine(kurz, HeatmapGruppenName.Form.KURZ, gr))
            val zwei = messer.measure(
                titel, TextStyle(fontSize = 8.sp, fontWeight = FontWeight.SemiBold, lineHeight = 9.sp, hyphens = Hyphens.None),
                maxLines = 2, constraints = Constraints(maxWidth = platz.toInt()),
            )
            if (!zwei.hasVisualOverflow && zwei.lineCount <= 2) {
                yield(HeatmapGruppenName.Kandidat(HeatmapGruppenName.Form.ZWEIZEILIG, 8f, zwei.size.width.toFloat(), zwei.size.height.toFloat(), 2, zwei))
            }
        }
        // Zoom (5.94): zoom and pan with two fingers, double tap zooms in or back. Screen =
        // area times zoom plus versatz; only the position of the tiles is enlarged, the font stays the same size.
        // [0.78] The zoom depends on the securities shown, not on their prices: a new price state or returning from
        // a stock page leaves the section in place. Gestures and mouse wheel with Ctrl: mapZoom.
        val wertSchluessel = remember(werte) { werte.map { it.symbol } }
        val kz = remember(wertSchluessel, gruppiert) { KartenZoom() }
        var zoom by kz::zoom
        var versatz by kz::versatz
        fun limited(o: Offset, s: Float) = Offset(o.x.coerceIn(w - w * s, 0f), o.y.coerceIn(h - h * s, 0f))
        val stufe = ZOOM_STUFEN.last { it <= zoom + 1e-3f }
        val (kacheln, gruppen) = remember(werte, gruppiert, w, h, stufe) {
            // The layout is at the scale of the zoom level: header line and border in real pixels, group name: full label, otherwise short form, otherwise two lines; otherwise without header
            arrange(werte, gruppiert, w * stufe, h * stufe, rand) { titel, kurz, gw, gh ->
                HeatmapGruppenName.pickFrom(heatmapNameCandidates(titel, kurz, gw - 8 * dichte.density), gw, gh, 8 * dichte.density, kopf)?.inhalt
            }
        }
        // Labels by tile size (HeatmapBeschriftung): unzoomed the ticker with percent, zoomed the full
        // name where it fits completely. Nothing is truncated or set smaller.
        val namensStil = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        val kleinStil = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        val prozentStil = TextStyle(fontSize = 11.sp)
        val namensBlock = namensStil.copy(textAlign = TextAlign.Center, lineHeight = 15.sp)
        val gezoomt = stufe > 1.01f
        // The page learns whether it is zoomed in (swipe lock); on leaving the area unzoomed applies again
        val zoomMeldung by rememberUpdatedState(onZoom)
        LaunchedEffect(zoom > 1.01f) { zoomMeldung(zoom > 1.01f) }
        DisposableEffect(Unit) { onDispose { zoomMeldung(false) } }
        val beschriftungen = remember(kacheln, dichte, stufe) {
            val innen = with(dichte) { 8.dp.toPx() }
            val prozentMin = with(dichte) { 28.dp.toPx() } to with(dichte) { 24.dp.toPx() }
            val nameMin = with(dichte) { 52.dp.toPx() } to with(dichte) { 36.dp.toPx() }
            fun zeile(stil: TextStyle, t: String) = messer.measure(t, stil, maxLines = 1, softWrap = false)
            fun measureLabel(l: TextLayoutResult) = HeatmapBeschriftung.Text(l.size.width.toFloat(), l.size.height.toFloat())
            // Reference widths: a usually long ticker and the usually long percentage; tiles of the same size are labeled the same
            val bezugGross = zeile(namensStil, HeatmapBeschriftung.BEZUG_KUERZEL).size.width.toFloat()
            val bezugKlein = zeile(kleinStil, HeatmapBeschriftung.BEZUG_KUERZEL).size.width.toFloat()
            val bezugProzent = zeile(prozentStil, Fmt.signedPct(1.0, 2)).size.width.toFloat()
            val mehrdeutig = HeatmapBeschriftung.ambiguousFirstWords(kacheln.map { it.wert.name })
            kacheln.map { k ->
                val r = k.r
                val platz = r.w - innen
                // Numeric tickers (000660, 7203) are replaced by the name, if it does not fit, its first word; without a name the tile stays empty
                val kandidaten = HeatmapBeschriftung.candidatesFor(k.wert.symbol, k.wert.name, mehrdeutig)
                if (kandidaten.isEmpty()) return@map Beschriftung(null, null)
                val kurz = kandidaten.firstOrNull { zeile(namensStil, it).size.width <= platz }
                    ?: kandidaten.firstOrNull { zeile(kleinStil, it).size.width <= platz } ?: kandidaten.first()
                val gross = zeile(namensStil, kurz)
                val klein = zeile(kleinStil, kurz)
                val prozente = if (r.w >= prozentMin.first && r.h >= prozentMin.second) {
                    listOfNotNull(
                        k.wert.aenderung?.let { Fmt.signedPct(it, 2) },
                        k.wert.aenderung?.let { Fmt.signedPct(it, 1) },
                    ).map { zeile(prozentStil, it) }
                } else emptyList()
                val block = if (gezoomt && platz > 0 && r.w >= nameMin.first && r.h >= nameMin.second) {
                    messer.measure(k.wert.name, namensBlock, maxLines = 3, constraints = Constraints(maxWidth = platz.toInt()))
                        .takeIf { !it.hasVisualOverflow }
                } else null
                val nameWort = if (block != null) {
                    k.wert.name.split(' ').filter { it.isNotBlank() }.maxOfOrNull { zeile(namensStil, it).size.width.toFloat() } ?: 0f
                } else 0f
                val wahl = HeatmapBeschriftung.pickFrom(
                    r.w, r.h, innen,
                    HeatmapBeschriftung.Masse(
                        measureLabel(gross), measureLabel(klein), prozente.map { measureLabel(it) }, block?.let { measureLabel(it) }, nameWort,
                        bezugGross, bezugKlein, bezugProzent,
                    ),
                    gezoomt,
                )
                // [0.78] P/E below the change if the tile is large enough and the security has one
                fun labelWithPe(name: TextLayoutResult?, prozent: TextLayoutResult): Beschriftung {
                    val zeile = HeatmapBeschriftung.validPe(k.wert.kgv)?.let { zeile(prozentStil, S.heatmapPe(Fmt.num(it, 1))) }
                    val belegt = (name?.size?.height ?: 0) + prozent.size.height
                    return Beschriftung(name, prozent, zeile?.takeIf { HeatmapBeschriftung.extraLineFits(r.w, r.h, innen, belegt.toFloat(), measureLabel(it)) })
                }
                when (wahl.stufe) {
                    HeatmapBeschriftung.Stufe.NAME_PROZENT -> labelWithPe(block, prozente[wahl.prozent])
                    HeatmapBeschriftung.Stufe.KUERZEL_PROZENT -> labelWithPe(gross, prozente[wahl.prozent])
                    HeatmapBeschriftung.Stufe.KUERZEL -> Beschriftung(klein, null)
                    HeatmapBeschriftung.Stufe.NICHTS -> Beschriftung(null, null)
                }
            }
        }
        // Position on the screen: group grows with zoom / stufe, border and header line stay the same size
        fun groupRect(g: Gruppe) = HeatmapZoomLage.areaOf(g.r, zoom / stufe, versatz.x, versatz.y).let { Treemap.Rechteck(it.x, it.y, it.w, it.h) }
        fun tileRect(t: Kachel): Treemap.Rechteck {
            val k = zoom / stufe
            return if (t.g < 0) HeatmapZoomLage.tileFor(t.r, Treemap.Rechteck(0f, 0f, w * stufe, h * stufe), 0f, 0f, k, versatz.x, versatz.y)
            else gruppen[t.g].let { HeatmapZoomLage.tileFor(t.r, it.r, rand, it.oben, k, versatz.x, versatz.y) }
        }
        val padX = with(dichte) { 4.dp.toPx() }
        // Top left of the header line on the screen or null if the name does not fit completely into the section
        fun headerPosition(g: Gruppe, size: Size): Pair<Float, Float>? =
            g.kopf?.let { HeatmapZoomLage.positionOfHeader(groupRect(g), it.size.width.toFloat(), it.size.height.toFloat(), rand, padX, size.width, size.height) }
        // Touch area of a group's header line, at least 28 dp high
        val kopfTipp = with(dichte) { 28.dp.toPx() }
        Canvas(
            Modifier.fillMaxSize().clipToBounds().graphicsLayer()
                // One finger at zoom 1 belongs to the pager and to tapping; two fingers or a zoom above that to the area
                .mapZoom(kz, MAX_ZOOM)
                .pointerInput(kacheln, gruppen) {
                    detectTapGestures(
                        onLongPress = { p ->
                            kacheln.firstOrNull { (p.x to p.y) in tileRect(it) }?.let {
                                haptik.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                menue = it.wert.symbol to p
                            }
                        },
                        onDoubleTap = { p ->
                            if (zoom > 1.01f) { zoom = 1f; versatz = Offset.Zero } else {
                                val neu = 2.5f
                                versatz = limited(p - p * neu, neu)
                                zoom = neu
                            }
                        },
                    ) { p ->
                        // First the header lines of the groups (large view), then the tiles (stock)
                        val g = gruppen.firstOrNull { g ->
                            val gz = groupRect(g)
                            g.kopf != null && headerPosition(g, Size(w, h)) != null && p.x in gz.x..(gz.x + gz.w) && p.y >= gz.y && p.y <= gz.y + minOf(maxOf(kopfTipp, g.kopf.size.height + 2 * rand), gz.h)
                        }
                        if (g != null) onGruppe(g.schluessel, g.name)
                        else kacheln.firstOrNull { (p.x to p.y) in tileRect(it) }?.let { onOpen(it.wert.symbol) }
                    }
                },
        ) {
            gruppen.forEach { g ->
                val t = g.kopf ?: return@forEach
                val lage = headerPosition(g, size) ?: return@forEach
                drawText(t, color = kopfFarbe, topLeft = Offset(lage.first, lage.second))
            }
            kacheln.forEachIndexed { i, k ->
                val r = tileRect(k)
                if (r.w <= 2 * luecke || r.h <= 2 * luecke) return@forEachIndexed
                if (r.x > size.width || r.y > size.height || r.x + r.w < 0 || r.y + r.h < 0) return@forEachIndexed
                val farbe = tileColor(k.wert.aenderung, heat.hoch, heat.runter, heat.neutral, voll)
                drawRoundRect(farbe, Offset(r.x + luecke, r.y + luecke), Size(r.w - 2 * luecke, r.h - 2 * luecke), CornerRadius(3 * density))
                val b = beschriftungen.getOrNull(i) ?: return@forEachIndexed
                val schrift = contentColorOn(farbe)
                val name = b.name ?: return@forEachIndexed
                val prozent = b.prozent
                val kgv = b.kgv
                val hoehe = name.size.height + (prozent?.size?.height ?: 0) + (kgv?.size?.height ?: 0)
                val y0 = r.y + (r.h - hoehe) / 2
                drawText(name, color = schrift, topLeft = Offset(r.x + (r.w - name.size.width) / 2, y0))
                if (prozent != null) drawText(prozent, color = schrift.copy(alpha = 0.9f), topLeft = Offset(r.x + (r.w - prozent.size.width) / 2, y0 + name.size.height))
                if (prozent != null && kgv != null) drawText(kgv, color = schrift.copy(alpha = 0.75f), topLeft = Offset(r.x + (r.w - kgv.size.width) / 2, y0 + name.size.height + prozent.size.height))
            }
        }
        menue?.let { (symbol, p) ->
            Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(p.x.toInt(), p.y.toInt()) }) { StockMenu(state, symbol, true) { menue = null } }
        }
        if (zoom > 1.01f) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(Radius.chip))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f))
                    .clickable(role = Role.Button) { zoom = 1f; versatz = Offset.Zero }.padding(horizontal = 12.dp, vertical = 6.dp),
            ) { Text(S.heatmapZoomZurueck, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false) }
        }
    }
}

// Color scale for the period, on the day from −3 % to +3 %.
@Composable
private fun HeatmapLegend(zeitraum: Int, modifier: Modifier) {
    val signal = LocalSignal.current
    val heat = heatColors()
    val voll = HeatmapBeschriftung.VOLL_PROZENT.getOrElse(zeitraum) { 3.0 }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    // Seven boxes of 44 dp each; with large system font in two rows, so that no number is cut off
    AdaptiveGrid(7, Modifier.widthIn(max = 308.dp).fillMaxWidth(), abstandX = 0.dp, abstandY = 4.dp, ganzeBreite = true) {
        listOf(-1.0, -2.0 / 3, -1.0 / 3, 0.0, 1.0 / 3, 2.0 / 3, 1.0).map { it * voll }.forEach { v ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(width = 40.dp, height = 10.dp).clip(RoundedCornerShape(3.dp)).background(tileColor(v, heat.hoch, heat.runter, heat.neutral, voll)))
                Spacer(Modifier.height(3.dp))
                Text(
                    if (v == 0.0) "0" else Fmt.signedPct(v, 0), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
        }
    }
    // Day means today versus the previous day's close, before the opening the last session (Quote.sitzungPct)
    // The line "1T: heute gegen den Vortagesschluss ..." (1D: today versus the previous close ...) is dropped (22.11.)
    }
}
