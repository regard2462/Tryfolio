package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.WidgetKarten
import app.tryfolio.engine.Zahlenzeit
import app.tryfolio.i18n.S
import app.tryfolio.market.IpoKalender
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import app.tryfolio.plattform.mouseSwipe
import kotlinx.coroutines.launch
import kotlin.math.abs

// Route of the „Maerkte“ (Markets) page (tile on the home page, search, „Schnellzugriff“ (quick access) widget).
const val MAERKTE_ROUTE = "maerkte"

// Tabs of the page in this order.
private enum class MaerkteReiter { HEATMAP, GLOBUS, TRENDS, BEWEGUNGEN, STIMMUNG, AUSBLICK, LAGE, ZYKLEN }

// „Maerkte“ (Markets) page (since 5.91): what is going on in the market, independent of your own portfolio. Tabs heatmap, trends (industries,
// Yahoo, Reddit), movers (biggest moves, IPOs and dividends), sentiment (Fear & Greed, market phase,
// early warning signs, market curves, futures markets) and outlook (what the market expects, bubble detector, since 5.92).
@Composable
fun MarketsScreen(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit, oeffnen: (String) -> Unit, startReiter: String? = null, startEbene: String? = null, startLand: String? = null, startAbschnitt: String? = null) {
    val reiter = MaerkteReiter.entries
    var gewaehlt by rememberSaveable { mutableIntStateOf(reiter.indexOfFirst { it.name.equals(startReiter, ignoreCase = true) }.coerceAtLeast(0)) }
    val pager = rememberPagerState(initialPage = gewaehlt.coerceIn(0, reiter.size - 1)) { reiter.size }
    // [0.76] Chokepoint from the outlook: own sheet with a map instead of a jump into the globe
    var engpassId by remember { mutableStateOf<String?>(null) }
    engpassId?.let { id -> OpenBottleneckSheet(state, id, onOpen = onOpen, onDismiss = { engpassId = null }) }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { gewaehlt = it } }
    // [Memory] The pager builds the neighbouring pages in advance. Heatmap, trends, movers, sentiment and outlook load their data
    // on composition; only once a page has been in front is it filled. Otherwise opening one page would also fetch the figures of the
    // neighbours (for the globe the whole trends page, about two thirds of the memory load on first opening).
    val startSeite = remember { gewaehlt.coerceIn(0, reiter.size - 1) }
    var besucht by remember { mutableStateOf(setOf(startSeite)) }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { s -> if (s !in besucht) besucht = besucht + s } }
    val scope = rememberCoroutineScope()
    val listen = remember { List(reiter.size) { LazyListState() } }
    val trends = remember { TrendsLage() }
    val dismiss = rememberSwipeDownDismiss(onBack)

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) {
                when (reiter.getOrNull(pager.currentPage)) {
                    MaerkteReiter.TRENDS -> trends.index == 0 && trends.versatz == 0
                    MaerkteReiter.HEATMAP, null -> true
                    MaerkteReiter.GLOBUS -> !listen[pager.currentPage].canScrollBackward
                    else -> !listen[pager.currentPage].canScrollBackward
                }
            },
    ) {
        ScreenHeader(S.maerkteTitel, null, onBack)
        // A long press on a tab offers the widget for it (Android only)
        val wm = rememberTabWidgetMenu(state) { i -> app.tryfolio.data.WidgetVorgabe.marketsDefault(reiter[i].name) }
        TrackingTabs(
            anzahl = reiter.size,
            pager = pager,
            langDruecken = wm.langDruecken,
            menue = { i -> wm.openTabMenu(i) },
            titel = { i ->
                when (reiter[i]) {
                    MaerkteReiter.BEWEGUNGEN -> S.maerkteBewegungen
                    MaerkteReiter.STIMMUNG -> S.widgetStimmung
                    MaerkteReiter.AUSBLICK -> S.maerkteAusblick
                    MaerkteReiter.LAGE -> S.lbTitel
                    MaerkteReiter.ZYKLEN -> app.tryfolio.i18n.ZyklenTexte.t("titel")
                    MaerkteReiter.TRENDS -> S.trendsTitel
                    MaerkteReiter.HEATMAP -> S.heatmap
                    MaerkteReiter.GLOBUS -> S.globusTitel
                }
            },
            modifier = Modifier.padding(vertical = 12.dp),
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        // A rather vertical gesture locks the horizontal pagers (outer and inner) until release
        val richtung = remember { WischRichtung() }
        CompositionLocalProvider(LocalWischRichtung provides richtung) {
        HorizontalPager(
            state = pager, beyondViewportPageCount = 1, verticalAlignment = Alignment.Top,
            userScrollEnabled = !richtung.senkrecht,
            modifier = Modifier.fillMaxWidth().weight(1f).detectSwipeDirection(richtung).mouseSwipe(pager),
        ) { seite ->
            val frei = seite in besucht
            when (reiter[seite]) {
                MaerkteReiter.BEWEGUNGEN -> if (frei) MoversTab(state, listen[seite], onOpen, oeffnen) else PageWaiting()
                MaerkteReiter.STIMMUNG -> if (frei) SentimentTab(state, listen[seite], onOpen, oeffnen) else PageWaiting()
                MaerkteReiter.AUSBLICK -> if (!frei) PageWaiting() else OutlookTab(state, listen[seite], oeffnen, onEngpass = { engpassId = it }, startAbschnitt = startAbschnitt)
                MaerkteReiter.ZYKLEN -> CyclesTab(state, listen[seite], aktiv = pager.currentPage == seite, onOpen = onOpen, startAbschnitt = startAbschnitt)
                MaerkteReiter.LAGE -> SituationTab(state, listen[seite], aktiv = pager.currentPage == seite, oeffnen = oeffnen, onEngpass = { engpassId = it }, onOpen = onOpen)
                MaerkteReiter.TRENDS -> if (!frei) PageWaiting() else TrendsPage(state, onOpen, trends, merken = true, mitStimmung = false, startAbschnitt = startAbschnitt, onNews = { oeffnen("news/branche/$it") })
                MaerkteReiter.HEATMAP -> if (frei) HeatmapTab(state, onOpen, oeffnen, aktiv = pager.currentPage == seite) else PageWaiting()
                MaerkteReiter.GLOBUS -> GlobeTab(
                    state, listen[seite], aktiv = pager.currentPage == seite, onOpen = onOpen,
                    zuStimmung = { scope.launch { pager.animateScrollToPage(reiter.indexOf(MaerkteReiter.STIMMUNG)) } },
                    startEbene = startEbene, startLand = startLand, startAbschnitt = startAbschnitt,
                    zuAusblick = { oeffnen("$MAERKTE_ROUTE/ausblick/$it") },
                )
            }
        }
        }
    }
}

// Placeholder of a page that has never been in front (the data loads only once it is selected)
@Composable
private fun PageWaiting() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(S.loading, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SentimentTab(state: AppState, liste: LazyListState, onOpen: (String) -> Unit, oeffnen: (String) -> Unit) {
    val daten = rememberSentimentState(state)
    var kurven by rememberSheetOpen("Maerkte:kurven#1")
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        sentimentSections(state, daten, onOpen, oeffnen, onKurven = { kurven = true })
        item(key = "stimmung-ende") { Spacer(Modifier.height(40.dp)) }
    }
    if (kurven) YieldCurvesSheet(state) { kurven = false }
}

// „Bewegungen“ (movers) tab: the eight stocks with the largest daily change, the IPOs and the dividends of the
// next trading day, each with the way to the whole list. Without prices, the biggest moves among the
// built-in securities.
@Composable
private fun MoversTab(state: AppState, liste: LazyListState, onOpen: (String) -> Unit, oeffnen: (String) -> Unit) {
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val catalog = rememberCatalog()
    val ipos = catalog?.ipos?.abgeschlossen.orEmpty()
    val alle = rememberMovements(state)
    val ipoKurse = rememberSnapshot(state, remember(catalog) { catalog?.ipos?.abgeschlossen?.map { it.s }.orEmpty() })
    // [Scrolling] quotes (every price message) only counts while the list from the catalogue is empty and the fallback is built from all prices
    val bewegungen = remember(alle, if (alle.isEmpty()) quotes else null) {
        alle.ifEmpty {
            app.tryfolio.market.Symbols.all.mapNotNull { i -> quotes[i.symbol]?.takeIf { it.prevClose > 0 }?.let { Triple(i.symbol, i.name, it) } }
        }.sortedByDescending { abs(it.third.sitzungPct) }.take(8)
    }

    // As-of date of the percentages if it is not today's trading day (pre-market, last session)
    val bewegungenStand = remember(bewegungen) { app.tryfolio.i18n.BewegungenTexte.captionFor(app.tryfolio.engine.BewegungenStand.stateOf(bewegungen.map { it.third }, System.currentTimeMillis())) }

    var iposAlle by rememberSaveable { mutableStateOf(false) }
    // Today's bonds from the yield curves
    val anleihenZins by state.anleihenZinsen.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { runCatching { state.yieldCurves() } }
    val anleihen = remember(anleihenZins) {
        bondItems(anleihenZins, System.currentTimeMillis(), app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE).filter { it.name.contains(" 10 ") && it.group in ANLEIHEN_VORSCHAU }
    }
    val hinweise = rememberMoverHints(state, remember(bewegungen) { bewegungen.map { it.first to it.second } })

    // The next announced IPOs from the Nasdaq calendar (5.95)
    var ipoKalender by remember { mutableStateOf<List<IpoKalender.Angebot>?>(null) }
    LaunchedEffect(Unit) { ipoKalender = rethrowCancellation { state.ipoCalendar() }.getOrNull() }
    // plus the largest upcoming and filed offerings, so big names are not missing
    val demnaechst = remember(ipoKalender) {
        val l = ipoKalender.orEmpty()
        (l.filter { it.status == IpoKalender.Status.ANGEKUENDIGT }.sortedBy { it.tag ?: Long.MAX_VALUE }.take(3) +
            app.tryfolio.engine.IpoUebersicht.largestOfferings(l, 3)).distinctBy { it.deal }
    }

    // Next trading day in New York (today on weekdays), for quarterly results and dividends
    // The date in New York is re-read every minute, so the day moves on over midnight there
    var neuYorkUhr by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); neuYorkUhr = System.currentTimeMillis() } }
    val heuteNeuYork = remember(neuYorkUhr / 60_000L) { java.time.LocalDate.now(java.time.ZoneId.of("America/New_York")) }
    val tag = remember(heuteNeuYork) {
        app.tryfolio.market.Quartalszahlen.weekOf(heuteNeuYork, 0).first { it >= heuteNeuYork || it.dayOfWeek == java.time.DayOfWeek.FRIDAY }
    }
    var zahlenTag by remember { mutableStateOf<Pair<java.time.LocalDate, List<app.tryfolio.market.Quartalszahlen.Termin>>?>(null) }
    var zahlenFehlt by remember { mutableStateOf(false) }
    var zahlenVersuch by remember { mutableIntStateOf(0) }
    // A tap on a date first shows the overview (5.97); own symbols for it as on the results page
    var zahlenBlatt by remember { mutableStateOf<app.tryfolio.market.Quartalszahlen.Termin?>(null) }
    val stand by state.account.collectAsStateWithLifecycle()
    val eigeneSymbole = remember(stand) { (stand.positions.filter { !it.isDerivative }.map { it.symbol } + stand.watchlist).toSet() }
    // Same choice Known or All as on the quarterly results page (0.68)
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    val zahlenAlle = einstellungen.quartalszahlenAlle
    // The dates come from Nasdaq (consent required, still off after consenting to Yahoo); with a key at Finnhub or Alpha Vantage it also works without
    val nasdaqAus = rememberNasdaqOff() && app.tryfolio.market.Quartalszahlen.fundProvider(einstellungen.keyFinnhub, einstellungen.keyAlphaVantage) == null
    LaunchedEffect(tag, zahlenVersuch, nasdaqAus) {
        zahlenFehlt = false
        zahlenTag = null
        val l = rethrowCancellation { state.quarterlyDates(listOf(tag))[tag] }.getOrNull()
        val zusatz = rethrowCancellation { state.ownEarningsDates(listOf(tag), l.orEmpty().map { it.symbol }.toSet()) }.getOrDefault(emptyList())
        currentCoroutineContext().ensureActive()
        if (l == null && zusatz.isEmpty()) { zahlenFehlt = true; return@LaunchedEffect }
        val konto = state.account.value
        val eigene = (konto.positions.filter { !it.isDerivative }.map { it.symbol } + konto.watchlist).toSet()
        // All dates of the day; which are shown follows the choice Known or All (0.68)
        zahlenTag = tag to (
            app.tryfolio.market.Quartalszahlen.dedupeShareClasses(l.orEmpty().map { if (it.symbol in eigene) it.copy(eigen = true) else it }) + zusatz
        )
    }

    val qzFuenf = remember(zahlenTag, zahlenAlle) {
        zahlenTag?.let { app.tryfolio.market.Quartalszahlen.previewOf(it.second, zahlenAlle) }.orEmpty()
    }

    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        // Futures on S&P 500, Nasdaq 100, Russell 2000 and Dow (0.88), highlighted before the US open
        item(key = "futures", contentType = "futures") { FuturesBarBlock(state, onOpen) }
        // The eleven sectors of the S&P 500 are in Trends under industries and themes (periods today to 1 year)
        item(key = "sektoren", contentType = "sektoren") { LinkText(app.tryfolio.i18n.MarktDaten0812Texte.t("sek.titel"), Modifier.padding(horizontal = 20.dp)) { oeffnen("maerkte/trends/durchbrueche") } }
        // Exchange live blog (0.89): one row after „Sektoren“ (sectors), before the heading of the biggest moves
        item(key = "bewegungen-liveblog") { Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) { LiveblogRow("boerse-bewegungen") } }
        item(key = "bewegungen-kopf") { WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.marketsDefault("bewegungen"), Modifier.fillMaxWidth()) { SectionHeader(S.topMovers, chevron = true, unten = if (bewegungenStand != null) 2.dp else 12.dp, onClick = { oeffnen("discover/movers") }) } }
        bewegungenStand?.let { text -> item(key = "bewegungen-stand") { MoversAsOfRow(text) } }
        // Yahoo switched off: the list is incomplete (catalogue securities without price), the note is shown with it; empty only after the loading deadline with a reason
        item(key = "bewegungen-aus") { DisabledSourcesNote(listOf(app.tryfolio.engine.Quellenrang.Q.YAHOO), oeffnen) }
        if (bewegungen.isEmpty()) item(key = "bewegungen-leer") {
            val frist = rememberLoadDeadline(true)
            if (frist) NoPricesNote(state, oeffnen, app.tryfolio.i18n.Runde12Texte.t("leer.kurse"), Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) else EmptyHint(S.trLaedt)
        }
        itemsIndexed(bewegungen, key = { _, it -> "m-" + it.first }, contentType = { _, _ -> "mover" }) { zi, (symbol, name, q) ->
            WithDivider(zi > 0) { MoverRow(state, MoverEintrag(symbol, name, q, q.sitzungPct), hinweise, onOpen) }
        }

        // The next announced IPOs from the Nasdaq calendar (5.95), below them the latest ones from
        // the catalogue with a price
        if (demnaechst.isNotEmpty() || ipos.isNotEmpty()) {
            item(key = "ipos-kopf") { WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.eventsOf(app.tryfolio.data.WidgetVorgabe.TERMIN_IPO), Modifier.fillMaxWidth()) { SectionHeader(S.ipos, chevron = true, onClick = { oeffnen("discover/ipos") }) } }
            itemsIndexed(demnaechst, key = { _, it -> "ik-" + it.deal }, contentType = { _, _ -> "ipo" }) { zi, a ->
                WithDivider(zi > 0) { IpoRow(a, null, null) { oeffnen("discover/ipos") } }
            }
            itemsIndexed(if (iposAlle) ipos else ipos.take(5), key = { _, it -> "i-" + it.s }, contentType = { _, _ -> "asset" }) { zi, ipo ->
                val q = ipoKurse[ipo.s] ?: quotes[ipo.s]
                AssetRow(
                    state = state,
                    symbol = ipo.s, name = ipo.name, subtitle = listOf(ipo.boerse, isoDate(ipo.datum) ?: ipo.datum).filter { it.isNotBlank() }.joinToString("  ").ifBlank { null },
                    change = q?.changePct, changeText = q?.let { Fmt.pct(abs(it.changePct)) }, onClick = { onOpen(ipo.s) },
                    trenner = zi > 0 || demnaechst.isNotEmpty(),
                )
            }
            if (ipos.size > 5) item(key = "ipos-mehr", contentType = "pfeil") {
                ListArrow(iposAlle, label = if (iposAlle) S.less else "${S.all} (${ipos.size})") { iposAlle = !iposAlle }
            }
        }

        // Bonds: per issuer today's ten-year issue, the whole list behind it (0.81)
        if (anleihen.isNotEmpty()) {
            item(key = "anleihen-kopf") { SectionHeader(app.tryfolio.i18n.AnleihenTexte.text(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, "titel"), chevron = true, onClick = { oeffnen("discover/filter/BONDS") }) }
            itemsIndexed(anleihen, key = { _, it -> "anl-" + it.symbol }, contentType = { _, _ -> "asset" }) { zi, it ->
                AssetRow(state = state, trenner = zi > 0, symbol = it.symbol, name = it.name, subtitle = it.subtitle.ifBlank { null }, onClick = { onOpen(it.symbol) })
            }
        }

        // Quarterly results (5.94): the securities of the next trading day (known or all, as chosen), the whole week on its own page
        item(key = "qz-kopf") { WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.eventsOf(app.tryfolio.data.WidgetVorgabe.TERMIN_QUARTALE), Modifier.fillMaxWidth()) { SectionHeader(S.qzTitel, chevron = true, onClick = { oeffnen("discover/earnings") }) } }
        val qz = zahlenTag
        // Nasdaq off: note with a switch instead of "unreachable"; while loading the space of the finished rows is already there
        if (nasdaqAus) item(key = "qz-nasdaq-aus") { NasdaqCalendarNote(oeffnen) }
        when (KalenderZustand.von(nasdaqAus, qz != null, zahlenFehlt)) {
            KalenderAnsicht.LAEDT -> item(key = "qz-lade", contentType = "kalender-platz") { CalendarPlaceholder(zeilen = 5, gruppen = 2) }
            KalenderAnsicht.FEHLER -> item(key = "qz-lade") {
                EmptyHint(if (state.market.isOffline()) S.ohneVerbindung else S.qzFehlt, S.erneutVersuchen to { zahlenVersuch++ })
            }
            else -> Unit
        }
        if (qz != null) {
            item(key = "qz-tag") {
                Text(
                    weekdayLabel(qz.first) + " " + Fmt.dayMonthNum(noonMillis(qz.first)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            // The five largest of the day from the known or all securities (own ones first), ordered by time
            // and with its heading
            if (qzFuenf.isEmpty()) item(key = "qz-leer") {
                if (qz.second.isEmpty()) EmptyHint(S.qzKeine)
                else Text(
                    S.qzNoneKnown(qz.second.size),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            for (z in app.tryfolio.market.Quartalszahlen.Zeit.entries) {
                val g = qzFuenf.filter { it.zeit == z }
                if (g.isEmpty()) continue
                // The same time for all dates is in the group heading, otherwise per row (5.97)
                val gemeinsam = Zahlenzeit.sharedPart(g.map { reportTimeOf(it) })
                item(key = "qz-zeit-$z", contentType = "qz-kopf") {
                    DotSeparatedText(
                        listOfNotNull(S.qzTime(z.ordinal), gemeinsam?.let { shortReportTime(it, qz.first) }).joinToString(PUNKT),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
                    )
                }
                itemsIndexed(g, key = { _, it -> "qz-" + it.symbol }, contentType = { _, _ -> "termin" }) { zi, e ->
                    WithDivider(zi > 0) { ReportDateRow(e, uhr = if (gemeinsam == null) shortReportTime(reportTimeOf(e), qz.first) else null) { zahlenBlatt = e } }
                }
            }
        }

        // Dividends (5.95): the ex-days of the next trading day (known or all, as chosen), the whole week on its own page
        item(key = "dividenden") { DividendDaySection(state, tag, onOpen, oeffnen, hinweisZeigen = false) }
        // Economic dates with their effect are in the outlook
        item(key = "wirtschaft-weg") { NavRow(S.nkWiTitel, S.maerkteAusblick) { oeffnen("$MAERKTE_ROUTE/ausblick/wirtschaft") } }
        item(key = "bewegungen-ende") { Spacer(Modifier.height(40.dp)) }
    }
    zahlenBlatt?.let { QuarterlyOverviewSheet(state, it, eigeneSymbole, onDismiss = { zahlenBlatt = null }, onOpen = onOpen) }
}

// Candidates for the biggest moves (since 5.92): all stocks of the catalogue and the 25 largest winners and
// losers each of the US market per Yahoo, only with notable volume (see movers). Symbol, name, price.
@Composable
internal fun rememberMovements(state: AppState): List<Triple<String, String, app.tryfolio.data.Quote>> {
    val catalog = rememberCatalog()
    var yahoo by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) { yahoo = runCatching { state.yahooMovers() }.getOrDefault(emptyList()) }
    val katalog = remember(catalog) { catalog?.aktien?.map { it.s }.orEmpty() }
    val snapshot = rememberSnapshot(state, remember(katalog, yahoo) { (katalog + yahoo).distinct() })
    // [Scrolling] The catalogue has thousands of stocks: filtering and mixing runs on every price message, therefore in the background
    // (until then the last list stays) instead of in the page's composition
    val ergebnis by androidx.compose.runtime.produceState(emptyList<Triple<String, String, app.tryfolio.data.Quote>>(), snapshot, catalog, yahoo) {
        value = withContext(Dispatchers.Default) {
            val stocks = catalog?.aktien.orEmpty()
            val bekannt = stocks.mapTo(HashSet()) { it.s }
            val ausKatalog = movers(snapshot, stocks).map { (st, q) -> Triple(st.s, st.n, q) }
            val extra = yahoo.filter { it !in bekannt }.mapNotNull { s ->
                snapshot[s]?.takeIf { it.prevClose > 0 && it.price > 0 && it.price * it.volume >= 2_000_000.0 && app.tryfolio.engine.BewegungenStand.freshOne(it, System.currentTimeMillis()) }?.let { Triple(s, it.name.ifBlank { s }, it) }
            }
            ausKatalog + extra
        }
    }
    return ergebnis
}
