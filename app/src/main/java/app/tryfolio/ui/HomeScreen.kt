@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.tryfolio.ui

import androidx.compose.foundation.lazy.itemsIndexed
import app.tryfolio.plattform.mouseSwipe
import app.tryfolio.data.TxType
import app.tryfolio.engine.MarketHours
import app.tryfolio.engine.TradeCalendar
import app.tryfolio.engine.Trading
import app.tryfolio.engine.Zeitraum
import app.tryfolio.i18n.Korrektur081Texte
import app.tryfolio.plattform.BackButtonHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle
import app.tryfolio.data.Metric
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.Quote
import app.tryfolio.data.Range
import app.tryfolio.data.Snapshot
import app.tryfolio.data.Transaction
import app.tryfolio.data.ValuedPosition
import app.tryfolio.data.WatchMeta
import app.tryfolio.data.WatchMetric
import app.tryfolio.i18n.S
import app.tryfolio.market.Symbols
import kotlinx.coroutines.launch
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

// Portfolio overview: value, history, positions, below them the tiles.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: AppState,
    onOpen: (String) -> Unit,
    onOpenDerivative: (String) -> Unit,
    onOpenActivity: () -> Unit,
    onSearch: () -> Unit,
    onOpenOrders: () -> Unit = onOpenActivity,
    onOpenImport: () -> Unit = {},
    onOpenNews: () -> Unit = {},
    onOpenCopy: () -> Unit = {},
    onOpenPredict: () -> Unit = {},
    onOpenKnowledge: () -> Unit = {},
    onOpenAnalytics: () -> Unit = {},
    onOpenMaerkte: () -> Unit = {},
    onOpenFinder: () -> Unit = {},
    onTransfer: (String) -> Unit = {},
    onProfileNavigate: (String) -> Unit = {},
    // Page the row starts with (0 Portfolio, 1 Cash, 2 Profile); the image tests use it to show Cash
    startSeite: Int = 0,
) {
    val account by state.account.collectAsStateWithLifecycle()
    val valuation by state.valuation.collectAsStateWithLifecycle()
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val altKurse by state.market.altKurse.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val scope = rememberCoroutineScope()
    // Empty portfolio (e.g. after reinstallation): read in a backup or broker export
    val portfolioImport = rememberPortfolioImport(state)

    // Portfolio, Cash and Profile are in one row: a swipe from right to left leads from
    // Portfolio to Cash and from Cash to Profile; that is the end. Back goes from left to right.
    // The header and the floating buttons belong to Portfolio and Cash.
    val pager = rememberPagerState(initialPage = startSeite.coerceIn(0, HomePage.COUNT - 1)) { HomePage.COUNT }
    val portfolioList = rememberLazyListState()
    val cashList = rememberLazyListState()
    val profileList = rememberLazyListState()
    var range by rememberSaveable { mutableStateOf(Range.D1) }
    // Custom period: whole days since 1970, 0 = a fixed period applies
    var eigenVon by rememberSaveable { mutableLongStateOf(0L) }
    var eigenBis by rememberSaveable { mutableLongStateOf(0L) }
    var zeitraumWahl by remember { mutableStateOf(false) }
    val eigen = eigenVon > 0
    // Trading calendar instead of chart (calendar icon to the right of „Max“), with the month shown
    var kalender by rememberSaveable { mutableStateOf(false) }
    var kalenderMonatText by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val kalenderMonat = remember(kalenderMonatText) { runCatching { YearMonth.parse(kalenderMonatText) }.getOrElse { YearMonth.now() } }
    val hatKalender = remember(account.transactions) {
        account.transactions.any { TradeCalendar.closesPosition(it) || it.type == TxType.DIVIDEND }
    }
    // Without positions there is no curve; then the home page shows the calendar right away
    val kalenderAn = kalender || (valuation.positions.isEmpty() && hatKalender)
    val kalenderDaten = if (kalenderAn) rememberCalendarData(state, account) else null
    // A tap on the number next to the portfolio value switches between percent and euros, always for the chosen period.
    var absolute by rememberSaveable { mutableStateOf(false) }
    var scrub by remember { mutableStateOf<Candle?>(null) }
    var metricSheet by rememberSheetOpen("HomeScreen:metricSheet#1")
    var watchSheet by rememberSaveable { mutableStateOf(false) }
    // Scroll position in the watchlist sheet while it is closed for a page opened from it
    var watchLage by remember { mutableStateOf(WatchlistLage()) }
    val watchRueck = rememberReturnState()
    val txRueck = rememberReturnState()
    // Booking from the list of the Cash tab, opened as a sheet
    var txOffen by remember { mutableStateOf<Transaction?>(null) }

    val loading by state.market.loading.collectAsStateWithLifecycle()
    // Card „News“: number of headlines since the last visit to the news page
    val newsStand by state.news.stand.collectAsStateWithLifecycle()
    val newsNeu = remember(newsStand, settings.newsGelesenBis) {
        if (newsStand.geladenAm == 0L) null else newsStand.eintraege.count { it.zeit > settings.newsGelesenBis }
    }
    val saveError by state.store.error.collectAsStateWithLifecycle()

    // History from real prices and the holdings at each point in time. The key contains the
    // share counts so that a purchase recalculates the curve immediately; the last point comes from the live price.
    val holdingsKey = remember(account.positions, account.transactions.size) {
        account.positions.joinToString("|") { "${it.key}:${it.qty}" } + "#" + account.transactions.size
    }
    var loaded by remember { mutableStateOf<String?>(null) }
    var marketSeries by remember { mutableStateOf(AppState.PortfolioSeries(emptyList())) }
    // false as long as the curve is the stored one from the last start: no point from now is attached to it
    var serieFrisch by remember { mutableStateOf(false) }
    val ladeSchluessel = "$holdingsKey|$range|$eigenVon|$eigenBis"
    LaunchedEffect(ladeSchluessel) {
        loaded = null
        scrub = null
        // First show the stored curve of these holdings, then recalculate and silently replace
        val gespeichert = if (eigenVon > 0) null else state.storedPortfolioCurve(range, holdingsKey)
        if (gespeichert != null) {
            marketSeries = gespeichert
            serieFrisch = false
            loaded = ladeSchluessel
        }
        val neu = if (eigenVon > 0) state.portfolioBetween(eigenVon, eigenBis) else state.portfolioSeries(range)
        // Without a new curve (no network) the stored one remains
        if (gespeichert == null || neu.candles.size >= 2) {
            marketSeries = neu
            serieFrisch = true
        }
        loaded = ladeSchluessel
    }
    val seriesReady = loaded == ladeSchluessel

    // Fresh prices of all positions: only then is the current value attached to the curve as the last point
    val frischKomplett = account.positions.all { it.isKnockedOut || quotes[it.symbol]?.price?.let { price -> price.isFinite() && price > 0 } == true }
    // Prices for the display: fresh or stored from the last start
    // per position: valid fresh price, otherwise valid stored one (options deliver quotes without a price on weekends)
    val completeQuotes = frischKomplett || account.positions.all { p ->
        p.isKnockedOut || listOf(quotes[p.symbol], altKurse[p.symbol]?.quote).any { q -> q?.price?.let { price -> price.isFinite() && price > 0 } == true }
    }

    // Fallback level: the recorded data points, only if nothing could be built from the price history
    // and only once that is certain.
    // The data points only count from the first purchase: before it the portfolio value is zero, the curve would jump from there
    // vertically to the first value.
    val ersterKauf = Trading.firstPurchase(account)
    val recorded = remember(account.history, range, eigenVon, eigenBis, ersterKauf) {
        val roh = if (eigenVon > 0) {
            val (von, bis) = Zeitraum.boundsOf(eigenVon, eigenBis, System.currentTimeMillis())
            historyFor(account.history, Range.MAX).filter { it.ts in von..bis }
        } else historyFor(account.history, range)
        if (ersterKauf > 0) roh.filter { it.ts >= ersterKauf } else emptyList()
    }
    val series = remember(marketSeries, recorded, seriesReady, valuation.securities, frischKomplett, serieFrisch) {
        if (!seriesReady) return@remember emptyList()
        val base = if (marketSeries.candles.size >= 2) marketSeries.candles
        else recorded.mapNotNull { snap -> snap.securities?.let { v -> Candle(snap.ts, v, v, v, v) } }
        if (base.size < 2 || !frischKomplett || !serieFrisch) return@remember base
        // The last point is the current value so that the curve ends at the header number. Outside the portfolio window
        // (evenings, nights, weekends) the last price of the window stays, because after-hours trading
        // does not belong in the curve.
        val now = System.currentTimeMillis()
        if (!MarketHours.isInPortfolioWindow(now)) return@remember base
        // A custom period that ends before today also ends with that day's value
        if (eigenVon > 0 && Zeitraum.boundsOf(eigenVon, eigenBis, now).second < now) return@remember base
        base.dropLast(1) + Candle(now, valuation.securities, valuation.securities, valuation.securities, valuation.securities)
    }
    // The shown curve is remembered, only with prices for all positions and if its last raw point is at most 1 % off
    // the portfolio value (otherwise the curve is missing a value)
    LaunchedEffect(series, serieFrisch, completeQuotes) {
        if (!serieFrisch || !completeQuotes || eigenVon > 0 || series.size < 2) return@LaunchedEffect
        val roh = marketSeries.candles.lastOrNull()?.close ?: return@LaunchedEffect
        val wert = valuation.securities
        if (!(wert > 0) || kotlin.math.abs(roh - wert) / wert > 0.01) return@LaunchedEffect
        state.rememberPortfolioCurve(range, holdingsKey, marketSeries.copy(candles = series))
    }
    // The curve fills the whole width, even if the portfolio is younger than the period.
    val startFraction = 0f
    val domain = if (eigen) null else dayAxis(range, marketSeries.dayStart, marketSeries.dayEnd, series, System.currentTimeMillis())

    // "Heute" (Today) measures against the previous day's close, all other periods against the first point of the curve.
    val reference = if (range == Range.D1 && !eigen && completeQuotes && valuation.positions.isNotEmpty()) valuation.securities - valuation.dayChange
        else series.firstOrNull()?.close ?: valuation.securities
    val comparable = completeQuotes && (series.size >= 2 || (range == Range.D1 && !eigen))
    // Change of a portfolio value versus the reference value. The value at the crosshair is read only by header
    // and chart: when dragging only these two parts are rebuilt, not the whole home page.
    fun periodDiffOf(value: Double) = if (comparable) value - reference else 0.0

    val density = LocalDensity.current
    var headerHeightPx by remember { mutableIntStateOf(with(density) { 66.dp.roundToPx() }) }
    val headerHeight = with(density) { headerHeightPx.toDp() }
    // Height of the floating bar at the bottom (measured, with large font the buttons are one below the other): the lists leave
    // that much space below so that the last entry stays clear
    var leisteHoehePx by remember { mutableIntStateOf(0) }
    val leisteHoehe = with(density) { leisteHoehePx.toDp() }
    // The header scrolls away with the respective list; when swiping it is interpolated between both lists.
    fun listShift(list: LazyListState): Float =
        if (list.firstVisibleItemIndex > 0) -headerHeightPx.toFloat()
        else -list.firstVisibleItemScrollOffset.toFloat().coerceAtMost(headerHeightPx.toFloat())
    var widthPx by remember { mutableIntStateOf(0) }
    // The swipe position is only read when laying out and drawing (lambdas), never during composition:
    // this way the home page does not recompose at every frame while swiping.
    fun position(): Float = pager.currentPage + pager.currentPageOffsetFraction
    val onCash by remember { derivedStateOf { HomePage.cashShare(position()) > 0.5f } }

    // The profile leads back to where one came from (Portfolio or Cash). Whoever leaves it finds
    // it at the top again next time; that way the profile circle always lands in its place.
    var herkunft by rememberSaveable { mutableIntStateOf(HomePage.PORTFOLIO) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect {
            if (it != HomePage.PROFILE) {
                herkunft = it
                if (profileList.firstVisibleItemIndex > 0 || profileList.firstVisibleItemScrollOffset > 0) profileList.scrollToItem(0)
            }
        }
    }
    fun goTo(page: Int) { scope.launch { pager.animateScrollToPage(page) } }
    fun openProfile() { herkunft = pager.settledPage.takeIf { it != HomePage.PROFILE } ?: herkunft; goTo(HomePage.PROFILE) }

    // Back goes one level back: from the profile to where one came from, from Cash to Portfolio, from the calendar to the chart.
    // Only on Portfolio without calendar does it leave the app.
    BackButtonHandler(enabled = pager.currentPage != HomePage.PORTFOLIO) { goTo(if (pager.currentPage == HomePage.PROFILE) herkunft else HomePage.PORTFOLIO) }
    BackButtonHandler(enabled = pager.currentPage == HomePage.PORTFOLIO && kalender) { kalender = false; scrub = null }

    Box(Modifier.fillMaxSize().onSizeChanged { widthPx = it.width }) {
      // A third of the way already suffices for the page change. All three pages stay composed,
      // so that no page has to be created while swiping and the drag does not stutter.
      HorizontalPager(
          state = pager,
          modifier = Modifier.fillMaxSize().mouseSwipe(pager),
          beyondViewportPageCount = HomePage.COUNT - 1,
          flingBehavior = PagerDefaults.flingBehavior(state = pager, snapPositionalThreshold = 0.3f),
      ) { page ->
        when (page) {
        HomePage.PROFILE -> ProfileScreen(
            state = state,
            onOpen = onOpen,
            onNavigate = onProfileNavigate,
            onTransfer = { onTransfer("") },
            listState = profileList,
            // During the change the moving circle at the top shows the profile picture; only at the destination does the page take over
            avatarShown = { position() >= HomePage.PROFILE - HomePage.AVATAR_EPS },
        )
        HomePage.CASH -> {
          val letzteBuchungen = remember(account.transactions) { account.transactions.sortedByDescending { it.ts }.take(12) }
          LazyColumn(Modifier.fillMaxSize(), state = cashList) {
            item(key = "cash-header") { Spacer(Modifier.height(headerHeight)) }
            cashTab(state, account, letzteBuchungen, settings.hideBalances, maxOf(120.dp, leisteHoehe + 16.dp), onOpenActivity, onTransfer, onOpen, onTx = { txOffen = it },
                waehrung = Modifier.currencySwitch(state))
          }
        }
        else -> {
          val positionGroups = remember(valuation.positions) { valuation.positions.groupBy { groupOf(it) } }
          LazyColumn(Modifier.fillMaxSize(), state = portfolioList) {
            item(key = "portfolio-header") { Spacer(Modifier.height(headerHeight)) }

                item {
                    val selected = scrub
                    val shown = selected?.close ?: valuation.securities
                    // In the calendar the realized result of the month shown is next to the portfolio value
                    val monatsSumme = kalenderDaten?.let { TradeCalendar.monthOf(it.tage, kalenderMonat) }
                    val periodDiff = monatsSumme?.realisiert ?: periodDiffOf(shown)
                    val periodPct = if (reference > 0) periodDiff / reference * 100.0 else 0.0
                    // Without a reference price (chart still loading, after start) a dash is shown, not a zero with 0,00 %
                    val bezugFehlt = monatsSumme == null && !absolute && reference <= 0 && valuation.securities > 0
                    val headerText = if (monatsSumme != null || absolute) Fmt.money(abs(periodDiff)) else if (bezugFehlt) "–" else Fmt.pct(abs(periodPct))
                    val depotVerz by state.store.depotVerzeichnis.collectAsStateWithLifecycle()
                    var depotsOffen by remember { mutableStateOf(false) }
                    val prozent = settings.prozentModus
                    // Percent mode: the header shows the total return of the securities (value versus cost basis), not the cash share
                    // (which would always be 100 % with 0 EUR cash); next to it is the change of the chosen period
                    val rendite = if (valuation.invested > 0.0) (valuation.securities - valuation.invested) / valuation.invested * 100.0 else null
                    val kopfZahl = when {
                        settings.hideBalances -> "•••••• " + Fmt.symbol
                        prozent -> if (rendite != null) Fmt.signedPct(rendite, 1) else "–"
                        else -> Fmt.money(shown)
                    }
                    val kopfAenderung = when {
                        settings.hideBalances -> "••••"
                        prozent -> if (bezugFehlt) "–" else Fmt.pct(abs(periodPct))
                        else -> headerText
                    }
                    val untertitel =
                            when {
                                monatsSumme != null -> S.calRealizedIn(monthNameText(kalenderMonat))
                                selected != null -> Fmt.dateTime(selected.t)
                                eigen -> customPeriodText(eigenVon, eigenBis)
                                else -> S.rangeCaption(range)
                            } + (if (Fmt.anzeigeWaehrung != "EUR") "  " + S.fxRate("EUR", Fmt.anzeigeWaehrung, Fmt.num(Fmt.anzeigeJeEuro, 4)) else "") +
                                // If portfolio value and change come from remembered prices, the as-of time is shown
                                (app.tryfolio.engine.Runde10c.oldestAsOf(
                                    account.positions.filter { !it.isKnockedOut }.map { it.symbol },
                                    { s -> quotes[s]?.price?.let { p -> p.isFinite() && p > 0 } == true },
                                    { s -> altKurse[s]?.abgerufen },
                                )?.let { "  " + dataStateText(it) } ?: "")
                    PortfolioHeaderValue(
                        wertText = kopfZahl,
                        aenderung = periodDiff,
                        aenderungText = kopfAenderung,
                        // The header value stays neutral; the direction is carried by the triangle alone. The realized
                        // result in the calendar is green or red like the days below.
                        aenderungFarbig = monatsSumme != null,
                        tippbar = selected == null && monatsSumme == null,
                        untertitel = untertitel,
                        wertModifier = Modifier.currencySwitch(state),
                        oben = {
                            // With the desktop's sidebar the portfolio switcher is already there: not twice
                            if (depotVerz.eintraege.size > 1 && !LocalSeitenleiste.current) {
                                val aktivName = depotVerz.eintraege.firstOrNull { it.id == depotVerz.aktiv }?.name
                                    ?: app.tryfolio.i18n.Ausbau085Texte.t("depot.haupt")
                                Text(
                                    aktivName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainer)
                                        .clickable { depotsOffen = true }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                                Spacer(Modifier.height(4.dp))
                            }
                            if (depotsOffen) {
                                PortfolioSwitcherDialog(state) { depotsOffen = false }
                            }
                        },
                        onWechsel = { absolute = !absolute },
                    )
                }

                // Only for storage errors; the app does not show price outages as a notice
                if (saveError != null) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(S.error(saveError ?: "", ""),
                                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else IconButton(onClick = { scope.launch { state.market.refresh() } }) {
                                Icon(Icons.Filled.Refresh, S.reloadPrices)
                            }
                        }
                    }
                }

                if (valuation.positions.isNotEmpty() || hatKalender) {
                    item {
                        val selected = scrub
                        val lineColor = signal.lineFor(periodDiffOf(selected?.close ?: valuation.securities))
                        RangeSelector(
                            ranges = Range.entries,
                            // A custom period is created by long pressing „Max“ and keeps „Max“ highlighted
                            selected = if (kalenderAn) null else if (eigen) Range.MAX else range,
                            onSelect = { range = it; eigenVon = 0L; eigenBis = 0L; scrub = null; kalender = false },
                            onLongPress = if (valuation.positions.isNotEmpty()) ({ r -> if (r == Range.MAX) zeitraumWahl = true }) else null,
                            modifier = Modifier.padding(horizontal = 12.dp).padding(top = 20.dp, bottom = 6.dp),
                            trailing = {
                                // Calendar icon to the right of „Max“ switches to the trading calendar
                                CalendarToggle(active = kalenderAn) { kalender = !kalenderAn; scrub = null }
                            },
                        )
                        val daten = kalenderDaten
                        if (daten != null) {
                            TradeCalendarView(
                                daten = daten,
                                monat = kalenderMonat,
                                onMonat = { kalenderMonatText = it.toString() },
                                hideBalances = settings.hideBalances,
                                state = state,
                                onOpen = onOpen,
                                onTermine = onProfileNavigate,
                            )
                        } else Box(Modifier.fillMaxWidth().height(215.dp)) {
                            PriceChart(
                                candles = series,
                                modifier = Modifier.fillMaxWidth().height(215.dp),
                                lineColor = lineColor,
                                baseline = reference,
                                onScrub = { scrub = it },
                                emptyLabel = "",
                                startFraction = startFraction,
                                domain = domain,
                                mindestAnteil = if (range == Range.D1 && !eigen) TAGES_MINDEST_ANTEIL else 0.0,
                                preisText = if (settings.hideBalances) null else ({ Fmt.money(it) }),
                            )
                            ChartCrosshair(
                                candles = series,
                                selected = selected,
                                color = lineColor,
                                baseline = reference,
                                modifier = Modifier.fillMaxWidth().height(215.dp),
                                startFraction = startFraction,
                                domain = domain,
                                mindestAnteil = if (range == Range.D1 && !eigen) TAGES_MINDEST_ANTEIL else 0.0,
                            )
                        }
                        // No date or time line below the chart (22.11.)
                    }
                }

                item {
                    SectionHeader(S.investments, trailing = S.metricShort(settings.metric), onTrailingClick = { metricSheet = true }, unten = 2.dp)
                }

                if (valuation.positions.isEmpty()) {
                    item {
                        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp)) {
                            FloatingPill(S.importPortfolio, modifier = Modifier.fillMaxWidth(), filled = false, plus = true, onClick = portfolioImport)
                        }
                    }
                } else {
                    // Groups: stocks and ETFs, crypto, derivatives
                    listOf("STOCKS" to S.groupStocksEtfs, "CRYPTO" to S.crypto, "BONDS" to app.tryfolio.i18n.AnleihenTexte.text(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, "klasse"), "CURRENCY" to app.tryfolio.i18n.DevisenTexte.t("devisen"), "DERIVATIVES" to S.derivatives).forEach { (g, label) ->
                        val members = positionGroups[g] ?: return@forEach
                        item(key = "group-$g", contentType = "group-header") {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp, bottom = 2.dp),
                            )
                        }
                        itemsIndexed(members, key = { _, it -> "position-${it.key}" }, contentType = { _, _ -> "position" }) { zi, vp ->
                            val p = vp.position
                            val ko = p.isKnockedOut
                            AssetRow(
                                state = state, trenner = zi > 0,
                                symbol = p.symbol,
                                name = if (p.isDerivative) positionDisplayName(p) else app.tryfolio.engine.Anleihen.displayNameOf(p.symbol, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE) ?: abbreviatedName(p.symbol, p.name),
                                subtitle = when {
                                    ko -> S.knockedOut
                                    settings.hideBalances -> "•••• " + Fmt.symbol
                                    settings.prozentModus -> {
                                        val basis = valuation.securities.coerceAtLeast(1e-9)
                                        app.tryfolio.i18n.Ausbau085Texte.t("prozent.anteil", Fmt.pct((vp.value / basis * 100.0).coerceIn(0.0, 100.0), 1))
                                    }
                                    else -> Fmt.money(vp.value)
                                },
                                subtitleColor = if (ko) signal.down else null,
                                // On the right below the loss the day of repayment, because the second line is too short for it
                                rightCaption = p.derivative?.takeIf { ko }?.let { S.koRefundOn(Fmt.dayMonth(it.knockedOutAt + Trading.KO_SETTLE_MS)) },
                                change = if (ko) -1.0 else metricChange(vp, settings.metric),
                                changeText = when {
                                    settings.hideBalances && settings.metric.isAbsolute -> "••••"
                                    settings.prozentModus && settings.metric.isAbsolute -> Fmt.pct(abs(vp.profitPct))
                                    ko -> if (settings.metric.isAbsolute) Fmt.money(vp.invested) else Fmt.pct(100.0)
                                    else -> metricText(vp, settings.metric)
                                },
                                onValueClick = { state.cycleMetric() },
                                onClick = { if (p.isDerivative) onOpenDerivative(p.key) else onOpen(p.symbol) },
                            )
                        }
                    }
                }

                // Tiles below the positions, two per row, all as their own tile
                item(key = "kacheln") {
                    val open = account.orders.count { it.status == OrderStatus.OPEN }
                    val wetten = account.wetten.count { it.offen }
                    val gefolgt = state.followedPeople(settings).size
                    Column(Modifier.fillMaxWidth()) {
                        // Two tiles per row; with large system font, if a word does not fit into half the width, one per row
                        AdaptiveGrid(
                            2, Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp), abstandX = 8.dp, abstandY = 8.dp,
                        ) {
                            val k = Modifier
                            CompactTile(S.watchlist, (account.watchlist.size + account.hebelAlle.size).takeIf { it > 0 }?.toString(), plus = account.watchlist.isEmpty() && account.hebelAlle.isEmpty(), modifier = k, state = state, widget = app.tryfolio.data.WidgetKarten.WERTE) { watchSheet = true }
                            CompactTile(S.news, newsNeu?.toString() ?: "", modifier = k, state = state, widget = app.tryfolio.data.WidgetKarten.NEWS, onClick = onOpenNews)
                            CompactTile(S.maerkteTitel, "", modifier = k, state = state, widget = app.tryfolio.data.WidgetKarten.MAERKTE, onClick = onOpenMaerkte)
                            CompactTile(S.analytics, "", modifier = k, state = state, widget = app.tryfolio.data.WidgetKarten.ANALYTICS, onClick = onOpenAnalytics)
                            CompactTile(S.afTitel, "", modifier = k, state = state, widget = app.tryfolio.data.WidgetKarten.AKTIENFINDER, onClick = onOpenFinder)
                            CompactTile(S.copyTitle, gefolgt.takeIf { it > 0 }?.toString() ?: "", modifier = k, state = state, widget = app.tryfolio.data.WidgetKarten.COPYTRADING, onClick = onOpenCopy)
                            CompactTile(S.pmTitle, wetten.takeIf { it > 0 }?.toString() ?: "", modifier = k, state = state, widget = app.tryfolio.data.WidgetKarten.PROGNOSE, onClick = onOpenPredict)
                            CompactTile(S.knowledge, "", modifier = k, state = state, widget = app.tryfolio.data.WidgetKarten.WISSEN, onClick = onOpenKnowledge)
                            // The savings plans are a tab on the Orders page
                            CompactTile(S.orders, open.takeIf { it > 0 }?.toString() ?: "", modifier = k, state = state, widget = app.tryfolio.data.WidgetKarten.ORDERS, onClick = onOpenOrders)
                            // The tile "Meine Handelstage" (My trading days) is dropped, the calendar is behind the calendar icon (22.11.)
                            CompactTile(S.importPosition, null, plus = true, modifier = k, onClick = onOpenImport)
                        }
                    }
                }

            item { Spacer(Modifier.height(maxOf(110.dp, leisteHoehe + 6.dp))) }
          }
        }
        }
      }

      // Header: Portfolio | Cash, to the right of it the profile circle (see below).
      fun headerShiftY(pos: Float): Float {
          val f = pos.coerceIn(0f, 1f)
          return listShift(portfolioList) + (listShift(cashList) - listShift(portfolioList)) * f
      }
      Row(
          Modifier
              .fillMaxWidth()
              .offset {
                  val pos = position()
                  IntOffset(HomePage.headerShiftX(pos, widthPx), headerShiftY(pos).roundToInt())
              }
              .onSizeChanged { if (it.height > 0) headerHeightPx = it.height }
              .padding(start = 20.dp, end = 16.dp, top = 18.dp),
          verticalAlignment = Alignment.CenterVertically,
      ) {
          val active = MaterialTheme.colorScheme.onSurface
          val inactive = MaterialTheme.colorScheme.onSurfaceVariant
          // The colors of the titles follow the finger; the position is read only when drawing
          BasicText(
              S.portfolio,
              style = MaterialTheme.typography.headlineMedium,
              color = { lerp(active, inactive, HomePage.cashShare(position())) },
              modifier = Modifier.heightIn(min = 48.dp)
                  .selectable(pager.currentPage == HomePage.PORTFOLIO, interactionSource = null, indication = Tippflaeche(TippForm.TEXT, 0.dp, voll = true), role = Role.Tab) { goTo(HomePage.PORTFOLIO) }
                  .padding(top = 8.dp),
          )
          Spacer(Modifier.width(16.dp))
          BasicText(
              S.cash,
              style = MaterialTheme.typography.headlineMedium,
              color = { lerp(inactive, active, HomePage.cashShare(position())) },
              modifier = Modifier.heightIn(min = 48.dp)
                  .selectable(pager.currentPage == HomePage.CASH, interactionSource = null, indication = Tippflaeche(TippForm.TEXT, 0.dp, voll = true), role = Role.Tab) { goTo(HomePage.CASH) }
                  .padding(top = 8.dp),
          )
      }

      // Floating actions within thumb reach: on Portfolio „Handeln“ (Trade, opens the search for buying),
      // on Cash Invest and Transfer
      ActionRow(
          listOfNotNull((if (onCash) S.invest else S.handeln) to 29.dp, if (onCash) S.transfer to 29.dp else null),
          Modifier
              .align(Alignment.BottomCenter)
              .fillMaxWidth()
              .onSizeChanged { leisteHoehePx = it.height }
              .offset { IntOffset(HomePage.headerShiftX(position(), widthPx), 0) }
              .padding(horizontal = 20.dp, vertical = 24.dp),
      ) { knopf ->
          FloatingPill(
              label = if (onCash) S.invest else S.handeln,
              icon = if (onCash) Icons.AutoMirrored.Filled.TrendingUp else Icons.Filled.Search,
              filled = true,
              modifier = knopf,
          ) { onSearch() }
          if (onCash) FloatingPill(label = S.transfer, icon = Icons.Filled.SwapVert, filled = true, modifier = knopf) { onTransfer("") }
      }

      // Profile circle: small at the top right on Portfolio and Cash. On the way from Cash to Profile it grows
      // with the finger and glides to its place at the top left in the profile; there the circle of the
      // profile page takes over, which scrolls with the list. It is computed only when drawing (lambda), not during composition.
      val avatarActive by remember { derivedStateOf { position() < HomePage.PROFILE - 0.5f } }
      ProfileAvatar(
          initial = settings.ownerName.take(1).ifBlank { "T" }.uppercase(),
          tippRand = 3.dp,
          modifier = Modifier
              .graphicsLayer {
                  val pos = position()
                  transformOrigin = TransformOrigin(0f, 0f)
                  if (pos >= HomePage.PROFILE - HomePage.AVATAR_EPS) {
                      // At the destination: invisible and out of the way so that it does not intercept any touch
                      alpha = 0f
                      translationY = -100_000f
                  } else {
                      val small = HomePage.AVATAR_SMALL.toPx()
                      val large = HomePage.AVATAR_LARGE.toPx()
                      val scroll = if (profileList.firstVisibleItemIndex > 0) -3 * large else -profileList.firstVisibleItemScrollOffset.toFloat()
                      val f = HomePage.avatarFrame(
                          t = HomePage.avatarProgress(pos),
                          fromX = widthPx - HomePage.AVATAR_END.toPx() - small,
                          fromY = HomePage.AVATAR_TOP_SMALL.toPx() + headerShiftY(pos),
                          fromSize = small,
                          toX = HomePage.AVATAR_START.toPx(),
                          toY = HomePage.AVATAR_TOP_LARGE.toPx() + scroll,
                          toSize = large,
                      )
                      alpha = 1f
                      // The circle lies 3 dp inside the touch area
                      translationX = f.x - 3.dp.toPx() * f.scale
                      translationY = f.y - 3.dp.toPx() * f.scale
                      scaleX = f.scale
                      scaleY = f.scale
                  }
              }
              .then(if (avatarActive) Modifier.semantics { contentDescription = S.openProfile } else Modifier.clearAndSetSemantics { }),
          onClick = { if (position() < HomePage.PROFILE - 0.5f) openProfile() },
      )
    }

    if (zeitraumWahl) DateRangeDialog(eigenVon, eigenBis, onDismiss = { zeitraumWahl = false }) { von, bis ->
        eigenVon = minOf(von, bis); eigenBis = maxOf(von, bis); scrub = null; kalender = false; zeitraumWahl = false
    }
    if (metricSheet) {
        ModalBottomSheet(
            onDismissRequest = { metricSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        ) {
            Text(
                S.metricTitle,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(start = 24.dp, top = 8.dp, bottom = 12.dp),
            )
            Metric.entries.forEach { m ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { state.setMetric(m); metricSheet = false }
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(S.metricLabel(m), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    if (m == settings.metric) CheckMark(size = 17.dp)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    // Analyze watchlist as portfolio: index of the list while the analytics sheet for it is open
    var watchAnalyse by rememberSaveable { mutableStateOf<Int?>(null) }
    watchAnalyse?.let { wi -> WatchlistAnalysisSheet(state, wi, onDismiss = { watchAnalyse = null }, onOpen = { watchAnalyse = null; watchRueck.leave(); onOpen(it) }) }
    if (watchSheet) {
        androidx.compose.runtime.CompositionLocalProvider(LocalWatchlistAnalyse provides { wi -> watchAnalyse = wi }) {
        ReturnableSheet("watchlist", watchRueck) { WatchlistSheet(
            state = state,
            onDismiss = { watchSheet = false; watchLage = WatchlistLage(); watchRueck.forgetAll() },
            onOpen = { watchRueck.leave(); onOpen(it) },
            onAdd = { watchRueck.leave(); onSearch() },
            sofort = watchRueck.sofort,
            lage = watchLage,
        ) }
        }
        SheetSnapshot(watchRueck, "watchlist") { WatchlistSnapshot(state, watchLage) }
    }

    txOffen?.let { tx ->
        if (!txRueck.wartet) TransactionSheet(state, tx, onDismiss = { txOffen = null; txRueck.forgetAll() }, sofort = txRueck.sofort, onOpen = {
            if (tx.key.isNotBlank() && tx.key != tx.symbol && tx.type != TxType.CFD) { txRueck.leave(); onOpenDerivative(tx.key) }
            else if (tx.symbol.isNotBlank()) { txRueck.leave(); onOpen(tx.symbol) }
        })
        SheetSnapshot(txRueck, "buchung") { TransactionContent(state, tx, onOpen = {}) }
    }
}

// Watchlist metric: daily trend or development since being added.
fun watchChange(q: Quote, meta: WatchMeta?, m: WatchMetric): Double? = when (m) {
    WatchMetric.TODAY_PCT -> q.changePct
    WatchMetric.TODAY_ABS -> q.change
    WatchMetric.SINCE_ADDED_PCT -> meta?.takeIf { it.price > 0 }?.let { (q.price / it.price - 1.0) * 100.0 }
    WatchMetric.SINCE_ADDED_ABS -> meta?.takeIf { it.price > 0 }?.let { q.price - it.price }
    WatchMetric.SINCE_FIRST_PCT -> meta?.takeIf { it.ersterKurs > 0 }?.let { (q.price / it.ersterKurs - 1.0) * 100.0 }
    WatchMetric.SINCE_FIRST_ABS -> meta?.takeIf { it.ersterKurs > 0 }?.let { q.price - it.ersterKurs }
}

// ------------------------------------------------------------ Cash tab

private fun androidx.compose.foundation.lazy.LazyListScope.cashTab(
    state: AppState,
    account: Account,
    letzteBuchungen: List<Transaction>,
    hide: Boolean,
    unten: androidx.compose.ui.unit.Dp,
    onOpenActivity: () -> Unit,
    onTransfer: (String) -> Unit,
    onOpen: (String) -> Unit,
    onTx: (Transaction) -> Unit,
    waehrung: Modifier = Modifier,
) {
    item {
        Column(Modifier.padding(horizontal = 20.dp).padding(top = 26.dp, bottom = 18.dp)) {
            Text(if (hide) "•••••• " + Fmt.symbol else Fmt.money(account.cash), style = MaterialTheme.typography.displayMedium, modifier = waehrung)
            if (Fmt.anzeigeWaehrung != "EUR") Text(S.fxRate("EUR", Fmt.anzeigeWaehrung, Fmt.num(Fmt.anzeigeJeEuro, 4)), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            Text(
                if (account.reserved > 0) S.reservedForOrders(if (hide) "••••" else Fmt.money(account.reserved))
                else if (account.gebunden > 0.005) S.shFreeLine(if (hide) "••••" else Fmt.money(account.frei)) else S.available,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
            )
            // Balance tied up by sold options (0.77)
            if (account.gebunden > 0.005) Text(
                S.shTiedUpLine(if (hide) "••••" else Fmt.money(account.gebunden)),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp),
            )
        }
        ActionRow(listOf(S.deposit to 0.dp, S.withdraw to 0.dp), Modifier.padding(horizontal = 20.dp)) { knopf ->
            FloatingPill(label = S.deposit, filled = false, modifier = knopf) { onTransfer("deposit") }
            FloatingPill(label = S.withdraw, filled = false, modifier = knopf) { onTransfer("withdraw") }
        }
        Spacer(Modifier.height(8.dp))
    }
    // Statistics directly in the tab: periods to swipe, bubbles by amount and categories
    item(key = "statistik") { EmbeddedStatistics(state, onOpen) }
    item { SectionHeader(S.activity, chevron = true, onClick = onOpenActivity) }
    if (account.transactions.isEmpty()) item { EmptyHint(S.noTransactions, S.deposit to { onTransfer("deposit") }) }
    // Each booking opens its sheet with details and statement, as in the activity
    itemsIndexed(letzteBuchungen, key = { _, it -> "cash-${it.id}" }, contentType = { _, _ -> "tx" }) { zi, tx -> WithDivider(zi > 0) { androidx.compose.runtime.CompositionLocalProvider(LocalBetraegeVerdeckt provides hide) { TimelineRow(tx) { onTx(tx) } } } }
    item { Spacer(Modifier.height(unten)) }
}

// ------------------------------------------------------------ Helpers

private fun groupOf(vp: ValuedPosition): String = when {
    vp.position.derivative != null -> "DERIVATIVES"
    Symbols.typeOf(vp.position.symbol) == AssetType.CRYPTO -> "CRYPTO"
    Symbols.isBondSymbol(vp.position.symbol) -> "BONDS"
    Symbols.typeOf(vp.position.symbol) == AssetType.CURRENCY -> "CURRENCY"
    else -> "STOCKS"
}

fun metricChange(vp: ValuedPosition, m: Metric): Double = when (m) {
    Metric.SINCE_BUY_PCT -> vp.profitPct
    Metric.SINCE_BUY_ABS -> vp.profit
    Metric.TODAY_PCT -> vp.dayChangePct
    Metric.TODAY_ABS -> vp.dayChange
}

fun metricText(vp: ValuedPosition, m: Metric): String {
    val v = abs(metricChange(vp, m))
    return if (m.isAbsolute) Fmt.money(v) else Fmt.pct(v)
}

// Fallback level: the data points recorded locally. They are only used if no
// curve can be built from the price history of the held securities.
private fun historyFor(history: List<Snapshot>, range: Range): List<Snapshot> {
    val now = System.currentTimeMillis()
    val cutoff = when (range) {
        Range.D1 -> now - 86_400_000L
        Range.W1 -> now - 7 * 86_400_000L
        Range.M1 -> now - 30L * 86_400_000L
        Range.M3 -> now - 91L * 86_400_000L
        Range.M6 -> now - 182L * 86_400_000L
        Range.Y1 -> now - 365L * 86_400_000L
        Range.MAX -> 0L
    }
    // Drop old data points with total wealth instead of the securities value and points outside the period.
    val slice = history.filter { it.ts >= cutoff && it.securities != null && it.securities.isFinite() }
    if (slice.size <= 240) return slice
    val step = (slice.size + 239) / 240
    return slice.filterIndexed { i, _ -> i % step == 0 || i == slice.lastIndex }
}

// The three pages of the home page in one row.
internal object HomePage {
    const val PORTFOLIO = 0
    const val CASH = 1
    const val PROFILE = 2
    const val COUNT = 3

    // Share of Cash in the highlighting of the titles: 0 = Portfolio, 1 = Cash (and beyond).
    fun cashShare(position: Float): Float = position.coerceIn(0f, 1f)

    // Horizontal offset of header and buttons: between Portfolio and Cash they stay still,
    // on the way to Profile they glide out to the left with Cash.
    fun headerShiftX(position: Float, widthPx: Int): Int = (-(position - CASH).coerceIn(0f, 1f) * widthPx).roundToInt()

    // ---- Profile circle: small in the header (right), in the profile at its usual size (top left)
    val AVATAR_SMALL = 44.dp
    val AVATAR_LARGE = 56.dp
    // Distance of the small circle from the right edge and from the top (header: 18 dp margin, line 48 dp high).
    val AVATAR_END = 16.dp
    val AVATAR_TOP_SMALL = 20.dp
    // Place of the circle in the profile; its center is at the same height as that of the small circle (42 dp).
    val AVATAR_START = 20.dp
    val AVATAR_TOP_LARGE = 14.dp
    // From here on the profile counts as reached; the moving circle hands over to that of the profile page.
    const val AVATAR_EPS = 0.001f

    // Progress of the transformation: 0 on Portfolio and Cash, 1 in the profile; in between it follows the finger.
    fun avatarProgress(position: Float): Float = (position - CASH).coerceIn(0f, 1f)

    // Position (top left corner) and scale of the circle, relative to its full size toSize.
    data class AvatarFrame(val x: Float, val y: Float, val scale: Float)

    fun avatarFrame(t: Float, fromX: Float, fromY: Float, fromSize: Float, toX: Float, toY: Float, toSize: Float): AvatarFrame {
        val k = t.coerceIn(0f, 1f)
        val size = fromSize + (toSize - fromSize) * k
        return AvatarFrame(fromX + (toX - fromX) * k, fromY + (toY - fromY) * k, if (toSize > 0f) size / toSize else 1f)
    }
}

// Profile circle at full size with the initial; the header shows it scaled down (see HomePage).
@Composable
internal fun ProfileAvatar(initial: String, modifier: Modifier = Modifier, tippRand: androidx.compose.ui.unit.Dp = 0.dp, onClick: () -> Unit) {
    // tippRand: invisible margin around the circle so that the touch area reaches 48 dp even when scaled down in the header
    if (tippRand == 0.dp) {
        Box(
            modifier
                .size(HomePage.AVATAR_LARGE)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(initial, style = MaterialTheme.typography.titleLarge)
        }
        return
    }
    val quelle = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        modifier
            .size(HomePage.AVATAR_LARGE + tippRand * 2)
            .clickable(interactionSource = quelle, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(HomePage.AVATAR_LARGE)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .indication(quelle, androidx.compose.foundation.LocalIndication.current),
            contentAlignment = Alignment.Center,
        ) {
            Text(initial, style = MaterialTheme.typography.titleLarge)
        }
    }
}

// Custom period with „bis“ (to) instead of a dash (EN „to“)
private fun customPeriodText(vonTag: Long, bisTag: Long): String {
    fun dayOf(t: Long) = Fmt.date(t * Zeitraum.TAG + Zeitraum.TAG / 2)
    return if (vonTag == bisTag) dayOf(vonTag) else S.copyRange(dayOf(minOf(vonTag, bisTag)), dayOf(maxOf(vonTag, bisTag)))
}
