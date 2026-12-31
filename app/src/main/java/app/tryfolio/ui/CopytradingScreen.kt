package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.engine.KongressBestand
import app.tryfolio.AppState
import app.tryfolio.engine.CopyUebersicht
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Runde10cTexte
import app.tryfolio.i18n.Runde2Texte
import app.tryfolio.i18n.Runde7bTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.Investoren
import app.tryfolio.market.Kongress
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Strategien
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.horizontalMouseScroll
import app.tryfolio.plattform.mouseSwipe
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.net.URLDecoder
import java.net.URLEncoder
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight

// Copytrading: trades of US politicians, holdings of well-known investors and proven investment strategies. Every person
// and strategy has its own page with a breakdown, portfolio history and replication in the paper portfolio.
// The data comes from official filings (see Kongress, Investoren). The app shows only the extracted details,
// never the documents themselves.
object CopyRouten {
    const val START = "copytrading"
    fun personOf(schluessel: String) = "copy-k/" + URLEncoder.encode(schluessel, "UTF-8")
    fun investor(id: String) = "copy-i/$id"
    // Senate and government.
    fun senator(schluessel: String) = "copy-n/" + URLEncoder.encode(schluessel, "UTF-8")
    fun parseGovernment(id: String) = "copy-r/$id"
    fun strategyOf(id: String) = "copy-s/$id"
    // Strategy from all reported purchases and ranking of representatives and senators.
    const val KONGRESS_KAUFT = "copy-kk"
    const val RANGLISTE = "copy-rang"
    const val KONGRESS_FLOW = "copy-flow"
    // Learning pages „Wirkt das?“ (does it work?, 0.76)
    const val WIRKT_DAS = "copy-wd"
    // Convergence: stocks where insiders, Congress and funds buy at the same time (0.77)
    const val KONVERGENZ = "copy-kv"
    // Overview of a group: largest positions, most traded, securities below entry price.
    fun overviewOf(gruppe: String) = "copy-ue/$gruppe"
    // Notifications for copytrading.
    const val GLOCKEN = "copy-glocken"
    // The president's Truth Social posts from the Trump's Truth archive.
    const val TRUTH = "copy-truth"
    // Comparison page, s with strategies and i with investors preselected.
    fun comparisonOf(vorauswahl: String) = "copy-v/$vorauswahl"
    fun keyOf(route: String) = URLDecoder.decode(route.substringAfter('/'), "UTF-8")

    // Ticker for Yahoo: share classes like BRK.B or BF/B become BRK-B, exchange suffixes like NESN.SW stay.
    // [scrolling] Pattern built once: symbolFor() and name() run per row of the lists
    private val AKTIENKLASSE = Regex("^([A-Z0-9]+)[./]([A-KM-Z])$")
    private val KLASSE = Regex("Class ([A-Z])\\b")

    fun symbolFor(kuerzel: String) = kuerzel.trim().replace(AKTIENKLASSE, "$1-$2")

    // From the app's price list or the search catalogue (O(1) lookup table per catalogue version).
    @Volatile private var katalogRef: Any? = null
    @Volatile private var katalogIndex: Map<String, String> = emptyMap()

    fun catalogNameOf(sym: String): String? {
        Symbols.find(sym)?.name?.let { return it }
        val k = Catalog.loaded() ?: return null
        if (katalogRef !== k) {
            val map = HashMap<String, String>(k.aktien.size + k.etfs.size)
            for (e in k.etfs) map.putIfAbsent(e.s, e.n)
            for (a in k.aktien) map[a.s] = a.n
            katalogIndex = map
            katalogRef = k
        }
        return katalogIndex[sym]
    }

    // Additions in filings that only name the type of security, such as Common Stock.
    private val ZUSATZ = Regex(
        "\\s*-?\\s*(Class [A-Z] )?(Common Stock|Common Shares|Ordinary Shares?|Ordinary Share|Units|Shares|American Depositary Shares.*|ADS.*|Sponsored ADR.*|Depositary Shares.*)\\s*$",
        RegexOption.IGNORE_CASE,
    )

    // From the catalogue, otherwise the reported name without the security type addition and without all capitals.
    fun name(kuerzel: String?, gemeldet: String): String {
        kuerzel?.let { catalogNameOf(symbolFor(it))?.let { n -> return n } }
        // Paper filing whose name could not be read
        if (gemeldet.isBlank()) return kuerzel ?: S.copyNameUnreadable
        val klasse = KLASSE.find(gemeldet)?.groupValues?.get(1)
        val ohne = gemeldet.replace(ZUSATZ, "").trim().trimEnd('-', ',', ' ').ifBlank { gemeldet }
        val mitKlasse = app.tryfolio.engine.Runde10a.abbreviateFundTerms(if (klasse != null && !ohne.contains("Class $klasse")) "$ohne Class $klasse" else ohne)
        if (mitKlasse.any { it.isLowerCase() }) return app.tryfolio.engine.Runde9a.capitalizeLegalForm(mitKlasse)
        val gemeldet = mitKlasse
        val worte = gemeldet.split(' ').filter { it.isNotBlank() }.toMutableList()
        // The filing's addition on the registered seat („Corp Del“, „Inc New“) says nothing and is removed after the legal form
        if (worte.size > 2 && worte.last().uppercase() in SITZ && worte[worte.size - 2].uppercase() in RECHTSFORM) worte.removeAt(worte.size - 1)
        return app.tryfolio.engine.Runde9a.capitalizeLegalForm(worte.joinToString(" ") { w ->
            val u = w.uppercase()
            val voll = MELDUNG_KURZ[u]
            if (voll != null) voll
            else if (w.length <= 3 && u in setOf("INC", "LLC", "LTD", "PLC", "CORP", "CO", "NV", "AG", "SA", "LP", "ADR", "ETF", "CL", "A", "B", "C")) u
            else w.lowercase().replaceFirstChar { it.titlecase() }
        })
    }

    // Abbreviations of the 13F filings in names the catalogue does not know („ISHARES TR“, „GLOBAL PMTS INC“).
    private val MELDUNG_KURZ = mapOf(
        "ISHARES" to "iShares", "TR" to "Trust", "PMTS" to "Payments", "HLDGS" to "Holdings", "GRP" to "Group", "INTL" to "International",
        "FINL" to "Financial", "SVCS" to "Services", "NATL" to "National", "AMER" to "American", "INDS" to "Industries", "PPTYS" to "Properties",
        "RLTY" to "Realty", "HLTH" to "Health", "MGMT" to "Management", "RES" to "Resources", "ENTMT" to "Entertainment", "COMMNS" to "Communications",
        "SYS" to "Systems", "MFG" to "Manufacturing", "RESH" to "Research", "TECHS" to "Technologies", "ACQ" to "Acquisition",
        "OPT" to "Option", "OPTN" to "Option", "INCM" to "Income", "STRTGY" to "Strategy", "STRG" to "Strategy", "YIELDMAX" to "YieldMax",
    )
    private val SITZ = setOf("DEL", "NEW")
    private val RECHTSFORM = setOf("INC", "CORP", "CO", "LTD", "LLC", "PLC", "CORPORATION", "LP")
}

// Tab a widget requests when opening the page (WidgetZiel.COPY_*): taken at the first composition of the page.
internal object CopyStart {
    @Volatile private var reiter: String? = null
    @Volatile private var politikTeil: String? = null

    fun setTo(ziel: String) {
        val teile = ziel.split('/')
        reiter = teile.getOrNull(1)
        politikTeil = teile.getOrNull(2)
    }

    fun takePendingTab(): String? = reiter.also { reiter = null }
    fun takePendingPoliticsPart(): String? = politikTeil.also { politikTeil = null }
}

// POLITIK combines House, Senate and government, VORSTAENDE shows the directors' dealings of the management
// of German issuers (BaFin, since 5.5).
private enum class CopyReiter { POLITIK, VORSTAENDE, INVESTOREN, STRATEGIEN, GEFOLGT }

private enum class PolitikTeil { KONGRESS, SENAT, REGIERUNG, WEITERE }

// Well-known representatives by last name. They are at the top if they occur in the index.
private val BEKANNT = listOf("Pelosi", "Khanna", "Gottheimer", "McCaul", "Taylor", "Hern", "Cisneros")

// Load the catalogue in the background, the page redraws as soon as the names are there.
@Composable
internal fun isCatalogReady(): Boolean {
    var da by remember { mutableStateOf(Catalog.loaded() != null) }
    LaunchedEffect(Unit) { if (!da) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Catalog.get() }; da = true } }
    return da
}

@Composable
fun CopytradingScreen(state: AppState, onBack: () -> Unit, oeffnen: (String) -> Unit) {
    isCatalogReady()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val repo = state.copy
    val stand by (repo?.stand ?: kotlinx.coroutines.flow.MutableStateFlow(app.tryfolio.market.CopyRepository.Stand())).collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val gefolgt = remember(settings.copyGefolgt) { state.followedPeople(settings) }
    LaunchedEffect(Unit) { runCatching { repo?.investorDirectory() } }

    // The Gefolgt (followed) tab also carries the bells; it stays as long as someone is followed or has a bell
    val reiter = CopyReiter.entries.filter { it != CopyReiter.GEFOLGT || gefolgt.isNotEmpty() || state.bellKeys(settings).isNotEmpty() }
    var gewaehlt by rememberSaveable { mutableStateOf(CopyStart.takePendingTab()?.takeIf { r -> CopyReiter.entries.any { it.name == r } } ?: CopyReiter.POLITIK.name) }
    val pager = rememberPagerState(initialPage = reiter.indexOfFirst { it.name == gewaehlt }.coerceAtLeast(0)) { reiter.size }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { i -> reiter.getOrNull(i)?.let { gewaehlt = it.name } } }
    // Scroll position per tab by name (5.94): if „Gefolgt“ appears or disappears, every list stays where it was
    val listen = remember { HashMap<String, LazyListState>() }
    fun listStateFor(i: Int): LazyListState? = reiter.getOrNull(i)?.let { r -> listen.getOrPut(r.name) { LazyListState() } }
    val dismiss = rememberSwipeDownDismiss(onBack)

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()
            .sheetDismiss(dismiss) { listStateFor(pager.currentPage)?.canScrollBackward != true },
    ) {
        ScreenHeader(S.copyTitle, null, onBack)
        val wm = rememberTabWidgetMenu(state) { i -> reiter.getOrNull(i)?.let { app.tryfolio.data.WidgetVorgabe.copytrading(it.name) } }
        TrackingTabs(
            anzahl = reiter.size,
            pager = pager,
            langDruecken = wm.langDruecken,
            menue = { i -> wm.openTabMenu(i) },
            titel = { i ->
                when (reiter[i]) {
                    CopyReiter.POLITIK -> S.copyPolitics
                    CopyReiter.VORSTAENDE -> S.copyExecutives
                    CopyReiter.INVESTOREN -> S.copyInvestors
                    CopyReiter.STRATEGIEN -> S.copyStrategies
                    CopyReiter.GEFOLGT -> S.copyFollowing
                }
            },
            modifier = Modifier.padding(vertical = 12.dp),
            zusatz = { i -> if (reiter[i] == CopyReiter.GEFOLGT) gefolgt.size.toString() else null },
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().mouseSwipe(pager), beyondViewportPageCount = 1, key = { reiter.getOrNull(it)?.name ?: it }) { seite ->
            val liste = listStateFor(seite) ?: rememberLazyListState()
            when (reiter.getOrElse(seite) { CopyReiter.POLITIK }) {
                CopyReiter.POLITIK -> PoliticsPage(state, stand, gefolgt, liste, oeffnen)
                CopyReiter.VORSTAENDE -> ExecutivesList(state, liste, oeffnen)
                CopyReiter.INVESTOREN -> InvestorList(state, gefolgt, liste, oeffnen)
                CopyReiter.STRATEGIEN -> StrategyList(state, liste, oeffnen)
                CopyReiter.GEFOLGT -> FollowedList(state, stand, gefolgt, liste, oeffnen)
            }
        }
    }
}

// Politics

// At the top the choice between House, Senate and government, below it the list.
@Composable
private fun PoliticsPage(
    state: AppState,
    stand: app.tryfolio.market.CopyRepository.Stand,
    gefolgt: Set<String>,
    liste: LazyListState,
    oeffnen: (String) -> Unit,
) {
    var teil by rememberSaveable { mutableStateOf(CopyStart.takePendingPoliticsPart()?.takeIf { t -> PolitikTeil.entries.any { it.name == t } } ?: PolitikTeil.KONGRESS.name) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        // The selected tab „Weitere“ moves fully into view (round 9a, 2513)
        val reiterRolle = rememberScrollState()
        LaunchedEffect(teil) { if (teil == PolitikTeil.WEITERE.name) reiterRolle.animateScrollTo(reiterRolle.maxValue) }
        Row(
            Modifier.fillMaxWidth().horizontalMouseScroll(reiterRolle).padding(horizontal = 20.dp).padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PolitikTeil.entries.forEach { t ->
                val titel = when (t) {
                    PolitikTeil.KONGRESS -> S.copyCongress; PolitikTeil.SENAT -> S.copySenate; PolitikTeil.REGIERUNG -> S.copyGovernment
                    PolitikTeil.WEITERE -> S.ifMehr
                }
                WidgetLongPress(state, if (t == PolitikTeil.WEITERE) null else app.tryfolio.data.WidgetVorgabe.copytrading("POLITIK", t.name)) {
                    Chip(titel, active = teil == t.name) { teil = t.name; scope.launch { liste.scrollToItem(0) } }
                }
            }
        }
        Box(Modifier.weight(1f)) {
            when (PolitikTeil.valueOf(teil)) {
                PolitikTeil.KONGRESS -> CongressList(state, stand, gefolgt, liste, oeffnen)
                PolitikTeil.SENAT -> SenateList(state, gefolgt, liste, oeffnen)
                PolitikTeil.REGIERUNG -> GovernmentList(state, gefolgt, liste, oeffnen)
                // Federal judges and other parliaments (5.92, ui/WeitereQuellen.kt)
                PolitikTeil.WEITERE -> MorePoliticsList(state, liste, oeffnen)
            }
        }
    }
}

// Congress

@Composable
private fun CongressList(
    state: AppState,
    stand: app.tryfolio.market.CopyRepository.Stand,
    gefolgt: Set<String>,
    liste: LazyListState,
    oeffnen: (String) -> Unit,
) {
    var suche by rememberSaveable { mutableStateOf("") }
    val personen = remember(stand.meldungen) {
        ListenMerker.von("kongress-personen", stand.meldungen) { Kongress.personsOf(stand.meldungen.filter { it.datum >= System.currentTimeMillis() - 365L * 86_400_000L }) }
    }
    // Members without a search from the last twelve months, former ones from all filings; with a search both from the hits
    val bestand = remember(stand.meldungen) { state.congressMembers() }
    val verzeichnis = remember(stand.meldungen) { state.congressDirectory() }
    val alle = remember(stand.meldungen) { ListenMerker.von("kongress-alle", stand.meldungen) { Kongress.personsOf(stand.meldungen) } }
    val (gezeigt, ehemalige) = remember(personen, alle, suche, verzeichnis) {
        val q = suche.trim()
        val treffer = if (q.isEmpty()) personen else app.tryfolio.engine.Runde9a.placeMatchesFirst(alle.filter { app.tryfolio.engine.Runde9a.isSeriesNameMatch(it.name, q) || it.wahlkreis.startsWith(q, true) }, q) { it.wahlkreis }
        val zuordnung: (Kongress.Person) -> KongressBestand.Treffer? = { p -> verzeichnis?.houseOf(p.schluessel.substringBefore('|'), p.wahlkreis, p.schluessel.split('|').getOrElse(1) { "" }) }
        val jetzt = System.currentTimeMillis()
        val mitglieder = KongressBestand.splitByActivity(treffer, zuordnung, { it.letzte }, jetzt, q.isNotEmpty()).first
        val ausgeschieden = KongressBestand.splitByActivity(if (q.isEmpty()) alle else treffer, zuordnung, { it.letzte }, jetzt, q.isNotEmpty()).second
        val bekannt = mitglieder.filter { p -> BEKANNT.any { b -> p.schluessel.startsWith("$b|") } }.sortedBy { p -> BEKANNT.indexOfFirst { p.schluessel.startsWith("$it|") } }
        (bekannt + (mitglieder - bekannt.toSet())) to ausgeschieden
    }
    var neueste by remember { mutableStateOf(ListenMerker.isAvailableNow<List<Pair<Kongress.Meldung, Kongress.Geschaeft>>>("kongress-neueste", stand.meldungen)) }
    LaunchedEffect(stand.meldungen) {
        val repo = state.copy ?: return@LaunchedEffect
        if (stand.meldungen.isEmpty()) return@LaunchedEffect
        ListenMerker.isAvailableNow<List<Pair<Kongress.Meldung, Kongress.Geschaeft>>>("kongress-neueste", stand.meldungen)?.let { neueste = it; return@LaunchedEffect }
        val juengste = stand.meldungen.filter { repo.isReadable(it) }.take(10)
        neueste = repo.tradesOf(juengste).flatMap { (m, g) -> g.orEmpty().filter { it.kuerzel != null && it.art != Kongress.Art.TAUSCH }.map { m to it } }
            .sortedWith(compareByDescending<Pair<Kongress.Meldung, Kongress.Geschaeft>> { it.second.datum }.thenByDescending { it.first.datum })
            .take(25)
        ListenMerker.rememberIt("kongress-neueste", stand.meldungen, neueste)
    }
    val rolle = androidx.compose.runtime.rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item {
            OutlinedTextField(
                value = suche, onValueChange = { suche = it.take(40) }, singleLine = true,
                placeholder = { Text(S.copySearchMember) },
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        // The links to the evaluations are at the top below the search, not at the very bottom: nobody found them there (22.11.)
        if (suche.isBlank()) {
            item { NavRow(S.rgTitel, S.rgNav) { oeffnen(CopyRouten.RANGLISTE) } }
            item { NavRow(S.kaTitel, S.kaNav) { oeffnen(CopyRouten.KONGRESS_KAUFT) } }
            item { WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.congressFlowCard(), Modifier.fillMaxWidth()) { NavRow(S.flTitel, S.flNav) { oeffnen(CopyRouten.KONGRESS_FLOW) } } }
            item { NavRow(S.wdTitel, S.wdNav) { oeffnen(CopyRouten.WIRKT_DAS) } }
            item { NavRow(S.konTitel, S.kvNav) { oeffnen(CopyRouten.KONVERGENZ) } }
            item { NavRow(S.cuTitel, S.cuNavUnter) { oeffnen(CopyRouten.overviewOf("HAUS")) } }
        }
        if (stand.meldungen.isEmpty()) {
            item { EmptyHint(if (stand.laedt || stand.geladenAm == 0L && !stand.fehler) S.copyLoading else S.copyUnavailable) }
        }
        // Filings from the bundled file: say from when they are
        if (stand.bundled && !stand.laedt) item(key = "bundled") {
            val day = state.haus?.stand.orEmpty()
            Text(
                S.copyBundled(isoDate(day) ?: day), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        // The list of persons is far down: a tap jumps there
        if (suche.isBlank() && stand.meldungen.isNotEmpty()) {
            item(key = "zu-mitgliedern") { NavRow(S.copyMembers) { rolle.launch { liste.scrollToKey("mitglieder-kopf") } } }
        }
        if (suche.isBlank() && stand.meldungen.isNotEmpty()) {
            item { SectionHeader(S.copyLatestTrades) }
            val n = neueste
            if (n == null) item { CopyLoading() }
            // Running number in the key because one filing can contain the same trade twice
            else itemsIndexed(n, key = { i, (m, _) -> "n-$i-${m.docId}" }, contentType = { _, _ -> "geschaeft" }) { zi, (m, g) ->
                WithDivider(zi > 0) { CongressTradeRow(state, g, untertitel = Fmt.date(g.datum), person = m.name) { oeffnen(CopyRouten.personOf(m.person)) } }
            }
            item(key = "mitglieder-kopf") { SectionHeader(S.copyMembers) }
        }
        // Search without hits: a sentence instead of an empty area (round 9a, 2504)
        if (suche.isNotBlank() && gezeigt.isEmpty() && ehemalige.isEmpty()) item(key = "keine-treffer") { EmptyHint(app.tryfolio.i18n.Runde9aTexte.t("co.keine")) }
        itemsIndexed(gezeigt, key = { _, it -> "p-" + it.schluessel }, contentType = { _, _ -> "abgeordneter" }) { zi, p -> WithDivider(zi > 0) { LawmakerRow(state, bestand, p, gefolgt, oeffnen, zwoelf = true) } }
        // Former members with their previous filings (5.96)
        if (ehemalige.isNotEmpty()) {
            item { SectionHeader(S.copyFormer) }
            itemsIndexed(ehemalige, key = { _, it -> "pe-" + it.schluessel }, contentType = { _, _ -> "abgeordneter" }) { zi, p -> WithDivider(zi > 0) { LawmakerRow(state, bestand, p, gefolgt, oeffnen) } }
        }
        item { CopyFooter(S.copyCongressIntro, S.copyCongressNote + " " + S.copyMitgliederNote) }
    }
}

// Row of a representative: party in front (since 5.92), for former members the period (5.96).
@Composable
private fun LawmakerRow(state: AppState, bestand: Any?, p: Kongress.Person, gefolgt: Set<String>, oeffnen: (String) -> Unit, zwoelf: Boolean = false) {
    val info = remember(bestand, p.schluessel, p.wahlkreis) { Infos.von(state, "k:${p.schluessel}", p.wahlkreis) }
    val foto = remember(bestand, p.schluessel, p.wahlkreis) { Fotos.von(state, "k:${p.schluessel}", p.wahlkreis) }
    val unter = remember(info, p.wahlkreis, p.meldungen, p.letzte, zwoelf) {
        listOfNotNull(
            Infos.shortForm(info), sourceCountry(p.wahlkreis), Infos.periodFor(info),
            // Members count the filings of the last twelve months, the same in search and list; former members all (round 9a, 2502)
            if (zwoelf) app.tryfolio.engine.Runde9a.filingsLast12Months(p.meldungen.map { it.datum }, System.currentTimeMillis()).let { n -> app.tryfolio.i18n.Runde9aTexte.t(if (n == 1) "co.meld12.eins" else "co.meld12", n.toString()) } else S.copyFilings(p.meldungen.size),
            S.copyLast(Fmt.date(p.letzte)),
        ).joinToString("  ")
    }
    PersonRow(
        name = p.name,
        unter = unter,
        gefolgt = "k:${p.schluessel}" in gefolgt,
        foto = foto,
    ) { oeffnen(CopyRouten.personOf(p.schluessel)) }
}

// CA11 becomes CA-11.
internal fun sourceCountry(w: String) = if (w.length > 2) w.take(2) + "-" + w.drop(2).trimStart('0').ifEmpty { "0" } else w

@Composable
internal fun PersonRow(name: String, unter: String, gefolgt: Boolean, foto: app.tryfolio.market.Personenbilder.Foto? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        PersonPicture(foto, name, size = 38)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            DotSeparatedText(unter)
        }
        if (gefolgt) Icon(Icons.Filled.Star, S.copyFollowing, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
    }
}

// Logo, name, type and amount range.
@Composable
internal fun CongressTradeRow(state: AppState, g: Kongress.Geschaeft, untertitel: String, person: String? = null, onClick: () -> Unit) {
    val signal = LocalSignal.current
    val sym = remember(g.kuerzel) { g.kuerzel?.let { CopyRouten.symbolFor(it) } }
    val anzeigeName = remember(g.kuerzel, g.wert) { CopyRouten.name(g.kuerzel, g.wert) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // Options with their own row: call or put, strike price, expiry, contracts
    val option = remember(g) { optionDetailsText(g) }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (sym != null) InstrumentLogo(state, sym, anzeigeName, size = 36) else InstrumentAvatar(g.wert, g.wert, size = 36)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            // With a person: the person large, below it the security; otherwise the security large
            if (person != null) NameText(person, style = MaterialTheme.typography.titleSmall)
            NameText(
                anzeigeName, zusatz = g.kuerzel?.let { " ($it)" } ?: "",
                style = if (person != null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall,
            )
            if (option != null) FullText(option, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            // Below it the full date with the type of security
            val art = if (option != null) null else tradeTypeText(g.typ)
            DotSeparatedText(listOfNotNull(untertitel, art).joinToString("  "), style = MaterialTheme.typography.bodySmall, color = grau)
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                kindText(g.art),
                style = MaterialTheme.typography.labelMedium,
                color = when { g.kauf -> signal.up; g.verkauf -> signal.down; else -> grau },
                maxLines = 1,
                softWrap = false,
            )
            Text(spreadOf(g.von, g.bis), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
        }
    }
}

internal fun kindText(a: Kongress.Art): String = when (a) {
    Kongress.Art.KAUF -> S.vdKaeufe1; Kongress.Art.VERKAUF -> S.copySell; Kongress.Art.TEILVERKAUF -> S.copyPartialSale; Kongress.Art.TAUSCH -> S.copyExchange
}

// Traded option, as far as the filing names it. null if the trade is not an option.
internal fun optionDetailsText(g: Kongress.Geschaeft): String? {
    if (g.typ != "OP" && app.tryfolio.market.Derivate.aus(g) == null) return null
    val d = app.tryfolio.market.Derivate.aus(g) ?: return S.copyTypeOption
    return derivativeText(d)
}

private fun tradeTypeText(t: String): String? = when (t) {
    "ST" -> null
    "OP" -> S.copyTypeOption
    "GS" -> S.copyTypeGovBond
    "MB" -> S.copyTypeMuniBond
    "CS" -> S.copyTypeCorpBond
    "EF", "MF" -> S.copyTypeFund
    else -> null
}

// Amount range as in the filings. Their lower bounds end in 1 (1.001, 15.001), shown is the round number
// below. Rounded to two significant digits in the display currency; the ranges are not more precise anyway.
internal fun spreadOf(von: Long, bis: Long?): String {
    val unten = if (von % 1000 == 1L) von - 1 else von
    val (u, zeichen) = Fmt.fromDollar(unten.toDouble())
    val umgerechnet = zeichen != "$"
    fun k(x: Double) = shortAmount(if (umgerechnet) roundTwoDecimals(x) else x)
    if (bis == null) return S.copyOver(Fmt.textWithSymbol(k(u), zeichen))
    return Fmt.textWithSymbol(k(u) + "–" + k(Fmt.fromDollar(bis.toDouble()).first), zeichen)
}

// 12.937 becomes 13.000, 862 becomes 860.
internal fun roundTwoDecimals(x: Double): Double {
    if (x <= 0.0 || !x.isFinite()) return 0.0
    val stelle = kotlin.math.floor(kotlin.math.log10(x)).let { e -> (0 until (e - 1).toInt().coerceAtLeast(0)).fold(1.0) { p, _ -> p * 10 } }
    return kotlin.math.round(x / stelle) * stelle
}

private fun shortAmount(v: Double): String =
    if (v >= 1_000_000) Fmt.num(v / 1_000_000.0, if (v % 1_000_000 == 0.0) 0 else 1) + S.copyMillion else Fmt.num(v, 0)

@Composable
internal fun CopyNote(text: String) {
    ExpandableText(text, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
}

// End of a list: what it shows and what to note about the data, so that the entries are right at the top.
@Composable
internal fun CopyFooter(hinweis: String, notiz: String) {
    // Explanation and notes behind Mehr
    ExpandableText(app.tryfolio.engine.Runde9a.footerText(hinweis, notiz), Modifier.padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 40.dp))
}

@Composable
internal fun Footnote(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 40.dp),
    )
}

@Composable
internal fun CopyLoading() {
    LinearProgressIndicator(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        color = MaterialTheme.colorScheme.onSurface, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}

// Rendering as for Senate and government.
@Composable
fun CongressPersonScreen(state: AppState, schluessel: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val repo = state.copy
    val stand by (repo?.stand ?: kotlinx.coroutines.flow.MutableStateFlow(app.tryfolio.market.CopyRepository.Stand())).collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { runCatching { repo?.investorDirectory() } }
    val meldungen = remember(stand.meldungen, schluessel) { repo?.filingsOfPerson(schluessel).orEmpty() }
    val kopf = meldungen.firstOrNull() ?: stand.meldungen.firstOrNull { it.person == schluessel }
    var daten by remember { mutableStateOf<List<Pair<Kongress.Meldung, List<Kongress.Geschaeft>?>>?>(null) }
    LaunchedEffect(meldungen) { if (repo != null && meldungen.isNotEmpty()) daten = repo.tradesOf(meldungen) }
    val papier = remember(daten) { daten.orEmpty().filter { (m, g) -> repo?.isReadable(m) != true || g == null } }
    // Extracted paper filings: number and uncertainly read lines
    val ausPapier = remember(meldungen) { meldungen.filter { !it.elektronisch && repo?.papier?.containsAny(it.docId) == true } }
    PoliticianPage(
        state = state,
        titel = kopf?.name ?: schluessel.split('|').let { "${it.getOrElse(1) { "" }} ${it[0]}" },
        // With short info the chamber is there (since 5.92)
        untertitel = kopf?.takeIf { Infos.von(state, "k:$schluessel", it.wahlkreis) == null }?.let { S.copyHouseOf(sourceCountry(it.wahlkreis)) },
        folgeKey = "k:$schluessel",
        daten = daten?.map { (m, g) -> m to (if (repo?.isReadable(m) == true) g else null) },
        meldungenText = S.copyFilings12m,
        papier = papier,
        verlaufBereit = stand.meldungen.isNotEmpty(),
        verlauf = { VerlaufLader.congressOf(state, schluessel) },
        hinweis = if (ausPapier.isEmpty()) null else S.copyPaperRead(ausPapier.size, ausPapier.sumOf { repo?.papier?.unreadableCount(it.docId) ?: 0 }),
        notiz = S.copyCongressNote,
        foto = Fotos.von(state, "k:$schluessel", kopf?.wahlkreis),
        onBack = onBack,
        onOpen = onOpen,
        meldungenAnzahl = meldungen.size,
        leer = meldungen.isEmpty() && (stand.geladenAm > 0 || stand.bundled),
        zusatz = if (state.vermoegen.containsKey(schluessel)) ({ AssetsRow(state, schluessel) }) else null,
        info = Infos.von(state, "k:$schluessel", kopf?.wahlkreis),
        // Original of every filing as a PDF at the Clerk (since 5.92)
        pdf = { m -> if (m.docId.startsWith("o-") || m.jahr <= 0) null else app.tryfolio.market.Kongress.congressFilingUrl(m.jahr, m.docId) },
    )
}

// Bell: notifications on new filings by this person.
@Composable
internal fun BellButton(state: AppState, key: String, name: String) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val an = key in state.bellKeys(settings)
    IconButton(onClick = {
        state.setBell(key, !an)
        state.showToast(
            when {
                an -> S.copyBellOffToast(name)
                !settings.notifications -> S.copyBellNotificationsOff
                key.startsWith("n:") -> S.copyBellOnToast(name) + ". " + S.ersSenatGlocke
                else -> S.copyBellOnToast(name)
            },
        )
    }) {
        Icon(
            if (an) Icons.Filled.NotificationsActive else Icons.Outlined.NotificationsNone,
            if (an) S.copyBellOff else S.copyBellOn,
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
internal fun FollowButton(an: Boolean, onChange: (Boolean) -> Unit) {
    IconButton(onClick = { onChange(!an) }) {
        Icon(if (an) Icons.Filled.Star else Icons.Outlined.StarBorder, if (an) S.copyUnfollow else S.copyFollow, tint = MaterialTheme.colorScheme.onSurface)
    }
}

// Metrics in two columns; labels wrap only between words, the values of a row are at the same height.
@Composable
internal fun Kennzahlen(werte: List<Pair<String, String>>, erklaerungen: Map<String, String> = emptyMap()) {
    // Tapping a metric with an explanation opens the info sheet (no info icon)
    var offeneInfo by remember { mutableStateOf<String?>(null) }
    offeneInfo?.let { k -> erklaerungen[k]?.let { MarketInfoSheet(k, it) { offeneInfo = null } } }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)) {
        // Two columns; if a value does not fit in half the width with a large system font, every metric is on its own line
        AdaptiveGrid(2, Modifier.fillMaxWidth().padding(vertical = 4.dp), abstandX = 12.dp, abstandY = 8.dp, gleicheHoehe = true) {
            werte.forEach { (k, v) ->
                Column(Modifier.fillMaxHeight().then(if (k in erklaerungen) Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { offeneInfo = k } else Modifier)) {
                    Beschriftung(k, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    Text(v.nonBreaking(), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

// Investors

@Composable
private fun InvestorList(state: AppState, gefolgt: Set<String>, liste: LazyListState, oeffnen: (String) -> Unit) {
    val eigene by state.melder13f.collectAsStateWithLifecycle()
    // States the app fetched itself from the SEC redraw the list
    @Suppress("UNUSED_VARIABLE") val investorenStand by state.investorenFluss.collectAsStateWithLifecycle()
    val einstellungenKontakt by state.settingsFlow.collectAsStateWithLifecycle()
    // 13F overall picture of all filers: calculate rankings once
    val g13 = remember { app.tryfolio.market.Gesamt13f.aktuell }
    val g13Kauf = remember(g13) { g13?.let { app.tryfolio.market.Gesamt13f.mostBoughtCard(it) }.orEmpty() }
    val g13Verkauf = remember(g13) { g13?.let { app.tryfolio.market.Gesamt13f.mostSold(it) }.orEmpty() }
    var g13Offen by rememberSaveable { mutableStateOf(false) }
    var g13KaufMehr by rememberSaveable { mutableStateOf(false) }
    var g13VerkaufMehr by rememberSaveable { mutableStateOf(false) }
    val g13Zustand = Gesamt13fZustand(g13Offen, g13KaufMehr, g13VerkaufMehr, { g13Offen = !g13Offen }, { g13KaufMehr = !g13KaufMehr }, { g13VerkaufMehr = !g13VerkaufMehr })
    // Explanation of the percentage on the right in each row (reference, period, limits)
    var seitInfo by rememberSheetOpen("CopytradingScreen:seitInfo#1")
    if (seitInfo) MarketInfoSheet(app.tryfolio.i18n.Rest2Texte.t("cp.seitTitel"), app.tryfolio.i18n.Rest2Texte.t("cp.seitInfo")) { seitInfo = false }
    var ohneRenditeInfo by rememberSheetOpen("CopytradingScreen:ohneRenditeInfo#1")
    if (ohneRenditeInfo) MarketInfoSheet(Runde7bTexte.t("c.keineRendite"), Runde7bTexte.t("c.keineRenditeInfo")) { ohneRenditeInfo = false }
    // Initials without duplicates (GAMCO, Gotham, GMO, Glenn Greenberg)
    val initialen = remember(state.investoren) { uniqueInitials(state.investoren.map { it.name }) }
    val faellig = remember(state.investoren) { app.tryfolio.engine.Runde10c.dueQuarters(state.investoren.map { it.aktuell?.stichtag }, System.currentTimeMillis()) }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        total13fSection(state, g13, g13Kauf, g13Verkauf, g13Zustand, oeffnen)
        // If the filing for the next quarter is already due but not yet in the bundled state, the list says so
        if (faellig != null) item(key = "faellig", contentType = "faellig") {
            Column {
                Text(
                    Runde10cTexte.t("inv.faellig", faellig.second.toString(), faellig.first), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
                // If the list of all filers is still in the previous quarter, the sentence says so
                val g13Alt = g13?.let { shortQuarterLabel(it.stichtag) }?.takeIf { alt -> alt != faellig.first.let { q -> q.substringBefore(' ') + " " + q.substringAfter(' ').takeLast(2) } }
                if (g13Alt != null) Text(
                    Runde10cTexte.t("inv.gesamtAlt", g13Alt), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
                // Without a contact address the app does not fetch the new filings itself: jump to Zugaenge (access)
                if (app.tryfolio.market.SecInsider.identifierOf(einstellungenKontakt.secKontakt) == null) Text(
                    app.tryfolio.i18n.DatenstandTexte.t("kontakt.kurz"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().clickable { oeffnen("zugaenge") }.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
        }
        item(key = "suche13f", contentType = "suche13f") { FilerSearch(state, oeffnen) }
        itemsIndexed(state.investoren, key = { _, it -> "i-" + it.id }, contentType = { _, _ -> "investor" }) { zi, inv ->
            val q = inv.aktuell
            val foto = remember(inv.id) { Fotos.von(state, "i:${inv.id}") }
            val stichtagMs = remember(q?.stichtag) { q?.let { iso(it.stichtag) } ?: 0L }
            val veraltet = remember(inv) { Investoren.outdatedSince(inv, System.currentTimeMillis()) }
            val inUsd = Fmt.inUsd
            val verlaufReihe = remember(inv.id, inUsd) {
                state.verlaeufe.investoren[inv.id]?.seriesOf(if (inUsd) Portfolioverlauf.Waehrung.USD else Portfolioverlauf.Waehrung.EUR)
                    ?.takeIf { it.size >= 2 && it.first().second > 0 }
            }
            WithDivider(zi > 0) {
            Row(Modifier.fillMaxWidth().clickable { oeffnen(CopyRouten.investor(inv.id)) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                PersonPicture(foto, inv.name, size = 38, initialen = initialen[inv.name])
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(inv.name, style = MaterialTheme.typography.titleSmall)
                    Text(inv.firma, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (q != null) DotSeparatedText(
                        // With the cap it says that these are the largest positions, not all
                        if (Investoren.isTruncated(q)) Runde7bTexte.t("c.invGekappt", quarterName(stichtagMs), Fmt.date(stichtagMs), Fmt.num(q.positionen.size.toDouble(), 0), Fmt.compactDollar(q.summe))
                        else Runde2Texte.t("cp.invZeile", quarterName(stichtagMs), Fmt.date(stichtagMs), Fmt.num(q.positionen.size.toDouble(), 0), Fmt.compactDollar(q.summe)),
                    )
                    // Last filing long ago: the note is already on the card
                    veraltet?.let { seit ->
                        Text(
                            Runde7bTexte.t("c.keineMeldung", Fmt.monthShortYear(java.time.YearMonth.parse(seit.take(7)))),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // Performance per history file in the display currency; without history the card says why no return is shown
                if (verlaufReihe != null) {
                    val r = verlaufReihe
                    val g = r.last().second / r.first().second - 1
                    val seitJahr = remember(r.first().first) { java.time.Instant.ofEpochMilli(r.first().first).atZone(java.time.ZoneOffset.UTC).year }
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.clickable { seitInfo = true }.padding(start = 12.dp)) {
                        Text(Fmt.signedPct(g * 100, 0), style = MaterialTheme.typography.titleSmall, color = LocalSignal.current.forChange(g), maxLines = 1, softWrap = false)
                        // Short and on one line: „seit Sept. 2021“ with the full year (round 9a, 2521); the card keeps its width for the name this way
                        Text(app.tryfolio.i18n.Runde9aTexte.t("inv.seit", Fmt.monthShort(r.first().first) + " " + seitJahr),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    }
                } else if (q != null) {
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.clickable { ohneRenditeInfo = true }.padding(start = 12.dp)) {
                        Text("–", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                        Text(Runde7bTexte.t("c.keineRendite"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    }
                }
                if ("i:${inv.id}" in gefolgt) Icon(Icons.Filled.Star, S.copyFollowing, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp).padding(start = 4.dp))
            }
            }
        }
        if (eigene.isNotEmpty()) {
            item(key = "eigene13f") { SectionHeader(S.copy13fEigene) }
            itemsIndexed(eigene.asReversed(), key = { _, it -> "x-" + it.id }, contentType = { _, _ -> "investor-eigen" }) { zi, inv ->
                val q = inv.aktuell
                WithDivider(zi > 0) { PersonRow(inv.name, if (q != null) S.copyInvestorLine(Fmt.date(iso(q.stichtag)), Fmt.num(q.positionen.size.toDouble(), 0), Fmt.compactDollar(q.summe)) else "", "i:${inv.id}" in gefolgt) {
                    oeffnen(CopyRouten.investor(inv.id))
                } }
            }
        }
        item { ActionLineWide(S.pvCompareInvestors) { oeffnen(CopyRouten.comparisonOf("i")) } }
        item { NavRow(S.cuTitel, S.cuNavUnter) { oeffnen(CopyRouten.overviewOf("INVESTOREN")) } }
        item { CopyFooter(S.copyInvestorsIntro, S.copyInvestorsNote + " " + S.copyPhotosCommons) }
    }
}

// Search field for any 13F filer at the SEC; a hit is loaded, saved and opened.
@Composable
private fun FilerSearch(state: AppState, oeffnen: (String) -> Unit) {
    var eingabe by rememberSaveable { mutableStateOf("") }
    var ergebnis by remember { mutableStateOf<AppState.Suche13f?>(null) }
    var laedt by remember { mutableStateOf(false) }
    var waehlt by remember { mutableStateOf<String?>(null) }
    var fehler by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // The field is in the middle of the list: with focus and with every result it moves above the keyboard
    val insBild = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    var fokus by remember { mutableStateOf(false) }
    val t = eingabe.trim()
    LaunchedEffect(fokus, ergebnis) { if (fokus) { kotlinx.coroutines.delay(300); insBild.bringIntoView() } }
    LaunchedEffect(t) {
        ergebnis = null
        fehler = false
        if (t.length < 3) { laedt = false; return@LaunchedEffect }
        laedt = true
        kotlinx.coroutines.delay(700)
        ergebnis = runCatching { state.searchFilers(t) }.getOrNull() ?: AppState.Suche13f(emptyList(), AppState.SucheStatus.FEHLER)
        laedt = false
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp).bringIntoViewRequester(insBild)) {
        OutlinedTextField(
            value = eingabe,
            onValueChange = { eingabe = it.take(60) },
            label = { Text(S.copy13fSuche) },
            singleLine = true,
            shape = RoundedCornerShape(Radius.field),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).onFocusChanged { fokus = it.isFocused },
        )
        if (laedt || waehlt != null) CopyLoading()
        val e = ergebnis
        val meldung = when {
            fehler -> S.copy13fFehler
            e == null -> null
            e.status == AppState.SucheStatus.OHNE_KONTAKT -> S.copy13fOhneKontakt
            e.status == AppState.SucheStatus.FEHLER -> S.copy13fFehler
            e.treffer.isEmpty() -> S.copy13fNichts
            else -> null
        }
        if (meldung != null) Text(meldung, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        if (e != null && e.status == AppState.SucheStatus.OK) e.treffer.forEachIndexed { zi, m ->
            // A filer from the list above opens its card instead of a second entry with its own state (round 9a, 2520)
            val bekannt = state.investoren.firstOrNull { it.cik.trimStart('0') == m.cik.trimStart('0') }
            WithDivider(zi > 0) { PersonRow(bekannt?.name ?: m.name, if (m.eingang.isNotBlank()) S.copyLast(Fmt.date(iso(m.eingang))) else "", false) {
                if (bekannt != null) oeffnen(CopyRouten.investor(bekannt.id))
                else if (waehlt == null) {
                    waehlt = m.cik
                    fehler = false
                    scope.launch {
                        val id = runCatching { state.load13fFiler(m) }.getOrNull()
                        waehlt = null
                        if (id != null) oeffnen(CopyRouten.investor(id)) else fehler = true
                    }
                }
            } }
        }
    }
}

private fun iso(s: String): Long = runCatching { java.time.LocalDate.parse(s).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrDefault(0L)

@Composable
fun InvestorScreen(state: AppState, id: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    isCatalogReady()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val secNeuer by state.secNeuer.collectAsStateWithLifecycle()
    // A newer state the app fetched itself redraws the page; on opening it checks outdated states immediately
    @Suppress("UNUSED_VARIABLE") val investorenStand by state.investorenFluss.collectAsStateWithLifecycle()
    LaunchedEffect(id) { state.openInvestor(id) }
    val inv = state.investorById(id)
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    var nachbilden by remember { mutableStateOf(false) }
    var eingeklappt by remember { mutableStateOf(emptySet<String>()) }
    val signal = LocalSignal.current
    val splitStand = splitDataState(state)
    val zeilen = remember(inv, splitStand) { inv?.let { Investoren.linesFor(it) }.orEmpty() }
    // Group and sort once instead of on every scroll or expand recomposition
    val gruppen = remember(zeilen) { investorGroups(zeilen.filter { it.wandel != Investoren.Wandel.VERKAUFT }) }
    val mitZweigen = remember(gruppen) { gruppen.any { g -> g.any { it.position.art == "call" || it.position.art == "put" } } }
    val weg = remember(zeilen) { zeilen.filter { it.wandel == Investoren.Wandel.VERKAUFT } }
    // [0.82] Stocks with a ticker, largest first, shares scaled to 100 percent (as when replicating)
    val importListe = remember(inv, splitStand) {
        inv?.let { i -> app.tryfolio.engine.Watchlisten.weightsFromPositions(Investoren.weightsOf(i, 20).map { CopyRouten.symbolFor(it.first) to it.second }, 20) }.orEmpty()
    }
    val de = I18n.lang == Lang.DE
    val pv = state.verlaeufe.investoren[id]
    var pvReihe by remember { mutableStateOf<List<Pair<Long, Double>>?>(null) }
    var pvLaedt by remember { mutableStateOf(pv != null) }
    LaunchedEffect(id) { if (pv != null) { pvReihe = runCatching { VerlaufLader.investor(state, id) }.getOrNull() ?: pv.usd; pvLaedt = false } }
    val pvMarken = remember(pv) { pv?.let { investorMarkers(it) }.orEmpty() }

    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item {
            ScreenHeader(inv?.name ?: id, inv?.firma?.takeIf { !it.equals(inv.name, ignoreCase = true) }, onBack, trailing = {
                if (inv != null) Row {
                    BellButton(state, "i:$id", inv.name)
                    FollowButton("i:$id" in state.followedPeople(settings)) { state.setFollowing("i:$id", it) }
                }
            })
        }
        if (inv == null) { item { EmptyHint(S.copyUnavailable) }; return@LazyColumn }
        item { PersonHeaderImage(Fotos.von(state, "i:$id"), inv.name) }
        val q = inv.aktuell
        secNeuer[id]?.let { (stichtag, tag) ->
            item { CopyNote(S.copyNewer13f(Fmt.date(iso(stichtag)), Fmt.date(iso(tag)), q?.stichtag?.let { Fmt.date(iso(it)) } ?: "")) }
        }
        (if (de) inv.stilDe else inv.stilEn).takeIf { it.isNotBlank() }?.let { item { CopyNote(it) } }
        if (q != null) {
            item {
                Kennzahlen(
                    listOf(
                        S.copyAsOf to Fmt.date(iso(q.stichtag)),
                        S.copyFiled to Fmt.date(iso(q.eingereicht)),
                        S.value to Fmt.compactDollar(q.summe),
                        S.positions to Fmt.num(q.positionen.size.toDouble(), 0),
                    ),
                )
            }
            item(key = "adv", contentType = "adv") { Column { AdvRows(state, inv) } }
            item { ActionLineWide(S.copyReplicate) { nachbilden = true } }
            if (importListe.isNotEmpty()) item { ActionLineWide(app.tryfolio.i18n.Runde24Texte.t("cw.knopf")) { state.watchlistFromSymbols(inv.name, importListe.map { it.first }, importListe.toMap()) } }
        }
        if (pv != null) {
            item { SectionHeader(S.pvTitle) }
            item {
                PortfolioChartCard(
                    state, titel = inv.name, haupt = pvReihe?.let { it to Portfolioverlauf.Waehrung.USD },
                    laedt = pvLaedt, hinweis = S.pvNoteInvestor(pv.quartale.size, pv.quartale.map { it.abgedeckt }.average()), eigener = "i:$id", marken = pvMarken,
                    standardZeitraum = VerlaufZeitraum.J5,
                )
            }
            item { Column { QuarterlyMoves(state, pv, onOpen) } }
        } else {
            item { CopyNote(S.pvNoInvestorHistory) }
        }
        item(key = "einstieg") {
            val kaeufe = remember(inv, splitStand) { CopyUebersicht.fromInvestors(listOf(inv), CopyRouten::symbolFor).first }
            Column {
                BelowEntrySection(state, kaeufe, onOpen, quartal = true) { sym ->
                    inv?.aktuell?.positionen?.firstOrNull { p -> p.kuerzel?.let { CopyRouten.symbolFor(it) } == sym }?.let { CopyRouten.name(it.kuerzel, it.name) }
                }
            }
        }
        // Calls and puts as an indented, smaller subcategory directly below their stock (expanded by default)
        item { SectionHeader(S.copyHoldings) }
        itemsIndexed(gruppen, key = { i, g -> "z-$i-" + g.first().position.cusip }, contentType = { _, _ -> "investor-gruppe" }) { zi, g ->
            val schluessel = g.first().position.cusip + g.first().position.name
            WithDivider(zi > 0) { InvestorGroup(state, g, signal, onOpen, mitZweigen, schluessel !in eingeklappt) { eingeklappt = if (schluessel in eingeklappt) eingeklappt - schluessel else eingeklappt + schluessel } }
        }
        if (mitZweigen) item {
            NoteInfo(S.derivInvestorIntro, modifier = Modifier.padding(bottom = 4.dp))
        }
        if (weg.isNotEmpty()) {
            item { SectionHeader(S.copySoldOut) }
            itemsIndexed(weg, key = { i, z -> "w-$i-" + z.position.cusip + z.position.art }, contentType = { _, _ -> "investor-weg" }) { zi, z -> WithDivider(zi > 0) { InvestorRow(state, z, signal, onOpen) } }
        }
        item { Footnote(S.copyInvestorsNote) }
        if (zeilen.any { it.position.nachgemeldet }) item(key = "nachgemeldet", contentType = "fussnote") { Footnote(app.tryfolio.i18n.Welle1SecTexte.t("copy.nachgemeldetHinweis")) }
    }

    if (nachbilden && inv != null) {
        ReplicateSheet(
            state = state, titel = inv.name, mitAnzahl = true, notiz = S.copyNote(inv.name),
            gewichte = { n -> Investoren.weightsOf(inv, n).map { CopyRouten.symbolFor(it.first) to it.second } },
            namen = { sym -> inv.aktuell?.positionen?.firstOrNull { p -> p.kuerzel?.let { CopyRouten.symbolFor(it) } == sym }?.let { CopyRouten.name(it.kuerzel, it.name) } },
            fehlend = { n -> Investoren.untradablePositions(inv, n).groupBy { CopyRouten.name(null, it.first.name) }.map { (name, l) -> name to l.sumOf { it.second } }.sortedByDescending { it.second } },
            hochgerechnet = true,
            onDismiss = { nachbilden = false },
        )
    }
}

// Rows with the same CUSIP together, stock first, largest group first.
internal fun investorGroups(zeilen: List<Investoren.Zeile>): List<List<Investoren.Zeile>> =
    zeilen.groupBy { it.position.cusip.ifBlank { it.position.kuerzel ?: it.position.name } }.values
        .map { g -> g.sortedWith(compareBy<Investoren.Zeile> { changeTypeRank(it.position.art) }.thenByDescending { it.position.wert }) }
        .sortedWith(compareByDescending<List<Investoren.Zeile>> { g -> g.sumOf { it.anteil } }.thenByDescending { g -> g.sumOf { it.position.wert } })

private fun changeTypeRank(art: String) = when (art) { "aktie" -> 0; "anleihe" -> 1; "call" -> 2; else -> 3 }

private fun kindText(art: String): String? = when (art) { "call" -> S.copyCall; "put" -> S.copyPut; "anleihe" -> S.copyTypeCorpBond; else -> null }

private fun investorChangeLabel(z: Investoren.Zeile): String? = when (z.wandel) {
    Investoren.Wandel.NEU -> S.copyNew
    Investoren.Wandel.ERHOEHT -> S.copyIncreased(Fmt.pct((z.position.stueck / z.stueckVorher - 1) * 100, 0))
    Investoren.Wandel.VERRINGERT -> S.copyReduced(Fmt.pct((1 - z.position.stueck / z.stueckVorher) * 100, 0))
    Investoren.Wandel.VERKAUFT -> S.copySold
    Investoren.Wandel.GLEICH -> null
}

@Composable
private fun investorChangeColor(z: Investoren.Zeile, signal: Signal) = when (z.wandel) {
    Investoren.Wandel.NEU, Investoren.Wandel.ERHOEHT -> signal.up
    Investoren.Wandel.VERRINGERT, Investoren.Wandel.VERKAUFT -> signal.down
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun InvestorRow(state: AppState, z: Investoren.Zeile, signal: Signal, onOpen: (String) -> Unit) =
    InvestorGroup(state, listOf(z), signal, onOpen, mitZweigen = false, auf = false) {}

// An investor's holding in a security. With calls or puts the row expands via the V on the right, below it
// are stock and options with value, share of the position and change.
// mitZweigen reserves space for the V so that the shares of all rows line up.
@Composable
private fun InvestorGroup(
    state: AppState, g: List<Investoren.Zeile>, signal: Signal, onOpen: (String) -> Unit, mitZweigen: Boolean, auf: Boolean, umschalten: () -> Unit,
) {
    val z = g.first()
    val p = z.position
    val kuerzel = remember(g) { g.firstNotNullOfOrNull { it.position.kuerzel } }
    val sym = remember(kuerzel) { kuerzel?.let { CopyRouten.symbolFor(it) } }
    val name = remember(kuerzel, p.name) { CopyRouten.name(kuerzel, p.name) }
    val verzweigt = g.any { it.position.art == "call" || it.position.art == "put" }
    val wert = g.sumOf { it.position.wert }
    val anteil = g.sumOf { it.anteil }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = sym != null) { sym?.let(onOpen) }
            .padding(start = 20.dp, end = if (mitZweigen) 8.dp else 20.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (sym != null) InstrumentLogo(state, sym, name, size = 36) else InstrumentAvatar(name, name, size = 36)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            NameText(name, zusatz = kuerzel?.let { " ($it)" } ?: "", style = MaterialTheme.typography.titleSmall)
            // With sub-branches type and change are there, here only the value of the whole position
            DotSeparatedText(
                if (verzweigt) Fmt.compactDollar(wert) else listOfNotNull(
                    Fmt.compactDollar(wert), kindText(p.art), investorChangeLabel(z),
                    if (p.nachgemeldet) app.tryfolio.i18n.Welle1SecTexte.t("copy.nachgemeldet") else null,
                ).joinToString("  "),
                style = MaterialTheme.typography.bodySmall,
                color = if (verzweigt) MaterialTheme.colorScheme.onSurfaceVariant else investorChangeColor(z, signal),
            )
            if (anteil > 0) Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                Box(Modifier.fillMaxWidth(anteil.toFloat().coerceIn(0.01f, 1f)).fillMaxSize().background(AnteilsFarben.sequenceOf(0)))
            }
        }
        if (anteil > 0) Text(Fmt.pct(anteil * 100, 1), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 12.dp), maxLines = 1, softWrap = false)
        // Options with a notional value outside the total value have no share of the portfolio
        else if (g.any { it.nennwert }) Text(Runde7bTexte.t("c.nennwert"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp), maxLines = 1, softWrap = false)
        if (mitZweigen) ExpandButton(auf, verzweigt, umschalten)
    }
    if (auf && verzweigt) {
        g.forEachIndexed { i, t ->
            val tp = t.position
            BranchRow(
                logo = { if (sym != null) InstrumentLogo(state, sym, name, size = 22) else InstrumentAvatar(name, name, size = 22) },
                titel = kindText(tp.art) ?: S.copyPartShares,
                titelFarbe = when (tp.art) { "call" -> signal.up; "put" -> signal.down; else -> null },
                untertitel = listOfNotNull(S.copyPartShare(Fmt.pct(if (wert > 0) tp.wert / wert * 100 else 0.0, 1)), investorChangeLabel(t)).joinToString("  "),
                untertitelFarbe = if (t.wandel == Investoren.Wandel.GLEICH) null else investorChangeColor(t, signal),
                wert = Fmt.compactDollar(tp.wert),
                letzter = i == g.lastIndex,
                rechts = ZWEIG_KNOPF + 8.dp,
            ) { sym?.let(onOpen) }
        }
    }
}

// Strategies

@Composable
private fun StrategyList(state: AppState, liste: LazyListState, oeffnen: (String) -> Unit) {
    isCatalogReady()
    val de = I18n.lang == Lang.DE
    val nachRisiko = remember { Strategien.Risiko.entries.map { r -> r to Strategien.alle.filter { it.risiko == r } } }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item(key = "rangliste") { Column { StrategyRanking(state, oeffnen) } }
        nachRisiko.forEach { (r, gruppe) ->
            item(key = "r-" + r.name, contentType = "abschnitt") { SectionHeader(riskLevelName(r)) }
            itemsIndexed(gruppe, key = { _, it -> "s-" + it.id }, contentType = { _, _ -> "strategie" }) { zi, s ->
                WithDivider(zi > 0) {
                Column(Modifier.fillMaxWidth().clickable { oeffnen(CopyRouten.strategyOf(s.id)) }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Text(if (de) s.nameDe else s.nameEn, style = MaterialTheme.typography.titleSmall)
                    Text(
                        (if (de) s.textDe else s.textEn).substringBefore(". ") + ".",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // Only the bar, the positions are on the strategy's page
                    Aufteilung(s.anteile, Modifier.padding(top = 8.dp), beschriftet = false)
                }
                }
            }
        }
        item { ActionLineWide(S.pvCompareStrategies) { oeffnen(CopyRouten.comparisonOf("s")) } }
        item { CopyFooter(S.copyStrategiesIntro, S.copyStrategiesNote) }
    }
}

private fun riskLevelName(r: Strategien.Risiko) = when (r) {
    Strategien.Risiko.DEFENSIV -> S.copyDefensive
    Strategien.Risiko.AUSGEWOGEN -> S.copyBalanced
    Strategien.Risiko.OFFENSIV -> S.copyOffensive
}

// Allocation of a strategy: muted share colors as in diversification, below it the largest shares with ticker and percent
@Composable
private fun Aufteilung(anteile: List<Pair<String, Double>>, modifier: Modifier = Modifier, beschriftet: Boolean = true) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))) {
            anteile.forEachIndexed { i, (_, w) -> Box(Modifier.weight(w.toFloat()).fillMaxSize().background(AnteilsFarben.sequenceOf(i))) }
        }
        if (beschriftet) DotSeparatedRow(
            // [0.81] The fund's name instead of the exchange symbol where the app knows it (Xetra symbols mean nothing outside Europe)
            anteile.sortedByDescending { it.second }.map { (sym, w) -> (CopyRouten.catalogNameOf(sym) ?: sym.substringBefore('.')) + " " + Fmt.pct(w * 100, if (w * 100 % 1.0 == 0.0) 0 else 1) },
            Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
fun StrategyScreen(state: AppState, id: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    isCatalogReady()
    val s = Strategien.findMatch(id)
    val de = I18n.lang == Lang.DE
    val importListe = remember(s) { s?.let { app.tryfolio.engine.Watchlisten.weightsFromPositions(it.anteile, 20) }.orEmpty() }
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    var kennzahlen by remember { mutableStateOf<Strategien.Kennzahlen?>(null) }
    var laedt by remember { mutableStateOf(true) }
    var nachbilden by remember { mutableStateOf(false) }
    var sparplan by remember { mutableStateOf(false) }
    val signal = LocalSignal.current
    LaunchedEffect(id) {
        if (s == null) return@LaunchedEffect
        val reihen = coroutineScope { s.anteile.map { (sym, _) -> async { sym to state.dailyTotalReturn(sym) } }.awaitAll() }.toMap()
        kennzahlen = Strategien.metricsFor(reihen, s.anteile, System.currentTimeMillis())
        laedt = false
    }
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item { ScreenHeader(s?.let { if (de) it.nameDe else it.nameEn } ?: id, s?.let { riskLevelName(it.risiko) }, onBack) }
        if (s == null) { item { EmptyHint(S.copyUnavailable) }; return@LazyColumn }
        item { CopyNote(if (de) s.textDe else s.textEn) }
        item { SectionHeader(S.copyAllocation) }
        item { Aufteilung(s.anteile, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), beschriftet = false) }
        items(s.anteile.withIndex().toList(), key = { "a-" + it.value.first }) { (i, a) ->
            val (sym, w) = a
            WithDivider(i > 0) {
            Row(Modifier.fillMaxWidth().clickable { onOpen(sym) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(AnteilsFarben.sequenceOf(i)))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(CopyRouten.catalogNameOf(sym) ?: sym, style = MaterialTheme.typography.titleSmall)
                    // The exchange symbol means nothing outside Europe: venue and currency, the row leads to the security
                    Text(if (sym.endsWith(".DE")) Runde7bTexte.t("c.xetraEuro") else sym, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(Fmt.pct(w * 100, if (w * 100 % 1.0 == 0.0) 0 else 1), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                Spacer(Modifier.width(10.dp))
                ChevronRight()
            }
            }
        }
        item { SectionHeader(S.copyHistory) }
        val k = kennzahlen
        when {
            laedt -> item { CopyLoading() }
            k == null -> item { EmptyHint(S.copyNoHistory) }
            else -> {
                // The period is on its own line and does not wrap; the metrics apply to it, the chart has its own choice (round 9a, 2524)
                item { KeyValueRow(S.widgetZeitraum, S.copyRange(Fmt.date(k.von), Fmt.date(k.bis)), hint = app.tryfolio.i18n.Runde9aTexte.t("st.zeitraumHint")) }
                item {
                    Kennzahlen(
                        listOf(
                            S.ptPerYear to Fmt.signedPct(k.renditePa * 100, 1),
                            S.toolVolatility to Fmt.pct(k.schwankungPa * 100, 1),
                            S.copyMaxDrawdown to Fmt.signedPct(k.maxVerlust * 100, 1),
                        ),
                    )
                }
                item {
                    PortfolioChartCard(
                        state, titel = if (de) s.nameDe else s.nameEn,
                        haupt = k.verlauf.map { it.first to it.second * 100 } to Portfolioverlauf.Waehrung.EUR,
                        laedt = false, hinweis = S.pvNoteStrategy, eigener = "s:$id", standardZeitraum = VerlaufZeitraum.J5, hauptOhneFx = true,
                    )
                }
                item {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(S.copyYears, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        k.jahre.chunked(4).forEach { zeile ->
                            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                                zeile.forEach { (j, r) ->
                                    Column(Modifier.weight(1f)) {
                                        Text(j.toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(Fmt.signedPct(r * 100, 1), style = MaterialTheme.typography.bodyMedium, color = signal.forChange(r))
                                    }
                                }
                                repeat(4 - zeile.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
        item { ActionLineWide(S.copyReplicate) { nachbilden = true } }
        if (importListe.isNotEmpty()) item { ActionLineWide(app.tryfolio.i18n.Runde24Texte.t("cw.knopf")) { state.watchlistFromSymbols(if (de) s.nameDe else s.nameEn, importListe.map { it.first }, importListe.toMap()) } }
        item { ActionLineWide(S.copyAsPlans) { sparplan = true } }
        item { Footnote(S.copyStrategiesNote) }
    }
    if (s != null && nachbilden) {
        ReplicateSheet(state, titel = if (de) s.nameDe else s.nameEn, gewichte = { s.anteile }, mitAnzahl = false, notiz = S.copyNote(if (de) s.nameDe else s.nameEn), onDismiss = { nachbilden = false })
    }
    if (s != null && sparplan) SavingsPlanSheet(state, s, onDismiss = { sparplan = false })
}

// Followed

@Composable
private fun FollowedList(
    state: AppState,
    stand: app.tryfolio.market.CopyRepository.Stand,
    gefolgt: Set<String>,
    liste: LazyListState,
    oeffnen: (String) -> Unit,
) {
    val sortiert = remember(gefolgt) { gefolgt.sorted() }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item { NavRow(S.copyBellsTitle, S.copyBellsSubtitle(state.bellKeys().size)) { oeffnen(CopyRouten.GLOCKEN) } }
        itemsIndexed(sortiert, key = { _, it -> "f-$it" }, contentType = { _, _ -> "gefolgt" }) { zi, eintrag ->
            if (eintrag.startsWith("n:")) {
                val sk = eintrag.removePrefix("n:")
                val m = remember(state.senat, sk) { state.senat?.meldungen?.filter { it.person == sk }.orEmpty() }
                val name = remember(m, sk) { m.maxByOrNull { app.tryfolio.market.Politik.dayOf(it.eingang) }?.name ?: sk.replace('|', ' ') }
                val foto = remember(eintrag) { Fotos.von(state, eintrag) }
                WithDivider(zi > 0) { PersonRow(name, listOfNotNull(Infos.shortForm(Infos.von(state, eintrag)), S.copySenatorOf, m.maxOfOrNull { app.tryfolio.market.Politik.dayOf(it.eingang) }?.let { S.copyLast(Fmt.date(it)) }).joinToString("  "), true, foto) {
                    oeffnen(CopyRouten.senator(sk))
                } }
            } else if (eintrag.startsWith("r:")) {
                val p = state.regierung?.personen?.firstOrNull { it.id == eintrag.removePrefix("r:") } ?: return@itemsIndexed
                val foto = remember(eintrag) { Fotos.von(state, eintrag) }
                WithDivider(zi > 0) { PersonRow(p.name, if (p.id == "vance") S.copyVicePresident else S.copyPresident, true, foto) { oeffnen(CopyRouten.parseGovernment(p.id)) } }
            } else if (eintrag.startsWith("o:")) {
                // Other government members (since 5.91), as far as already on the device
                val p = state.ogeRegierung.value?.personen?.firstOrNull { it.id == eintrag.removePrefix("o:") } ?: return@itemsIndexed
                val foto = remember(eintrag) { Fotos.von(state, eintrag) }
                WithDivider(zi > 0) { PersonRow(p.name, p.amt.ifBlank { S.copyGovernment }, true, foto) { oeffnen(ogeRoute(p.id)) } }
            } else if (eintrag.startsWith("k:")) {
                val sk = eintrag.removePrefix("k:")
                val m = remember(stand.meldungen, sk) { stand.meldungen.filter { it.person == sk } }
                val name = remember(m, sk) { m.firstOrNull()?.name ?: sk.split('|').let { "${it.getOrElse(1) { "" }} ${it[0]}" } }
                val foto = remember(eintrag, m.firstOrNull()?.wahlkreis) { Fotos.von(state, eintrag, m.firstOrNull()?.wahlkreis) }
                WithDivider(zi > 0) { PersonRow(name, listOfNotNull(Infos.shortForm(Infos.von(state, eintrag, m.firstOrNull()?.wahlkreis)), m.firstOrNull()?.let { sourceCountry(it.wahlkreis) }, m.maxOfOrNull { it.datum }?.let { S.copyLast(Fmt.date(it)) }).joinToString("  "), true, foto) {
                    oeffnen(CopyRouten.personOf(sk))
                } }
            } else {
                val inv = state.investorById(eintrag.removePrefix("i:")) ?: return@itemsIndexed
                val foto = remember(eintrag) { Fotos.von(state, eintrag) }
                WithDivider(zi > 0) { PersonRow(inv.name, inv.firma, true, foto) { oeffnen(CopyRouten.investor(inv.id)) } }
            }
        }
    }
}

// Replicate

// Replicate in the paper portfolio: choose amount and for persons the number of securities, view the allocation, buy.
// Outside trading hours the app places limit orders (see AppState.nachbilden).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReplicateSheet(
    state: AppState,
    titel: String,
    gewichte: (Int) -> List<Pair<String, Double>>,
    mitAnzahl: Boolean,
    notiz: String,
    onDismiss: () -> Unit,
    // Name from the filing for securities the catalogue does not know.
    namen: (String) -> String? = { null },
    // Positions (name, share of the portfolio) that would be among the largest but are not tradable (no ticker).
    fehlend: (Int) -> List<Pair<String, Double>> = { emptyList() },
    // The shares are scaled to the shown securities (persons: only the largest stocks with a ticker).
    hochgerechnet: Boolean = false,
) {
    val account by state.account.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // The amount is in the display currency; betrag is the euro amount of the purchases
    var betragText by remember { mutableStateOf(Fmt.num(minOf(1000.0, Fmt.eurosToInput(account.cash)).coerceAtLeast(0.0), 0).replace(".", "").replace(",", "")) }
    var anzahl by remember { mutableStateOf(10) }
    var laeuft by remember { mutableStateOf(false) }
    val betrag = Fmt.eurosFromInput(parseAmountText(betragText) ?: 0.0)
    val liste = remember(anzahl) { gewichte(anzahl) }
    val gebuehren = liste.size * app.tryfolio.engine.Trading.FEE
    // Shown is the sum of the individually rounded fees: ten purchases at 1,10 $ are 11,00 $, not 10,99 $
    val gebuehrAnzeige = liste.size * (Math.round(Fmt.displayOf(app.tryfolio.engine.Trading.FEE) * 100) / 100.0)
    val nichtDa = remember(anzahl) { fehlend(anzahl) }
    val geht = betrag > 0 && betrag + gebuehren <= account.cash + 1e-9 && liste.isNotEmpty() && !laeuft
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            Text(S.copyReplicateTitle(titel), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp))
            CopyNote(S.copyReplicateHint)
            OutlinedTextField(
                value = betragText, onValueChange = { t -> betragText = t.filter { it.isDigit() || it == ',' || it == '.' }.take(10) },
                label = { Text(S.amount) }, singleLine = true, suffix = { Text(Fmt.eingabeSymbol) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            )
            Text(S.copyCash(Fmt.parseEuroAmount(account.cash)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            if (mitAnzahl) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(S.copyCount, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 4.dp))
                    listOf(5, 10, 20).forEach { n -> Chip(n.toString(), active = anzahl == n) { anzahl = n } }
                }
            }
            liste.forEach { (sym, w) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(CopyRouten.catalogNameOf(sym) ?: namen(sym) ?: sym, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(Fmt.pct(w * 100, 1), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 10.dp))
                    Text(Fmt.parseEuroAmount(betrag * w), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (liste.isEmpty()) EmptyHint(S.copyNothingToCopy)
            if (hochgerechnet && liste.isNotEmpty()) Text(Runde7bTexte.t("c.umgerechnet", liste.size.toString()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            if (nichtDa.isNotEmpty()) Text(
                nichtDa.joinToString(", ") { (n, a) -> n + " " + Fmt.pct(a * 100, 1) }.let { if (nichtDa.size == 1) Runde7bTexte.t("c.fehlt1", it) else Runde7bTexte.t("c.fehltN", nichtDa.size.toString(), it) },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            Text(S.copyFees(liste.size, Fmt.moneyIn(gebuehrAnzeige, Fmt.symbol)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            if (betrag > 0 && gebuehren / betrag >= 0.005) Text(app.tryfolio.i18n.Runde6Texte.t("nach.gebuehr", Fmt.pct(gebuehren / betrag * 100, 1)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            Box(
                Modifier.padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.chip))
                    .background(if (geht) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(enabled = geht) {
                        laeuft = true
                        scope.launch { state.replicatePortfolio(liste, betrag, notiz); laeuft = false; onDismiss() }
                    }
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (laeuft) S.copyWorking else S.copyReplicateNow, style = MaterialTheme.typography.titleMedium, color = if (geht) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavingsPlanSheet(state: AppState, s: Strategien.Strategie, onDismiss: () -> Unit) {
    var betragText by remember { mutableStateOf("200") }
    var tag by remember { mutableStateOf(1) }
    // The monthly installment is in the display currency; betrag is the plan's euro amount
    val betrag = Fmt.eurosFromInput(parseAmountText(betragText) ?: 0.0)
    val de = I18n.lang == Lang.DE
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 28.dp)) {
            Text(S.copyPlansTitle(if (de) s.nameDe else s.nameEn), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp))
            CopyNote(S.copyPlansHint)
            OutlinedTextField(
                value = betragText, onValueChange = { t -> betragText = t.filter { it.isDigit() || it == ',' || it == '.' }.take(8) },
                label = { Text(S.copyMonthly) }, singleLine = true, suffix = { Text(Fmt.eingabeSymbol) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            )
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.copyPlanDay, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 4.dp))
                listOf(1, 15).forEach { d -> Chip("$d.", active = tag == d) { tag = d } }
            }
            s.anteile.forEach { (sym, w) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                    Text(CopyRouten.catalogNameOf(sym) ?: sym, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(Fmt.parseEuroAmount(betrag * w), style = MaterialTheme.typography.bodyMedium)
                }
            }
            val mindest = remember(s) { Strategien.minimumAmount(s.anteile) }
            val geht = betrag >= mindest
            if (!geht && betrag > 0) CopyNote(S.copyPlansMin(Fmt.parseEuroAmount(mindest)))
            Box(
                Modifier.padding(horizontal = 20.dp, vertical = 14.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.chip))
                    .background(if (geht) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(enabled = geht) { state.createSavingsPlans(s.anteile, betrag, tag); onDismiss() }
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(S.copyPlansCreate, style = MaterialTheme.typography.titleMedium, color = if (geht) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
