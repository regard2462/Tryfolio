package app.tryfolio.ui

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.ime
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.S
import app.tryfolio.market.Symbols
import app.tryfolio.engine.WatchBlatt
import app.tryfolio.plattform.mouseSwipe
import kotlinx.coroutines.launch
import app.tryfolio.data.AssetType
import app.tryfolio.data.Quote
import kotlin.math.abs

// Order as in the menu (since 5.92 with date added).
private enum class WatchSort { MANUAL, CHANGE, PRICE, NAME, MARKET_CAP, ADDED, SINCE_ADDED }

// Securities without a company market value, which go to the end when sorting by market value
private fun lacksCompanyValue(symbol: String): Boolean = Symbols.typeOf(symbol).let {
    it == AssetType.ETF || it == AssetType.INDEX || it == AssetType.COMMODITY || it == AssetType.CURRENCY || it == AssetType.BOND
}

// Watchlist as a sheet from below, with sorting and counter. The metric on the right changes by tap: daily trend,
// since adding and, if a security was added again, since first adding; each relative
// or absolute.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchlistSheet(
    state: AppState,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit = {},
    sofort: Boolean = false,
    // Scroll position while the sheet is closed for a page opened from it (Wiederkehr).
    lage: WatchlistLage = remember { WatchlistLage() },
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetStateFor(sofort),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        WatchlistContent(state, onOpen, onAdd, lage, merken = true)
    }
}

// Image of the watchlist under a page opened from it (see SheetSnapshot), at the same place as the sheet.
@Composable
fun WatchlistSnapshot(state: AppState, lage: WatchlistLage) =
    WatchlistContent(state, onOpen = {}, onAdd = {}, lage = lage, merken = false)

// Where the watchlist sheet was: the scroll position. The sheet closes while a page opened from it
// is open; afterwards and in the image below it is exactly there again.
@Stable
class WatchlistLage {
    var watchIndex by mutableIntStateOf(0)
    var watchVersatz by mutableIntStateOf(0)
}

@Composable
private fun WatchlistContent(
    state: AppState,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit,
    lage: WatchlistLage,
    // Only the real sheet writes its position back, not the image below.
    merken: Boolean,
) {
    val account by state.account.collectAsStateWithLifecycle()
    val frischeKurse by state.quotes.collectAsStateWithLifecycle()
    // Prices from the last start are shown with time until the fresh price; the orders never see them
    val altKurse by state.market.altKurse.collectAsStateWithLifecycle()
    val aktivRoh by state.watchAktiv.collectAsStateWithLifecycle()
    val anzahl = account.watchlisten.size
    val aktiv = WatchBlatt.activeOnes(aktivRoh, anzahl)
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val metric = settings.watchMetric
    // Every list gets its fixed ID, on which its view and sorting depend (before the first save)
    if (merken) LaunchedEffect(anzahl) { state.persistWatchIds() }

    // One page per list. Pager and remembered list follow each other: only when a page snaps in is the list
    // remembered, a switch by tab or a new list pages the pager there with animation.
    val anfang = remember { aktiv }
    val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = anfang) { anzahl }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    if (merken) LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { state.setActiveWatchlist(it) }
    }
    LaunchedEffect(aktiv) { if (pager.currentPage != aktiv) pager.animateScrollToPage(aktiv) }

    // Only the watchlist; trends, sentiment and heatmap are on the „Maerkte“ page. The sheet always rises to
    // full height, regardless of the number of entries. The pill is below the pager so that it does not cover any entry,
    // and the sheet drags everything as a unit.
    // When dragging down, the column's height grew: the "Hinzufuegen" (add) bar moved down ahead of the sheet (video
    // of 22.11., title stays, bar +45 to +77 pixels). The rest height is remembered and then set fixed, so the bar sticks to the sheet.
    var ruhe by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val dichteRuhe = androidx.compose.ui.platform.LocalDensity.current
    // The keyboard (for example when renaming a list) shrinks the window. This smaller height must not be remembered as the
    // rest height, otherwise the sheet stays half height after closing the keyboard (report 24.11.). While the keyboard
    // is open nothing is remembered, after it closes the rest height is measured again.
    val tastaturHoehe = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(dichteRuhe)
    val tastaturOffen by androidx.compose.runtime.rememberUpdatedState(tastaturHoehe > 0)
    LaunchedEffect(tastaturHoehe > 0) {
        if (tastaturHoehe == 0) {
            kotlinx.coroutines.delay(450)
            if (tastaturHoehe == 0) ruhe = 0
        }
    }
    Column(
        Modifier.fillMaxWidth()
            .then(if (ruhe > 0) Modifier.height(with(dichteRuhe) { ruhe.toDp() }) else Modifier.fillMaxHeight())
            .onSizeChanged { if (!tastaturOffen && (ruhe == 0 || it.height < ruhe)) ruhe = it.height },
    ) {
        Text(S.watchlist, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 10.dp))
        WatchlistTabs(state, account, pager, Modifier.padding(bottom = 8.dp)) { i -> scope.launch { pager.animateScrollToPage(i) } }
        androidx.compose.foundation.pager.HorizontalPager(
            state = pager,
            beyondViewportPageCount = 1,
            userScrollEnabled = merken,
            key = { it },
            modifier = Modifier.fillMaxWidth().weight(1f).mouseSwipe(pager),
        ) { i ->
            WatchlistPage(state, i, account, frischeKurse, altKurse, metric, lage, merken, i == anfang, pager, onOpen)
        }
        FloatingPill(
            label = S.add,
            plus = true,
            filled = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 16.dp),
            onClick = onAdd,
        )
    }
}

// One list of the pager. The position (scroll position for returning) applies only to the page that was there on opening.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatchlistPage(
    state: AppState,
    i: Int,
    account: app.tryfolio.data.Account,
    frischeKurse: Map<String, Quote>,
    altKurse: Map<String, app.tryfolio.market.MarketRepository.AltKurs>,
    metricStandard: app.tryfolio.data.WatchMetric,
    lage: WatchlistLage,
    merken: Boolean,
    mitLage: Boolean,
    pager: androidx.compose.foundation.pager.PagerState,
    onOpen: (String) -> Unit,
) {
    val symbole = account.watchlisten.getOrNull(i)?.symbole ?: emptyList()
    // 0.88: view of this list (metric, layout) and own order by dragging
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    // View and sort type depend on the fixed ID of the list, not on its position
    val listeId = account.watchlisten.getOrNull(i)?.id.orEmpty()
    val ansichtListe = remember(einstellungen.watchAnsicht, listeId) { app.tryfolio.engine.WatchAnsicht.von(einstellungen.watchAnsicht, listeId) }
    val sort = remember(ansichtListe.sortierung) { WatchSort.entries.firstOrNull { it.name == ansichtListe.sortierung } ?: WatchSort.NAME }
    val onSort = { w: WatchSort -> state.setWatchView(i, sortierung = if (w == WatchSort.NAME) "" else w.name) }
    val metric = when (ansichtListe.kennzahl) {
        app.tryfolio.engine.WatchAnsicht.Kennzahl.TAG_PROZENT -> app.tryfolio.data.WatchMetric.TODAY_PCT
        app.tryfolio.engine.WatchAnsicht.Kennzahl.TAG_BETRAG -> app.tryfolio.data.WatchMetric.TODAY_ABS
        else -> metricStandard
    }
    val karten = ansichtListe.layout == app.tryfolio.engine.WatchAnsicht.Layout.KARTEN
    var lokal by remember(symbole) { mutableStateOf<List<String>?>(null) }
    var gezogen by remember { mutableStateOf<String?>(null) }
    var zug by remember { mutableStateOf(0f) }
    val symboleListe = if (sort == WatchSort.MANUAL) (lokal ?: symbole) else symbole
    // [0.84] Watched leveraged products of this list: own rows below the securities, never in analysis and breadth of the list
    val hebel = account.watchlisten.getOrNull(i)?.hebel ?: emptyList()
    // [0.82] Weights of an imported list: share in percent per security
    val anteile = remember(symbole, account.watchlisten.getOrNull(i)?.gewichte) {
        app.tryfolio.engine.Watchlisten.sharesOf(symbole, account.watchlisten.getOrNull(i)?.gewichte.orEmpty())
    }
    val quotes = remember(frischeKurse, altKurse, symbole) {
        if (symbole.none { it !in frischeKurse && it in altKurse }) frischeKurse
        else frischeKurse + symbole.mapNotNull { s -> if (s in frischeKurse) null else altKurse[s]?.let { s to it.quote } }
    }

    val entries = remember(symboleListe, quotes, sort, account.watchMeta) {
        val list = symboleListe.map { it to quotes[it] }
        when (sort) {
            WatchSort.MANUAL -> list
            WatchSort.NAME -> list.sortedBy { (s, q) -> abbreviatedName(s, q?.name.orEmpty()).lowercase() }
            WatchSort.CHANGE -> list.sortedByDescending { (_, q) -> q?.changePct ?: -999.0 }
            WatchSort.PRICE -> list.sortedByDescending { (_, q) -> q?.price ?: 0.0 }
            // Largest companies first; ETFs, indices, commodities and currencies have no company market value and
            // are always at the end, by type and name (a fund volume would not be comparable with company values)
            WatchSort.MARKET_CAP -> list.sortedWith(
                compareBy<Pair<String, Quote?>> { (s, _) -> lacksCompanyValue(s) }
                    .thenByDescending { (s, q) -> if (lacksCompanyValue(s)) 0.0 else q?.marketCap?.takeIf { it > 0 } ?: -1.0 }
                    .thenBy { (s, _) -> Symbols.typeOf(s).ordinal }
                    .thenBy { (s, q) -> abbreviatedName(s, q?.name.orEmpty()).lowercase() },
            )
            WatchSort.SINCE_ADDED -> list.sortedByDescending { (s, q) ->
                q?.let { watchChange(it, account.watchMeta[s], app.tryfolio.data.WatchMetric.SINCE_ADDED_PCT) } ?: -999.0
            }
            // Most recently added first; without date at the end
            WatchSort.ADDED -> list.sortedByDescending { (s, _) -> account.watchMeta[s]?.addedAt ?: 0L }
        }
    }
    fun watchSortText(w: WatchSort) = when (w) {
        WatchSort.MANUAL -> app.tryfolio.i18n.AlarmRadar0812Texte.t("wl.sort.manuell")
        WatchSort.NAME -> S.sortByName; WatchSort.CHANGE -> S.sortByChange; WatchSort.PRICE -> S.sortByPrice
        WatchSort.MARKET_CAP -> S.wlSortMarktwert
        WatchSort.SINCE_ADDED -> S.wlSortSeit; WatchSort.ADDED -> S.wlSortDatum
    }
    var sortMenue by remember { mutableStateOf(false) }
    // Tab within the list: 0 securities, 1 news (headlines of this list's securities, as under News in the portfolio tab)
    var ansicht by androidx.compose.runtime.saveable.rememberSaveable(i) { mutableStateOf(0) }
    val newsAn = merken && ansicht == 1 && symbole.isNotEmpty()
    val newsStand by state.news.stand.collectAsStateWithLifecycle()
    var listeNews by remember(symbole) { mutableStateOf<List<app.tryfolio.market.Rss.Eintrag>>(emptyList()) }
    var newsGeladen by remember(symbole) { mutableStateOf(false) }
    LaunchedEffect(newsAn, symbole) {
        if (!newsAn) return@LaunchedEffect
        if (newsStand.geladenAm == 0L) runCatching { state.loadNews() }
        listeNews = runCatching { state.watchlistNews(symbole) }.getOrDefault(emptyList())
        // Without a single headline (fetch just failed) a second attempt after a short pause
        if (listeNews.isEmpty()) {
            kotlinx.coroutines.delay(5_000)
            listeNews = runCatching { state.watchlistNews(symbole) }.getOrDefault(emptyList())
        }
        newsGeladen = true
    }
    val namenListe = remember(symbole, quotes) { symbole.map { s -> quotes[s]?.name?.takeIf { it.isNotBlank() } ?: Symbols.name(s) } }
    val newsZeilen = remember(newsAn, listeNews, newsStand.eintraege, symbole, namenListe) {
        if (!newsAn) emptyList() else app.tryfolio.engine.NachrichtenListe.listForSymbols(newsStand.eintraege, listeNews, symbole, namenListe, System.currentTimeMillis())
    }
    val gemerktIds = rememberSavedNews(state)
    var offeneNews by remember { mutableStateOf<app.tryfolio.market.Rss.Eintrag?>(null) }

    // The list without stretch effect at the edge, otherwise its content stretches against the sheet's drag gesture. The position is
    // read only on the first composition; it is updated only by the page currently in front.
    val liste = rememberListScrolledPast({ if (mitLage) lage.watchIndex else 0 }, { if (mitLage) lage.watchVersatz else 0 })
    if (merken) LaunchedEffect(liste, pager) {
        snapshotFlow { Triple(pager.currentPage == i, liste.firstVisibleItemIndex, liste.firstVisibleItemScrollOffset) }
            .collect { (vorn, idx, versatz) -> if (vorn) { lage.watchIndex = idx; lage.watchVersatz = versatz } }
    }
    val analyse = LocalWatchlistAnalyse.current
    run {
        LazyColumn(Modifier.fillMaxSize(), state = liste, overscrollEffect = null, userScrollEnabled = merken) {
            // Analyze the list as a hypothetical portfolio (equal amount per security), with all tools of Analytics
            if (analyse != null && symbole.size >= 2 && merken) item(key = "analyse") {
                NavRow(app.tryfolio.i18n.Runde24Texte.t("wl.analyse")) { analyse(i) }
            }
            // Headlines on the securities of the list: own row, the securities remain the basic view
            if (merken && symbole.isNotEmpty()) item(key = "news-zeile") {
                NavRow(app.tryfolio.i18n.W25Texte.t("wn.zeile")) { ansicht = 1 }
            }
            // Leveraged products do not count in the analysis (own metrics, diversification and risk would be distorted): one sentence says so
            if (analyse != null && symbole.size >= 2 && hebel.isNotEmpty() && merken) item(key = "analyse-hebel") {
                Text(
                    if (hebel.size == 1) app.tryfolio.i18n.Hebel084Texte.t("hb.analyse.eins") else app.tryfolio.i18n.Hebel084Texte.t("hb.analyse.viele", hebel.size.toString()),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(S.entriesCount(symbole.size + hebel.size), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.weight(1f))
                    // A tap opens the sorting menu, like the period selection on the home page; with an empty list there is nothing to sort
                    if (entries.isNotEmpty()) androidx.compose.foundation.layout.Box {
                        Row(
                            Modifier
                                .textClick(4.dp, role = Role.Button) { sortMenue = true }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(watchSortText(sort), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(6.dp))
                            ChevronDown(width = 10.dp)
                        }
                        androidx.compose.material3.DropdownMenu(
                            expanded = sortMenue, onDismissRequest = { sortMenue = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            WatchSort.entries.forEach { w ->
                                DropdownMenuItem(
                                    text = { Text(watchSortText(w)) },
                                    trailingIcon = if (w == sort) { { CheckMark(size = 15.dp) } } else null,
                                    onClick = { onSort(w); sortMenue = false },
                                )
                            }
                        }
                    }
                }
                if (entries.isNotEmpty() || hebel.isNotEmpty()) Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WatchViewMenu(state, i, ansichtListe)
                    Spacer(Modifier.weight(1f))
                    Row(
                        Modifier.textClick(4.dp) { state.cycleWatchMetric() }.padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(S.watchMetricLabel(metric), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(6.dp))
                        ChevronDown(width = 10.dp)
                    }
                }
                // Breadth of the day: how many securities of the list are up and how many down
                // Period like the selected metric of the list (today, since adding, since first adding), always in percent
                // If the list itself is sorted by a period, that one applies
                val breiteArt = when {
                    sort == WatchSort.CHANGE -> app.tryfolio.data.WatchMetric.TODAY_PCT
                    sort == WatchSort.SINCE_ADDED || metric.isSinceAdded -> app.tryfolio.data.WatchMetric.SINCE_ADDED_PCT
                    metric.isSinceFirst -> app.tryfolio.data.WatchMetric.SINCE_FIRST_PCT
                    else -> app.tryfolio.data.WatchMetric.TODAY_PCT
                }
                if (entries.size >= 2) WatchBreadthRow(entries.map { (s, q) ->
                    if (breiteArt == app.tryfolio.data.WatchMetric.TODAY_PCT) q?.takeIf { it.prevClose > 0 }?.changePct
                    else q?.let { watchChange(it, account.watchMeta[s], breiteArt) }
                })
                Spacer(Modifier.height(8.dp))
            }

            if (entries.isEmpty() && hebel.isEmpty()) {
                item { EmptyHint(S.noWatchlist) }
            } else {
                if (karten) cardRows(state, entries, account, metric, ansichtListe.kennzahl, onOpen) else itemsIndexed(entries, key = { _, it -> it.first }) { zi, (symbol, q) ->
                    val meta = account.watchMeta[symbol]
                    val change = q?.let { watchChange(it, meta, metric) }
                    // Second line on the left the price; with „seit Hinzufuegen“ (since adding) the date is on the right below the value, with „seit
                    // erstem Hinzufuegen“ (since first adding) the first date (5.95: next to the price the line wrapped to three lines for long prices)
                    val seit = when {
                        meta == null -> null
                        metric.isSinceAdded -> S.addedOn(Fmt.date(meta.addedAt))
                        metric.isSinceFirst -> S.firstAddedOn(Fmt.date(meta.ersterZeitpunkt))
                        else -> null
                    }
                    // Sorted by market capitalization: the market value in short form on the right below the value, without a company value a
                    // dash, so that the subline shows the same everywhere in this sorting (0.68)
                    val boersenwert = if (sort != WatchSort.MARKET_CAP && ansichtListe.kennzahl != app.tryfolio.engine.WatchAnsicht.Kennzahl.BOERSENWERT) null
                        else q?.marketCap?.takeIf { it > 0 && !lacksCompanyValue(symbol) }?.let { Fmt.textWithSymbol(Fmt.compact(Fmt.displayOf(it)), Fmt.symbol) } ?: "–"
                    val assetZeile: @Composable () -> Unit = {
                    AssetRow(
                        symbol = symbol, trenner = zi > 0,
                        name = abbreviatedName(symbol, q?.name.orEmpty()),
                        subtitle = if (q != null) Fmt.quotePriceText(q) else "–",
                        // Small mark for the session: pre-market, after hours, night price
                        zusatz = q?.let { app.tryfolio.sessionMarker(it) }?.ifBlank { null },
                        rightCaption = altKurse[symbol]?.takeIf { symbol !in frischeKurse }?.let { dataStateText(it.abgerufen) } ?: boersenwert ?: seit ?: anteile[symbol]?.let { Fmt.pct(it * 100, 0) },
                        change = change,
                        changeText = change?.let { if (metric.isAbsolute) Fmt.money(abs(it)) else Fmt.pct(abs(it)) } ?: if (q != null && (metric.isSinceAdded || metric.isSinceFirst)) "–" else null,
                        onValueClick = { state.cycleWatchMetric() },
                        onClick = { onOpen(symbol) },
                        // Long press: menu with remove from watchlist and widget
                        state = state,
                    )
                    }
                    if (sort != WatchSort.MANUAL || !merken) assetZeile() else Row(
                        Modifier.fillMaxWidth().graphicsLayer { translationY = if (symbol == gezogen) zug else 0f }.zIndex(if (symbol == gezogen) 1f else 0f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) { assetZeile() }
                        DragHandleGrip(
                            onStart = { gezogen = symbol; zug = 0f; lokal = symbole },
                            onZug = { dy ->
                                zug += dy
                                val infos = liste.layoutInfo.visibleItemsInfo
                                val ich = infos.firstOrNull { it.key == symbol }
                                val akt = lokal ?: symbole
                                if (ich != null) {
                                    val mitte = ich.offset + ich.size / 2f + zug
                                    val ziel = infos.firstOrNull { it.key != symbol && it.key in akt && mitte >= it.offset && mitte < it.offset + it.size }
                                    if (ziel != null) {
                                        val von = akt.indexOf(symbol)
                                        val nach = akt.indexOf(ziel.key as String)
                                        lokal = app.tryfolio.engine.WatchAnsicht.shiftSignals(akt, von, nach)
                                        // The dragged field now lies at the place of the other: offset to the new position
                                        zug += if (nach > von) -ziel.size.toFloat() else (ich.offset - ziel.offset).toFloat()
                                    }
                                }
                            },
                            onEnde = { lokal?.let { state.reorderWatchlist(i, it) }; gezogen = null; zug = 0f },
                        )
                    }
                }
            }
            if (hebel.isNotEmpty()) leverageRows(state, hebel, account, metric, frischeKurse, altKurse, onOpen)
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
    if (newsAn) ModalBottomSheet(
        onDismissRequest = { ansicht = 0 },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        LazyColumn(Modifier.fillMaxWidth(), overscrollEffect = null) {
            item(key = "news-kopf") {
                Text(
                    app.tryfolio.i18n.W25Texte.t("wn.zeile"), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp),
                )
            }
            if (newsZeilen.isEmpty()) item(key = "news-leer") {
                EmptyHint(if (!newsGeladen) S.newsLoading else app.tryfolio.i18n.W25Texte.t("wn.leer"))
            } else itemsIndexed(newsZeilen, key = { _, e -> "n-" + e.id }, contentType = { _, _ -> "watch-news" }) { zi, e ->
                if (zi > 0) SeparatorLine()
                WatchlistNewsRow(
                    state, e, app.tryfolio.engine.NachrichtenListe.mentionedHoldings(e.titel, symbole, namenListe), quotes, gemerktIds,
                ) { offeneNews = e }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
    offeneNews?.let { n ->
        ArticleSheet(state, n, onOpen = { s -> onOpen(s) }, symbole = app.tryfolio.engine.NachrichtenListe.mentionedHoldings(n.titel, symbole, namenListe)) { offeneNews = null }
    }
}

// Action pill as it floats at the bottom over the lists: fully rounded, filled white with
// black text or as a calm variant in dark gray. accent colors the pill (derivatives).
@Composable
fun FloatingPill(
    label: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    filled: Boolean = true,
    icon: ImageVector? = null,
    plus: Boolean = false,
    enabled: Boolean = true,
    accent: androidx.compose.ui.graphics.Color? = null,
    onClick: () -> Unit,
) {
    val background = when {
        accent != null && filled -> accent
        filled -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentSoll = when {
        accent != null && filled -> contentColorOn(accent)
        filled -> MaterialTheme.colorScheme.surface
        else -> MaterialTheme.colorScheme.onSurface
    }
    val alpha = if (enabled) 1f else 0.4f
    val grund = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surface, background, alpha)
    // Disabled: text color chosen by the mixed surface (light on dark, dark on light), otherwise black stands on dark gray
    val content = if (enabled) contentSoll else contentColorOn(grund)
    Row(
        modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(Radius.chip))
            // Disabled: color mixed with the background instead of transparent, so that nothing shines through the button
            .background(grund)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = content,
            modifier = if (icon != null || trailing != null || plus) Modifier.weight(1f) else Modifier,
        )
        when {
            plus -> {
                Spacer(Modifier.width(10.dp))
                PlusGlyph(size = 17.dp, color = content, stroke = 2.2.dp)
            }
            icon != null -> {
                Spacer(Modifier.width(10.dp))
                Icon(icon, null, modifier = Modifier.size(19.dp), tint = content)
            }
            trailing != null -> {
                Spacer(Modifier.width(10.dp))
                Text(trailing, style = MaterialTheme.typography.labelLarge, color = content)
            }
        }
    }
}

// [0.84] Rows of a list's watched leveraged products: price of the product in euros, change per the selected
// metric of the list. A tap opens the product page (removal is there too), the underlying provides the logo.
private fun androidx.compose.foundation.lazy.LazyListScope.leverageRows(
    state: AppState,
    hebel: List<app.tryfolio.data.Derivative>,
    account: app.tryfolio.data.Account,
    metric: app.tryfolio.data.WatchMetric,
    frischeKurse: Map<String, Quote>,
    altKurse: Map<String, app.tryfolio.market.MarketRepository.AltKurs>,
    onOpen: (String) -> Unit,
) {
    item(key = "hebel-kopf") { SectionHeader(app.tryfolio.i18n.Hebel084Texte.t("hb.kopf")) }
    itemsIndexed(hebel, key = { _, d -> "h-" + d.id }, contentType = { _, _ -> "hebel" }) { zi, d ->
        // Price of the underlying as for the securities: until the fresh one is there, the cached one of the last start with time
        val alt = altKurse[d.underlying]?.takeIf { d.underlying !in frischeKurse }
        val frisch = if (alt != null) frischeKurse + (d.underlying to alt.quote) else frischeKurse
        val name = abbreviatedName(d.underlying, d.underlyingName) + " " + app.tryfolio.engine.Derivatives.label(d, app.tryfolio.i18n.I18n.locale)
        val jetzt = System.currentTimeMillis()
        val q = app.tryfolio.engine.Watchlisten.leverageQuote(d, frisch, jetzt, state.riskFree, name)
        val meta = account.watchMeta[d.id]
        val abgelaufen = app.tryfolio.engine.Watchlisten.isLeverageExpired(d, jetzt)
        val change = q?.takeIf { it.prevClose > 0 || metric.isSinceAdded || metric.isSinceFirst }?.let { watchChange(it, meta, metric) }
        val seit = when {
            d.isKnockedOut -> S.knockedOut
            abgelaufen -> app.tryfolio.engine.Watchlisten.sessionsUntilRemoval(d, jetzt).let { rest ->
                if (rest == null || rest <= 0) app.tryfolio.i18n.Hebel084Texte.t("hb.abgelaufen")
                else app.tryfolio.i18n.AlarmRadar0812Texte.t(if (rest == 1) "wl.verfall.eins" else "wl.verfall.n", rest.toString())
            }
            alt != null -> dataStateText(alt.abgerufen)
            meta == null -> null
            metric.isSinceAdded -> S.addedOn(Fmt.date(meta.addedAt))
            metric.isSinceFirst -> S.firstAddedOn(Fmt.date(meta.ersterZeitpunkt))
            else -> null
        }
        AssetRow(
            symbol = d.underlying, trenner = zi > 0,
            name = name,
            subtitle = if (q != null) Fmt.price(q.price) else "–",
            rightCaption = seit,
            change = change,
            changeText = change?.let { if (metric.isAbsolute) Fmt.money(abs(it)) else Fmt.pct(abs(it)) },
            onValueClick = { state.cycleWatchMetric() },
            onClick = { onOpen("derivat:" + d.id) },
        )
    }
}
