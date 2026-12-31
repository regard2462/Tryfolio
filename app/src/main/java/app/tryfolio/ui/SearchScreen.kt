package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import app.tryfolio.plattform.horizontalMouseScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.data.Instrument
import app.tryfolio.engine.Runde2Logik
import app.tryfolio.engine.Suchverlauf
import app.tryfolio.engine.Wertsuche
import app.tryfolio.i18n.Runde2Texte
import app.tryfolio.i18n.Runde8aTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Symbols
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlin.math.abs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

// Discover and search. The input field is at the bottom near the thumb, the suggestions above it: biggest movers, popular
// securities, then sorted by type. IPOs and sentiment are on the „Maerkte“ (markets) page.
@Composable
fun SearchScreen(state: AppState, onOpen: (String) -> Unit, onBack: () -> Unit, onDiscover: (String) -> Unit = {}) {
    // Opening a security closes the keyboard
    val tastatur = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val fokus = androidx.compose.ui.platform.LocalFocusManager.current
    val oeffnen = onOpen
    @Suppress("NAME_SHADOWING")
    val onOpen: (String) -> Unit = { s -> fokus.clearFocus(); tastatur?.hide(); oeffnen(s) }
    // Securities opened from the suggestions also go into the history
    val oeffnenMerken: (String) -> Unit = { s -> state.rememberSearch(s, historyEntryName(s)); onOpen(s) }
    // Likewise when switching to markets and lists, otherwise the keyboard stays open over the next page (0.69)
    val entdecken = onDiscover
    @Suppress("NAME_SHADOWING")
    val onDiscover: (String) -> Unit = { r -> fokus.clearFocus(); tastatur?.hide(); entdecken(r) }
    val quotes by state.quotes.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    // Search history (0.68): the display mixes recently and often searched securities, see Suchverlauf.rangfolge
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val verlaufAlle = remember(settings.suchverlauf) { Suchverlauf.readFrom(settings.suchverlauf) }
    var verlaufOffen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var loeschFrage by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val verlauf = remember(verlaufAlle, verlaufOffen, settings.suchverlaufAus) {
        if (settings.suchverlaufAus) emptyList()
        else Suchverlauf.sourcePriority(verlaufAlle, System.currentTimeMillis(), if (verlaufOffen) Suchverlauf.MAX_AUFGEKLAPPT else Suchverlauf.MAX_ANGEZEIGT)
    }
    val konto by state.account.collectAsStateWithLifecycle()
    // Read the input: ISIN, WKN or free text, see Wertsuche.auswerten
    val eingabe = remember(query) { Wertsuche.evaluate(query) }
    // The search field has focus on opening, the keyboard is there immediately
    val fokusAnfrage = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) {
        delay(100)
        runCatching { fokusAnfrage.requestFocus(); tastatur?.show() }
    }
    var remote by remember { mutableStateOf<List<MarketApi.SearchHit>>(emptyList()) }

    var searching by remember { mutableStateOf(false) }
    // [0.81] Term for which the network search is done: until then the page shows the loading indicator, also in the first frame after typing
    var fertigFuer by remember { mutableStateOf("") }
    var searchError by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    // Today's bonds from the yield curves (0.80); they are also among the hits when asked for
    val anleihenZins by state.anleihenZinsen.collectAsStateWithLifecycle()
    // Hits without network, from the first character on: own securities (history, portfolio, watchlist), then catalog
    // The catalog search and the similarity search run in the background and cancel on the next letter,
    // the main thread only does the input per keystroke
    val lokal by androidx.compose.runtime.produceState(emptyList<Wertsuche.Vorschlag>(), eingabe, verlaufAlle, konto.positions, konto.watchlist, anleihenZins) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val eigene = Wertsuche.eigene(
            eingabe.begriff, verlaufAlle,
            konto.positions.filter { !it.isDerivative }.map { it.symbol to it.name },
            konto.watchlist.map { it to (Symbols.find(it)?.name ?: quotes[it]?.name ?: it) },
        )
        // Exact ticker of a known US ETF comes before everything else („SPY“, „QQQ“)
        val etf = if (eingabe.art == Wertsuche.Art.TEXT) Runde2Logik.knownEtf(eingabe.begriff)?.let { (s, n) ->
            listOf(Wertsuche.Vorschlag(s, n, Wertsuche.Herkunft.KATALOG, 0, typeLabel(AssetType.ETF) + "  " + s))
        }.orEmpty() else emptyList()
        // Government bonds by name, issuer and term („Treasury“, „Bundesanleihe“, „US 10Y“)
        val anleihen = if (eingabe.art == Wertsuche.Art.TEXT) Runde2Logik.bondQuery(eingabe.begriff)?.let { f ->
            bondItems(anleihenZins, System.currentTimeMillis(), I18n.lang == Lang.DE).filter { item ->
                val a = app.tryfolio.engine.Anleihen.parse(item.symbol)
                a != null && (f.aussteller.isEmpty() || a.aussteller.code in f.aussteller) && (f.laufzeit == null || a.laufzeit == f.laufzeit)
            }.map { Wertsuche.Vorschlag(it.symbol, it.name, Wertsuche.Herkunft.KATALOG, 0, it.subtitle) }
        }.orEmpty() else emptyList()
        val katalog = Runde2Logik.sortCurrencies(eingabe.begriff, Wertsuche.searchCatalog(eingabe, Symbols.allOf())) { it.symbol }.map {
            // Ticker instead of ISIN; the ISIN is only added if it was searched for
            val mitIsin = it.isin.isNotBlank() && (eingabe.art == Wertsuche.Art.ISIN || eingabe.art == Wertsuche.Art.ISIN_TEIL || eingabe.art == Wertsuche.Art.ISIN_PRUEFZIFFER)
            Wertsuche.Vorschlag(it.symbol, it.name, Wertsuche.Herkunft.KATALOG, 0, typeLabel(it.type) + "  " + app.tryfolio.engine.Rest081Logik.displayTicker(it.symbol, it.type == AssetType.CRYPTO) + if (mitIsin) "  ${it.isin}" else "")
        }
        // Own corporate bonds from imports by name or ISIN
        val eigeneAnleihen = if (eingabe.begriff.length >= 3) ownBondItems(System.currentTimeMillis(), I18n.lang == Lang.DE).filter {
            it.name.contains(eingabe.begriff, ignoreCase = true) || it.isin.contains(eingabe.begriff, ignoreCase = true)
        }.map { Wertsuche.Vorschlag(it.symbol, it.name, Wertsuche.Herkunft.KATALOG, 0, it.subtitle) } else emptyList()
        // [0.90] An exact ticker comes before own hits and catalog
        Wertsuche.exactFirst(eingabe.begriff, Wertsuche.blendColors(eigene, etf + anleihen + eigeneAnleihen + katalog, emptyList())) { it.symbol }
        }
    }
    // Without hits: similar names in the built-in catalog („Teslla“ yields „Tesla“)
    val aehnlich by androidx.compose.runtime.produceState(emptyList<Pair<String, String>>(), eingabe.begriff, lokal.isEmpty()) {
        value = if (lokal.isEmpty() && eingabe.art == Wertsuche.Art.TEXT) {
            kotlinx.coroutines.delay(150)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Runde2Logik.fuzzyMatches(eingabe.begriff, Symbols.allOf().map { it.symbol to it.name }) }
        } else emptyList()
    }
    val lokalSymbole = remember(lokal) { lokal.map { it.symbol }.toSet() }
    val abrufe = remember { Wertsuche.Abruffolge() }

    LaunchedEffect(Unit) { state.market.track(Symbols.all.map { it.symbol }) }

    // Recently searched (0.68): load prices of the history securities
    LaunchedEffect(verlauf) { if (verlauf.isNotEmpty()) state.market.track(verlauf.map { it.symbol }) }

    // Load prices of the displayed hits
    LaunchedEffect(lokal) { if (lokal.isNotEmpty()) state.market.track(lokal.take(12).map { it.symbol }) }

    // The same stock on different venues (same name, matching euro price) shares the logo
    LaunchedEffect(remote, quotes) {
        if (remote.isEmpty()) return@LaunchedEffect
        val treffer = lokal.map { it.symbol to it.name } + remote.map { it.symbol to it.name }
        app.tryfolio.market.Gleichwerte.groupsOf(treffer) { quotes[it]?.price }
            .forEach { app.tryfolio.market.Gleichwerte.connectStream(it) }
    }

    // [0.84] ISIN of the app (ZZTRY...): a leveraged product of the app, never a security of the exchange. It does not go to the network; found are
    // products the app knows (portfolio, orders, watchlists, generated since start), see AppState.derivativeByIsin.
    // [0.88] Also the ISIN of a self-entered leveraged product, if the app knows it
    val appIsin = eingabe.art == Wertsuche.Art.ISIN && (app.tryfolio.engine.Derivatives.isAppIsin(eingabe.kennung) || state.derivativeByIsin(eingabe.kennung) != null)
    val hebelTreffer = remember(eingabe.kennung, appIsin, konto.positions, konto.orders, konto.hebelAlle) {
        if (appIsin) state.derivativeByIsin(eingabe.kennung) else null
    }
    LaunchedEffect(hebelTreffer?.underlying) { hebelTreffer?.let { runCatching { state.market.track(listOf(it.underlying)) } } }

    // Network search with debouncing. Each run has a number; a late response writes nothing more if
    // a newer run has started in the meantime.
    LaunchedEffect(eingabe.begriff) {
        val nr = abrufe.createNew()
        remote = emptyList(); searchError = false
        val art = eingabe.art
        // Beginning or wrong check digit of an ISIN do not go to the network (catalog and hint are enough)
        val netz = (art == Wertsuche.Art.ISIN && !appIsin) || art == Wertsuche.Art.WKN || (art == Wertsuche.Art.TEXT && Wertsuche.shouldSearchOnline(eingabe.begriff))
        searching = netz
        listState.scrollToItem(0)
        if (!netz) { fertigFuer = eingabe.begriff; return@LaunchedEffect }
        try {
            delay(if (art == Wertsuche.Art.TEXT) 350 else 120)
            val hits = when (art) {
                Wertsuche.Art.ISIN -> state.market.identifierSearch(eingabe.kennung, false, settings.land)
                Wertsuche.Art.WKN -> state.market.identifierSearch(eingabe.kennung, true, settings.land)
                else -> {
                    // Ticker variant and main query at the same time
                    kotlinx.coroutines.coroutineScope {
                        val k = async { Wertsuche.tickerVariant(eingabe.begriff)?.let { k -> runCatching { state.market.search(k) }.getOrDefault(emptyList()) }.orEmpty() }
                        val h = async { state.market.search(Wertsuche.networkTerm(eingabe.begriff)) }
                        k.await() + h.await()
                    }
                }
            }
            if (!abrufe.currentOne(nr)) return@LaunchedEffect
            remote = Wertsuche.exactFirst(eingabe.begriff, ((if (art == Wertsuche.Art.TEXT) state.searchCompanyList(query) else emptyList()) + hits).distinctBy { it.symbol }) { it.symbol }.take(12)
            if (remote.isNotEmpty()) state.market.track(remote.map { it.symbol })
            // One name everywhere: the full name from catalog, price or profile replaces a shortened or differently
            // written name of the search source (only if it spells out the same name)
            if (remote.isNotEmpty()) {
                val aktuell = remote
                val namen = kotlinx.coroutines.coroutineScope {
                    aktuell.take(8).map { h ->
                        async {
                            h.symbol to (kotlinx.coroutines.withTimeoutOrNull(4_000) { fullName(state, h) } ?: h.name)
                        }
                    }.map { it.await() }
                }.toMap()
                if (abrufe.currentOne(nr)) remote = remote.map { h -> namen[h.symbol]?.let { h.copy(name = it) } ?: h }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (abrufe.currentOne(nr)) searchError = true }
        finally { if (abrufe.currentOne(nr)) { searching = false; fertigFuer = eingabe.begriff } }
    }
    val netzGeplant = (eingabe.art == Wertsuche.Art.ISIN && !appIsin) || eingabe.art == Wertsuche.Art.WKN || (eingabe.art == Wertsuche.Art.TEXT && Wertsuche.shouldSearchOnline(eingabe.begriff))
    val suchtAnzeige = searching || (netzGeplant && fertigFuer != eingabe.begriff)

    // Discover: prices for the whole catalog collected once, from them „Beliebt“ (popular)
    val catalog = rememberCatalog()
    val stocks = catalog?.aktien.orEmpty()
    val snapshot = rememberSnapshot(state, remember(catalog) {
        catalog?.let { c -> c.aktien.map { it.s } + c.etfs.map { it.s } + c.basiswerte.map { it.s } }.orEmpty()
    })
    val popular = remember(snapshot, stocks, app.tryfolio.engine.Regionen.aktuell) { popularStocks(snapshot, stocks) }
    // Preview „Aktien“ (stocks): the three most popular securities (like „Beliebt“, without the additional German venues)
    // Not the same as in „Beliebt“ above: the next most popular (rank by volume), otherwise the first of the catalog
    val topStocks = remember(popular, stocks, snapshot) {
        val schon = popular.map { it.first }.toSet()
        stocks.filter { (it.c == "US" || it.c == "DE") && it.s !in schon }
            .mapNotNull { s -> snapshot[s.s]?.popularity()?.takeIf { it > 0 }?.let { s to it } }
            .sortedByDescending { it.second }.take(3).map { it.first }
    }

    // Preview of the entries indices, commodities and currencies: the first three underlyings of the catalog each
    val einstiege = remember(catalog) {
        listOf("INDEX" to DiscoverKind.INDICES, "ROHSTOFF" to DiscoverKind.COMMODITIES, "WAEHRUNG" to DiscoverKind.CURRENCIES).map { (klasse, kind) ->
            Triple(klasse, kind, catalog?.basiswerte.orEmpty().filter { it.k == klasse }.take(3))
        }
    }
    LaunchedEffect(Unit) { runCatching { state.yieldCurves() } }
    val anleihenVorschau = remember(anleihenZins) {
        bondItems(anleihenZins, System.currentTimeMillis(), I18n.lang == Lang.DE).filter { it.name.contains(" 10 ") && it.group in ANLEIHEN_VORSCHAU }
    }
    // Biggest movers of the day (same data path as the „Maerkte“ page): the five with the largest swing
    val bewegungenAlle = rememberMovements(state)
    var bewegungenFertig by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(5_000L); bewegungenFertig = true }
    val bewegungen = remember(bewegungenAlle) { bewegungenAlle.sortedByDescending { abs(it.third.sitzungPct) }.take(5) }
    // As-of date of the percentages if it is not today's trading day (pre-market, last session)
    val bewegungenStand = remember(bewegungen) { app.tryfolio.i18n.BewegungenTexte.captionFor(app.tryfolio.engine.BewegungenStand.stateOf(bewegungen.map { it.third }, System.currentTimeMillis())) }

    // Swiping down closes the search, like the security page
    val dismiss = rememberSwipeDownDismiss(onBack)
    Box(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(Modifier.fillMaxWidth().sheetDismiss(dismiss) { !listState.canScrollBackward }, state = listState) {

            item {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, S.back) }
                }
                Text(S.search, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(start = 20.dp, top = 4.dp))
            }

            if (query.isBlank()) {

                // Recently searched (0.68): recently and often opened hits, see Suchverlauf.rangfolge
                if (verlauf.isNotEmpty()) {
                    item { ExpandHeader(S.svVerlauf, "", verlaufOffen) { verlaufOffen = !verlaufOffen } }
                    itemsIndexed(verlauf, key = { _, e -> "verlauf-" + e.symbol }, contentType = { _, _ -> "verlauf" }) { zi, e ->
                        val q = quotes[e.symbol]
                        // [7b] An entry that only has the ticker as its name (remembered earlier) shows the name from list or catalog
                        val anzeige = e.name.takeIf { it.isNotBlank() && it != e.symbol } ?: historyEntryName(e.symbol)
                        // Bonds carry an internal ID and no daily change (860): subline and percent are omitted
                        val anleihe = Symbols.isBondSymbol(e.symbol)
                        WithDivider(zi > 0) { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                AssetRow(
                                    state = state,
                                    symbol = e.symbol,
                                    name = anzeige,
                                    subtitle = if (anleihe) null else app.tryfolio.engine.Rest081Logik.displayTicker(e.symbol, Symbols.typeOf(e.symbol) == AssetType.CRYPTO),
                                    change = if (anleihe) null else q?.changePct,
                                    changeText = if (anleihe) null else q?.let { Fmt.pct(abs(it.changePct)) },
                                    onClick = { state.rememberSearch(e.symbol, e.name); onOpen(e.symbol) },
                                )
                            }
                            IconButton(onClick = { state.removeSearchEntry(e.symbol) }, modifier = Modifier.padding(end = 8.dp)) {
                                Icon(Icons.Filled.Close, S.svRemove(anzeige), modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } }
                    }
                    item(key = "verlauf-knoepfe") {
                        // The buttons clear history and turn off are only shown when the history is expanded (22.11.)
                        if (verlaufOffen) Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            HistoryButton(S.svLoeschen, Modifier.weight(1f)) { loeschFrage = true }
                            HistoryButton(S.svAus, Modifier.weight(1f)) { state.setSearchHistoryOff(true); verlaufOffen = false }
                        }
                        if (loeschFrage) androidx.compose.material3.AlertDialog(
                            onDismissRequest = { loeschFrage = false },
                            title = { Text(Runde8aTexte.t("sv.frage")) },
                            text = { Text(Runde8aTexte.t("sv.text", verlaufAlle.size.toString())) },
                            confirmButton = { androidx.compose.material3.TextButton(onClick = { state.clearSearchHistory(); verlaufOffen = false; loeschFrage = false }) { Text(S.delete) } },
                            dismissButton = { androidx.compose.material3.TextButton(onClick = { loeschFrage = false }) { Text(S.cancel) } },
                        )
                    }
                }

                // Biggest movers, IPOs, sentiment and heatmap on their own page
                item { NavRow(S.maerkteTitel) { onDiscover(MAERKTE_ROUTE) } }
                // [0812] Discovery groups from the catalog
                item(key = "entdecken") { DiscoverBlock(state, oeffnenMerken) }

                // Biggest movers with percent, the whole list on the page behind
                // Heading and five placeholder rows are there at once; only if nothing comes after the loading deadline is the section dropped
                if (bewegungen.isNotEmpty() || !bewegungenFertig) {
                    item(key = "bewegungen-kopf") { SectionHeader(S.topMovers, chevron = true, unten = if (bewegungenStand != null) 2.dp else 12.dp, onClick = { onDiscover("discover/movers") }) }
                    bewegungenStand?.let { text -> item(key = "bewegungen-stand") { MoversAsOfRow(text) } }
                    if (bewegungen.isEmpty()) repeat(5) { i -> item(key = "bew-platz-$i") { PlaceholderRow(trenner = i > 0, mitUnterzeile = false) } }
                    bewegungen.forEachIndexed { i, (symbol, name, q) ->
                        item(key = "bew-$symbol") {
                            Column {
                                if (i > 0) SeparatorLine()
                                AssetRow(state = state, symbol = symbol, name = name, change = q.sitzungPct, changeText = Fmt.pct(abs(q.sitzungPct)), onClick = { state.rememberSearch(symbol, name.ifBlank { historyEntryName(symbol) }); onOpen(symbol) })
                            }
                        }
                    }
                }

                // Popular, see popularStocks
                item(key = "beliebt") {
                    SectionHeader(S.popular)
                    PopularBlock(state, popular, snapshot, oeffnenMerken)
                }

                if (catalog != null) {
                    item { SectionHeader(S.stocks, chevron = true, onClick = { onDiscover("discover/filter/STOCKS") }) }
                    val shownStocks = topStocks.ifEmpty { stocks.take(3) }
                    itemsIndexed(shownStocks, key = { _, st -> "stock-" + st.s }, contentType = { _, _ -> "asset" }) { zi, st ->
                        val q = snapshot[st.s]
                        AssetRow(state = state, trenner = zi > 0, symbol = st.s, name = st.n, change = q?.changePct, changeText = q?.let { Fmt.pct(abs(it.changePct)) }, onClick = { oeffnenMerken(st.s) })
                    }
                    item { SectionHeader(S.etfs, chevron = true, onClick = { onDiscover("discover/filter/ETFS") }) }
                    itemsIndexed(catalog.etfs.take(3), key = { _, e -> "etf-" + e.s }, contentType = { _, _ -> "asset" }) { zi, e ->
                        val q = snapshot[e.s]
                        AssetRow(state = state, trenner = zi > 0, symbol = e.s, name = e.n, subtitle = e.a.ifBlank { null }, change = q?.changePct, changeText = q?.let { Fmt.pct(abs(it.changePct)) }, onClick = { oeffnenMerken(e.s) })
                    }
                    einstiege.forEach { (klasse, kind, werte) ->
                        item(key = "kopf-$klasse") { SectionHeader(S.assetClassName(klasse), chevron = true, onClick = { onDiscover("discover/filter/${kind.name}") }) }
                        itemsIndexed(werte, key = { _, u -> "und-" + u.s }, contentType = { _, _ -> "asset" }) { zi, u ->
                            val q = snapshot[u.s]
                            AssetRow(
                                state = state, trenner = zi > 0,
                                symbol = u.s, name = if (I18n.lang == Lang.DE) u.nameDe else u.nameEn,
                                change = q?.changePct, changeText = q?.let { Fmt.pct(abs(it.changePct)) }, onClick = { oeffnenMerken(u.s) },
                            )
                        }
                    }
                } else {
                    groupSection(S.stocks, Symbols.dax + Symbols.usa, quotes, state, oeffnenMerken)
                    groupSection(S.etfs, Symbols.etfs, quotes, state, oeffnenMerken)
                }
                // Bonds: per issuer today's ten-year issue, behind it the list with pills per issuer
                item(key = "kopf-anleihen") { SectionHeader(app.tryfolio.i18n.AnleihenTexte.text(I18n.lang == Lang.DE, "titel"), chevron = true, onClick = { onDiscover("discover/filter/BONDS") }) }
                itemsIndexed(anleihenVorschau, key = { _, it -> "anleihe-" + it.symbol }, contentType = { _, _ -> "asset" }) { zi, it ->
                    AssetRow(state = state, trenner = zi > 0, symbol = it.symbol, name = it.name, subtitle = it.subtitle.ifBlank { null }, onClick = { oeffnenMerken(it.symbol) })
                }
                // Crypto: preview, the discovery lists are on their own page
                item(key = "kopf-krypto") { SectionHeader(S.crypto, chevron = true, onClick = { onDiscover(KRYPTO_ROUTE) }) }
                itemsIndexed(Symbols.crypto.take(3), key = { _, inst -> "krypto-" + inst.symbol }, contentType = { _, _ -> "asset" }) { zi, inst ->
                    val q = quotes[inst.symbol]
                    AssetRow(
                        state = state, trenner = zi > 0, symbol = inst.symbol, name = inst.name, subtitle = inst.symbol.substringBefore('-'),
                        change = q?.changePct, changeText = q?.let { Fmt.pct(abs(it.changePct)) }, onClick = { oeffnenMerken(inst.symbol) },
                    )
                }

                // Derivatives hang on an underlying: the note says where calls, puts, knock-outs and factors are
                item(key = "kopf-derivate") { SectionHeader(S.derivatives, chevron = true, onClick = { onDiscover("discover/filter/DERIVATIVES") }) }
                item(key = "hinweis-derivate") {
                    Text(
                        app.tryfolio.i18n.Runde3Texte.t("su.derivate"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }

            } else {

                // [0.90] Exact ticker first: if it is only in the network results, on top above the catalog; otherwise the source's order unchanged
                val ansicht = Wertsuche.resultView(eingabe.begriff, lokal, remote)
                val genauNetz = ansicht.genau
                val fern = ansicht.genau + ansicht.fern
                // Typos: similar names from the catalog with suggestion, but only without an exact hit and only once the network search is done
                val aehnlichZeigen = aehnlich.isNotEmpty() &&
                    app.tryfolio.engine.Runde7Logik.shouldShowSuggestion(eingabe.begriff, lokal.isEmpty(), fern.map { it.symbol to it.name }, suchtAnzeige)
                if (aehnlichZeigen) {
                    item(key = "kopf-aehnlich") { SectionHeader(Runde2Texte.t("su.meintest")) }
                    itemsIndexed(aehnlich, key = { _, v -> "aehnlich-" + v.first }, contentType = { _, _ -> "asset" }) { zi, v ->
                        val q = quotes[v.first]
                        AssetRow(
                            state = state, trenner = zi > 0, symbol = v.first, name = v.second, subtitle = v.first,
                            change = q?.changePct, changeText = q?.let { Fmt.pct(abs(it.changePct)) },
                            onClick = { state.rememberSearch(v.first, v.second); onOpen(v.first) },
                        )
                    }
                }
                if (hebelTreffer != null) {
                    item(key = "kopf-hebel") { SectionHeader(S.results) }
                    item(key = "treffer-hebel") {
                        val jetzt = System.currentTimeMillis()
                        val d = hebelTreffer
                        val name = abbreviatedName(d.underlying, d.underlyingName) + " " + app.tryfolio.engine.Derivatives.label(d, I18n.locale)
                        val q = app.tryfolio.engine.Watchlisten.leverageQuote(d, quotes, jetzt, state.riskFree, name)
                        AssetRow(
                            symbol = d.underlying, name = name,
                            subtitle = app.tryfolio.i18n.Hebel084Texte.t("hb.kopf") + "  " + app.tryfolio.engine.Derivatives.isinFor(d),
                            change = q?.takeIf { it.prevClose > 0 }?.changePct,
                            changeText = q?.takeIf { it.prevClose > 0 }?.let { Fmt.pct(abs(it.changePct)) },
                            rightCaption = q?.let { Fmt.price(it.price) },
                            onClick = { onOpen("derivat:" + d.id) },
                        )
                    }
                }
                if (lokal.isEmpty() && fern.isEmpty() && !aehnlichZeigen && hebelTreffer == null && suchtAnzeige) item(key = "laedt") { SearchLoadingRow(Modifier.padding(horizontal = 20.dp, vertical = 24.dp)) }
                if (lokal.isEmpty() && fern.isEmpty() && !aehnlichZeigen && hebelTreffer == null && !suchtAnzeige) {
                    item(key = "leer") {
                        EmptyHint(
                            when {
                                // An ISIN of the app never went to a source: "nichts gefunden" (nothing found) is the whole truth here
                                appIsin -> S.noResults
                                eingabe.art == Wertsuche.Art.ISIN_PRUEFZIFFER -> S.isinPruefziffer
                                eingabe.art == Wertsuche.Art.ISIN_TEIL -> S.isinUnvollstaendig
                                searchError -> S.searchUnavailable
                                // Without network or with Yahoo disabled "nichts gefunden" is not the truth: only the catalog was searched
                                state.market.isOffline() -> app.tryfolio.i18n.Runde12Texte.t("su.netz")
                                app.tryfolio.engine.Quellenwahl.isMainSourceOff() -> app.tryfolio.i18n.Runde12Texte.t("su.aus", app.tryfolio.i18n.Runde12Texte.sourceNameOf(app.tryfolio.engine.Quellenrang.Q.YAHOO))
                                else -> S.noResults
                            },
                        )
                    }
                    if (!appIsin) item(key = "leer-quelle-aus") { DisabledSourcesNote(listOf(app.tryfolio.engine.Quellenrang.Q.YAHOO), onDiscover) }
                }
                // Hits only from the catalog: without network or with Yahoo disabled it is stated that nothing further was searched (3310)
                if (lokal.isNotEmpty() && fern.isEmpty() && !suchtAnzeige && (state.market.isOffline() || app.tryfolio.engine.Quellenwahl.isMainSourceOff())) item(key = "nur-katalog") {
                    Text(
                        if (state.market.isOffline()) app.tryfolio.i18n.Runde12Texte.t("su.netz")
                        else app.tryfolio.i18n.Runde12Texte.t("su.aus", app.tryfolio.i18n.Runde12Texte.sourceNameOf(app.tryfolio.engine.Quellenrang.Q.YAHOO)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                }
                // [0.90] Exact ticker hit of the network search that the catalog does not know (e.g. GLD): at the very top
                if (genauNetz.isNotEmpty()) {
                    item(key = "kopf-treffer-genau") { SectionHeader(S.results) }
                    itemsIndexed(genauNetz, key = { _, hit -> "genau-" + hit.symbol }, contentType = { _, _ -> "asset" }) { zi, hit ->
                        val q = quotes[hit.symbol]
                        AssetRow(
                            state = state, trenner = zi > 0,
                            symbol = hit.symbol,
                            name = hit.name,
                            subtitle = "${app.tryfolio.engine.Rest081Logik.displayTicker(hit.symbol, Symbols.typeOf(hit.symbol) == AssetType.CRYPTO)}  ${hit.exchange}",
                            change = q?.changePct,
                            changeText = q?.let { Fmt.pct(abs(it.changePct)) },
                            rightCaption = q?.takeIf { it.price.isFinite() && it.price > 0 }?.let { Fmt.quotePriceText(it) },
                            onClick = { state.rememberSearch(hit.symbol, hit.name); onOpen(hit.symbol) },
                        )
                    }
                }
                if (lokal.isNotEmpty()) {
                    if (genauNetz.isEmpty()) item(key = "kopf-treffer") { SectionHeader(S.results) }
                    itemsIndexed(lokal, key = { _, v -> v.symbol }, contentType = { _, _ -> "asset" }) { zi, v ->
                        val q = quotes[v.symbol]
                        AssetRow(
                            state = state, trenner = zi > 0 || genauNetz.isNotEmpty(),
                            symbol = v.symbol,
                            name = v.name.ifBlank { Symbols.name(v.symbol) },
                            subtitle = v.unterzeile.ifBlank { app.tryfolio.engine.Rest081Logik.displayTicker(v.symbol, Symbols.typeOf(v.symbol) == AssetType.CRYPTO) },
                            change = q?.changePct,
                            changeText = q?.let { Fmt.pct(abs(it.changePct)) },
                            rightCaption = q?.takeIf { it.price.isFinite() && it.price > 0 }?.let { Fmt.quotePriceText(it) },
                            onClick = { state.rememberSearch(v.symbol, v.name); onOpen(v.symbol) },
                        )
                    }
                }
                if (ansicht.fern.isNotEmpty()) {
                    item(key = "kopf-weitere") { SectionHeader(if (lokal.isEmpty() && genauNetz.isEmpty()) S.results else S.otherVenues) }
                    itemsIndexed(ansicht.fern, key = { _, hit -> hit.symbol }, contentType = { _, _ -> "asset" }) { zi, hit ->
                        val q = quotes[hit.symbol]
                        AssetRow(
                            state = state, trenner = zi > 0,
                            symbol = hit.symbol,
                            name = hit.name,
                            subtitle = "${app.tryfolio.engine.Rest081Logik.displayTicker(hit.symbol, Symbols.typeOf(hit.symbol) == AssetType.CRYPTO)}  ${hit.exchange}",
                            change = q?.changePct,
                            changeText = q?.let { Fmt.pct(abs(it.changePct)) },
                            rightCaption = q?.takeIf { it.price.isFinite() && it.price > 0 }?.let { Fmt.quotePriceText(it) },
                            onClick = { state.rememberSearch(hit.symbol, hit.name); onOpen(hit.symbol) },
                        )
                    }
                    if (app.tryfolio.market.SecRueckfall.isFromCoinGecko(fern)) item(key = "coingecko") { CoinGeckoAttribution() }
                }
            }

            // Catalog hits appear at once; the network hits come below, without anything jumping
            if (query.isNotBlank() && searching && lokal.isNotEmpty()) item(key = "laedt-netz") {
                SearchLoadingRow(Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
            }
            item { Spacer(Modifier.height(120.dp)) }
        }

        // Search field at the bottom, within thumb reach
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).height(58.dp).clip(RoundedCornerShape(Radius.chip))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, null, modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(S.searchPlaceholder, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = LocalTextStyle.current.merge(MaterialTheme.typography.bodyLarge).copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.fillMaxWidth().focusRequester(fokusAnfrage),
                    )
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Close, S.clear, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.groupSection(
    title: String,
    items: List<Instrument>,
    quotes: Map<String, app.tryfolio.data.Quote>,
    state: AppState,
    onOpen: (String) -> Unit,
) {
    item { SectionHeader(title) }
    itemsIndexed(items.take(6), key = { _, it -> "$title-${it.symbol}" }, contentType = { _, _ -> "asset" }) { zi, inst ->
        val q = quotes[inst.symbol]
        AssetRow(
            state = state, trenner = zi > 0,
            symbol = inst.symbol,
            name = inst.name,
            subtitle = if (inst.type == AssetType.CRYPTO) inst.symbol.substringBefore('-') else S.sectorName(inst.sector),
            change = q?.changePct,
            changeText = q?.let { Fmt.pct(abs(it.changePct)) },
            onClick = { onOpen(inst.symbol) },
        )
    }
}

// Name for the search history: list of instruments, otherwise catalog, otherwise the ticker
private fun historyEntryName(symbol: String): String {
    Symbols.name(symbol).takeIf { it != symbol }?.let { return it }
    val c = Catalog.loaded() ?: return symbol
    return c.aktien.firstOrNull { it.s == symbol }?.n ?: c.etfs.firstOrNull { it.s == symbol }?.n ?: symbol
}

// Small button with border for the history actions
@Composable
private fun HistoryButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(20.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false)
    }
}

// Network search running: small loading indicator with text, even if there is no hit yet
@Composable
private fun SearchLoadingRow(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(S.searching, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Full name of a search hit: catalog, price of the source, for a shortened name the profile. A candidate counts only
// if it writes the same name (equal except for case) or extends it (the hit name is its beginning).
internal suspend fun fullName(state: AppState, h: MarketApi.SearchHit): String {
    fun fitsTo(k: String?): Boolean = k != null && k.isNotBlank() && (k.equals(h.name, true) || (k.length > h.name.length && k.startsWith(h.name, true)))
    Symbols.find(h.symbol)?.name?.takeIf { fitsTo(it) }?.let { return it }
    val q = state.quotes.value[h.symbol] ?: runCatching { state.market.refreshOne(h.symbol, 30_000L) }.getOrNull()
    q?.name?.takeIf { fitsTo(it) }?.let { return it }
    val gekuerzt = h.name.length >= 28 || h.name.none { it.isLowerCase() }
    if (gekuerzt) runCatching { state.profileFor(h.symbol) }.getOrNull()?.longName?.takeIf { fitsTo(it) }?.let { return it }
    return h.name
}
