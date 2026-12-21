package app.tryfolio.ui

import app.tryfolio.plattform.mouseSwipe
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import app.tryfolio.plattform.horizontalMouseScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.MITTEILUNG_ALLE
import app.tryfolio.data.MITTEILUNG_AUS
import app.tryfolio.data.MITTEILUNG_EIGENE
import app.tryfolio.data.MITTEILUNG_EIGENE_WICHTIGE
import app.tryfolio.data.MITTEILUNG_QUELLEN
import app.tryfolio.data.MITTEILUNG_WICHTIGE
import app.tryfolio.engine.EigenerFeed
import app.tryfolio.i18n.S
import app.tryfolio.i18n.WichtigTexte
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Rss
import app.tryfolio.market.NachrichtenApis
import app.tryfolio.market.Symbols
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Headlines from free feeds. The tabs are the providers, you swipe between them. Providers with several
// feeds have subcategories. The tabs show the number of new headlines since the last visit. Important
// filings (Rss.wichtige) carry a marker on the left and their time. The page reloads when opened and then
// every minute. News on individual securities is on their security page.
@Composable
fun NewsScreen(
    state: AppState, onBack: () -> Unit, onZugaenge: () -> Unit = {}, onRueckblick: () -> Unit = {},
    // Page of a stock from the assessment (5.94)
    onOpen: (String) -> Unit = {},
    // From a notification: open this headline right away (WidgetZiel.newsItemId)
    startKennung: String? = null,
    // From a summary notification: mark of the stored headlines (WidgetZiel.sammel), the sheet shows all of them
    startSammel: String? = null,
    onMitteilungen: () -> Unit = {},
    // Links to other pages („Trump“ tab: Truth page, presidential documents)
    oeffnen: (String) -> Unit = {},
    // From the "Nachrichten" (news) row in the trends: ID of the sector or topic (NewsBranchen.THEMEN), the list starts under "Alle" (all)
    startBranche: String? = null,
) {
    val standRoh by state.news.stand.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    // Switch „Promo ausblenden“ (hide promo, off by default): ads and buy lists are missing from all lists, the counter is in the sources sheet
    val stand = remember(standRoh, settings.newsPromoAus) {
        if (settings.newsPromoAus) standRoh.copy(eintraege = standRoh.eintraege.filterNot { app.tryfolio.market.Wichtig.isPromoNews(it) }) else standRoh
    }
    val scope = rememberCoroutineScope()
    val signal = LocalSignal.current

    // What was unread before this visit keeps its dot until the page is closed.
    val gelesenBis = remember { settings.newsGelesenBis }
    var suche by rememberSaveable { mutableStateOf<String?>(null) }
    var quellenBlatt by rememberSheetOpen("NewsScreen:quellenBlatt#1")
    // Sheet of a custom feed: null closed, "" create new, otherwise ID (5.96)
    var feedEditor by remember { mutableStateOf<String?>(null) }
    var offen by remember { mutableStateOf<Rss.Eintrag?>(null) }
    // Open the headline from the notification as soon as it is loaded (once)
    var startErledigt by rememberSaveable(startKennung) { mutableStateOf(startKennung == null) }
    // Summary notification: several IDs, the headlines are then offered in a sheet to choose from
    val startKennungen = remember(startKennung) { startKennung?.split(',')?.filter { it.isNotBlank() }.orEmpty() }
    var sammlung by remember { mutableStateOf<List<Rss.Eintrag>?>(null) }
    // New summary notifications: the headlines are stored under the mark, the sheet appears at once without waiting for the feeds
    var sammelErledigt by rememberSaveable(startSammel) { mutableStateOf(startSammel == null) }
    LaunchedEffect(startSammel) {
        if (sammelErledigt || startSammel == null) return@LaunchedEffect
        sammelErledigt = true
        state.readNewsDigest(startSammel).takeIf { it.isNotEmpty() }?.let { sammlung = it }
    }
    LaunchedEffect(stand.eintraege, startKennung) {
        if (startErledigt) return@LaunchedEffect
        if (startKennungen.size > 1) {
            val treffer = startKennungen.mapNotNull { k -> stand.eintraege.firstOrNull { app.tryfolio.data.WidgetZiel.newsItemId(it.id) == k } }
            // All there: show immediately. Otherwise wait a while for the fetch and then show what is available.
            if (treffer.size == startKennungen.size) { sammlung = treffer; startErledigt = true; return@LaunchedEffect }
            if (treffer.isNotEmpty()) {
                delay(6_000L)
                if (!startErledigt) { sammlung = treffer; startErledigt = true }
            }
            return@LaunchedEffect
        }
        stand.eintraege.firstOrNull { app.tryfolio.data.WidgetZiel.newsItemId(it.id) == startKennung }?.let {
            offen = it
            startErledigt = true
        }
    }
    val gemerkt = remember(settings.newsGemerkt) { state.savedNews(settings) }
    val gemerktIds = remember(gemerkt) { gemerkt.mapTo(HashSet()) { it.id } }
    val quellen = remember(settings.newsAus, settings.newsEigene, settings.sprache, settings.newsFeedKategorien, settings.newsNurEnglisch) { state.activeNewsSources(settings) }
    val feeds = remember(settings.newsFeedKategorien) { state.customNewsFeeds(settings) }
    // Accesses of the custom feeds do not form a provider tab
    val tabQuellen = remember(quellen) { quellen.filterNot { EigenerFeed.isCustomAccess(it) } }

    LaunchedEffect(Unit) {
        state.markNewsRead()
        runCatching { state.loadNews(neu = stand.geladenAm < System.currentTimeMillis() - 60_000L) }
        while (true) {
            delay(60_000L)
            runCatching { state.loadNews() }
        }
    }

    // Providers with at least one enabled feed, „Gemerkt“ (saved) only with saved items. After the custom feeds
    // „Wichtigste“, „Depot“, „Alle“ and „Gemerkt“, then the providers (5.95).
    val hatGemerkt = gemerkt.isNotEmpty()
    val reiter = remember(hatGemerkt, tabQuellen) {
        val vorne = listOf(Rss.Anbieter.WICHTIG, Rss.Anbieter.DEPOT, Rss.Anbieter.ALLE, Rss.Anbieter.GEMERKT)
        (vorne + Rss.Anbieter.entries.filter { it !in vorne }).filter { a ->
            when (a) {
                Rss.Anbieter.ALLE, Rss.Anbieter.WICHTIG, Rss.Anbieter.DEPOT -> true
                Rss.Anbieter.GEMERKT -> hatGemerkt
                // Services with their own key are always there. Without a key the tab shows how to enter it.
                Rss.Anbieter.GUARDIAN, Rss.Anbieter.FINNHUB, Rss.Anbieter.ALPHAVANTAGE -> true
                else -> tabQuellen.any { it.anbieter == a }
            }
        }
    }
    // Start from the trends (startBranche): tab "Alle" and a new page state without the remembered page of the last visit;
    // otherwise the remembered tab stays
    val gewaehltZustand = if (startBranche != null) remember { mutableStateOf(Rss.Anbieter.ALLE.name) } else rememberSaveable { mutableStateOf(Rss.Anbieter.WICHTIG.name) }
    var gewaehlt by gewaehltZustand
    // Custom feeds are their own tabs at the very front, in order of creation (5.97); the selected tab is opened, initially „Wichtigste“
    val gesamt = reiter.size + feeds.size
    val name: (Int) -> String = { i -> feeds.getOrNull(i)?.let { "feed:" + it.kennung } ?: reiter.getOrNull(i - feeds.size)?.name ?: i.toString() }
    val startSeite = (0 until gesamt).firstOrNull { name(it) == gewaehlt } ?: 0
    val gesamtAktuell = androidx.compose.runtime.rememberUpdatedState(gesamt)
    val pager = if (startBranche != null) remember { androidx.compose.foundation.pager.PagerState(startSeite, 0f) { gesamtAktuell.value } }
        else rememberPagerState(initialPage = startSeite) { gesamt }
    // The selected tab stays, even when tabs are added or removed.
    // The collector always reads the current tab list, even after creating or deleting a custom feed.
    val namen = remember(reiter, feeds) { List(gesamt) { name(it) } }
    val namenAktuell = androidx.compose.runtime.rememberUpdatedState(namen)
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { i -> namenAktuell.value.getOrNull(i)?.let { gewaehlt = it } } }
    LaunchedEffect(namen) {
        val i = namen.indexOf(gewaehlt).coerceAtLeast(0)
        if (i != pager.currentPage) pager.scrollToPage(i)
    }
    // null = all feeds of the provider
    val unterWahl = remember { mutableStateMapOf<Rss.Anbieter, String>() }
    // Expanded duplicate groups per main item (0.84)
    val faltungOffen = remember { mutableStateMapOf<String, Boolean>() }

    val zone = remember { ZoneId.systemDefault() }
    val heute = remember(zone, stand.geladenAm) { LocalDate.now(zone) }
    // Important headlines: points per event, bonus for securities from the portfolio and watchlist.
    val konto by state.account.collectAsStateWithLifecycle()
    val depot = remember(konto.positions, konto.watchlist) {
        app.tryfolio.market.Wichtig.portfolioSearchTerms(
            konto.positions.map { it.name } + konto.watchlist.mapNotNull { app.tryfolio.market.Symbols.find(it)?.name },
            konto.positions.map { it.symbol } + konto.watchlist,
        )
    }
    var wichtige by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Topics of the „Wichtigste“ (most important) tab: one row per story, categories alternating (engine/WichtigThemen)
    var themen by remember { mutableStateOf<List<app.tryfolio.engine.WichtigThemen.Thema>>(emptyList()) }
    // The „Wichtigste“ tab shows an empty hint only after the first selection, before that „Lädt …“ (loading)
    var wichtigeFertig by remember { mutableStateOf(false) }
    val nurEnglisch = settings.wichtigNurEnglisch
    // Subcategory „Durchbrüche“ (breakthroughs) in the „Wichtigste“ tab: news of the topics from Märkte, Trends, collapsed
    var durchbruchMeldungen by remember { mutableStateOf(state.breakthroughState()) }
    var durchbruchOffen by rememberSaveable { mutableStateOf(false) }
    var durchbruchGruppe by rememberSaveable { mutableStateOf<String?>(null) }
    val deutschAbruf = settings.sprache == app.tryfolio.data.Lang.DE
    // While the first fetch is running, a loading row is shown instead of nothing
    var durchbruchFertig by remember { mutableStateOf(state.breakthroughState() != null) }
    LaunchedEffect(deutschAbruf) {
        app.tryfolio.market.rethrowCancellation { state.breakthroughsOf() }.getOrNull()?.let { durchbruchMeldungen = it }
        durchbruchFertig = true
    }
    val durchbruchTeil = remember(durchbruchMeldungen) { app.tryfolio.engine.WichtigThemen.breakthroughsOf(durchbruchMeldungen, System.currentTimeMillis()) }
    LaunchedEffect(stand.eintraege, depot, nurEnglisch) {
        val neu = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            app.tryfolio.engine.WichtigThemen.topicsOf(stand.eintraege, depot, nurEnglisch)
        }
        themen = neu
        wichtige = neu.mapTo(HashSet()) { it.kopf.id }
        if (stand.eintraege.isNotEmpty()) wichtigeFertig = true
    }
    // Entries per custom feed from all headlines (5.96)
    val feedEintraege = remember(stand.eintraege, feeds, quellen) { feeds.associate { it.kennung to EigenerFeed.listEntries(stand.eintraege, it, quellen) } }
    // Each tab has its own list. Swipe down to dismiss when the list is at the top.
    val listen = remember(gesamt) { List(gesamt) { LazyListState() } }
    val dismiss = rememberSwipeDownDismiss(onBack)
    // Type of the headline and minimum move of the named stock
    var artWahl by rememberSaveable { mutableStateOf<String?>(null) }
    var kursAb by rememberSaveable { mutableStateOf(0) }
    // Topic tag as a filter (0.81)
    var themaWahl by rememberSaveable { mutableStateOf<String?>(null) }
    val thema = topicFrom(themaWahl)
    // Category of the topics in the Wichtigste tab (0.88)
    var katWahl by rememberSaveable { mutableStateOf<String?>(null) }
    val kat = app.tryfolio.engine.NewsFilterPillen.categoryFromName(katWahl)
    // Sector or topic (0.86), for starting from the trends
    val brancheZustand = if (startBranche != null) remember { mutableStateOf(startBranche.takeIf { app.tryfolio.engine.NewsBranchen.topicOf(it) != null }) }
        else rememberSaveable { mutableStateOf<String?>(null) }
    var brancheWahl by brancheZustand
    // After a new filter choice the list starts at the top (otherwise it sits in the middle of the history, top row cut off)
    LaunchedEffect(artWahl, themaWahl, kursAb, brancheWahl, katWahl) { listen.forEach { runCatching { it.scrollToItem(0) } } }
    // „Depot“ tab (0.77): news per security from the portfolio, loaded only when the tab is open
    val depotPositionen = remember(konto.positions) { konto.positions.filter { !it.isDerivative && !it.isKnockedOut } }
    val depotNur = remember(depotPositionen) {
        app.tryfolio.market.Wichtig.portfolioSearchTerms(depotPositionen.map { it.name }, depotPositionen.map { it.symbol })
    }
    var depotJeWert by remember { mutableStateOf<List<Rss.Eintrag>>(emptyList()) }
    var depotGeladen by remember { mutableStateOf(false) }
    val depotOffen = namen.getOrNull(pager.currentPage) == Rss.Anbieter.DEPOT.name
    LaunchedEffect(depotOffen, depotPositionen) {
        if (!depotOffen) return@LaunchedEffect
        depotJeWert = if (depotPositionen.isEmpty()) emptyList() else runCatching { state.portfolioNews() }.getOrDefault(emptyList())
        // Without a single headline (fetch just failed) a second attempt after a short pause, before "keine Schlagzeilen" (no headlines) is shown
        if (depotJeWert.isEmpty() && depotPositionen.isNotEmpty()) {
            kotlinx.coroutines.delay(5_000)
            depotJeWert = runCatching { state.portfolioNews() }.getOrDefault(emptyList())
        }
        depotGeladen = true
    }
    val depotStufenSymbole = remember(depotPositionen) {
        depotPositionen.map { it.symbol }.distinct().filter { Symbols.typeOf(it) == app.tryfolio.data.AssetType.STOCK }.take(30)
    }
    // Older headlines of the types earnings, analyst, takeover and corporate action (0.77), fetched once per type
    val archivArt = remember(artWahl) {
        artWahl?.let { runCatching { app.tryfolio.engine.NachrichtArt.Art.valueOf(it) }.getOrNull() }
            ?.takeIf { it in app.tryfolio.engine.NachrichtenListe.ARCHIV_ARTEN }
    }
    var archiv by remember { mutableStateOf<Map<app.tryfolio.engine.NachrichtArt.Art, List<Rss.Eintrag>>>(emptyMap()) }
    // If the user consents to Google News, archive and sector reload right away (0.89)
    val googleAusWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    val googleAus = app.tryfolio.engine.QuelleLeer.isGoogleNewsOff().also { googleAusWahl.size }
    LaunchedEffect(archivArt, settings.sprache, googleAus) {
        val a = archivArt ?: return@LaunchedEffect
        archiv = archiv + (a to runCatching { state.newsArchive(a) }.getOrDefault(emptyList()))
    }
    val archivLaedt = archivArt != null && archivArt !in archiv
    val archivListe = archivArt?.let { archiv[it] }.orEmpty()
    // Older headlines on the selected sector (Google News, cached for one hour); only under "Alle"
    var brancheExtra by remember { mutableStateOf<List<Rss.Eintrag>>(emptyList()) }
    // ID of the sector whose fetch is currently running (a cancelled fetch does not reset the state of the new choice)
    var brancheLaedtFuer by remember { mutableStateOf<String?>(null) }
    val brancheLaedt = brancheWahl != null && brancheLaedtFuer == brancheWahl
    LaunchedEffect(brancheWahl, settings.sprache, googleAus) {
        brancheExtra = emptyList()
        val id = brancheWahl ?: return@LaunchedEffect
        if (app.tryfolio.engine.Quellenwahl.isDisabledByUser(app.tryfolio.engine.Quellenrang.Q.GOOGLENEWS)) return@LaunchedEffect
        brancheLaedtFuer = id
        try {
            brancheExtra = try { app.tryfolio.market.BrancheNachrichten.fetchOrGet(id, deutschAbruf) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        } finally {
            if (brancheLaedtFuer == id) brancheLaedtFuer = null
        }
    }
    // Assignment of headlines to sectors, in the background, only with a selected sector
    val brancheListe = remember(stand.eintraege, gemerkt, depotJeWert, archivListe, brancheExtra, brancheWahl) {
        if (brancheWahl == null) emptyList() else (stand.eintraege + gemerkt + depotJeWert + archivListe + brancheExtra).distinctBy { it.id }
    }
    val brancheZuordnung = rememberIndustryMapping(brancheWahl != null, brancheListe)
    // The headers of the Wichtigste tab are always added, even if they are not among the most recent (price row, symbol)
    val wichtigeEintraege = remember(stand.eintraege, wichtige) { stand.eintraege.filter { it.id in wichtige } }
    val infos = rememberNewsInfos(stand.eintraege, remember(archivListe, depotJeWert, wichtigeEintraege) { archivListe + depotJeWert + wichtigeEintraege })
    val infoKurse = rememberSnapshot(state, remember(infos) { infos.values.mapNotNull { it.symbol }.distinct() })

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { listen.getOrNull(pager.currentPage)?.canScrollBackward != true },
    ) {
        ScreenHeader(S.news, null, onBack, trailing = {
            // Create a custom feed (5.96)
            NewsSymbol(S.feedErstellen, state, { feedEditor = "" }) { Icon(Icons.Filled.Add, S.feedErstellen) }
            // Collected daily and weekly reviews.
            NewsSymbol(S.rbTitel, state, onRueckblick) { Icon(ZeitungIcon, S.rbTitel) }
            NewsSymbol(S.newsSearch, state, { suche = if (suche == null) "" else null }) {
                Icon(if (suche == null) Icons.Filled.Search else Icons.Filled.Close, S.newsSearch)
            }
            NewsSymbol(S.refreshNow, state, { scope.launch { runCatching { state.loadNews(neu = true) }; state.showToast(if (state.market.isOffline()) app.tryfolio.i18n.Runde12Texte.t("news.netz") else app.tryfolio.i18n.Runde10aTexte.t("news.aktuell", Fmt.time(System.currentTimeMillis()))) } }) {
                if (stand.laedt) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.Filled.Refresh, S.refreshNow)
            }
            NewsSymbol(S.newsSources, state, { quellenBlatt = true }) { Icon(Icons.Filled.Tune, S.newsSources) }
        })
        // Saved state from the last start: its time is shown there until the fetch brings new headlines or
        // fails to. The row always has the same height so nothing jumps.
        Text(
            if (stand.gespeichert) dataStateText(stand.geladenAm) else "",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp).height(16.dp),
        )
        if (suche != null) {
            OutlinedTextField(
                value = suche.orEmpty(),
                onValueChange = { suche = it.take(60) },
                placeholder = { Text(S.newsSearchHint) },
                singleLine = true,
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        // Long press on a tab places the news widget with this content (Android only)
        val wm = rememberTabWidgetMenu(state) { i ->
            val feed = feeds.getOrNull(i)
            if (feed != null) app.tryfolio.data.WidgetVorgabe.news(null, feed.kennung)
            else reiter.getOrNull(i - feeds.size)?.let { app.tryfolio.data.WidgetVorgabe.news(it.name) }
        }
        val ungelesen = remember(stand.eintraege, feeds, feedEintraege, reiter, tabQuellen, wichtige, gelesenBis) {
            if (gelesenBis <= 0L) emptyList()
            else List(gesamt) { i ->
                val neu = if (i < feeds.size) {
                    feeds.getOrNull(i)?.let { feedEintraege[it.kennung] }.orEmpty().count { it.zeit > gelesenBis }
                } else {
                    val a = reiter[i - feeds.size]
                    when (a) {
                        Rss.Anbieter.GEMERKT, Rss.Anbieter.DEPOT -> 0
                        Rss.Anbieter.WICHTIG -> stand.eintraege.count { it.id in wichtige && it.zeit > gelesenBis }
                        else -> Rss.filter(stand.eintraege, a, tabQuellen).count { it.zeit > gelesenBis }
                    }
                }
                neu.takeIf { it > 0 }?.toString()
            }
        }
        TrackingTabs(
            anzahl = gesamt,
            pager = pager,
            langDruecken = wm.langDruecken,
            menue = { i -> wm.openTabMenu(i) },
            titel = { i -> feeds.getOrNull(i)?.name ?: reiter.getOrNull(i - feeds.size)?.let { S.newsProvider(it) } ?: "" },
            modifier = Modifier.padding(vertical = 12.dp),
            zusatz = { i ->
                // The counter gives unread items, not hits: it is not shown during a search, so it never differs from the list
                if (!suche.isNullOrBlank()) null else ungelesen.getOrNull(i)
            },
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().mouseSwipe(pager), beyondViewportPageCount = 1, key = { name(it) }) { seite ->
            val feed = feeds.getOrNull(seite)
            val anbieter: Rss.Anbieter? = if (feed != null) null else reiter.getOrElse(seite - feeds.size) { Rss.Anbieter.ALLE }
            val unterkategorien = remember(anbieter, tabQuellen) {
                if (anbieter == null || anbieter == Rss.Anbieter.ALLE || anbieter == Rss.Anbieter.WICHTIG || anbieter == Rss.Anbieter.DEPOT || anbieter == Rss.Anbieter.GEMERKT) emptyList() else Rss.sourceSubcategories(anbieter, tabQuellen)
            }
            val unter = anbieter?.let { a -> unterWahl[a]?.takeIf { u -> unterkategorien.any { it.unter == u } } }
            val basis = remember(feed, anbieter, feedEintraege, gemerkt, stand.eintraege, tabQuellen, wichtige, depotJeWert, depotNur, archivListe, brancheExtra, unter) {
                when {
                    feed != null -> feedEintraege[feed.kennung].orEmpty()
                    anbieter == Rss.Anbieter.GEMERKT -> gemerkt
                    // Only the most important (5.94): the marked headlines from „Alle“
                    anbieter == Rss.Anbieter.WICHTIG -> Rss.filter(stand.eintraege, Rss.Anbieter.ALLE, tabQuellen).filter { it.id in wichtige }
                    // Depot (portfolio): headlines naming a portfolio security, plus the news per security and the matching older ones
                    anbieter == Rss.Anbieter.DEPOT -> app.tryfolio.engine.NachrichtenListe.portfolioNewsList(
                        stand.eintraege,
                        depotJeWert + archivListe.filter { app.tryfolio.engine.NachrichtenListe.affectsPortfolio(it.titel, depotNur) },
                        depotNur, System.currentTimeMillis(),
                    )
                    // All with the older headlines of the selected type
                    anbieter == Rss.Anbieter.ALLE && (archivListe.isNotEmpty() || brancheExtra.isNotEmpty()) -> Rss.joinTogether(
                        listOf(Rss.filter(stand.eintraege, Rss.Anbieter.ALLE, tabQuellen), archivListe, brancheExtra),
                        System.currentTimeMillis(), app.tryfolio.engine.NachrichtenListe.ARCHIV_TAGE,
                    )
                    else -> Rss.filter(stand.eintraege, anbieter ?: Rss.Anbieter.ALLE, tabQuellen, unter)
                }
            }
            // 5.95: derStandard takes at most one third of each view, the limit applies after the search (Rss.drittel)
            val gezeigtRoh = remember(basis, suche) { Rss.tercileLight(Rss.suche(basis, suche.orEmpty())) }
            val gezeigt = remember(gezeigtRoh, artWahl, kursAb, infos, infoKurse, thema, brancheWahl, brancheZuordnung) {
                newsIndustryFilter(
                    newsTopicFilter(newsFilter(gezeigtRoh, artWahl?.let { runCatching { app.tryfolio.engine.NachrichtArt.Art.valueOf(it) }.getOrNull() }, kursAb, infos, infoKurse), thema),
                    brancheWahl, brancheZuordnung,
                )
            }
            val gefaltet = remember(gezeigt, anbieter) {
                if (anbieter == Rss.Anbieter.WICHTIG || anbieter == Rss.Anbieter.GEMERKT) gezeigt.map { app.tryfolio.engine.NewsFaltung084.Gefaltet(it) }
                else app.tryfolio.engine.NewsFaltung084.foldDuplicates(gezeigt)
            }
            val nachTag = remember(gefaltet) { gefaltet.groupBy { g -> if (g.haupt.zeit > 0) Instant.ofEpochMilli(g.haupt.zeit).atZone(zone).toLocalDate() else null } }
            // „Wichtigste“: the shown headlines as topics, newest first (the time is on the row)
            val themenZeilenAlle = remember(themen, gezeigt, anbieter) {
                if (anbieter != Rss.Anbieter.WICHTIG) emptyList()
                else gezeigt.mapTo(HashSet()) { it.id }.let { ids -> themen.filter { it.kopf.id in ids }.sortedByDescending { it.kopf.zeit } }
            }
            val themenZeilen = remember(themenZeilenAlle, kat) { app.tryfolio.engine.NewsFilterPillen.filterByCategory(themenZeilenAlle, kat) }
            // Topic pills (0.88): only topics that occur in this tab's list, most frequent first; counted in the background
            val themenZaehlung by androidx.compose.runtime.produceState(emptyMap<app.tryfolio.engine.NewsThemen.Thema, Int>(), gezeigtRoh) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    app.tryfolio.engine.NewsFilterPillen.countThem(gezeigtRoh.map { NewsThemenCache.von(it) })
                }
            }
            val themenPillen = remember(themenZaehlung, thema) { app.tryfolio.engine.NewsFilterPillen.topicsOf(themenZaehlung, thema) }
            val katPillen = remember(themenZeilenAlle, kat) { app.tryfolio.engine.NewsFilterPillen.visibleCategories(themenZeilenAlle.map { it.kat }.toSet(), kat) }
            val deutschSeite = settings.sprache == app.tryfolio.data.Lang.DE
            // Filter bar per page (0.84): it swipes along with its page instead of appearing or disappearing in the middle
            // of the swipe. For services with their own key that does not exist yet, it has nothing to filter.
            val ohneSchluessel = anbieter in setOf(Rss.Anbieter.GUARDIAN, Rss.Anbieter.FINNHUB, Rss.Anbieter.ALPHAVANTAGE) && tabQuellen.none { it.anbieter == anbieter }
            Column(Modifier.fillMaxSize()) {
            if (!ohneSchluessel) NewsKindBar(
                artWahl?.let { runCatching { app.tryfolio.engine.NachrichtArt.Art.valueOf(it) }.getOrNull() }, kursAb,
                onArt = { artWahl = it?.name }, onKurs = { kursAb = it },
                thema = thema, onThema = { themaWahl = it?.name }, themenListe = themenPillen,
                kategorien = katPillen, kat = if (anbieter == Rss.Anbieter.WICHTIG) kat else null,
                onKat = if (anbieter == Rss.Anbieter.WICHTIG) { { katWahl = it?.name } } else null,
                branche = brancheWahl, brancheEintraege = stand.eintraege, onBranche = { brancheWahl = it },
            )
            LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listen.getOrElse(seite) { rememberLazyListState() }) {
                // Header of the custom feed: source names and pencil for editing (5.96)
                if (feed != null) {
                    item(key = "feed-kopf") {
                        FeedHeader(feed, quellen, settings.sprache == app.tryfolio.data.Lang.DE) { feedEditor = feed.kennung }
                    }
                }
                // Only if the provider has more than one feed. Custom feeds have no subcategories.
                if (unterkategorien.size > 1 && anbieter != null) {
                    item(key = "unter") {
                        val chipRoll = rememberScrollState()
                        Row(
                            Modifier.fillMaxWidth().edgeFade(chipRoll).horizontalMouseScroll(chipRoll).padding(horizontal = 20.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Chip(S.all, active = unter == null) { unterWahl.remove(anbieter) }
                            unterkategorien.forEach { q ->
                                Chip(sourceSubName(q), active = unter == q.unter) { unterWahl[anbieter] = q.unter }
                            }
                        }
                    }
                }
                // Services with their own key: hint without a key, message from the provider, usage.
                val dienst = when (anbieter) {
                    Rss.Anbieter.GUARDIAN -> Rss.Art.GUARDIAN
                    Rss.Anbieter.FINNHUB -> Rss.Art.FINNHUB
                    Rss.Anbieter.ALPHAVANTAGE -> Rss.Art.ALPHAVANTAGE
                    else -> null
                }
                if (dienst != null && anbieter != null) {
                    val mitSchluessel = tabQuellen.any { it.anbieter == anbieter }
                    item(key = "dienst") {
                        ServiceNote(state, dienst, S.newsProvider(anbieter), mitSchluessel, stand.meldungen[dienst.gruppe], onZugaenge)
                    }
                    if (!mitSchluessel) return@LazyColumn
                }
                // Google News turned off: the items below are cached, the hint leads to the data sources
                // Yahoo turned off: "Alle", "Wichtig" and the Yahoo tab get fewer items, the hint is shown with them
                if (anbieter == null || anbieter == Rss.Anbieter.ALLE || anbieter == Rss.Anbieter.WICHTIG || anbieter == Rss.Anbieter.YAHOO || anbieter == Rss.Anbieter.DEPOT)
                    item(key = "yahoo-aus") { DisabledSourcesNote(listOf(app.tryfolio.engine.Quellenrang.Q.YAHOO), oeffnen) }
                // Older headlines on type or sector come from the Google News search: without consent the same hint is shown
                if ((anbieter == null || anbieter == Rss.Anbieter.ALLE || anbieter == Rss.Anbieter.DEPOT) && (archivArt != null || brancheWahl != null) && googleAus)
                    item(key = "quelle-aus-suche") { DisabledSourcesNote(listOf(app.tryfolio.engine.Quellenrang.Q.GOOGLENEWS), oeffnen) }
                // Feeds via Google News (Barron's, Zacks, Kitco, AP) in other tabs: the same hint
                if (anbieter == Rss.Anbieter.GOOGLE || (anbieter != null && anbieter != Rss.Anbieter.REUTERS && quellen.any { it.anbieter == anbieter && it.google })) item(key = "quelle-aus") { DisabledSourcesNote(listOf(app.tryfolio.engine.Quellenrang.Q.GOOGLENEWS), oeffnen) }
                if (anbieter == Rss.Anbieter.DEPOT && depotStufenSymbole.isNotEmpty()) {
                    item(key = "depot-stufen") { PortfolioTiers(state, depotStufenSymbole, onOpen) }
                }
                if (anbieter == Rss.Anbieter.TRUMP) {
                    // [0.83] No more hint row below the links: the gap between Truth Social and the posts is gone
                    item(key = "trump-verweise") { TrumpLinks(oeffnen) }
                }
                if (anbieter == Rss.Anbieter.WICHTIG && durchbruchTeil == null && !durchbruchFertig && suche.isNullOrBlank() && artWahl == null && kursAb == 0 && thema == null && brancheWahl == null && kat == null) {
                    item(key = "durchbrueche-laedt") {
                        Text(
                            app.tryfolio.i18n.Runde10aTexte.t("news.durchLaedt"), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                }
                // Durchbrüche (breakthroughs) as a subcategory of „Wichtigste“, only without search and without headline filters
                if (anbieter == Rss.Anbieter.WICHTIG && durchbruchTeil != null && suche.isNullOrBlank() && artWahl == null && kursAb == 0 && thema == null && brancheWahl == null && kat == null) {
                    importantBreakthroughs(
                        durchbruchTeil, deutschSeite, System.currentTimeMillis(), durchbruchOffen, durchbruchGruppe,
                        onOffen = { durchbruchOffen = !durchbruchOffen },
                        onGruppe = { g -> durchbruchGruppe = if (durchbruchGruppe == g) null else g },
                        onArtikel = { offen = it },
                        onThema = { t -> oeffnen(app.tryfolio.engine.WichtigThemen.topicRoute(t)) },
                    )
                }
                if (gezeigt.isEmpty() || (kat != null && anbieter == Rss.Anbieter.WICHTIG && themenZeilen.isEmpty())) {
                    item {
                        EmptyHint(
                            when {
                                feed != null && stand.geladenAm == 0L -> S.newsLoading
                                feed != null && !suche.isNullOrBlank() -> S.newsEmptySearch
                                feed != null -> S.feedLeer
                                anbieter == Rss.Anbieter.GEMERKT -> S.newsEmptySaved
                                stand.geladenAm == 0L -> S.newsLoading
                                anbieter == Rss.Anbieter.WICHTIG && !wichtigeFertig -> S.newsLoading
                                anbieter == Rss.Anbieter.DEPOT && depotPositionen.isEmpty() -> S.newsDepotLeer
                                anbieter == Rss.Anbieter.DEPOT && !depotGeladen -> S.newsLoading
                                archivLaedt && (anbieter == Rss.Anbieter.ALLE || anbieter == Rss.Anbieter.DEPOT) -> S.newsLoading
                                !suche.isNullOrBlank() -> S.newsEmptySearch
                                brancheWahl != null && (brancheLaedt || !brancheZuordnung.finishedState(brancheListe)) -> S.newsLoading
                                brancheWahl != null -> app.tryfolio.i18n.NewsBranchenTexte.t("bn.leer", peerIndustryName(brancheWahl.orEmpty(), deutschSeite))
                                // A selected filter (type, topic, minimum move) persists across tab changes: it is named
                                artWahl != null || themaWahl != null || kursAb > 0 || (kat != null && anbieter == Rss.Anbieter.WICHTIG) -> app.tryfolio.i18n.Runde10aTexte.t("news.leerFilter")
                                else -> S.newsEmpty
                            },
                        )
                    }
                }
                if (anbieter == Rss.Anbieter.WICHTIG) {
                    itemsIndexed(themenZeilen, key = { _, th -> "t-${th.kopf.id}" }, contentType = { _, _ -> "thema" }) { i, th ->
                        if (i > 0) SeparatorLine()
                        NewsRow(
                            th.kopf,
                            art = infos[th.kopf.id]?.arten?.firstOrNull(),
                            artSymbol = infos[th.kopf.id]?.symbol,
                            artAenderung = infos[th.kopf.id]?.symbol?.let { s -> infoKurse[s]?.todayPct(System.currentTimeMillis()) },
                            themen = NewsThemenCache.von(th.kopf), themaGewaehlt = thema, onThema = { themaWahl = if (thema == it) null else it.name },
                            wichtig = true,
                            gemerkt = th.kopf.id in gemerktIds,
                            linkFarbe = signal.link,
                            onMerken = { state.saveNewsItem(th.kopf) },
                            // Colored category only on request (setting, 0.79); default plain as before
                            etikett = if (settings.newsWichtigFarbig) WichtigTexte.categoryOf(deutschSeite, th.kat) to app.tryfolio.ui.Kategorie.colorFor(th.kat.ordinal) else null,
                            mitDatum = true,
                            trumpHinweis = true,
                        ) { offen = th.kopf }
                    }
                }
                if (anbieter != Rss.Anbieter.WICHTIG) nachTag.forEach { (tag, eintraege) ->
                    item(key = "tag-$tag") {
                        Text(
                            when {
                                tag == null -> "–"
                                tag == heute -> S.today
                                tag == heute.minusDays(1) -> S.newsYesterday
                                else -> Fmt.date(tag.atStartOfDay(zone).toInstant().toEpochMilli())
                            },
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 4.dp),
                        )
                    }
                    // Thin line between the news of a day (5.92)
                    itemsIndexed(eintraege, key = { _, g -> "n-${g.haupt.id}" }, contentType = { _, g -> if (g.weitere.isEmpty()) "news" else "news-gefaltet" }) { i, g ->
                        val e = g.haupt
                        if (i > 0) SeparatorLine()
                        val info = infos[e.id]
                        NewsRow(
                            e,
                            art = info?.arten?.firstOrNull(),
                            artSymbol = info?.symbol,
                            artAenderung = info?.symbol?.let { s -> infoKurse[s]?.todayPct(System.currentTimeMillis()) },
                            themen = NewsThemenCache.von(e), themaGewaehlt = thema, onThema = { themaWahl = if (thema == it) null else it.name },
                            wichtig = e.id in wichtige,
                            gemerkt = e.id in gemerktIds,
                            linkFarbe = signal.link,
                            onMerken = { state.saveNewsItem(e) },
                            trumpHinweis = anbieter != Rss.Anbieter.TRUMP,
                        ) { offen = e }
                        if (g.weitere.isNotEmpty()) {
                            val offenJetzt = faltungOffen[e.id] == true
                            NewsFoldMore(
                                weitere = g.weitere,
                                offen = offenJetzt,
                                deutsch = deutschSeite,
                                linkFarbe = signal.link,
                                onUmschalten = { faltungOffen[e.id] = !offenJetzt },
                                onArtikel = { offen = it },
                            )
                        }
                    }
                }
                if (archivLaedt && gezeigt.isNotEmpty() && (anbieter == Rss.Anbieter.ALLE || anbieter == Rss.Anbieter.DEPOT)) {
                    item(key = "archiv-laedt") {
                        Text(
                            S.newsLoading, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        )
                    }
                }
                // Guardian logo (Open Platform condition: on the same page as its content), small at the very end
                if (gezeigt.any { NachrichtenApis.isGuardianLink(it.link) }) {
                    item(key = "guardian-logo") { GuardianLogo(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) }
                }
                item { Spacer(Modifier.height(40.dp)) }
            }
            }
        }
    }

    offen?.let { e -> ArticleSheet(state, e, onOpen, symbole = listOfNotNull(infos[e.id]?.symbol)) { offen = null } }
    sammlung?.let { l -> ClusterSheet(l, onWahl = { offen = it }, onDismiss = { sammlung = null }) }
    // Notifications from the sheet: the sheet waits below the page and is there again after going back
    if (quellenBlatt) ReturnableSheet("quellen") { w -> SourcesSheet(state, onMitteilungen = { w.leave(); onMitteilungen() }, onFeedNeu = { feedEditor = "" }, onDismiss = { quellenBlatt = false }) }
    // After saving, the page jumps to the new tab via LaunchedEffect(namen) (5.96)
    feedEditor?.let { k ->
        NewsFeedSheet(state, feeds.firstOrNull { it.kennung == k }, onGespeichert = { kennung -> gewaehlt = "feed:$kennung" }, onDismiss = { feedEditor = null })
    }
}

// Below a news item (5.94): for which stock or market it is rather bullish or bearish, a named
// stock can be tapped. Without a clear signal nothing.
@Composable
private fun classificationFooter(titel: String, onOpen: (String) -> Unit): (@Composable () -> Unit)? {
    val katalog = remember { app.tryfolio.market.Catalog.get().aktien.map { it.s to it.n } }
    val liste = remember(titel, katalog) { app.tryfolio.engine.NachrichtEinordnung.classify(titel, katalog) }
    if (liste.isEmpty()) return null
    return {
        Column(Modifier.fillMaxWidth()) {
            RowTitle(S.nwEinordnung)
            liste.forEach { e ->
                Row(
                    Modifier.fillMaxWidth().then(if (e.symbol != null) Modifier.clickable { onOpen(e.symbol) } else Modifier).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TendencyRow(e.lage, Modifier.weight(1f))
                    if (e.symbol != null) {
                        Text(S.nwZurAktie, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link)
                        Spacer(Modifier.width(6.dp))
                        ChevronRight()
                    }
                }
            }
        }
    }
}

// Without a key, explanation and path to the accesses, otherwise the provider's message and for the Guardian the mandatory notice.
@Composable
private fun ServiceNote(state: AppState, dienst: Rss.Art, name: String, mitSchluessel: Boolean, meldung: String?, onZugaenge: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) {
        if (!mitSchluessel) {
            Text(S.newsKeyMissing(name), style = MaterialTheme.typography.bodyMedium)
            ExpandableText(S.zgTerms(dienst.gruppe), Modifier.padding(top = 6.dp), flaeche = MaterialTheme.colorScheme.surfaceContainer)
            Text(
                S.newsKeyEnter, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
                modifier = Modifier.padding(top = 8.dp).textButton(onClick = onZugaenge),
            )
        } else {
            // Without a fetch counter. The Guardian notice is mandatory.
            if (dienst == Rss.Art.GUARDIAN) Text(S.newsGuardianNote, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (meldung != null) Text(serviceMessageText(meldung), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 4.dp))
        }
    }
}

// „Powered by The Guardian“ is required next to content from the Content API.
@Composable
fun GuardianLogo(modifier: Modifier = Modifier) {
    val dunkel = MaterialTheme.colorScheme.background.luminance() < 0.5f
    if (Vorfuehrung.aktiv) {
        Text("Powered by The Guardian", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
        return
    }
    app.tryfolio.plattform.LogoImage(
        if (dunkel) NachrichtenApis.GUARDIAN_LOGO_DUNKEL else NachrichtenApis.GUARDIAN_LOGO_HELL, "Powered by The Guardian",
        modifier.height(24.dp).width(140.dp), androidx.compose.ui.layout.ContentScale.Fit, onSuccess = {}, onError = {},
    )
}

// Sheet for a headline as on the news page (Guardian, Truth Social, full text from the feed, otherwise the page); also for the daily review.
@Composable
internal fun ArticleSheet(state: AppState, e: Rss.Eintrag, onOpen: (String) -> Unit, symbole: List<String> = emptyList(), ohneSymbol: String? = null, onDismiss: () -> Unit) {
    // Security page from the sheet: the sheet waits below the page and is there again after going back, with the same article
    ReturnableSheet("nachricht-" + e.id) { rueck -> ArticleSheetContent(state, e, onOpen, symbole, ohneSymbol, rueck, onDismiss) }
}

@Composable
private fun ArticleSheetContent(state: AppState, e: Rss.Eintrag, onOpen: (String) -> Unit, symbole: List<String>, ohneSymbol: String?, rueck: Wiederkehr, onDismiss: () -> Unit) {
    val schliessen = onDismiss
    @Suppress("NAME_SHADOWING")
    val onDismiss: () -> Unit = { rueck.forgetAll(); schliessen() }
    val zurAktie: (String) -> Unit = { s -> rueck.leave(); onOpen(s) }
    if (NachrichtenApis.isGuardianLink(e.link)) GuardianSheet(state, e, symbole, zurAktie) { onDismiss() }
    else if (Rss.Kategorie.TRUMP in e.kategorien) NewsSheet(
        MarketApi.NewsItem(title = e.titel, link = e.link, published = e.zeit, summary = "", source = e.quellenText),
        onDismiss = { onDismiss() },
        symbole = symbole, onOpenSymbol = zurAktie, ohneSymbol = ohneSymbol,
        text = e.zusammenfassung.lines().filter { it.isNotBlank() },
        fuss = if (e.themen.isNotEmpty()) { { Text(S.truthRelevant(e.themen.map { S.truthTopic(it) }), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.warn) } } else null,
    )
    else NewsSheet(
        MarketApi.NewsItem(title = e.titel, link = e.link, published = e.zeit, summary = e.zusammenfassung, source = e.quellenText, summaryGekuerzt = e.zusammenfassungGekuerzt),
        onDismiss = { onDismiss() },
        symbole = symbole, onOpenSymbol = zurAktie, ohneSymbol = ohneSymbol,
        // Whole article from the feed: without fetching the page
        text = e.absaetze.takeIf { it.isNotEmpty() },
        ohneText = if (Rss.isBrowserOnly(e.link)) S.newsBrowserOnly else null,
        // Article from the STANDARD source: line below the text, next to it the assessment
        fuss = classificationFooter(e.titel) { s -> zurAktie(s) }.let { einordnung ->
            if (Rss.isDefaultNews(e)) {
                {
                    Text(S.q5StandardArtikel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    if (einordnung != null) einordnung()
                }
            } else einordnung
        },
    )
}

// Text via the Content API with byline, copyright and logo. Without a key or quota only headline,
// teaser and the way to the browser, the app does not scrape the website.
@Composable
private fun GuardianSheet(state: AppState, e: Rss.Eintrag, symbole: List<String>, onOpenSymbol: (String) -> Unit, onDismiss: () -> Unit) {
    var artikel by remember(e.link) { mutableStateOf<NachrichtenApis.Artikel?>(null) }
    var fertig by remember(e.link) { mutableStateOf(false) }
    LaunchedEffect(e.link) {
        artikel = runCatching { state.guardianArticle(e.link) }.getOrNull()
        fertig = true
    }
    val a = artikel
    val autor = a?.autor?.ifBlank { null } ?: e.autor.ifBlank { null }
    NewsSheet(
        MarketApi.NewsItem(
            title = a?.titel?.ifBlank { null } ?: e.titel, link = e.link, published = e.zeit, summary = e.zusammenfassung,
            source = listOfNotNull(autor, "The Guardian").joinToString("  "),
        ),
        onDismiss = onDismiss,
        symbole = symbole, onOpenSymbol = onOpenSymbol,
        text = a?.absaetze ?: emptyList(),
        textLaedt = !fertig,
        ohneText = S.newsGuardianNoText,
        fuss = {
            Column {
                Text("© Guardian News & Media Limited " + java.time.Year.now().value, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                GuardianLogo(Modifier.padding(top = 8.dp))
            }
        },
    )
}

// Section of a feed from its address („Dealbook“, „Markets“), for feeds of the same house with the same category.
internal fun feedSectionName(adresse: String): String =
    adresse.substringBefore('?').trimEnd('/').substringAfterLast('/').substringBeforeLast('.').replaceFirstChar { it.uppercase() }

// The topic, or for houses and custom feeds their short name.
@Composable
private fun sourceSubName(q: Rss.Quelle): String =
    if (q.unter == q.schluessel || q.gruppe.isNotEmpty()) q.kurz else S.newsCategory(q.kategorie)


// Particularly important items carry a narrow bar on the left and their time above the title,
// relative during the first hour.
@Composable
internal fun NewsRow(
    e: Rss.Eintrag,
    art: app.tryfolio.engine.NachrichtArt.Art?,
    artSymbol: String?,
    artAenderung: Double?,
    // Topic tags of the item (0.81) and the selected filter topic
    themen: List<app.tryfolio.engine.NewsThemen.Thema>,
    themaGewaehlt: app.tryfolio.engine.NewsThemen.Thema?,
    onThema: (app.tryfolio.engine.NewsThemen.Thema) -> Unit,
    wichtig: Boolean,
    gemerkt: Boolean,
    linkFarbe: androidx.compose.ui.graphics.Color,
    onMerken: () -> Unit,
    // Category as a small colored label before the time („Wichtigste“ tab)
    etikett: Pair<String, androidx.compose.ui.graphics.Color>? = null,
    // Time also on an unimportant row, with date if it is not from today
    zeitZeigen: Boolean = wichtig,
    mitDatum: Boolean = false,
    // Mark the president's post on Truth Social (not in the Trump tab, there all are by him)
    trumpHinweis: Boolean = false,
    onClick: () -> Unit,
) {
    val jetzt = System.currentTimeMillis()
    // Important items in the warning color, separate from gain and loss
    val WICHTIG_FARBE = LocalSignal.current.warn
    Row(
        Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).clickable(onClick = onClick)
            .padding(start = 10.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(3.dp).fillMaxHeight().padding(vertical = 2.dp).clip(RoundedCornerShape(2.dp))
                .background(if (wichtig) WICHTIG_FARBE else androidx.compose.ui.graphics.Color.Transparent),
        )
        Spacer(Modifier.width(7.dp))
        Column(Modifier.weight(1f)) {
            if (etikett != null || (zeitZeigen && e.zeit > 0)) {
                Row(Modifier.padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (etikett != null) {
                        Text(
                            etikett.first, style = MaterialTheme.typography.labelSmall, color = etikett.second, maxLines = 1, softWrap = false,
                            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(etikett.second.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    if (zeitZeigen && e.zeit > 0) {
                        val heuteZeit = Fmt.dayMonth(e.zeit) == Fmt.dayMonth(jetzt)
                        Text(
                            when {
                                jetzt - e.zeit < 3_600_000L -> Fmt.relative(e.zeit, jetzt)
                                mitDatum && !heuteZeit -> Fmt.dayMonth(e.zeit) + " " + Fmt.time(e.zeit)
                                else -> Fmt.time(e.zeit)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (wichtig) WICHTIG_FARBE else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, softWrap = false,
                        )
                    }
                }
            }
            Text(e.titel, style = MaterialTheme.typography.titleSmall.priceHeadline(), lineHeight = 22.sp)
            // Article from the STANDARD source: note below the title
            if (trumpHinweis && Rss.Kategorie.TRUMP in e.kategorien) Text(app.tryfolio.i18n.Runde10aTexte.t("truth.beitrag"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            if (Rss.isDefaultNews(e)) Text(S.q5StandardArtikel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            NewsKindRow(art, artSymbol, artAenderung, Modifier.padding(top = 3.dp))
            NewsTopicTags(themen, themaGewaehlt, onThema, Modifier.padding(top = 4.dp))
            // Financially relevant posts by Trump: topics and named companies.
            if (e.themen.isNotEmpty()) {
                Text(
                    S.truthRelevant(e.themen.map { S.truthTopic(it) }), style = MaterialTheme.typography.labelSmall,
                    color = WICHTIG_FARBE, modifier = Modifier.padding(top = 3.dp),
                )
            }
            // Byline, required for the Guardian.
            if (e.autor.isNotBlank()) Text(e.autor, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
        Spacer(Modifier.width(10.dp))
        SourceLogo(if (Rss.isDefaultNews(e) || Rss.isHeadlineOnly(e.link, e.quellenText)) "" else Rss.domain(e), e.herausgeber.ifBlank { e.quelle })
        if (!Rss.isViewOnly(e)) IconButton(onClick = onMerken) {
            Icon(
                if (gemerkt) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                if (gemerkt) S.newsUnsave else S.newsSave,
                tint = if (gemerkt) linkFarbe else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        } else Spacer(Modifier.size(48.dp)) // Space of the bookmark, so that the logos line up below each other
    }
}

// Compact note on folded further sources of a headline (0.84) and an expandable list below.
@Composable
private fun NewsFoldMore(
    weitere: List<Rss.Eintrag>,
    offen: Boolean,
    deutsch: Boolean,
    linkFarbe: androidx.compose.ui.graphics.Color,
    onUmschalten: () -> Unit,
    onArtikel: (Rss.Eintrag) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp)) {
        Text(
            app.tryfolio.i18n.News084Texte.moreSourcesText(deutsch, weitere.size, offen),
            style = MaterialTheme.typography.labelSmall,
            color = linkFarbe,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onUmschalten)
                .padding(vertical = 3.dp),
        )
        if (offen) {
            val jetzt = System.currentTimeMillis()
            weitere.forEach { w ->
                Row(
                    Modifier.fillMaxWidth()
                        .clickable { onArtikel(w) }
                        .padding(start = 10.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SourceLogo(if (Rss.isDefaultNews(w) || Rss.isHeadlineOnly(w.link, w.quellenText)) "" else Rss.domain(w), w.herausgeber.ifBlank { w.quelle }, groesse = 16.dp)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val quelle = w.quellenText.ifBlank { w.quelle }
                            if (quelle.isNotBlank()) {
                                Text(
                                    quelle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                            if (w.zeit > 0) {
                                if (quelle.isNotBlank()) Spacer(Modifier.width(8.dp))
                                val heuteZeit = Fmt.dayMonth(w.zeit) == Fmt.dayMonth(jetzt)
                                Text(
                                    when {
                                        jetzt - w.zeit < 3_600_000L -> Fmt.relative(w.zeit, jetzt)
                                        !heuteZeit -> Fmt.dayMonth(w.zeit) + " " + Fmt.time(w.zeit)
                                        else -> Fmt.time(w.zeit)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        Text(w.titel, style = MaterialTheme.typography.bodySmall, lineHeight = 18.sp)
                    }
                }
            }
        }
    }
}

// Icon of the source's own domain: first the large Apple icon, then the favicon; also for the parent
// domain (feeds.example.com to example.com). Without a logo the circle with the initial remains.
internal fun sourceLogoUrls(domain: String): List<String> {
    val d = domain.trim().lowercase().removePrefix("www.")
    if (d.isEmpty() || !d.contains('.') || d.contains(' ') || d.contains('/') || Rss.hasNoSourceLogo(d)) return emptyList()
    val hosts = buildList {
        add(d)
        val teile = d.split('.')
        if (teile.size > 2 && teile.last().length > 2) add(teile.takeLast(2).joinToString("."))
    }.distinct()
    return hosts.flatMap { listOf("https://$it/apple-touch-icon.png", "https://$it/favicon.ico") }
}

@Composable
internal fun SourceLogo(domain: String, name: String, groesse: androidx.compose.ui.unit.Dp = 18.dp, onBild: ((LogoPixel?) -> Unit)? = null, onKeinBild: (() -> Unit)? = null) {
    val urls = remember(domain) { if (Vorfuehrung.aktiv) emptyList() else sourceLogoUrls(domain) }
    var index by remember(urls) { mutableStateOf(0) }
    // No source delivers an image: the caller can fall back to another logo
    if (onKeinBild != null && urls.isNotEmpty() && index > urls.lastIndex) androidx.compose.runtime.LaunchedEffect(index) { onKeinBild() }
    var geladen by remember(urls) { mutableStateOf(false) }
    // Display as for security logos: black and white with its own background via LogoSw, without background only the
    // mark (LogoTinte), in color tinted warm in sepia mode
    val farbig = LogoAnzeige.farbig
    val url = urls.getOrNull(index)
    val nurZeichen = !farbig && LogoAnzeige.hintergrundEntfernen && url != null
    var sw by remember(url, farbig) { mutableStateOf(if (!farbig && url != null) LogoSw.remembered(url) else null) }
    var maske by remember(url, nurZeichen) { mutableStateOf(if (nurZeichen) LogoTinte.remembered(url!!) else null) }
    var maskeFehlt by remember(url, nurZeichen) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val dunkel = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val sepia = farbig && LocalSignal.current.sepia
    val ohneKreis = nurZeichen && !maskeFehlt
    Box(
        // In the sepia design the mark sits on a light background and is only lightly tinted so it does not fade (918)
        Modifier.size(groesse).then(if (ohneKreis) Modifier else Modifier.clip(CircleShape).background(if (sepia) androidx.compose.ui.graphics.Color(0xFFFFFBF2) else MaterialTheme.colorScheme.surfaceContainerHigh)),
        contentAlignment = Alignment.Center,
    ) {
        if (!geladen && !ohneKreis) Text(name.take(1).uppercase(), fontSize = (groesse.value * 10f / 18f).sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val m = maske
        val bildSw = sw
        if (ohneKreis && m != null) {
            androidx.compose.foundation.Image(
                m, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(if (dunkel) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.Black),
                filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
            )
        } else if (!ohneKreis && bildSw != null) {
            androidx.compose.foundation.Image(bildSw, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop, filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
        } else if (url != null) {
            app.tryfolio.plattform.LogoImage(
                url = url, contentDescription = null,
                modifier = Modifier.fillMaxSize().then(
                    when {
                        // load invisibly until the mask is computed
                        ohneKreis -> Modifier.graphicsLayer { alpha = 0f }
                        !farbig -> Modifier.graphicsLayer {
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(inkMatrix(dunkel))
                            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                        }
                        sepia -> Modifier.graphicsLayer {
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(sepiaMatrix(0.35f))
                            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                        }
                        else -> Modifier
                    },
                ),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                onSuccess = { bild ->
                    geladen = true
                    onBild?.invoke(bild)
                    val look = if (!farbig && bild != null) LogoLooks.analyze(bild) else null
                    if (ohneKreis) {
                        if (bild == null) maskeFehlt = true
                        else scope.launch { LogoTinte.fetchOrGet(url, bild, look).let { if (it != null) maske = it else maskeFehlt = true } }
                    } else if (bild != null && look != null && look.fill) {
                        scope.launch { LogoSw.fetchOrGet(url, bild)?.let { sw = it } }
                    }
                },
                onError = { index += 1 },
            )
        }
    }
}

// The headlines of a summary notification („6 neue Schlagzeilen“, 6 new headlines), each tappable
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClusterSheet(eintraege: List<Rss.Eintrag>, onWahl: (Rss.Eintrag) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = localSheetState(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            Text(S.newsNotifMany(eintraege.size), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            eintraege.forEachIndexed { i, e ->
                if (i > 0) SeparatorLine()
                Column(Modifier.fillMaxWidth().clickable { onWahl(e) }.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    if (e.quelle.isNotBlank()) Text(e.quelle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(e.titel, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourcesSheet(state: AppState, onMitteilungen: () -> Unit, onFeedNeu: () -> Unit, onDismiss: () -> Unit) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val deutsch = settings.sprache == app.tryfolio.data.Lang.DE
    // If Yahoo is turned off, the sheet says so at the Yahoo feeds instead of leaving them at "An" (on) with no effect (3309)
    val ausWahlQuellen by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahlQuellen.size
    val yahooAus = app.tryfolio.engine.Quellenwahl.isMainSourceOff()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = localSheetState(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            // Explanation behind the info icon on the title
            var info by rememberSheetOpen("NewsScreen:info#1")
            Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { info = true }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.newsSources, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            }
            if (info) MarketInfoSheet(S.newsSources, S.newsSourcesHint + "\n• " + S.feedBuendel) { info = false }
            NavRow(S.notifications, S.newsNotifyOption(settings.newsMitteilung).takeIf { settings.newsMitteilung in listOf(MITTEILUNG_WICHTIGE, MITTEILUNG_ALLE, MITTEILUNG_AUS) } ?: S.feedNotifyOption(settings.newsMitteilung), onClick = onMitteilungen)
            MarketInfoHeader(S.newsImportantTitle, S.newsImportantExplain)
            ToggleRowWithInfo(S.newsWichtigFarbig, settings.newsWichtigFarbig, info = app.tryfolio.i18n.Runde7bTexte.t("b.news.farbigInfo")) { state.setImportantNewsColored(it) }
            if (!deutsch) ToggleRow(S.newsWichtigEnglisch, settings.newsWichtigEnglisch, hint = S.newsWichtigEnglischHinweis) { state.setImportantNewsEnglish(it) }
            if (!deutsch) ToggleRow(S.newsNurEnglisch, settings.newsNurEnglisch) { state.setNewsEnglishOnly(it) }
            // Hide promo with counter, ad blocker of the page view (0.88)
            val roh by state.news.stand.collectAsStateWithLifecycle()
            val promoZahl = remember(roh.eintraege) { roh.eintraege.count { app.tryfolio.market.Wichtig.isPromoNews(it) } }
            val sc = rememberCoroutineScope()
            val nt = app.tryfolio.i18n.Nachrichten0812Texte
            ToggleRowWithInfo(
                nt.t("promo.schalter"), settings.newsPromoAus, info = nt.t("promo.info"),
                hint = nt.t(if (promoZahl == 1) "promo.zahl.eins" else "promo.zahl", promoZahl.toString()),
            ) { v -> sc.launch { state.settings.update { it.copy(newsPromoAus = v) } } }
            ToggleRowWithInfo(nt.t("sperre.schalter"), settings.leserWerbeSperre, info = nt.t("sperre.info")) { v -> sc.launch { state.settings.update { it.copy(leserWerbeSperre = v) } } }
            // Tier view: by house or by rank (flagships, official, press, analyses, portals)
            var nachRang by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
            Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(nt.t("stufe.haus"), active = !nachRang) { nachRang = false }
                Chip(nt.t("stufe.rang"), active = nachRang) { nachRang = true }
            }
            // Topic bundle „Chips und KI“ (chips and AI, 0.81): one switch for all feeds of the bundle, they are also listed individually under press
            val kiChips = app.tryfolio.market.NachrichtenZusatz.KI_CHIPS
            ToggleRowWithInfo(
                app.tryfolio.i18n.NewsThemenTexte.companyBundle(deutsch), kiChips.all { it !in settings.quellenAus },
                info = app.tryfolio.i18n.Runde7bTexte.t("b.news.buendelInfo"),
                hint = app.tryfolio.i18n.NewsThemenTexte.buendelQuellen,
            ) { an -> kiChips.forEach { k -> if ((k !in settings.quellenAus) != an) state.toggleNewsSource(k, an) } }
            // Ordered by provider like the tabs of the page.
            val sichtbareQuellen = Rss.onlyEnglishSources(Rss.builtInSources(deutsch), settings.nurEnglischeQuellen).filter { Rss.isReadableHere(it) }
            val quellenGruppen: List<Triple<Rss.Anbieter?, String, List<Rss.Quelle>>> =
                if (nachRang) app.tryfolio.engine.QuellenStufe.isGrouped(sichtbareQuellen).map { (s, l) -> Triple(null, nt.t("stufe." + s.name.lowercase()), l) }
                else sichtbareQuellen.groupBy { it.anbieter }.map { (a, l) -> Triple(a, S.newsProvider(a), l) }
            quellenGruppen.forEach { (anbieter, kopf, feeds) ->
                SectionHeader(kopf)
                if (anbieter == Rss.Anbieter.YAHOO && yahooAus) Text(
                    app.tryfolio.i18n.Runde15Texte.t("news.feedsAus", app.tryfolio.i18n.Runde12Texte.sourceNameOf(app.tryfolio.engine.Quellenrang.Q.YAHOO)),
                    style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )
                // Several feeds of the same house have the same title: the category is then shown below
                val namen = ArrayList<String>()
                for (q in feeds) namen += sourceSubName(q)
                feeds.forEachIndexed { i, q ->
                    // If several feeds have the same title, their own name comes first and the category below (not parts of the address)
                    val eindeutig = namen.count { it == namen[i] } <= 1
                    SourceToggle(if (eindeutig) namen[i] else q.name, if (eindeutig) q.name else S.newsCategory(q.kategorie), q.schluessel !in settings.quellenAus) { state.toggleNewsSource(q.schluessel, it) }
                }
            }
            // Custom feeds are created in the feed sheet and managed there (pencil in the feed's tab). Addresses that
            // were entered here earlier remain sources of the app and can be removed here.
            SectionHeader(S.newsOwnFeeds)
            settings.eigeneFeeds.forEach { (name, url) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(name.ifBlank { Rss.domain(url) }, style = MaterialTheme.typography.titleSmall)
                        Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { state.removeNewsFeed(url) }) { Text(S.newsRemove, color = MaterialTheme.colorScheme.error) }
                }
            }
            NavRow(S.feedErstellen, onClick = onFeedNeu)
        }
    }
}

@Composable
private fun SourceToggle(titel: String, unter: String, an: Boolean, onChange: (Boolean) -> Unit) =
    // The same name does not appear twice in a row below each other
    ToggleRow(titel, an, hint = unter.takeIf { !it.equals(titel, ignoreCase = true) }, onChange = onChange)

// Subtle divider between list rows (news, insiders, countries etc.); 1.5 dp thick (0.78, previously 1 dp).
// With dividers off the space remains, the line is invisible. Parameters as for HorizontalDivider, the default is the list line.
@Composable
internal fun SeparatorLine(
    modifier: Modifier = Modifier.padding(horizontal = 20.dp),
    thickness: androidx.compose.ui.unit.Dp = 1.5.dp,
    color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
) {
    val farbe = if (!app.tryfolio.engine.LogoDarstellung.isOutlineVisible(LogoAnzeige.trennlinien)) androidx.compose.ui.graphics.Color.Transparent
        else if (color == androidx.compose.ui.graphics.Color.Unspecified) MaterialTheme.colorScheme.outline.copy(alpha = 0.5f) else color
    androidx.compose.material3.HorizontalDivider(modifier, thickness = thickness, color = farbe)
}

// Row of a list with a divider above (from the second row of a section on), follows the dividers setting (0.80).
@Composable
internal fun WithDivider(trenner: Boolean, inhalt: @Composable () -> Unit) {
    // Always a column: without dividers, several parts of the content in a surrounding Box would otherwise lie on top of each other
    androidx.compose.foundation.layout.Column { if (trenner) SeparatorLine(); inhalt() }
}

