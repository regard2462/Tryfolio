package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.FINDER_DETAILS
import app.tryfolio.FINDER_REGIONEN
import app.tryfolio.FinderBilanzSpeicher
import app.tryfolio.FinderEtfLauf
import app.tryfolio.FinderLauf
import app.tryfolio.RadarSpeicher
import app.tryfolio.finderStocksIn
import app.tryfolio.readFinderAlerts
import app.tryfolio.toggleFinderAlert
import app.tryfolio.checkFinderAlerts
import app.tryfolio.finderRecentlyUnanswered
import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.Aktienfinder.Bereich
import app.tryfolio.engine.Aktienfinder.Kennzahl
import app.tryfolio.engine.FinderEtf
import app.tryfolio.engine.FinderExport
import app.tryfolio.engine.FinderScores
import app.tryfolio.engine.FinderRueckblick
import app.tryfolio.engine.FinderVorlagen
import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.engine.Radar
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.market.Catalog
import app.tryfolio.market.Region
import app.tryfolio.plattform.horizontalMouseScroll
import app.tryfolio.plattform.mouseSwipe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import app.tryfolio.i18n.I18n
import kotlin.math.roundToInt

// Route of the stock finder (tile on the home page); in Analytics it is available as a tool.
const val AKTIENFINDER_ROUTE = "aktienfinder"

// Universes: all stocks, USA, the countries and regions by country and the indices whose
// composition the catalogue has completely.
internal val UNIVERSEN = listOf(
    "ALLE", "USA", "EUROPA", "DEUTSCHLAND", "GROSSBRITANNIEN", "SCHWEIZ", "JAPAN", "KANADA", "ASIEN", "SCHWELLEN",
    "SP500", "NDX", "DJIA", "DAX", "MDAX", "SDAX", "TECDAX", "ESTX50", "FTSE100", "CAC40", "SMI",
    "AEX", "IBEX35", "FTSEMIB", "ATX", "OMXS30", "OMXC25", "OMXH25", "OBX", "NIKKEI225",
)

internal fun universeName(code: String): String = when {
    code in FINDER_REGIONEN -> S.dfUniverseName(code)
    FinderEtf.isEtf(code) -> app.tryfolio.i18n.FinderEtfTexte.t("chip", FinderEtfLauf.stateOf(code)?.name ?: FinderEtf.symbolFromCode(code).orEmpty())
    else -> Catalog.indexName(code)
}

// [0.83] With fewer than 20 hits, state the actual number instead of "Top 20" (text keys in Runde24Texte stay unchanged).
internal fun finderWatchlistText(vorlage: String, treffer: Int): String {
    val n = minOf(20, treffer).coerceAtLeast(1)
    return if (n == 20) vorlage else vorlage.replaceFirst("20", n.toString())
}

// Existing metrics by which sorting can additionally be chosen (debt ascending, the others descending).
private val FINDER_KENNZAHL_SORT = listOf(Feld.ROE, Feld.FCF_RENDITE, Feld.JAHR, Feld.GEWINN_FUENF, Feld.NETTOKASSE, Feld.INSIDER, Feld.VERSCHULDUNG, Feld.GEWINNRENDITE)

// Choice in the stock finder; is kept as long as the app runs.
private object FinderWahl {
    var universum by mutableStateOf("ALLE")
    val gewichte = mutableStateMapOf<Bereich, Float>()
    var filter by mutableStateOf(Aktienfinder.Filter())
    var radar by mutableStateOf(false)
    // [0.77] Route besides list and radar: 1 sectors, 2 suggested portfolio, since 0.78 3 price patterns, 4 quadrant
    var weg by mutableIntStateOf(0)
    var nurGespraech by mutableStateOf(false)
    var sortierung by mutableStateOf<Aktienfinder.Sortierung>(Aktienfinder.Sortierung.Gesamt)
    // Base set: holdings of an ETF (null: catalogue); universum then carries the code ETF:Kuerzel
    var etf by mutableStateOf<FinderEtf.Etf?>(null)
    // Base set ETF products (ui/EtfProdukteUi.kt): the ETFs themselves instead of the stocks
    var produkte by mutableStateOf(false)
}

// [Swiping] Last loaded state per market, so that an already seen market is there immediately when swiping (without a loading bar and
// without a new fetch). FinderLauf holds only one market; the others are here. A state stays fresh as long as the bulk fetch.
private object FinderSeiten {
    class Stand(val daten: List<Aktienfinder.Daten>, val stand: Long)
    val staende = HashMap<String, Stand>()
    // Shown rows per market, so that the list does not jump to 20 when swiping back
    val zeigen = HashMap<String, Int>()
    // [0.84] Shown order per market: when swiping back the list is as it was left and does not reorder itself with the
    // balance sheet data loaded in the meantime (it does so at the end of loading or on "Neu ordnen")
    val ordnungen = HashMap<String, List<String>>()
    var wiederher: String? = null
    const val FRISCH_MS = 30 * 60_000L
    fun freshOne(s: Stand, jetzt: Long) = s.stand > 0 && jetzt - s.stand < FRISCH_MS
}

// From the „Glocken“ list into the stock finder: market, template and limits of the alert, list view.
internal fun openFinderAlert(a: app.tryfolio.FinderAlarm) {
    // [0.88] Alert on a saved filter: the whole saved selection
    a.filter?.let { fd ->
        FinderWahl.universum = a.universum
        applyFinderFilter(fd)
        FinderWahl.radar = false
        FinderWahl.weg = 0
        return
    }
    val v = FinderVorlagen.templateOf(a.vorlage) ?: return
    FinderWahl.universum = a.universum
    FinderWahl.filter = Aktienfinder.Filter(grenzen = app.tryfolio.finderAlertLimits(v, a), vorlage = v.id, land = if (v.nurUs) "US" else null)
    FinderWahl.radar = false
    FinderWahl.weg = 0
}

// [0.88] Saved selection into the UI: filters, sorting and weights (only the deviating ones)
private fun applyFinderFilter(fd: app.tryfolio.FinderFilterDaten) {
    FinderWahl.filter = app.tryfolio.FinderFilterUmsetzung.filter(fd)
    FinderWahl.sortierung = app.tryfolio.FinderFilterUmsetzung.sortingFrom(fd)
    FinderWahl.gewichte.clear()
    app.tryfolio.FinderFilterUmsetzung.weightsOf(fd).forEach { (b, x) -> if (x != b.gewicht.toDouble()) FinderWahl.gewichte[b] = x.toFloat() }
}

// From tile or old radar route into the stock finder with radar view (5.93).
internal fun openFinderRadar() { FinderWahl.radar = true }

// From the security page of an ETF or from the selection in the finder: the base set is the holdings of this ETF, list by score.
internal fun openFinderEtf(symbol: String, name: String) {
    val e = FinderEtf.pickFrom(FinderWahl.universum, FinderWahl.etf, symbol, name)
    FinderWahl.etf = e
    FinderWahl.universum = FinderEtf.code(e.symbol)
    FinderWahl.filter = Aktienfinder.Filter()
    FinderWahl.sortierung = Aktienfinder.Sortierung.Gesamt
    FinderWahl.nurGespraech = false
    FinderWahl.radar = false
    FinderWahl.weg = 0
}

// Reloads the last chosen market, from the collection point „Selbst anstossen“; starts like „Aktien einordnen“.
internal fun kickOffFinder(state: AppState) {
    val katalog = Catalog.loaded() ?: return
    val u = FinderLauf.zustand.value.universum ?: FinderWahl.universum
    val aktien = finderStocksIn(u, katalog)
    // An ETF base set without loaded holdings (after a restart) is empty: then trigger nothing
    if (aktien.isEmpty()) return
    FinderWahl.universum = u
    val gewichte = Bereich.entries.associateWith { (FinderWahl.gewichte[it] ?: it.gewicht.toFloat()).toDouble() }
    FinderLauf.startUp(state, u, aktien, gewichte)
}

// Stock finder as its own page.
@Composable
fun StockFinderScreen(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit, oeffnen: (String) -> Unit = {}) {
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberScrollState()
    // The verdicts of the list („niedrig bewertet“, analyst rating) appear on many screens: the note stays as a fixed line at the bottom edge
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.weight(1f).fillMaxWidth().sheetDismiss(dismiss) { liste.value == 0 }.verticalScroll(liste)) {
            ScreenHeader(S.afTitel, null, onBack)
            StockFinderContent(state, onOpen, oeffnen)
            Spacer(Modifier.height(40.dp))
        }
        Text(
            app.tryfolio.i18n.Korrektur081Texte.t("keine"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)).padding(horizontal = 20.dp, vertical = 6.dp),
        )
    }
}

// Content of the stock finder, also as a tool in Analytics: choose market, rank, filter and sort, per stock
// points and reasons; weights, explanation and reconstruction below.
@Composable
internal fun StockFinderContent(state: AppState, onOpen: (String) -> Unit, oeffnen: (String) -> Unit = {}) {
    isCatalogReady()
    val w = FinderWahl
    val scope = rememberCoroutineScope()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // State of the background job: only what belongs to the chosen market is shown
    val lauf by FinderLauf.zustand.collectAsState()
    val meins = lauf.universum == w.universum
    // Base set holdings of an ETF: state of the holdings list and share per security (FinderEtfLauf)
    val etf = w.etf
    val etfLage by FinderEtfLauf.zustand.collectAsState()
    val etfFertig = if (etf != null) FinderEtfLauf.stateOf(w.universum) else null
    val etfAnteile = etfFertig?.abbildung?.anteile
    val etfPhase = etfLage?.takeIf { etf != null && it.symbol == etf.symbol }?.phase
    val etfLaedt = etf != null && etfFertig == null && etfPhase != FinderEtfLauf.Phase.KEINER
    val etfKeiner = etf != null && etfFertig == null && etfPhase == FinderEtfLauf.Phase.KEINER
    val rohDaten = if (meins) lauf.daten else emptyList()
    val daten = remember(rohDaten, etfAnteile) { if (etfAnteile == null) rohDaten else rohDaten.map { it.copy(etfAnteil = etfAnteile[it.symbol]) } }
    val stand = if (meins) lauf.stand else 0L
    val laedt = if (meins) lauf.laedt else null
    val details = if (meins) lauf.details else null
    val bilanzAktiv = meins && lauf.bilanzAktiv
    // [0.75] The last run got no response: note with button, the state remains the previous one
    val ohneAntwort = meins && lauf.ohneAntwort
    val bilanzNeu = lauf.bilanzNeu
    var offen by remember { mutableStateOf<String?>(null) }
    var zeigen by remember { mutableIntStateOf(20) }
    var gewichteOffen by remember { mutableStateOf(false) }
    var nachbilden by rememberSheetOpen("AktienfinderScreen:nachbilden#1")
    // Hold order and reorder while balance sheet data arrives
    var halten by remember { mutableStateOf(false) }
    var neuOrdnen by remember { mutableIntStateOf(0) }
    // State of the radar (5.93): marks securities being talked about and fills the radar view
    var radarStand by remember { mutableStateOf(RadarSpeicher.stand) }
    val gespraech = remember(radarStand) { radarStand?.treffer?.filter { Radar.isBeingDiscussed(it) }?.map { it.symbol }?.toSet().orEmpty() }
    val gewichte = Bereich.entries.associateWith { (w.gewichte[it] ?: it.gewicht.toFloat()).toDouble() }
    // Result with the data it was computed from; recomputation happens in the background
    val gerechnet by produceState(emptyList<Aktienfinder.Daten>() to emptyList<Aktienfinder.Ergebnis>(), daten, gewichte) {
        val d = daten
        value = d to withContext(Dispatchers.Default) { Aktienfinder.assess(d, gewichte) }
    }
    val ergebnisse = gerechnet.second
    val aktuell = gerechnet.first === daten
    // [0.78] With the check result per security: rules over the whole market cannot be checked later on the single security
    val geprueft = remember(ergebnisse, w.filter, w.sortierung) {
        Aktienfinder.filterAndSortChecked(ergebnisse, w.filter, w.sortierung, regionVon = { Region.ofCountry(it) })
    }
    // [0.83] Candidates (incl. Pruefung.OFFEN) only for the reload queue; hit list/counter/watchlist show only reliably checked hits
    val kandidaten = remember(geprueft, w.nurGespraech, gespraech) {
        geprueft.liste.let { l -> if (w.nurGespraech) l.filter { it.symbol in gespraech } else l }
    }
    val sortiert = remember(geprueft, w.nurGespraech, gespraech) {
        geprueft.treffer.let { l -> if (w.nurGespraech) l.filter { it.symbol in gespraech } else l }
    }
    // While balance sheet data arrives, hold the order; release at the end (if a stock is expanded, only on tap).
    // The order also stays after the run until the user taps „Neu ordnen“ or changes filter, sorting or market
    LaunchedEffect(bilanzAktiv) { if (bilanzAktiv) halten = true }
    // While balance sheet data arrives, the order stays; reordering happens on every choice of the user,
    // on tap and at the end of the pass (if a stock is expanded then, only on tap).
    val ordnung = remember(w.filter, w.sortierung, gewichte, neuOrdnen, w.universum, w.nurGespraech) {
        arrayOfNulls<List<String>>(1).also { a ->
            if (FinderSeiten.wiederher == w.universum) a[0] = FinderSeiten.ordnungen[w.universum]
            FinderSeiten.wiederher = null
        }
    }
    // Last shown order: it is captured when the balance sheet run starts, not only the one recomputed afterwards
    val zuletzt = remember(w.filter, w.sortierung, gewichte, neuOrdnen, w.universum, w.nurGespraech) { arrayOfNulls<List<String>>(1) }
    // The shown order stays once the list is there: new scores update the rows but do not reorder them.
    // Reordering happens on „Neu ordnen“ and on every choice of the user (filter, sorting, market). Securities dropping out are removed, new ones go to the bottom.
    val auswahl = remember(sortiert, ordnung, aktuell) {
        val alt = ordnung[0] ?: zuletzt[0]
        val l = if (alt != null) Aktienfinder.keepOrder(sortiert, alt) else sortiert
        // With stale results (right after the market switch) the remembered order stays untouched
        if (aktuell) { val ids = l.map { it.symbol }; ordnung[0] = ids; zuletzt[0] = ids } else ordnung[0] = alt
        l
    }

    // [0.76] Hits as CSV: only securities that reliably meet all enabled limits
    var csvMeldung by remember { mutableStateOf<String?>(null) }
    val csvSpeichern = app.tryfolio.plattform.rememberTextSaver(
        inhalt = {
            val t = FinderExport.matchFor(auswahl, geprueft.pruefung)
            val deutsch = app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE
            // Unit per column (market caps are in euros), date of the file, only columns with enough values (except the chosen limits)
            fun unitLabel(f: FinderVorlagen.Feld): String = when {
                f == FinderVorlagen.Feld.LEER -> if (deutsch) "% des Streubesitzes" else "% of float"
                f == FinderVorlagen.Feld.DIVIDENDE -> if (deutsch) "% Rendite" else "% yield"
                f == FinderVorlagen.Feld.VERSCHULDUNG -> if (deutsch) "Fremd- zu Eigenkapital" else "debt to equity"
                else -> when (f.einheit) {
                    FinderVorlagen.Einheit.EURO -> "EUR"
                    FinderVorlagen.Einheit.PROZENT -> "%"
                    FinderVorlagen.Einheit.FAKTOR -> "x"
                    FinderVorlagen.Einheit.PUNKTE -> if (deutsch) "Punkte" else "points"
                    FinderVorlagen.Einheit.STUECK -> if (deutsch) "Stück" else "shares"
                    FinderVorlagen.Einheit.TAGE -> if (deutsch) "Tage" else "days"
                    else -> ""
                }
            }
            FinderExport.csv(
                t, FinderExport.fieldsOf(w.filter.grenzen), S.afCsvSpalten,
                deutsch = deutsch, branche = { b -> if (b.isBlank()) b else S.industryName(b) }, einheit = ::unitLabel,
                pflicht = w.filter.grenzen.map { it.feld }.toSet(), stand = java.time.LocalDate.now().toString(),
                standKopf = if (deutsch) "Stand" else "As of", bom = deutsch,
            ) { S.afField(it.name) }
        },
        mime = "text/csv",
    ) { text, ok -> csvMeldung = if (ok) S.afCsvDone(text.lineSequence().count { it.isNotBlank() } - 1) else S.exportFailed }

    // Templates (5.94): securities that pass the limits of the bulk fetch but still wait for profile or daily prices.
    // First the daily prices (20 securities per query), the profile only for securities that still fit afterwards. Three rounds run
    // by themselves, more on tap.
    // The balance as a score triggers the same fetches as the field balance (profile)
    val sortFeld = (w.sortierung as? Aktienfinder.Sortierung.NachFeld)?.feld
        ?: FinderVorlagen.Feld.WAAGE.takeIf { (w.sortierung as? Aktienfinder.Sortierung.Score)?.art == FinderScores.Art.WAAGE }
    val stufen = remember(w.filter.grenzen, sortFeld) { FinderVorlagen.levelsOf(w.filter.grenzen, sortFeld) }
    // Securities that just got no response wait one hour, otherwise they would be at the front again in every round. Counter and
    // fetch use the same condition; the minute tick and the end of a run recompute it.
    val takt by produceState(0L, stufen.isEmpty()) {
        if (stufen.isNotEmpty()) while (true) { value = System.currentTimeMillis(); kotlinx.coroutines.delay(60_000L) }
    }
    fun areCandlesPending(e: Aktienfinder.Ergebnis, jetzt: Long) =
        FinderVorlagen.Stufe.KERZEN in stufen && !e.daten.mitKerzen && !finderRecentlyUnanswered('k', e.symbol, jetzt)
    fun isProfileOpen(e: Aktienfinder.Ergebnis, jetzt: Long) =
        FinderVorlagen.Stufe.EINZEL in stufen && !e.daten.mitDetails &&
            (e.daten.mitKerzen || FinderVorlagen.Stufe.KERZEN !in stufen) && !finderRecentlyUnanswered('d', e.symbol, jetzt)
    val ungeprueft = remember(kandidaten, stufen, details == null, laedt == null, takt) {
        val jetzt = System.currentTimeMillis()
        if (stufen.isEmpty()) emptyList() else kandidaten.filter { areCandlesPending(it, jetzt) || isProfileOpen(it, jetzt) }
    }
    fun checkPreset() {
        val jetzt = System.currentTimeMillis()
        val kerzen = kandidaten.filter { areCandlesPending(it, jetzt) }.take(VORLAGE_KERZEN).map { it.symbol }
        val einzeln = kandidaten.filter { isProfileOpen(it, jetzt) }.take(VORLAGE_EINZELN).map { it.symbol }
        FinderLauf.startTemplateRun(state, einzeln, kerzen)
    }
    var runden by remember(w.filter.vorlage, w.universum, sortFeld) { mutableIntStateOf(0) }
    // laedt as a key: if a run ends without new unchecked hits, the next round starts anyway.
    // [0.72] Rounds also without a template if sorting is by a field of the later stages (balance, RSI)
    LaunchedEffect(ungeprueft.size, details == null, laedt == null, aktuell, w.filter.vorlage, sortFeld) {
        if (aktuell && (w.filter.vorlage != null || sortFeld != null) && details == null && laedt == null && ungeprueft.isNotEmpty() && runden < 3) { runden++; checkPreset() }
    }

    // Sorting by Levermann or distance to fair value: both compute like the security page and need one fetch per security (profile,
    // financial statements, prices). As with balance and indicators, up to three rounds run for the best securities, the rest is at the end.
    val scoreArt = (w.sortierung as? Aktienfinder.Sortierung.Score)?.art
    val bewertungNoetig = scoreArt != null && FinderScores.needsValuation(scoreArt)
    val bewertungOffen = remember(kandidaten, bewertungNoetig, takt) {
        val jetzt = System.currentTimeMillis()
        if (!bewertungNoetig) emptyList() else kandidaten.filter { it.daten.scores.bewertung == null && !app.tryfolio.FinderBewertungSpeicher.recentlyUnanswered(it.symbol, jetzt) }.take(VORLAGE_EINZELN).map { it.symbol }
    }
    var bewertungRunden by remember(w.universum, scoreArt) { mutableIntStateOf(0) }
    LaunchedEffect(bewertungOffen, details == null, laedt == null, aktuell, scoreArt) {
        if (aktuell && bewertungNoetig && details == null && laedt == null && bewertungOffen.isNotEmpty() && bewertungRunden < 3) { bewertungRunden++; FinderLauf.startValuationRun(state, bewertungOffen) }
    }

    // Fetch missing annual financial statements of the market in the background job
    fun loadBalanceSheets() = FinderLauf.startFinancialsRun(state, w.universum, gewichte)

    // On opening with stored data: catch up on what is missing; the job itself checks whether it may run
    LaunchedEffect(Unit) { if (daten.isNotEmpty()) loadBalanceSheets() }

    // Reload the market in the background job, which keeps running after leaving the screen
    // Base set ETF: get the holdings list and then start the finder with the scorable stocks
    fun startEtfScan(neu: Boolean = false, weitere: Boolean = false) {
        val e = w.etf ?: return
        FinderEtfLauf.startUp(state, e.symbol, e.name, gewichte, neu, weitere)
    }
    fun loadFrom() {
        val katalog = Catalog.loaded() ?: return
        if (w.etf != null) { if (laedt == null) startEtfScan(); return }
        if (laedt != null) return
        offen = null
        FinderLauf.startUp(state, w.universum, finderStocksIn(w.universum, katalog), gewichte)
    }
    // Network back after a run without a response: the market reloads by itself (3307), like prices and chart of the security page
    val netzNeuFinder by state.market.netzZaehler.collectAsState()
    LaunchedEffect(netzNeuFinder) { if (netzNeuFinder > 0 && ohneAntwort && laedt == null) loadFrom() }

    // Load immediately on opening: if this market has no stored data and nothing is running, the fetch starts without a button
    // (not after a run without a response)
    LaunchedEffect(Unit) {
        var n = 0
        while (Catalog.loaded() == null && n++ < 20) kotlinx.coroutines.delay(500)
        FinderLauf.takeOver(w.universum)
        val z = FinderLauf.zustand.value
        val meine = z.universum == w.universum
        val vorhanden = meine && z.daten.isNotEmpty()
        val ohne = meine && z.ohneAntwort
        // [0.83] With an existing connection after an earlier run without a response, retry automatically on re-entering
        val kannLaden = !state.market.isOffline() && !app.tryfolio.engine.Quellenwahl.isMainSourceOff()
        if (z.laedt == null && ((!vorhanden && !ohne) || (ohne && kannLaden))) loadFrom()
    }

    // Individual fetches for the visible best securities
    fun loadDetails(symbole: List<String>) {
        if (symbole.isEmpty() || details != null) return
        FinderLauf.startDetailsRun(state, symbole)
    }

    // Switch market; if the old one was loaded, the new one loads right away too
    fun switchTo(u: String) {
        if (u == w.universum) return
        val geladen = daten.isNotEmpty()
        offen = null
        FinderSeiten.zeigen[w.universum] = zeigen
        // The displayed order (while balance sheet data arrives, the result is often just in progress)
        if (auswahl.isNotEmpty()) FinderSeiten.ordnungen[w.universum] = auswahl.map { it.symbol }
        // Back into an already seen market: its order stays
        halten = FinderSeiten.ordnungen[u] != null
        FinderSeiten.wiederher = if (halten) u else null
        w.universum = u
        zeigen = FinderSeiten.zeigen[u] ?: 20
        // If the background job loaded this market last, take over its data
        FinderLauf.takeOver(u)
        // [Swiping] Otherwise insert the remembered state of this market: no loading bar, no new fetch as long as it is fresh
        val gemerkt = FinderSeiten.staende[u]
        if (FinderLauf.zustand.value.universum != u && gemerkt != null) {
            FinderLauf.zustand.update { it.copy(universum = u, daten = gemerkt.daten, stand = gemerkt.stand, laedt = null, details = null, bilanzAktiv = false, ohneAntwort = false) }
            if (FinderSeiten.freshOne(gemerkt, System.currentTimeMillis())) loadBalanceSheets() else loadFrom()
            return
        }
        // daten results from FinderLauf; if the new market has none, it loads right away if the old one was loaded
        if (geladen && FinderLauf.zustand.value.universum != u) loadFrom() else loadBalanceSheets()
    }

    // [Swiping] Remember this market's state once it is there (not during loading); keyed only on data and state
    LaunchedEffect(meins, daten, stand, laedt == null) {
        if (meins && laedt == null && daten.isNotEmpty()) FinderSeiten.staende[w.universum] = FinderSeiten.Stand(daten, stand)
    }

    // Markets as tabs: swiping over the list pages to the neighbouring market, the pill moves along.
    // The switch happens only once the page has settled, so that nothing loads needlessly when swiping through.
    val pager = rememberPagerState(initialPage = UNIVERSEN.indexOf(w.etf?.vorher ?: w.universum).coerceAtLeast(0)) { UNIVERSEN.size }
    // [0.81] The effect runs across all recompositions; without rememberUpdatedState it computed with the data of the first composition
    // (empty): "war der alte geladen" was always false, the new market did not start and stayed without data.
    val wechselnNeu by rememberUpdatedState<(String) -> Unit> { u -> switchTo(u) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { if (w.etf == null) wechselnNeu(UNIVERSEN[it]) } }
    // Base set ETF: choose, back to the catalogue via the X in the chip
    fun chooseEtf(symbol: String, name: String) {
        offen = null
        FinderSeiten.zeigen[w.universum] = zeigen
        zeigen = 20
        halten = false
        openFinderEtf(symbol, name)
        FinderLauf.takeOver(w.universum)
        val z = FinderLauf.zustand.value
        if (z.universum != w.universum || z.daten.isEmpty()) startEtfScan()
    }
    fun removeEtf() {
        val e = w.etf ?: return
        FinderEtfLauf.cancelIt()
        val ziel = FinderEtf.resetState(e)
        w.etf = null
        offen = null
        switchTo(ziel)
        scope.launch { pager.scrollToPage(UNIVERSEN.indexOf(ziel).coerceAtLeast(0)) }
    }
    FinderBaseSet(
        state, if (w.produkte) null else w.etf, onWahl = { s, n -> w.produkte = false; chooseEtf(s, n) }, onEntfernen = { removeEtf() },
        produkte = w.produkte, onProdukte = { w.produkte = it },
    )
    if (w.produkte) { EtfProductSearch(state, onOpen); return }
    if (etf == null) Text(S.rbMarkt, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 6.dp))
    val wm = rememberTabWidgetMenu(state) { i -> UNIVERSEN.getOrNull(i)?.let { app.tryfolio.data.WidgetVorgabe.stockFinderCard(it) } }
    if (etf == null) TrackingTabs(UNIVERSEN.size, pager, titel = { universeName(UNIVERSEN[it]) }, langDruecken = wm.langDruecken, menue = { i -> wm.openTabMenu(i) }) { i -> scope.launch { pager.animateScrollToPage(i) } }

    // Neighbouring markets show on swiping only what comes after the switch: loading bar or the start
    val vorher = daten.isNotEmpty()
    // [Swiping] Height of the settled page: neighbouring pages keep it free so that nothing jumps when swiping
    var seitenHoehe by remember { mutableIntStateOf(0) }
    val seitenHoeheDp = with(androidx.compose.ui.platform.LocalDensity.current) { seitenHoehe.toDp() }
    // One page of the market; in the ETF base set there is only this one (page -1) and no swiping
    val seitenInhalt: @Composable (Int) -> Unit = { seite ->
    val seitenCode = if (seite < 0) w.universum else UNIVERSEN[seite]
    Column(Modifier.fillMaxWidth().then(if (seitenCode == w.universum) Modifier.onSizeChanged { seitenHoehe = it.height } else Modifier.heightIn(min = seitenHoeheDp))) {
    if (seitenCode != w.universum) {
        // An already seen market shows no loading bar when swiping: it is there right after the switch
        if (FinderSeiten.staende.containsKey(seitenCode)) return@Column
        if (vorher) {
            LinearProgressIndicator(progress = { 0f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp))
            Text(S.afLaedt, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        } else {
            Spacer(Modifier.height(8.dp))
            ActionLineWide(S.afStart) { scope.launch { pager.animateScrollToPage(seite) } }
        }
        return@Column
    }

    // Base set ETF: header with the number of scorable stocks, while the holdings list is missing the loading state
    if (etf != null) {
        etfFertig?.let { FinderEtfHeader(it) { startEtfScan(neu = true, weitere = true) } }
        if (etfLaedt || etfKeiner) FinderEtfLoadState(etfLage?.takeIf { it.symbol == etf.symbol }) { startEtfScan(true) }
    }
    val f = laedt
    if (f != null) {
        // Skeleton of the list with the loading bar in place of the state line: after loading no gap remains below the markets
        if (!w.radar && w.weg == 0 && etf == null) FinderSkeleton(f)
        else {
            LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp))
            Text(S.afLaedt, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
    } else if (ohneAntwort) {
        // With Yahoo switched off, the cause is stated with the jump to the data sources (the bulk fetch asks only Yahoo)
        DisabledSourcesNote(listOf(app.tryfolio.engine.Quellenrang.Q.YAHOO), oeffnen)
        // If the main source is switched off, it does not say that the connection is missing (3307)
        val grundAf = app.tryfolio.engine.Runde12.groundFor(state.market.isOffline(), app.tryfolio.engine.Quellenwahl.isMainSourceOff())
        EmptyHint(
            if (grundAf == app.tryfolio.engine.Runde12.Grund.QUELLE_AUS) app.tryfolio.i18n.Runde15Texte.t("af.aus", app.tryfolio.i18n.Runde12Texte.sourceNameOf(app.tryfolio.engine.Quellenrang.Q.YAHOO))
            else if (daten.isEmpty()) app.tryfolio.i18n.Runde4Texte.t("af.ohneLeer") else S.afOhneAntwort,
            S.erneutVersuchen to { loadFrom() },
        )
    } else if (daten.isEmpty() && !etfLaedt && !etfKeiner) {
        Spacer(Modifier.height(8.dp))
        ActionLineWide(S.afStart) { loadFrom() }
    }

    if (daten.isNotEmpty() && f == null) {
        // Switch view (5.93): list with filters, radar, sectors, suggested portfolio, price patterns or quadrant
        val ansichtRoll = rememberScrollState()
        Row(
            Modifier.fillMaxWidth().edgeFade(ansichtRoll).horizontalMouseScroll(ansichtRoll).padding(horizontal = 20.dp).padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WidgetLongPress(state, (if (w.etf == null) app.tryfolio.data.WidgetVorgabe.stockFinderCard(w.universum) else null)) { Chip(S.afAnsichtListe, active = !w.radar && w.weg == 0) { w.radar = false; w.weg = 0 } }
            WidgetLongPress(state, (if (w.etf == null) app.tryfolio.data.WidgetVorgabe.stockFinderCard(w.universum) else null)) { Chip(S.afAnsichtRadar, active = w.radar) { w.radar = true; w.weg = 0 } }
            Chip(S.afAnsichtBranchen, active = !w.radar && w.weg == 1) { w.radar = false; w.weg = 1 }
            Chip(S.afAnsichtDepot, active = !w.radar && w.weg == 2) { w.radar = false; w.weg = 2 }
            // [0.78] Scan for price patterns on daily closing prices
            Chip(S.km("ansicht"), active = !w.radar && w.weg == 3) { w.radar = false; w.weg = 3 }
            // [0.84] Quadrant scatter plot with freely selectable metric axes
            Chip(quadrantViewTitle(), active = !w.radar && w.weg == 4) { w.radar = false; w.weg = 4 }
            // [0.84] Review of the top 20 per month since 2012 (own page, tab 6)
            Chip(finderTop20Title(), active = !w.radar && w.weg == 6) { w.radar = false; w.weg = 6 }
        }
        if (w.radar) FinderRadarView(
            state, ergebnisse, if (w.universum == "ALLE") null else ergebnisse.map { it.symbol }.toSet(), radarStand, { radarStand = it }, onOpen,
        )
        else if (w.weg == 4) FinderQuadrantView(state, auswahl.ifEmpty { ergebnisse }, onOpen)
        else if (w.weg == 6) FinderTop20Ansicht(state, onOpen)
        else if (w.weg == 3) FinderPricePatternView(state, w.universum, daten, onOpen)
        else if (w.weg == 1 || w.weg == 2) {
            BalanceSheetProgress(daten, bilanzNeu, bilanzAktiv, vorlaeufig = w.weg == 2) { loadBalanceSheets() }
            if (w.weg == 1) FinderIndustryView(state, ergebnisse, onOpen) else FinderSuggestionView(state, ergebnisse, onOpen, stand)
        }
        else {
        // Search a single stock, also outside the market; the score is measured against this market's list
        FinderSingleSearch(state, daten, gewichte, universeName(w.universum), onOpen)
        // [0.88] Own filters: save, retrieve, alert (not in the ETF base set)
        if (etf == null) FinderOwnFilters(state, w.universum, app.tryfolio.FinderFilterUmsetzung.daten(w.filter, w.sortierung, gewichte), daten) { g ->
            val fd = g.filter ?: return@FinderOwnFilters
            offen = null
            if (g.universum != w.universum && g.universum in UNIVERSEN) {
                switchTo(g.universum)
                scope.launch { pager.scrollToPage(UNIVERSEN.indexOf(g.universum)) }
            }
            applyFinderFilter(fd)
            w.radar = false
            w.weg = 0
            zeigen = 20
        }
        val filterRoll = rememberScrollState()
        Row(
            Modifier.fillMaxWidth().edgeFade(filterRoll).horizontalMouseScroll(filterRoll).padding(horizontal = 20.dp).padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val vorlagen = listOf(null) + FinderVorlagen.VORLAGEN
            MenuPill(
                w.filter.vorlage?.let { S.afTemplate(it) } ?: S.afVorlageKeine, w.filter.vorlage != null,
                vorlagen.map { v -> v?.let { S.afTemplate(it.id) } ?: S.afVorlageKeine }, vorlagen.indexOfFirst { it?.id == w.filter.vorlage },
            ) { i ->
                val v = vorlagen[i]
                w.filter = if (v == null) Aktienfinder.Filter() else Aktienfinder.Filter(grenzen = v.grenzen, vorlage = v.id, land = if (v.nurUs) "US" else null)
                w.sortierung = v?.rang?.takeIf { it.isNotEmpty() }?.let { Aktienfinder.Sortierung.Rang(it) }
                    ?: v?.sortierung?.let { Aktienfinder.Sortierung.NachFeld(it, v.aufsteigend) } ?: Aktienfinder.Sortierung.Gesamt
                zeigen = 20
            }
            // [0.72] Balance and indicators as separate sortings; they trigger profile and daily price fetches
            val feldSort = listOf(FinderVorlagen.Feld.RSI)
            val sortierungen = listOf<Aktienfinder.Sortierung>(Aktienfinder.Sortierung.Gesamt) + (if (etf != null) listOf(Aktienfinder.Sortierung.EtfAnteil) else emptyList()) +
                Bereich.entries.map { Aktienfinder.Sortierung.Teil(it) } +
                listOf(Aktienfinder.Sortierung.Dividende, Aktienfinder.Sortierung.Boersenwert) +
                feldSort.map { Aktienfinder.Sortierung.NachFeld(it) } +
                // Further scores (balance sheet, Levermann, fair value) and existing metrics
                FinderScores.Art.entries.map { Aktienfinder.Sortierung.Score(it) } +
                FINDER_KENNZAHL_SORT.map { Aktienfinder.Sortierung.NachFeld(it, it == Feld.VERSCHULDUNG) } +
                listOfNotNull((w.sortierung as? Aktienfinder.Sortierung.NachFeld)?.takeIf { it.feld !in feldSort && it.feld !in FINDER_KENNZAHL_SORT }, w.sortierung as? Aktienfinder.Sortierung.Rang)
            MenuPill(S.afSorting(finderSortName(w.sortierung)), true, sortierungen.map { finderSortName(it) }, sortierungen.indexOf(w.sortierung)) {
                w.sortierung = sortierungen[it]
            }
            val einordnungen = listOf(null) + Aktienfinder.Einordnung.entries.filter { it != Aktienfinder.Einordnung.UNKLAR }
            MenuPill(
                w.filter.einordnung?.let { S.afClassification(it.name) } ?: S.afJedeBewertung, w.filter.einordnung != null,
                einordnungen.map { e -> e?.let { S.afClassification(it.name) } ?: S.afJedeBewertung }, einordnungen.indexOf(w.filter.einordnung),
            ) { w.filter = w.filter.copy(einordnung = einordnungen[it]) }
            FilterPill(S.afNurSolide, active = w.filter.solideBilanz) { w.filter = w.filter.copy(solideBilanz = !w.filter.solideBilanz) }
            FilterPill(app.tryfolio.i18n.FinderScoreTexte.t("filter"), active = w.filter.ohneWarnung) { w.filter = w.filter.copy(ohneWarnung = !w.filter.ohneWarnung) }
            // Show the pill without a state too if the filter is on, otherwise it could no longer be switched off
            if (radarStand != null || w.nurGespraech) FilterPill(S.afImGespraech, active = w.nurGespraech) { w.nurGespraech = !w.nurGespraech }
            val branchen = listOf(null) + daten.map { it.branche }.filter { it.isNotBlank() }.distinct().sortedBy { S.industryName(it) }
            MenuPill(
                w.filter.branche?.let { S.industryName(it) } ?: S.afAlleBranchen, w.filter.branche != null,
                branchen.map { b -> b?.let { S.industryName(it) } ?: S.afAlleBranchen }, branchen.indexOf(w.filter.branche),
            ) { w.filter = w.filter.copy(branche = branchen[it]) }
            val regionen = listOf(null) + daten.map { Region.ofCountry(it.land) }.distinct().sortedBy { S.regionName(it) }
            if (regionen.size > 2) MenuPill(
                w.filter.region?.let { S.regionName(it) } ?: S.afAlleRegionen, w.filter.region != null,
                regionen.map { r -> r?.let { S.regionName(it) } ?: S.afAlleRegionen }, regionen.indexOf(w.filter.region),
            ) { w.filter = w.filter.copy(region = regionen[it], land = null) }
            val laender = listOf(null) + daten.filter { w.filter.region == null || Region.ofCountry(it.land) == w.filter.region }
                .map { it.land }.filter { it.isNotBlank() }.distinct().sortedBy { S.countryLabel(it) }
            if (laender.size > 2) MenuPill(
                w.filter.land?.let { S.countryLabel(it) } ?: S.afAlleLaender, w.filter.land != null,
                laender.map { l -> l?.let { S.countryLabel(it) } ?: S.afAlleLaender }, laender.indexOf(w.filter.land),
            ) { w.filter = w.filter.copy(land = laender[it]) }
            val groessen = listOf(null) + Aktienfinder.Groesse.entries
            MenuPill(
                w.filter.groesse?.let { S.afSize(it.name) } ?: S.afAlleGroessen, w.filter.groesse != null,
                groessen.map { g -> g?.let { S.afSize(it.name) } ?: S.afAlleGroessen }, groessen.indexOf(w.filter.groesse),
            ) { w.filter = w.filter.copy(groesse = groessen[it]) }
            val dividenden = listOf(null, 1.0, 2.0, 3.0, 4.0, 5.0)
            MenuPill(
                w.filter.dividende?.let { S.afDividendFrom(Fmt.pct(it, 0)) } ?: S.afJedeDividende, w.filter.dividende != null,
                dividenden.map { d -> d?.let { S.afDividendFrom(Fmt.pct(it, 0)) } ?: S.afJedeDividende }, dividenden.indexOf(w.filter.dividende),
            ) { w.filter = w.filter.copy(dividende = dividenden[it]) }
            val mindest = listOf(0, 50, 60, 70, 80)
            MenuPill(
                S.afMinimum(w.filter.mindest.roundToInt()), w.filter.mindest > 0, mindest.map { S.afMinimum(it) }, mindest.indexOf(w.filter.mindest.roundToInt()),
            ) { w.filter = w.filter.copy(mindest = mindest[it].toDouble()) }
        }
        FinderVorlagen.templateOf(w.filter.vorlage)?.let { v ->
            // Alert on new hits of this template in the chosen market (5.94)
            var alarmAn by remember(v.id, w.universum) { mutableStateOf(false) }
            LaunchedEffect(v.id, w.universum) { alarmAn = state.readFinderAlerts().any { it.universum == w.universum && it.vorlage == v.id } }
            PresetBox(v, w.filter.grenzen, ungeprueft.size, details == null && laedt == null, onGrenze = { g ->
                val an = g in w.filter.grenzen
                w.filter = w.filter.copy(grenzen = if (an) w.filter.grenzen - g else v.grenzen.filter { it == g || it in w.filter.grenzen })
            }, onWeiter = { checkPreset() }, alarmMoeglich = etf == null, alarm = alarmAn, onAlarm = {
                val nummern = w.filter.grenzen.map { v.grenzen.indexOf(it) }.filter { it >= 0 }
                scope.launch {
                    alarmAn = state.toggleFinderAlert(w.universum, v.id, nummern)
                    // Remember today's state right away, so that only later new hits are reported
                    if (alarmAn) state.checkFinderAlerts(w.universum, daten, mitAbruf = false)
                }
            })
        }
        DotSeparatedText(
            S.afResults(auswahl.size, ergebnisse.size) + "  " + Verstaendnis081Texte.t("af.von100") + (if (stand > 0) "  " + S.afAsOf(Fmt.relative(stand)) else ""),
            style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 4.dp),
        )
        // [UI-17] If the sort value is missing for hits, the order is by score; a line says so
        val sortWartet = remember(auswahl, zeigen, w.sortierung) { isSortValueMissing(auswahl.take(zeigen), w.sortierung) }
        if (sortWartet) Text(
            app.tryfolio.i18n.Ui2911Texte.t("af.sortWartet"), style = MaterialTheme.typography.labelSmall, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp),
        )
        // Discreet state of the balance sheet data while some are missing or the order is held
        val (bilanzDa, bilanzAlle) = remember(daten, bilanzNeu) { FinderBilanzSpeicher.stateOf(daten) }
        if (bilanzAlle > 0 && (bilanzAktiv || halten || bilanzDa < bilanzAlle)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    S.afBalanceProgress(bilanzDa, bilanzAlle) + (if (halten) "  " + app.tryfolio.i18n.Rest081Texte.t("af.haelt") else ""),
                    style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.weight(1f), minLines = 2,
                )
                if (!bilanzAktiv && bilanzDa < bilanzAlle) Text(
                    S.afBilanzWeiter, style = MaterialTheme.typography.labelSmall, color = LocalSignal.current.link,
                    modifier = Modifier.textClick(12.dp, 0.dp) { loadBalanceSheets() }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                )
                if (halten) Text(
                    S.afNeuOrdnen, style = MaterialTheme.typography.labelSmall, color = LocalSignal.current.link,
                    modifier = Modifier.textClick(12.dp, 0.dp) { neuOrdnen++; if (!bilanzAktiv) halten = false }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                )
            }
            // The space of the line is always reserved, it is only faded in and out (the list below does not slide)
            LinearProgressIndicator(
                progress = { if (bilanzAlle > 0) bilanzDa.toFloat() / bilanzAlle else 0f },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 2.dp, bottom = 4.dp).height(2.dp).alpha(if (bilanzAktiv) 1f else 0f),
            )
        }

        if (auswahl.isEmpty() && ergebnisse.isNotEmpty()) {
            EmptyHint(S.afKeine)
            // The limit whose removal would let the most securities pass, with the number of hits
            val lockern = remember(ergebnisse, w.filter, w.sortierung) {
                if (w.filter.grenzen.isEmpty()) null else w.filter.grenzen.map { g ->
                    g to Aktienfinder.filterAndSortChecked(ergebnisse, w.filter.copy(grenzen = w.filter.grenzen - g), w.sortierung, regionVon = { Region.ofCountry(it) }).treffer.size
                }.maxByOrNull { it.second }?.takeIf { it.second > 0 }
            }
            lockern?.let { (g, n) ->
                Text(
                    app.tryfolio.i18n.Runde8cTexte.t("af.lockern", limitText(g), n.toString()), style = MaterialTheme.typography.bodySmall, color = grau,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
        }
        // The country only if the market has several
        val mitLand = remember(daten) { daten.map { it.land }.distinct().size > 1 }
        // If the sort value is still missing, placeholder rows are shown instead of the unsorted list (at most until the load deadline). If the list
        // reorders later, the rows glide to their new place.
        var sortFrist by remember(w.universum, w.sortierung) { mutableStateOf(true) }
        LaunchedEffect(w.universum, w.sortierung) { kotlinx.coroutines.delay(6_000L); sortFrist = false }
        // While the results are still being computed, placeholder rows are shown too
        val rechnet = ergebnisse.isEmpty() && daten.isNotEmpty()
        if (rechnet) repeat(5) { PlaceholderRow(trenner = it > 0, mitUnterzeile = true) }
        else if (sortWartet && sortFrist && auswahl.isNotEmpty()) repeat(5) { PlaceholderRow(trenner = it > 0, mitUnterzeile = true) }
        else auswahl.take(zeigen).forEachIndexed { zi, e ->
            androidx.compose.runtime.key(e.symbol) { Box(Modifier.placementAnimation()) {
                WithDivider(zi > 0) { FinderResultRow(e, gewichte, offen == e.symbol, mitLand, e.symbol in gespraech, bilanzAktiv, w.sortierung, onToggle = { offen = if (offen == e.symbol) null else e.symbol }, onOpen = onOpen) }
            } }
        }
        if (auswahl.size > zeigen) ActionLineWide(S.afShowMore(minOf(20, auswahl.size - zeigen))) { zeigen += 20 }
        // Show less is there too while there would still be more to show
        if (zeigen > 20) ActionLineWide(S.afWeniger) { zeigen = 20 }
        // Base set ETF: titles without a score are at the end with their share
        etfFertig?.abbildung?.let { FinderEtfMissing(it) }
        if (auswahl.isNotEmpty()) {
            ActionLineWide(S.afCsv) { csvMeldung = null; csvSpeichern(S.afCsvFile((w.filter.vorlage?.lowercase() ?: "aktienfinder") + "-" + java.time.LocalDate.now())) }
            csvMeldung?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)) }
            // Put the top hits (up to 20) into a watchlist of their own; with fewer than 20, state the actual number
            val topN = minOf(20, auswahl.size)
            if (topN > 0) ActionLineWide(finderWatchlistText(app.tryfolio.i18n.Runde24Texte.t("tw.knopf"), topN)) {
                val heute = java.time.LocalDate.now()
                val name = finderWatchlistText(
                    app.tryfolio.i18n.Runde24Texte.t("tw.name", String.format("%02d.%02d.", heute.dayOfMonth, heute.monthValue)),
                    topN,
                )
                state.watchlistFromSymbols(name, auswahl.take(topN).map { it.symbol })
            }
        }

        // Individual fetches for the visible best securities that do not have any yet
        val d = details
        if (d != null) {
            LinearProgressIndicator(progress = { d }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp))
            Text(S.afDetailsLaedt, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        } else {
            val ohne = auswahl.take(FINDER_DETAILS).filter { !it.daten.mitDetails }.map { it.symbol }
            if (ohne.isNotEmpty()) {
                ActionLineWide(S.afDetailsMore(minOf(FINDER_DETAILS, auswahl.size))) { loadDetails(ohne) }
                // The scores of these securities are provisional until then
                Text(app.tryfolio.i18n.Runde8cTexte.t("af.genauer"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp))
            }
        }

        val n = minOf(10, auswahl.size)
        if (n > 0) ActionLineWide(S.afReplicate(n)) { nachbilden = true }
        if (nachbilden) ReplicateSheet(
            state = state, titel = S.afTitel, mitAnzahl = false, notiz = S.afHinweis,
            gewichte = { _ -> auswahl.take(n).map { it.symbol to 1.0 / n } }, onDismiss = { nachbilden = false },
        )
        }
    }
    }
    }
    if (etf != null) seitenInhalt(-1) else HorizontalPager(state = pager, verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().mouseSwipe(pager), key = { UNIVERSEN[it] }) { seite -> seitenInhalt(seite) }

    // Tab Rueckblick Top 20: own page, below it are neither weights nor methodology or sources of the finder
    if (daten.isNotEmpty() && laedt == null && !w.radar && w.weg == 6) return

    // Weights, expandable
    Row(
        Modifier.fillMaxWidth().clickable { gewichteOffen = !gewichteOffen }.padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(S.afGewichte, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        // Collapsed, a bar shows the distribution of the weights instead of unnamed numbers
        val summeGewicht = Bereich.entries.sumOf { gewichte.getValue(it) }
        if (summeGewicht > 0) Row(Modifier.padding(end = 10.dp).width(72.dp).height(6.dp).clip(RoundedCornerShape(3.dp))) {
            Bereich.entries.forEachIndexed { i, b ->
                val g = gewichte.getValue(b)
                if (g > 0) Box(Modifier.weight(g.toFloat()).fillMaxHeight().background(AnteilsFarben.sequenceOf(i)))
            }
        }
        ExpandArrow(gewichteOffen)
    }
    if (gewichteOffen) {
        Text(S.afGewichteHinweis, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp))
        Bereich.entries.forEach { b ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(S.afArea(b.name), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(Fmt.num(gewichte.getValue(b), 0), style = MaterialTheme.typography.bodyMedium, color = grau)
                }
                Slider(value = (w.gewichte[b] ?: b.gewicht.toFloat()), onValueChange = { w.gewichte[b] = (it / 5f).roundToInt() * 5f }, valueRange = 0f..50f, steps = 9)
            }
        }
        if (w.gewichte.isNotEmpty()) ActionLineWide(S.afStandard) { w.gewichte.clear() }
    }

    // Methodology, earlier results and long holding collapsed (0.68)
    ExpandableExplanation(S.afErklaerung + "\n\n" + app.tryfolio.i18n.FinderScoreTexte.t("abzug.regel"), Modifier.padding(top = 8.dp), titel = S.afSoRechnet)
    // Backtest: key figures from the bundled summary
    // Second universe (Nasdaq-100), as soon as its summary is included
    val ndx100 = FINDER_RUECKBLICK_NDX100
    var universum by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    if (ndx100 != null) FinderUniverseChoice(universum) { universum = it }
    if (ndx100 != null && universum == UNIVERSUM_NDX100) FinderUniverseBlock(ndx100)
    else FINDER_RUECKBLICK?.let { datei ->
        // The app computes comparison values of the S&P 500 and the MSCI World from their price series; the file does not carry them
        val reihen by produceState<Pair<List<app.tryfolio.data.Candle>, List<app.tryfolio.data.Candle>>?>(null) {
            value = withContext(Dispatchers.Default) {
                val spx = runCatching { state.market.longIndexHistory(app.tryfolio.engine.FinderRueckblickMessung.SPX_SYMBOL) }.getOrNull().orEmpty()
                val msci = runCatching { state.market.longIndexHistory(app.tryfolio.engine.FinderRueckblickMessung.MSCI_SYMBOL) }.getOrNull().orEmpty()
                if (spx.size > 250 && msci.size > 250) spx to msci else null
            }
        }
        val r = remember(datei, reihen) { reihen?.let { (spx, msci) -> app.tryfolio.engine.FinderRueckblickMessung.withIndexSeries(datei, spx, msci) } ?: datei }
        val h = r.bestHorizon(12) ?: return@let
        // Measured with the weights of the file; if they deviate from today's, the row says so
        val alt = if (r.matchesWeights(FinderRueckblick.currentWeights())) null else S.afRueckblickAlt
        // Coverage of the members at the time: average, first and last year (only files with a member list)
        val abdeckung = r.averageCoverage()?.let { a ->
            fun p(x: Double) = Fmt.pct(x * 100.0, 0).replace(' ', ' ')
            val jahre = r.coveragePerYear().let { l -> listOfNotNull(l.firstOrNull(), l.lastOrNull()?.takeIf { l.size > 1 }) }
            S.afReviewCoverage(p(a), jahre.map { (j, x) -> j.toString() to p(x) }, Math.round(a * 100.0) >= 100)
        }
        // After the return paragraph crises, volatility and dispersion (0.80), then the limits. Without the block (older file)
        // both are in one text as before.
        val renditeText = S.afReviewText(r.von.take(4), r.bis.take(4), r.werte, Fmt.signedPct(h.top20 * 100.0, 1), Fmt.signedPct(h.msci * 100.0, 1), Fmt.signedPct(h.spx * 100.0, 1), Fmt.pct(h.treffer * 100.0, 0))
        val grenzenText = r.ics.filter { it.bereich == Bereich.BEWERTUNG.name }.let { bew ->
            val ab = bew.minOfOrNull { it.ab }
            S.afReviewLimits(ab?.take(4), ab != null && ab.take(7) <= r.von.take(7), h.ic, h.icSe, bew.firstOrNull { it.monate == 12 }?.let { it.ic to it.se }, abdeckung)
        }
        val risiko = r.risiko?.takeIf { !it.leer }
        // Version of the balance sheet figures: first reported, without later corrections (XbrlFassung)
        val grenzenFassung = grenzenText + "\n\n" + app.tryfolio.i18n.Quelle086Texte.t(app.tryfolio.engine.XbrlFassung.ruleTextKey(FinderRueckblick.FASSUNG))
        if (risiko == null) ExpandableExplanation(renditeText + "\n\n" + grenzenFassung, titel = S.afRueckblickTitel, zusatz = alt)
        else ExpandableExplanation(
            renditeText, titel = S.afRueckblickTitel, zusatz = alt,
            zwischen = { FinderRiskSection(risiko) }, nach = grenzenFassung,
        )
        FinderRandomSection(r)
        // Buy and hold (5.93): first reference date until today and the long horizons, only if the file has them
        if (r.halten.isNotEmpty() || r.haltenHeute != null) {
            val zeilen = listOfNotNull(
                r.haltenHeute?.let {
                    S.afHoldSince(
                        it.von.take(4), Fmt.num(it.jahre, 0), Fmt.signedPct(it.top20 * 100.0, 0),
                        it.msci?.let { x -> Fmt.signedPct(x * 100.0, 0) } ?: "–", it.spx?.let { x -> Fmt.signedPct(x * 100.0, 0) } ?: "–",
                    )
                },
            ) + r.halten.sortedBy { it.monate }.map {
                S.afHoldLine((it.monate / 12).toString(), Fmt.signedPct(it.top20 * 100.0, 0), Fmt.signedPct(it.msci * 100.0, 0), Fmt.signedPct(it.spx * 100.0, 0))
            } + listOf("", S.afHoldNote(Fmt.pct(r.fehlend * 100.0, 0))) +
                // While the price series of the indices are missing, their values are shown as a dash
                (if (r.haltenHeute?.spx == null && r.haltenHeute != null) listOf(finderIndexPendingText()) else emptyList())
            ExpandableExplanation(zeilen.joinToString("\n"), titel = S.afHaltenTitel, zusatz = alt)
        }
    }
    ToolNote(S.afHinweis)
    DisclosureRow(0L)
    SourcesAppendix(
        listOf(QuelleLink("BaFin", "https://www.bafin.de"), QuelleLink("ApeWisdom", "https://apewisdom.io")) +
            // Sources of the country section and the radar that the text names
            listOf(
                QuelleLink("World Bank, Worldwide Governance Indicators", "https://www.worldbank.org/en/publication/worldwide-governance-indicators"),
                QuelleLink("OpenSanctions", "https://www.opensanctions.org"),
                QuelleLink("Uppsala Conflict Data Program (UCDP)", "https://ucdp.uu.se"),
                QuelleLink("U.S. Department of State, Travel Advisories", "https://travel.state.gov"),
                QuelleLink("Wikimedia, Seitenaufrufe", "https://www.wikimedia.org"),
                QuelleLink("U.S. House, Clerk disclosures", "https://disclosures-clerk.house.gov"),
                QuelleLink("U.S. Senate, financial disclosures", "https://efdsearch.senate.gov"),
                QuelleLink("SEC EDGAR", "https://www.sec.gov/edgar"),
            ) +
            // Members of the S&P 500 in the review (MIT, name the author)
            listOfNotNull(
                FINDER_RUECKBLICK?.takeIf { it.abdeckung.isNotEmpty() }?.let { QuelleLink("Farrell J. Aultman, sp500 (MIT)", "https://github.com/fja05680/sp500") },
                ndx100?.let { QuelleLink("Jeff McCarrell, n100tickers (MIT)", NDX100_QUELLE) },
            ),
    )
}

// [0.77] State of the balance sheet data in the routes sectors and suggested portfolio while some are missing
@Composable
private fun BalanceSheetProgress(daten: List<Aktienfinder.Daten>, bilanzNeu: Int, bilanzAktiv: Boolean, vorlaeufig: Boolean = false, onWeiter: () -> Unit) {
    val (da, alle) = remember(daten, bilanzNeu) { FinderBilanzSpeicher.stateOf(daten) }
    if (alle <= 0 || (!bilanzAktiv && da >= alle)) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(S.afBalanceProgress(da, alle), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (!bilanzAktiv && da < alle) Text(
            S.afBilanzWeiter, style = MaterialTheme.typography.labelSmall, color = LocalSignal.current.link,
            modifier = Modifier.textClick(12.dp, 0.dp) { onWeiter() }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
        )
    }
    if (bilanzAktiv) LinearProgressIndicator(
        progress = { da.toFloat() / alle },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 2.dp, bottom = 4.dp).height(2.dp),
    )
    // The suggested portfolio computes with the balance sheet data already there: until all are loaded it is provisional
    if (vorlaeufig) Text(
        app.tryfolio.i18n.Runde3Texte.t("af.vorlaeufig"), style = MaterialTheme.typography.labelSmall, color = LocalSignal.current.warn,
        modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp),
    )
}

// Summary of the backtest (bundled, only metrics), read once.
private val FINDER_RUECKBLICK: app.tryfolio.engine.FinderRueckblickMessung.Datei? by lazy {
    runCatching {
        app.tryfolio.engine.FinderRueckblickMessung.readFrom(app.tryfolio.plattform.Plattform.asset("indikatoren/finder_rueckblick.json").decodeToString())
    }.getOrNull()?.takeIf { it.stichtage > 0 }
}

private fun finderSortName(s: Aktienfinder.Sortierung): String = when (s) {
    Aktienfinder.Sortierung.Gesamt -> S.afPunktzahl
    is Aktienfinder.Sortierung.Teil -> S.afArea(s.bereich.name)
    Aktienfinder.Sortierung.Dividende -> S.afDividende
    Aktienfinder.Sortierung.Boersenwert -> S.afBoersenwert
    Aktienfinder.Sortierung.EtfAnteil -> app.tryfolio.i18n.FinderEtfTexte.t("sort")
    // "Nach Seit Jahresanfang" reads wrong: for price fields it says that it is about the price
    is Aktienfinder.Sortierung.NachFeld -> S.afSortField(app.tryfolio.i18n.Runde8cTexte.t("sort." + s.feld.name).ifEmpty { app.tryfolio.i18n.Scores090Texte.t("sort." + s.feld.name) }.ifEmpty { S.afField(s.feld.name) }, s.aufsteigend)
    is Aktienfinder.Sortierung.Rang -> S.afRangsumme
    is Aktienfinder.Sortierung.Score -> app.tryfolio.i18n.FinderScoreTexte.t("sort." + s.art.name)
}

private fun isSortValueMissing(l: List<Aktienfinder.Ergebnis>, s: Aktienfinder.Sortierung): Boolean =
    (s is Aktienfinder.Sortierung.NachFeld || s is Aktienfinder.Sortierung.Teil || s is Aktienfinder.Sortierung.Score) && l.any { sortValueText(it, s) == null }

// Value of the active sorting for the additional line of a hit row; for the score it is already in the circle (UI-16)
private fun sortValueText(e: Aktienfinder.Ergebnis, s: Aktienfinder.Sortierung): String? {
    val d = e.daten
    fun labeledPair(name: String, wert: String) = name.replaceFirstChar { it.uppercase() } + " " + wert
    return when (s) {
        Aktienfinder.Sortierung.Gesamt, Aktienfinder.Sortierung.EtfAnteil, is Aktienfinder.Sortierung.Rang -> null
        is Aktienfinder.Sortierung.Teil -> e.bereiche[s.bereich]?.let { labeledPair(S.afArea(s.bereich.name), Fmt.num(it, 0)) }
        Aktienfinder.Sortierung.Dividende -> d.dividende?.let { labeledPair(S.afDividende, Fmt.pct(it, 1)) }
        Aktienfinder.Sortierung.Boersenwert -> d.boersenwert?.let { labeledPair(S.afBoersenwert, Fmt.compactEuro(it)) }
        is Aktienfinder.Sortierung.NachFeld -> FinderVorlagen.valueFor(d, s.feld)?.let { labeledPair(S.afField(s.feld.name), Fmt.num(it, 1)) }
        is Aktienfinder.Sortierung.Score -> finderScoreSortText(d, s.art)
    }
}

// Per round at most this many securities with daily prices (20 per query) and with profile (one query per security).
private const val VORLAGE_KERZEN = 400
private const val VORLAGE_EINZELN = 45

// Template (5.94): limits as pills (a tap switches one off or on again), alert and how many securities are still waiting for profile
// or daily prices; idea, gaps and notes collapsed (0.68).
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun PresetBox(
    v: FinderVorlagen.Vorlage, aktiv: List<FinderVorlagen.Grenze>, offen: Int, frei: Boolean,
    onGrenze: (FinderVorlagen.Grenze) -> Unit, onWeiter: () -> Unit, alarmMoeglich: Boolean = true, alarm: Boolean = false, onAlarm: () -> Unit = {},
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                v.grenzen.filter { !it.wahl }.forEach { g -> FilterPill(limitText(g), active = g in aktiv) { onGrenze(g) } }
            }
            // [0.78] Limits of which only a part must be met, as a group of their own with the required number
            val wahl = v.grenzen.filter { it.wahl }
            if (wahl.isNotEmpty()) {
                val an = wahl.count { it in aktiv }
                Text(
                    S.afAtLeast(minOf(v.mindestens.takeIf { it > 0 } ?: an, an), an), style = MaterialTheme.typography.labelSmall, color = grau,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    wahl.forEach { g -> FilterPill(limitText(g), active = g in aktiv) { onGrenze(g) } }
                }
            }
            if (alarmMoeglich) Row(Modifier.padding(top = 8.dp)) { FilterPill(S.afAlarm, active = alarm) { onAlarm() } }
            // Feedback on the switch: what is remembered and when it is reported
            if (alarm) Text(app.tryfolio.i18n.Runde8cTexte.t("af.alarmAn"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 4.dp))
            if (offen > 0) Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.afTemplateAsOf(offen), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.weight(1f))
                if (frei) Text(
                    S.afVorlageWeiter, style = MaterialTheme.typography.labelSmall, color = LocalSignal.current.link,
                    modifier = Modifier.textClick(12.dp, 0.dp) { onWeiter() }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                )
            }
        }
        // Idea, notes and alert hint together behind title and arrow (0.68)
        // [0.83] Templates after well-known investors have a profile, the sentence on the idea is then there
        val steckbrief = finderPresetProfile(v.id)
        val texte = listOfNotNull(
            if (steckbrief == null) S.afTemplateIdea(v.id) else null, if (v.nurUs) S.afVorlageNurUs else null,
            // [UI-20] By score, rank 1 can be highly valued even though it passes Graham's rules
            if (v.id == "GRAHAM") app.tryfolio.i18n.Ui2911Texte.t("af.grahamHinweis") else null,
            // The note on the origin and the dollar limits applies only to the templates up to number 23
            if (v.unvollstaendig) S.afTemplateMissing(v.id) else null, if (v.nummer <= 23) S.afVorlageHinweis else null, S.afAlarmHinweis,
        ).filter { it.isNotEmpty() }
        val kuerzel = v.grenzen.map { it.feld.name }.distinct().mapNotNull { app.tryfolio.i18n.Runde8cTexte.t("kz." + it).ifEmpty { null } }
        ExpandableExplanation(
            (texte + listOfNotNull(kuerzel.takeIf { it.isNotEmpty() }?.joinToString("\n") { "• $it" })).joinToString("\n\n"), titel = S.infoErklaerung,
            kopf = steckbrief?.let { id -> { AnalysisProfileSheet(id, Modifier.padding(bottom = 10.dp)) } },
        )
    }
}

// Profile (engine/Steckbriefe) for a template of the stock finder; null where the template follows no investor.
internal fun finderPresetProfile(vorlage: String): String? = when (vorlage) {
    "CANSLIM" -> "finder_canslim"
    "GRAHAM" -> "finder_graham"
    "ZAUBERFORMEL" -> "magicformula"
    "GALLEA" -> "finder_gallea"
    "NEFF" -> "finder_neff"
    "FISHER" -> "finder_fisher"
    "DREMAN" -> "finder_dreman"
    "OSHAUGHNESSY" -> "finder_oshaughnessy"
    else -> null
}

// Round amount for displaying a limit: from 100 to 5, from 10 to 1, from 1 to 0,50, below that to 0,05.
private fun roundedAmount(a: Double): Double = when {
    a >= 100 -> Math.round(a / 5) * 5.0
    a >= 10 -> Math.round(a).toDouble()
    a >= 1 -> Math.round(a * 2) / 2.0
    else -> Math.round(a * 20) / 20.0
}

// Number of a limit in the unit of its field, without a superfluous decimal place.
private fun limitNumberText(f: Feld, x: Double): String {
    fun compactSpacing(t: String) = t.replace(Regex("[.,]0(?=\\D|$)"), "")
    fun minusSign(t: String) = if (t.startsWith("-")) "\u2212" + t.drop(1) else t
    return when (f.einheit) {
        FinderVorlagen.Einheit.PROZENT -> minusSign(Fmt.pct(x, if (x % 1.0 == 0.0) 0 else 1))
        // Decimal places by the converted amount: 3 euros are 3,29 dollars and are not shown as "3 $"
        FinderVorlagen.Einheit.EURO -> if (x >= 1e4) compactSpacing(Fmt.compactEuro(x)) else {
            // [UI-19] Round amount in the display currency (3 euros become 3,29 dollars, displayed as 3,50 dollars)
            val a0 = Fmt.displayOf(x)
            val a = if (abs(Fmt.anzeigeJeEuro - 1.0) < 1e-9) a0 else roundedAmount(a0)
            Fmt.parseEuroAmount(if (a0 != 0.0 && a0 != a) x * a / a0 else x, app.tryfolio.engine.Runde8cLogik.amountDecimals(a))
        }
        FinderVorlagen.Einheit.STUECK -> compactSpacing(Fmt.compact(x))
        // One notation: whole numbers without ",0", otherwise one or two decimals; 0,01 as lower limit means 0
        else -> if (x == 0.01 || x == 0.001) "0" else if (x == 0.999) "1" else if (x % 1.0 == 0.0) Fmt.num(x, 0) else compactSpacing(Fmt.num(x, if (abs(x * 10 - Math.round(x * 10)) > 1e-9) 2 else 1))
    }
}

internal fun limitText(g: FinderVorlagen.Grenze): String {
    val f = g.feld
    val min = g.min
    val max = g.max
    val linie = f == Feld.LINIE20 || f == Feld.LINIE50 || f == Feld.LINIE200 || f == Feld.SMA50_200
    return when {
        // [0.78] The n highest or lowest values, the cheapest part of the market, at least this far below the yearly high
        g.spitze > 0 -> S.afFieldTop(S.afField(f.name), g.spitze, g.oben)
        g.anteil != null -> S.afFieldShare(S.afField(f.name), Fmt.pct(g.anteil * 100.0, 0), g.oben)
        f == Feld.HOCH52 && max != null && min == null -> S.afBelowHigh52(Fmt.pct(-max, 0))
        f == Feld.KREUZUNG -> S.afKreuzung
        (f == Feld.HOCH20 || f == Feld.HOCH50) && min == 0.0 && max == null -> S.afNewHigh(if (f == Feld.HOCH20) 20 else 50)
        f == Feld.HOCH52 && min != null && max == null -> S.afNearHigh52(Fmt.pct(-min, 0))
        f == Feld.ZAHLEN_TAGE && max != null -> S.afEarningsIn(max.toInt())
        linie && min == 0.0 && max == null -> S.afAboveLine(f.name)
        linie && max == 0.0 && min == null -> S.afBelowLine(f.name)
        min == 0.01 && max == null -> S.afFieldPositive(S.afField(f.name))
        max == -0.01 && min == null -> S.afFieldNegative(S.afField(f.name))
        min != null && max != null -> S.afFieldBetween(S.afField(f.name), limitNumberText(f, min), limitNumberText(f, max))
        min != null -> S.afFieldFrom(S.afField(f.name), limitNumberText(f, min))
        max != null -> S.afFieldTo(S.afField(f.name), limitNumberText(f, max))
        else -> S.afField(f.name)
    }
}

// Pill with menu: a tap opens the list, an entry selects. gewaehlt gets the check mark.
@Composable
internal fun MenuPill(
    label: String, aktiv: Boolean, eintraege: List<String>, gewaehlt: Int, waehlen: (Int) -> Unit,
) {
    var auf by remember { mutableStateOf(false) }
    Box {
        FilterPill(label, active = aktiv, chevron = true) { auf = true }
        DropdownMenu(expanded = auf, onDismissRequest = { auf = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            eintraege.forEachIndexed { i, t ->
                DropdownMenuItem(
                    text = { Text(t) },
                    trailingIcon = if (i == gewaehlt) { { CheckMark(size = 15.dp) } } else null,
                    onClick = { auf = false; waehlen(i) },
                )
            }
        }
    }
}

// One stock: score, name, classification and the most important reason; expanded the areas, all reasons and the way
// to the security page.
@Composable
private fun FinderResultRow(
    e: Aktienfinder.Ergebnis, gewichte: Map<Bereich, Double>, offen: Boolean, mitLand: Boolean, gespraech: Boolean, bilanzAktiv: Boolean,
    sortierung: Aktienfinder.Sortierung = Aktienfinder.Sortierung.Gesamt,
    onToggle: () -> Unit, onOpen: (String) -> Unit,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val d = e.daten
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
            Text(Fmt.num(e.gesamt, 0), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(d.name, style = MaterialTheme.typography.titleSmall)
            DotSeparatedRow(
                listOfNotNull(S.afClassification(e.einordnung.name), S.industryName(d.branche), S.countryLabel(d.land).takeIf { mitLand }, d.etfAnteil?.let { finderEtfShareText(it) }, S.afImGespraech.takeIf { gespraech }, sortValueText(e, sortierung)),
                color = grau,
            )
            FinderWarningRow(e)
            if (!offen) e.gruende.firstOrNull()?.let { Text(finderReasonText(it), style = MaterialTheme.typography.bodySmall, color = grau) }
        }
        Spacer(Modifier.width(8.dp))
        ExpandArrow(offen)
    }
    if (!offen) return
    // Width of the area names according to the longest (Wettbewerbsvorteil wrapped in the middle of the word)
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    val bereichStil = MaterialTheme.typography.bodySmall
    val bereichBreite = remember(bereichStil, dichte, I18n.lang) {
        with(dichte) { Bereich.entries.maxOf { messer.measure(S.afArea(it.name), bereichStil, maxLines = 1, softWrap = false).size.width }.toDp() } + 4.dp
    }
    // Column of the score measured by "100" (with large font "100" wrapped into two lines)
    val zahlBreite = remember(bereichStil, dichte) { with(dichte) { messer.measure("100", bereichStil, softWrap = false).size.width.toDp() } + 10.dp }
    Column(Modifier.fillMaxWidth().padding(start = 72.dp, end = 20.dp, bottom = 6.dp)) {
        Bereich.entries.forEachIndexed { i, b ->
            // Country and commodity tie are computed and shown even if they have no weight
            if ((gewichte[b] ?: 0.0) <= 0.0 && b != Bereich.LAND && b != Bereich.WELT) return@forEachIndexed
            val p = e.bereiche[b]
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.afArea(b.name), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false, modifier = Modifier.width(bereichBreite))
                Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainer)) {
                    if (p != null) Box(Modifier.fillMaxHeight().fillMaxWidth((p / 100.0).toFloat().coerceIn(0.02f, 1f)).clip(RoundedCornerShape(4.dp)).background(AnteilsFarben.sequenceOf(0)))
                }
                Text(p?.let { Fmt.num(it, 0) } ?: "–", style = MaterialTheme.typography.bodySmall, color = grau, softWrap = false, modifier = Modifier.width(zahlBreite).padding(start = 8.dp))
            }
        }
        // [0.72] Balance of metrics and indicators from the daily prices as soon as the stages are there
        val waage = FinderVorlagen.valueFor(d, FinderVorlagen.Feld.WAAGE)
        val rsi = FinderVorlagen.valueFor(d, FinderVorlagen.Feld.RSI)
        val kennlinie = listOfNotNull(
            // Price in the display currency (the bulk fetch delivers it in euros)
            d.werte[FinderVorlagen.Feld.KURS]?.let { Fmt.parseEuroAmount(it, 2) },
            waage?.let { S.afBalance(Math.round(it).toInt()) },
            rsi?.let { S.afRsi(Fmt.num(it, 0)) },
            d.werte[FinderVorlagen.Feld.LINIE50]?.let { S.afLineShort(50, Fmt.signedPct(it, 1)) },
            d.werte[FinderVorlagen.Feld.LINIE200]?.let { S.afLineShort(200, Fmt.signedPct(it, 1)) },
        )
        if (kennlinie.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            DotSeparatedRow(kennlinie, color = grau)
        }
        // Balance sheet as its own line: traffic light and sentence as on the security page, below it F-score and Altman zone
        val bilanzZeile = Aktienfinder.withFinancials(d.branche) && (d.bilanz != null || (bilanzAktiv && !FinderBilanzSpeicher.isAvailableNow(d.symbol)))
        if (bilanzZeile) {
            val a = d.bilanz
            Row(Modifier.padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.Top) {
                TrafficLightDot(trafficLightSymbol(a), trafficLightColor(a), Modifier.padding(end = 8.dp, top = 1.dp))
                Column {
                    Text(
                        if (a != null) S.bkBalanceSentence(a.ordinal, d.bilanzGruende.map { S.bkReason(it.name) }) else S.afBilanzFolgt,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    val zahlen = S.afBalanceFigures(d.fScore?.let { Fmt.num(it, 0) }, d.zone?.let { S.qsZone(it.name) })
                    if (a != null && zahlen.isNotBlank()) Text(zahlen, style = MaterialTheme.typography.labelSmall, color = grau)
                }
            }
        }
        // [0.77] Market power as its own block with level and reasons
        val mm = d.marktmacht?.takeIf { it.stufe != null }
        mm?.let { MarketPowerBlock(it) }
        // Reasons without balance sheet and market power if they already have their own line
        val gruende = (if (bilanzZeile) e.gruende.filter { it.kennzahl !in Aktienfinder.BILANZTEIL && it.kennzahl != Kennzahl.BILANZ } else e.gruende)
            .filter { mm == null || it.kennzahl.bereich != Bereich.MARKTMACHT }
        if (gruende.isNotEmpty()) Spacer(Modifier.height(6.dp))
        gruende.forEach { g ->
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                TrafficLightDot(
                    if (g.gut) AmpelZeichen.GUT else AmpelZeichen.ACHTUNG, if (g.gut) LocalSignal.current.up else LocalSignal.current.warn,
                    Modifier.padding(end = 8.dp),
                )
                Text(finderReasonText(g), style = MaterialTheme.typography.bodySmall)
            }
        }
        // Further scores: Altman value, Beneish, Levermann and distance to fair value, as far as loaded
        finderScoreValues(d, mitPiotroski = false).takeIf { it.isNotEmpty() }?.let { DotSeparatedRow(it, color = grau, modifier = Modifier.padding(top = 6.dp)) }
        Text(S.afDataCoverage(Fmt.pct(e.abdeckung * 100, 0)), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 6.dp))
        Text(
            S.afZurAktie, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
            modifier = Modifier.textClick(0.dp) { onOpen(d.symbol) }.padding(vertical = 10.dp),
        )
    }
}

// Sentence for a reason with the value in the fitting form.
internal fun finderReasonText(g: Aktienfinder.Grund): String {
    val k = g.kennzahl
    val wert = when (k) {
        Kennzahl.KGV, Kennzahl.KGV_ERWARTET, Kennzahl.KBV, Kennzahl.PEG, Kennzahl.KUV, Kennzahl.EV_EBITDA, Kennzahl.NOTE -> Fmt.num(g.wert, 1)
        Kennzahl.IM_KURS, Kennzahl.FCF_RENDITE, Kennzahl.RENDITE, Kennzahl.MARGE, Kennzahl.LEER -> Fmt.pct(g.wert, 1)
        Kennzahl.STELLUNG -> Fmt.pct(g.wert, if (g.wert < 10.0) 1 else 0)
        Kennzahl.PREIS_BRUTTO, Kennzahl.PREIS_BETRIEB, Kennzahl.BESTAENDIG -> Fmt.pct(g.wert, 0)
        // The expected growth is limited to -50 to +100 %: at the edge it says "ueber" or "unter"
        Kennzahl.WACHSTUM -> if (g.wert >= 100.0) app.tryfolio.i18n.Runde8cTexte.t("af.wachstum.ueber") else if (g.wert <= -50.0) app.tryfolio.i18n.Runde8cTexte.t("af.wachstum.unter") else Fmt.signedPct(g.wert, 0)
        Kennzahl.KURSZIEL, Kennzahl.JAHR -> Fmt.signedPct(g.wert, 0)
        Kennzahl.LINIE200 -> Fmt.pct(abs(g.wert), 0)
        Kennzahl.SCHULDEN -> Fmt.pct(g.wert * 100.0, 0)
        Kennzahl.ERWAEHNUNGEN, Kennzahl.PIOTROSKI, Kennzahl.LAND, Kennzahl.ROHSTOFFE -> Fmt.num(g.wert, 0)
        Kennzahl.BILANZ, Kennzahl.ALTMAN, Kennzahl.BEREINIGT, Kennzahl.INSIDER, Kennzahl.RSI, Kennzahl.LINIE50 -> ""
    }
    val vergleich = g.vergleich?.let { v ->
        when (k) {
            Kennzahl.IM_KURS -> Fmt.pct(v, 1)
            Kennzahl.ERWAEHNUNGEN, Kennzahl.STELLUNG, Kennzahl.BESTAENDIG -> Fmt.num(v, 0)
            Kennzahl.PREIS_BRUTTO, Kennzahl.PREIS_BETRIEB -> Fmt.pct(v, 0)
            Kennzahl.MARGE -> Fmt.pct(v, 1)
            else -> Fmt.num(v, 1)
        }
    }
    if (k == Kennzahl.FCF_RENDITE) return app.tryfolio.i18n.Bewertungsmodelle085Texte.afFcfReason(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, g.gut, wert)
    return S.afReason(k.name, g.gut, wert, vergleich)
}
