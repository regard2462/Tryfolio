package app.tryfolio.ui

import app.tryfolio.plattform.mouseSwipe
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.lerp
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import app.tryfolio.ui.umbruch.Text
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.data.ValuedPosition
import app.tryfolio.i18n.S
import app.tryfolio.market.Symbols
import kotlin.math.abs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

private enum class SortBy { VALUE, NAME, PROFIT }

// Analytics: tabs Assets and Positions with donut and sortable breakdown, plus total return, largest
// drawdown and largest position. The third tab contains tools for the whole portfolio, see PortfolioToolSheet.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsSheet(
    state: AppState,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    // 0 assets, 1 positions, 2 tools. onSeite reports every change, so that the sheet comes back there.
    seite: Int = 0,
    onSeite: (Int) -> Unit = {},
    // PortfolioTool name or WERKZEUG_VERLAUF, stays remembered as long as a page lies above it.
    werkzeug: String? = null,
    onWerkzeug: (String?) -> Unit = {},
    // Fully open instead of sliding in, on return from a page (see Wiederkehr).
    sofort: Boolean = false,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetStateFor(sofort),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        AnalyticsContent(state, onOpen, Modifier, seite, onSeite, werkzeug, onWerkzeug, sofort)
    }
}

// Portfolio history as its own sheet above Analytics.
const val WERKZEUG_VERLAUF = "VERLAUF"

// Image of the Analytics sheet below a page opened from it. When swiping the page away, the sheet it goes back to
// appears below it, not the portfolio (see SheetSnapshot).
@Composable
fun ColumnScope.AnalyticsPage(state: AppState, seite: Int, werkzeug: String?) {
    val tool = werkzeug?.let { w -> PortfolioTool.entries.firstOrNull { it.name == w } }
    when {
        werkzeug == WERKZEUG_VERLAUF -> PortfolioHistoryScreen(state, onBack = {}, onOpen = {}, imBlatt = true)
        tool != null -> PortfolioToolContent(state, tool, onOpen = {})
        else -> AnalyticsContent(state, onOpen = {}, modifier = Modifier, seite = seite)
    }
}

@Composable
private fun AnalyticsContent(
    state: AppState,
    onOpen: (String) -> Unit,
    modifier: Modifier,
    seite: Int = 0,
    onSeite: (Int) -> Unit = {},
    werkzeug: String? = null,
    onWerkzeug: (String?) -> Unit = {},
    sofort: Boolean = false,
) = ProvideHiddenAmounts(state) { AnalyticsBody(state, onOpen, modifier, seite, onSeite, werkzeug, onWerkzeug, sofort) }

@Composable
private fun AnalyticsBody(
    state: AppState,
    onOpen: (String) -> Unit,
    modifier: Modifier,
    seite: Int,
    onSeite: (Int) -> Unit,
    werkzeug: String?,
    onWerkzeug: (String?) -> Unit,
    sofort: Boolean,
) {
    // Within LocalFremdesDepot (watchlist as portfolio), Analytics computes with this portfolio
    val valuation = portfolioValuation(state)
    val account = portfolioAccount(state)
    val fremdDepot = LocalFremdesDepot.current != null
    val pager = rememberPagerState(initialPage = seite.coerceIn(0, 2)) { 3 }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { onSeite(it) } }
    // Which tool is open is remembered by the caller for the return after a page
    // The stock finder is its own page, no longer a sheet
    val tool = werkzeug?.let { w -> PortfolioTool.entries.firstOrNull { it.name == w && it != PortfolioTool.FINDER } }
    // When swiping away the portfolio history, Analytics stays as with the other tools
    val verlauf = werkzeug == WERKZEUG_VERLAUF
    val scope = rememberCoroutineScope()
    // Sorting and scroll position stay when the sheet comes back after an opened page
    var sort by rememberSheetValue("analytics", "sort", SortBy.VALUE)
    val total = valuation.securities
    // Shares refer to the invested volume (sum of the amounts). Sold options have their own piece in the
    // ring, their share carries a minus like their value.
    val brutto = remember(valuation) { valuation.positions.sumOf { kotlin.math.abs(it.value) } }

    val classes = remember(valuation) {
        valuation.positions.groupBy { classOf(it) }.map { (k, v) -> k to v.sumOf { it.value } }.sortedByDescending { it.second }
    }
    // Volume per class (sum of the amounts) for share and ring
    val klassenVolumen = remember(valuation) {
        valuation.positions.groupBy { classOf(it) }.mapValues { (_, v) -> v.sumOf { kotlin.math.abs(it.value) } }
    }
    val positions = remember(valuation, sort) {
        when (sort) {
            SortBy.VALUE -> valuation.positions.sortedByDescending { it.value }
            SortBy.NAME -> valuation.positions.sortedBy { it.position.name.lowercase() }
            SortBy.PROFIT -> valuation.positions.sortedByDescending { it.profitPct }
        }
    }
    // More cheerful tones than in the data cards (since 5.92)
    val palette = Kategorie.froh
    // Colour by size of the position, so that it stays the same when re-sorting
    val farbeVon = remember(valuation) {
        valuation.positions.sortedByDescending { it.value }.mapIndexed { i, vp -> vp.key to palette[i % palette.size] }.toMap()
    }

    // The value from Portfolio Performance in the period Max, as in the widget (AppState.maxRueckgang).
    // Until the calculation from the curve is there, no placeholder from the recorded history (which briefly showed a
    // completely different value, e.g. -10,70 % instead of -0,12 %), but a dash
    var drawdown by remember { mutableStateOf<Double?>(state.cachedDrawdown(account)) }
    LaunchedEffect(account.transactions.size, account.positions.size, account.history.size.coerceAtMost(1)) {
        drawdown = state.maxPortfolioDrawdown()
        // If the prices are still missing, compute again after a pause (up to three times) instead of showing a different value
        var versuche = 0
        while (drawdown == null && versuche < 3) {
            kotlinx.coroutines.delay(6_000L)
            drawdown = state.maxPortfolioDrawdown()
            versuche++
        }
    }
    val sortLabel = when (sort) { SortBy.VALUE -> S.sortTotal; SortBy.NAME -> S.sortName; SortBy.PROFIT -> S.widgetZeitKauf }

    run {
        Column(Modifier.fillMaxWidth()) {
            // A long press on the heading offers the widget with return, drawdown and largest position (Android only)
            var widgetMenue by remember { mutableStateOf(false) }
            val haptik = androidx.compose.ui.platform.LocalHapticFeedback.current
            Box(
                Modifier.padding(start = 20.dp, top = 4.dp).then(
                    if (state.widgetAnheftbar) Modifier.pointerInput(Unit) {
                        detectTapGestures(onLongPress = {
                            haptik.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            widgetMenue = true
                        })
                    } else Modifier,
                ),
            ) {
                Text(S.analytics, style = MaterialTheme.typography.headlineLarge)
                if (state.widgetAnheftbar) CategoryMenu(state, app.tryfolio.data.WidgetKarten.ANALYTICS, widgetMenue) { widgetMenue = false }
            }
            val pos = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, 2f)
            // The pill (clip) lies around the word with its own inner padding; without it the round corners cut off the ends of the letters
            Row(Modifier.padding(start = 10.dp, top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(S.assets, S.positions, S.toolsTitle).forEachIndexed { i, label ->
                    val active = MaterialTheme.colorScheme.onSurface
                    val inactive = MaterialTheme.colorScheme.onSurfaceVariant
                    WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.Vorgabe(app.tryfolio.data.WidgetKarten.ANALYTICS)) {
                        Text(
                            label, style = MaterialTheme.typography.titleMedium,
                            color = lerp(inactive, active, (1f - kotlin.math.abs(pos - i)).coerceIn(0f, 1f)),
                            maxLines = 1, softWrap = false,
                            modifier = Modifier.textClick(10.dp) { scope.launch { pager.animateScrollToPage(i) } }.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            HorizontalPager(state = pager, beyondViewportPageCount = 2, modifier = Modifier.fillMaxWidth().weight(1f, fill = false).mouseSwipe(pager).then(modifier)) { page ->
                val assetsPage = page == 0
                if (page == 2) {
                    LazyColumn(Modifier.fillMaxSize(), state = rememberSheetListState("analytics", "seite2")) {
                        // With an imagined portfolio (watchlist) only the tools that compute for other people's portfolios
                        if (fremdDepot) item {
                            Column { personToolRows().forEach { (titel, unter, start) -> NavRow(titel, unter) { reopenBundle(start.name); onWerkzeug(start.name) } } }
                        } else item {
                            PortfolioToolsList(
                                state, onDepotVerlauf = { onWerkzeug(WERKZEUG_VERLAUF) },
                                // Stock finder and options are pages: the same as behind the tile or in the search
                                onSeite = { onOpen(SEITEN_PRAEFIX + it) },
                            ) { onWerkzeug(it.name) }
                        }
                        item { Spacer(Modifier.height(40.dp)) }
                    }
                    return@HorizontalPager
                }
                LazyColumn(Modifier.fillMaxSize(), state = rememberSheetListState("analytics", "seite$page")) {
                    item {
                        Spacer(Modifier.height(20.dp))
                        val slices = if (assetsPage) classes.map { klassenVolumen[it.first] ?: 0.0 } else positions.map { kotlin.math.abs(it.value) }
                        val farben = if (assetsPage) classes.indices.map { palette[it % palette.size] } else positions.map { farbeVon[it.key] ?: palette[0] }
                        Box(Modifier.fillMaxWidth().height(230.dp), contentAlignment = Alignment.Center) {
                            Donut(slices, farben, Modifier.size(210.dp))
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(maskedMoney(total), style = MaterialTheme.typography.headlineSmall)
                                Text(S.total, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    // Portfolio profile directly below the ring, only on the assets page
                    if (assetsPage) item(key = "depotprofil", contentType = "depotprofil") {
                        PortfolioProfileCard(state, valuation, account, onOpen) { w -> reopenBundle(w); onWerkzeug(w) }
                    }
                    item {
                        // The sorting applies only to the positions, the asset classes are always ordered by size
                        if (assetsPage) SectionHeader(S.breakdown)
                        else SectionHeader(S.breakdown, trailing = app.tryfolio.i18n.Runde6Texte.t("sort.nach", sortLabel), trailingPfeil = false, onTrailingClick = { sort = SortBy.entries[(sort.ordinal + 1) % SortBy.entries.size] })
                        // With a sold option the shares do not add up to 100 %: a sentence says why
                        if (positions.any { it.value < 0 }) Text(
                            app.tryfolio.i18n.Runde9bTexte.t("anteil.netto"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp),
                        )
                    }
                    if (assetsPage) {
                        itemsIndexed(classes, key = { _, k -> "klasse-" + k.first }, contentType = { _, _ -> "klasse" }) { zi, (key, value) ->
                            val i = classes.indexOfFirst { it.first == key }
                            WithDivider(zi > 0) { BreakdownRow(color = palette[i % palette.size], title = S.assetClass(key), subtitle = maskedMoney(value), share = if (brutto > 0) (klassenVolumen[key] ?: 0.0) / brutto * 100 * (if (value < 0) -1 else 1) else 0.0) }
                        }
                    } else {
                        itemsIndexed(positions, key = { _, it -> it.key }, contentType = { _, _ -> "position" }) { zi, vp ->
                            WithDivider(zi > 0) { BreakdownRow(
                                color = farbeVon[vp.key] ?: palette[0], title = positionDisplayName(vp.position), subtitle = maskedMoney(vp.value),
                                share = if (brutto > 0) vp.value / brutto * 100 else 0.0,
                                change = if (sort == SortBy.PROFIT) vp.profitPct else null,
                                logo = vp.position.symbol,
                            ) { onOpen(vp.position.symbol) } }
                        }
                    }
                    item {
                        SectionHeader(S.keyFigures)
                        KeyValueRow(S.positions, valuation.positions.size.toString())
                        // Invested: cost basis of the bought and premium of the sold positions
                        val einsatz = valuation.positions.sumOf { abs(it.invested) }
                        val signal = LocalSignal.current
                        val gewinn = valuation.positions.sumOf { it.profit }
                        KeyValueRow(
                            S.resultSinceBuy, maskedSignedMoney(gewinn), valueColor = signal.forChange(gewinn),
                            hint = Fmt.signedPct(einsatz.takeIf { it > 0 }?.let { gewinn / it * 100 } ?: 0.0) + " " + app.tryfolio.i18n.Runde6Texte.t("ergebnis.einstand"),
                        )
                        val rueck = drawdown
                        if (!fremdDepot) KeyValueRow(S.maxDrawdown, if (rueck == null) "–" else Fmt.signedPct(-abs(rueck)), valueColor = if (rueck != null && rueck != 0.0) signal.down else null, onClick = { reopenBundle(PortfolioTool.PERFORMANCE.name); onWerkzeug(PortfolioTool.PERFORMANCE.name) })
                        // Computed from: if the oldest bookings are missing or the portfolio is young (under 30 days), the start of the calculation is shown
                        app.tryfolio.engine.Runde9bLogik.calculationStart(
                            app.tryfolio.engine.Rueckgang.incompleteSince(account), app.tryfolio.engine.Trading.firstPurchase(account), System.currentTimeMillis(),
                        )?.let {
                            Text(S.maxDrawdownAb(Fmt.date(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp))
                        }
                        positions.maxByOrNull { it.value }?.let { NamesValueRow(S.largestPosition, positionCandidates(it.position.symbol, it.position.name), Fmt.pct(if (brutto > 0) it.value / brutto * 100 else 0.0)) }
                        KeyValueRow(S.assetClasses, classes.size.toString())
                        Spacer(Modifier.height(40.dp))
                    }
                }
            }
        }
    }
    // The tool stays remembered and comes back with Analytics after going back
    tool?.let { t -> PortfolioToolSheet(state, t, onDismiss = { BlattMerker.forgetAll("analytics-werkzeug-" + t.name); onWerkzeug(null) }, onOpen = onOpen, sofort = sofort, merk = "analytics-werkzeug-" + t.name) }
    if (verlauf) PortfolioHistorySheet(state, onDismiss = { BlattMerker.forgetAll("analytics-verlauf"); onWerkzeug(null) }, onOpen = onOpen, sofort = sofort)
}

internal fun classOf(vp: ValuedPosition): String = when {
    vp.position.derivative != null -> "DERIVATIVES"
    else -> when (Symbols.typeOf(vp.position.symbol)) {
        AssetType.ETF -> "ETFS"
        AssetType.CRYPTO -> "CRYPTO"
        AssetType.INDEX -> "INDEX"
        AssetType.BOND -> "BONDS"
        AssetType.CURRENCY -> "CURRENCY"
        else -> "STOCKS"
    }
}

// colors per share in the same order as values.
@Composable
private fun Donut(values: List<Double>, colors: List<Color>, modifier: Modifier) {
    val total = values.sum()
    val empty = MaterialTheme.colorScheme.surfaceContainerHigh
    Canvas(modifier) {
        val stroke = 26.dp.toPx()
        val rect = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(stroke / 2, stroke / 2)
        if (total <= 0 || colors.isEmpty()) {
            drawArc(empty, 0f, 360f, false, topLeft, rect, style = Stroke(stroke, cap = StrokeCap.Butt))
            return@Canvas
        }
        var start = -90f
        values.forEachIndexed { i, v ->
            val sweep = (v / total * 360f).toFloat()
            drawArc(colors[i % colors.size], start, (sweep - 2f).coerceAtLeast(0.5f), false, topLeft, rect, style = Stroke(stroke, cap = StrokeCap.Butt))
            start += sweep
        }
    }
}

@Composable
private fun BreakdownRow(color: Color, title: String, subtitle: String, share: Double, change: Double? = null, logo: String? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (logo != null) InstrumentLogo(logo, title, size = 36) else Box(Modifier.size(36.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (logo != null) { Box(Modifier.size(8.dp).clip(CircleShape).background(color)); Spacer(Modifier.width(6.dp)) }
                // Always one line, long names shortened
                NameText(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall)
            }
            DotSeparatedText(subtitle)
        }
        if (change != null) MetricValue(change, Fmt.pct(abs(change)))
        // Sold options are an obligation: share with a minus like their value
        else Text((if (share < -0.05) "−" else "") + Fmt.pct(abs(share), 1), style = MaterialTheme.typography.titleSmall)
    }
}
