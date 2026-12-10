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
import app.tryfolio.plattform.mausWischen
import kotlinx.coroutines.launch
import app.tryfolio.data.AssetType
import app.tryfolio.data.Quote
import kotlin.math.abs

// Reihenfolge wie im Menue (seit 5.92 mit Hinzufuegedatum).
private enum class WatchSort { MANUAL, CHANGE, PRICE, NAME, MARKET_CAP, ADDED, SINCE_ADDED }

// Werte ohne Boersenwert einer Firma, die beim Sortieren nach Marktwert ans Ende kommen
private fun ohneFirmenwert(symbol: String): Boolean = Symbols.typeOf(symbol).let {
    it == AssetType.ETF || it == AssetType.INDEX || it == AssetType.COMMODITY || it == AssetType.CURRENCY || it == AssetType.BOND
}

// Watchlist als Blatt von unten, mit Sortierung und Zaehler. Die Kennzahl rechts wechselt per Tipp: Tagestrend,
// seit dem Hinzufuegen und, wenn ein Wert wieder aufgenommen wurde, seit dem ersten Hinzufuegen; je relativ
// oder absolut.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchlistSheet(
    state: AppState,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit = {},
    sofort: Boolean = false,
    // Scrolllage, solange das Blatt fuer eine aus ihm geoeffnete Seite zu ist (Wiederkehr).
    lage: WatchlistLage = remember { WatchlistLage() },
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = blattZustand(sofort),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        WatchlistInhalt(state, onOpen, onAdd, lage, merken = true)
    }
}

// Bild der Watchlist unter einer aus ihr geoeffneten Seite (siehe BlattBild), an derselben Stelle wie das Blatt.
@Composable
fun WatchlistBild(state: AppState, lage: WatchlistLage) =
    WatchlistInhalt(state, onOpen = {}, onAdd = {}, lage = lage, merken = false)

// Wo das Watchlist-Blatt stand: die Scrolllage. Das Blatt schliesst sich, waehrend eine aus ihm geoeffnete Seite
// offen ist; danach und im Bild darunter steht es wieder genau dort.
@Stable
class WatchlistLage {
    var watchIndex by mutableIntStateOf(0)
    var watchVersatz by mutableIntStateOf(0)
}

@Composable
private fun WatchlistInhalt(
    state: AppState,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit,
    lage: WatchlistLage,
    // Nur das echte Blatt schreibt seine Lage zurueck, das Bild darunter nicht.
    merken: Boolean,
) {
    val account by state.account.collectAsStateWithLifecycle()
    val frischeKurse by state.quotes.collectAsStateWithLifecycle()
    // Kurse des letzten Starts stehen bis zum frischen Kurs mit Zeitangabe da; die Orders sehen sie nie
    val altKurse by state.market.altKurse.collectAsStateWithLifecycle()
    val aktivRoh by state.watchAktiv.collectAsStateWithLifecycle()
    val anzahl = account.watchlisten.size
    val aktiv = WatchBlatt.aktiv(aktivRoh, anzahl)
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val metric = settings.watchMetric
    // Jede Liste bekommt ihre feste Kennung, an der ihre Ansicht und Sortierung haengen (vor dem ersten Speichern)
    if (merken) LaunchedEffect(anzahl) { state.watchKennungenSichern() }

    // Eine Seite je Liste. Pager und gemerkte Liste folgen einander: erst wenn eine Seite einrastet, wird die Liste
    // gemerkt, ein Wechsel per Reiter oder neue Liste blaettert den Pager animiert dorthin.
    val anfang = remember { aktiv }
    val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = anfang) { anzahl }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    if (merken) LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { state.setWatchAktiv(it) }
    }
    LaunchedEffect(aktiv) { if (pager.currentPage != aktiv) pager.animateScrollToPage(aktiv) }

    // Nur die Watchlist; Trends, Stimmung und Heatmap stehen auf der Seite „Maerkte“. Das Blatt faehrt immer auf
    // volle Hoehe, unabhaengig von der Zahl der Eintraege. Die Pille steht unter dem Pager, damit sie keinen Eintrag
    // verdeckt, und das Blatt zieht alles als Einheit.
    // Beim Ziehen nach unten wuchs die Hoehe der Spalte: Die Leiste "Hinzufuegen" wanderte vor dem Blatt nach unten (Video
    // vom 22.11., Titel steht, Leiste +45 bis +77 Pixel). Die Ruhehoehe wird gemerkt und danach fest gesetzt, so haengt die Leiste am Blatt.
    var ruhe by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val dichteRuhe = androidx.compose.ui.platform.LocalDensity.current
    // Die Tastatur (zum Beispiel beim Umbenennen einer Liste) verkleinert das Fenster. Diese kleinere Hoehe darf nicht als Ruhehoehe
    // gemerkt werden, sonst bleibt das Blatt nach dem Schliessen der Tastatur halb hoch (Meldung 24.11.). Solange die Tastatur
    // offen ist, wird nichts gemerkt, nach ihrem Schliessen wird die Ruhehoehe neu gemessen.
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
        WatchlistenReiter(state, account, pager, Modifier.padding(bottom = 8.dp)) { i -> scope.launch { pager.animateScrollToPage(i) } }
        androidx.compose.foundation.pager.HorizontalPager(
            state = pager,
            beyondViewportPageCount = 1,
            userScrollEnabled = merken,
            key = { it },
            modifier = Modifier.fillMaxWidth().weight(1f).mausWischen(pager),
        ) { i ->
            WatchlistSeite(state, i, account, frischeKurse, altKurse, metric, lage, merken, i == anfang, pager, onOpen)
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

// Eine Liste des Pagers. Die Lage (Scrolllage fuers Wiederkehren) gilt nur fuer die Seite, die beim Oeffnen stand.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatchlistSeite(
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
    // 0.88: Ansicht dieser Liste (Kennzahl, Layout) und eigene Reihenfolge per Ziehen
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    // Ansicht und Sortierart haengen an der festen Kennung der Liste, nicht an ihrer Stelle
    val listeId = account.watchlisten.getOrNull(i)?.id.orEmpty()
    val ansichtListe = remember(einstellungen.watchAnsicht, listeId) { app.tryfolio.engine.WatchAnsicht.von(einstellungen.watchAnsicht, listeId) }
    val sort = remember(ansichtListe.sortierung) { WatchSort.entries.firstOrNull { it.name == ansichtListe.sortierung } ?: WatchSort.NAME }
    val onSort = { w: WatchSort -> state.watchAnsichtSetzen(i, sortierung = if (w == WatchSort.NAME) "" else w.name) }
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
    // [0.84] Beobachtete Hebelprodukte dieser Liste: eigene Zeilen unter den Werten, nie in Analyse und Breite der Liste
    val hebel = account.watchlisten.getOrNull(i)?.hebel ?: emptyList()
    // [0.82] Gewichte einer importierten Liste: Anteil in Prozent je Wert
    val anteile = remember(symbole, account.watchlisten.getOrNull(i)?.gewichte) {
        app.tryfolio.engine.Watchlisten.anteile(symbole, account.watchlisten.getOrNull(i)?.gewichte.orEmpty())
    }
    val quotes = remember(frischeKurse, altKurse, symbole) {
        if (symbole.none { it !in frischeKurse && it in altKurse }) frischeKurse
        else frischeKurse + symbole.mapNotNull { s -> if (s in frischeKurse) null else altKurse[s]?.let { s to it.quote } }
    }

    val entries = remember(symboleListe, quotes, sort, account.watchMeta) {
        val list = symboleListe.map { it to quotes[it] }
        when (sort) {
            WatchSort.MANUAL -> list
            WatchSort.NAME -> list.sortedBy { (s, q) -> (q?.name?.ifBlank { Symbols.name(s) } ?: Symbols.name(s)).lowercase() }
            WatchSort.CHANGE -> list.sortedByDescending { (_, q) -> q?.changePct ?: -999.0 }
            WatchSort.PRICE -> list.sortedByDescending { (_, q) -> q?.price ?: 0.0 }
            // Groesste Firmen zuerst; ETFs, Indizes, Rohstoffe und Waehrungen haben keinen Boersenwert einer Firma und
            // stehen immer am Ende, nach Art und Name (ein Fondsvolumen waere mit Firmenwerten nicht vergleichbar)
            WatchSort.MARKET_CAP -> list.sortedWith(
                compareBy<Pair<String, Quote?>> { (s, _) -> ohneFirmenwert(s) }
                    .thenByDescending { (s, q) -> if (ohneFirmenwert(s)) 0.0 else q?.marketCap?.takeIf { it > 0 } ?: -1.0 }
                    .thenBy { (s, _) -> Symbols.typeOf(s).ordinal }
                    .thenBy { (s, q) -> kurzName(s, q?.name.orEmpty()).lowercase() },
            )
            WatchSort.SINCE_ADDED -> list.sortedByDescending { (s, q) ->
                q?.let { watchChange(it, account.watchMeta[s], app.tryfolio.data.WatchMetric.SINCE_ADDED_PCT) } ?: -999.0
            }
            // Zuletzt hinzugefuegt zuerst; ohne Datum ans Ende
            WatchSort.ADDED -> list.sortedByDescending { (s, _) -> account.watchMeta[s]?.addedAt ?: 0L }
        }
    }
    fun sortText(w: WatchSort) = when (w) {
        WatchSort.MANUAL -> app.tryfolio.i18n.AlarmRadar0812Texte.t("wl.sort.manuell")
        WatchSort.NAME -> S.sortByName; WatchSort.CHANGE -> S.sortByChange; WatchSort.PRICE -> S.sortByPrice
        WatchSort.MARKET_CAP -> S.wlSortMarktwert
        WatchSort.SINCE_ADDED -> S.wlSortSeit; WatchSort.ADDED -> S.wlSortDatum
    }
    var sortMenue by remember { mutableStateOf(false) }
    // Reiter innerhalb der Liste: 0 Werte, 1 News (Schlagzeilen der Werte dieser Liste, wie unter News im Depot-Reiter)
    var ansicht by androidx.compose.runtime.saveable.rememberSaveable(i) { mutableStateOf(0) }
    val newsAn = merken && ansicht == 1 && symbole.isNotEmpty()
    val newsStand by state.news.stand.collectAsStateWithLifecycle()
    var listeNews by remember(symbole) { mutableStateOf<List<app.tryfolio.market.Rss.Eintrag>>(emptyList()) }
    var newsGeladen by remember(symbole) { mutableStateOf(false) }
    LaunchedEffect(newsAn, symbole) {
        if (!newsAn) return@LaunchedEffect
        if (newsStand.geladenAm == 0L) runCatching { state.newsLaden() }
        listeNews = runCatching { state.watchlistNachrichten(symbole) }.getOrDefault(emptyList())
        // Ohne eine einzige Schlagzeile (Abruf gerade gescheitert) ein zweiter Versuch nach kurzer Pause
        if (listeNews.isEmpty()) {
            kotlinx.coroutines.delay(5_000)
            listeNews = runCatching { state.watchlistNachrichten(symbole) }.getOrDefault(emptyList())
        }
        newsGeladen = true
    }
    val namenListe = remember(symbole, quotes) { symbole.map { s -> quotes[s]?.name?.takeIf { it.isNotBlank() } ?: Symbols.name(s) } }
    val newsZeilen = remember(newsAn, listeNews, newsStand.eintraege, symbole, namenListe) {
        if (!newsAn) emptyList() else app.tryfolio.engine.NachrichtenListe.listeFuerWerte(newsStand.eintraege, listeNews, symbole, namenListe, System.currentTimeMillis())
    }
    val gemerktIds = rememberGemerkteNachrichten(state)
    var offeneNews by remember { mutableStateOf<app.tryfolio.market.Rss.Eintrag?>(null) }

    // Die Liste ohne Dehnungseffekt am Rand, sonst streckt sich ihr Inhalt gegen die Ziehgeste des Blatts. Die Lage wird
    // nur beim ersten Aufbau gelesen; fortgeschrieben wird sie nur von der Seite, die gerade vorn steht.
    val liste = rememberListeAb({ if (mitLage) lage.watchIndex else 0 }, { if (mitLage) lage.watchVersatz else 0 })
    if (merken) LaunchedEffect(liste, pager) {
        snapshotFlow { Triple(pager.currentPage == i, liste.firstVisibleItemIndex, liste.firstVisibleItemScrollOffset) }
            .collect { (vorn, idx, versatz) -> if (vorn) { lage.watchIndex = idx; lage.watchVersatz = versatz } }
    }
    val analyse = LocalWatchlistAnalyse.current
    run {
        LazyColumn(Modifier.fillMaxSize(), state = liste, overscrollEffect = null, userScrollEnabled = merken) {
            // Die Liste als gedachtes Portfolio analysieren (gleicher Betrag je Wert), mit allen Werkzeugen von Analytics
            if (analyse != null && symbole.size >= 2 && merken) item(key = "analyse") {
                NavRow(app.tryfolio.i18n.Runde24Texte.t("wl.analyse")) { analyse(i) }
            }
            // Schlagzeilen zu den Werten der Liste: eigene Zeile, die Werte bleiben die Grundansicht
            if (merken && symbole.isNotEmpty()) item(key = "news-zeile") {
                NavRow(app.tryfolio.i18n.W25Texte.t("wn.zeile")) { ansicht = 1 }
            }
            // Hebelprodukte zaehlen in der Analyse nicht mit (eigene Kennzahlen, Streuung und Risiko wuerden verzerrt): ein Satz sagt es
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
                    // Ein Tipp oeffnet das Menue der Sortierungen, wie die Auswahl der Zeitraeume auf der Startseite; bei leerer Liste gibt es nichts zu sortieren
                    if (entries.isNotEmpty()) androidx.compose.foundation.layout.Box {
                        Row(
                            Modifier
                                .textKlick(4.dp, role = Role.Button) { sortMenue = true }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(sortText(sort), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(6.dp))
                            ChevronDown(width = 10.dp)
                        }
                        androidx.compose.material3.DropdownMenu(
                            expanded = sortMenue, onDismissRequest = { sortMenue = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            WatchSort.entries.forEach { w ->
                                DropdownMenuItem(
                                    text = { Text(sortText(w)) },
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
                    WatchAnsichtMenue(state, i, ansichtListe)
                    Spacer(Modifier.weight(1f))
                    Row(
                        Modifier.textKlick(4.dp) { state.cycleWatchMetric() }.padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(S.watchMetricLabel(metric), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(6.dp))
                        ChevronDown(width = 10.dp)
                    }
                }
                // Breite des Tages: wie viele Werte der Liste im Plus und im Minus stehen
                // Zeitraum wie die gewaehlte Kennzahl der Liste (heute, seit Hinzufuegen, seit erstem Hinzufuegen), immer in Prozent
                // Sortiert die Liste selbst nach einem Zeitraum, gilt der
                val breiteArt = when {
                    sort == WatchSort.CHANGE -> app.tryfolio.data.WatchMetric.TODAY_PCT
                    sort == WatchSort.SINCE_ADDED || metric.isSinceAdded -> app.tryfolio.data.WatchMetric.SINCE_ADDED_PCT
                    metric.isSinceFirst -> app.tryfolio.data.WatchMetric.SINCE_FIRST_PCT
                    else -> app.tryfolio.data.WatchMetric.TODAY_PCT
                }
                if (entries.size >= 2) WatchBreiteZeile(entries.map { (s, q) ->
                    if (breiteArt == app.tryfolio.data.WatchMetric.TODAY_PCT) q?.takeIf { it.prevClose > 0 }?.changePct
                    else q?.let { watchChange(it, account.watchMeta[s], breiteArt) }
                })
                Spacer(Modifier.height(8.dp))
            }

            if (entries.isEmpty() && hebel.isEmpty()) {
                item { EmptyHint(S.noWatchlist) }
            } else {
                if (karten) kartenZeilen(state, entries, account, metric, ansichtListe.kennzahl, onOpen) else itemsIndexed(entries, key = { _, it -> it.first }) { zi, (symbol, q) ->
                    val meta = account.watchMeta[symbol]
                    val change = q?.let { watchChange(it, meta, metric) }
                    // Zweitzeile links der Kurs; bei „seit Hinzufuegen“ steht das Datum rechts unter dem Wert, bei „seit
                    // erstem Hinzufuegen“ das erste Datum (5.95: neben dem Kurs brach die Zeile bei langen Kursen dreizeilig um)
                    val seit = when {
                        meta == null -> null
                        metric.isSinceAdded -> S.addedOn(Fmt.date(meta.addedAt))
                        metric.isSinceFirst -> S.firstAddedOn(Fmt.date(meta.ersterZeitpunkt))
                        else -> null
                    }
                    // Nach Marktkapitalisierung sortiert: der Boersenwert in kurzer Form rechts unter dem Wert, ohne Firmenwert ein
                    // Strich, damit die Unterzeile in dieser Sortierung ueberall dasselbe zeigt (0.68)
                    val boersenwert = if (sort != WatchSort.MARKET_CAP && ansichtListe.kennzahl != app.tryfolio.engine.WatchAnsicht.Kennzahl.BOERSENWERT) null
                        else q?.marketCap?.takeIf { it > 0 && !ohneFirmenwert(symbol) }?.let { Fmt.mitSymbol(Fmt.compact(Fmt.anzeige(it)), Fmt.symbol) } ?: "–"
                    val assetZeile: @Composable () -> Unit = {
                    AssetRow(
                        symbol = symbol, trenner = zi > 0,
                        name = kurzName(symbol, q?.name.orEmpty()),
                        subtitle = if (q != null) Fmt.quotePreis(q) else "–",
                        // Kleine Marke zur Sitzung: Vorboerse, Nachboerse, Nachtkurs
                        zusatz = q?.let { app.tryfolio.sitzungsMarke(it) }?.ifBlank { null },
                        rightCaption = altKurse[symbol]?.takeIf { symbol !in frischeKurse }?.let { standText(it.abgerufen) } ?: boersenwert ?: seit ?: anteile[symbol]?.let { Fmt.pct(it * 100, 0) },
                        change = change,
                        changeText = change?.let { if (metric.isAbsolute) Fmt.money(abs(it)) else Fmt.pct(abs(it)) } ?: if (q != null && (metric.isSinceAdded || metric.isSinceFirst)) "–" else null,
                        onValueClick = { state.cycleWatchMetric() },
                        onClick = { onOpen(symbol) },
                        // Langer Druck: Menue mit Watchlist entfernen und Widget
                        state = state,
                    )
                    }
                    if (sort != WatchSort.MANUAL || !merken) assetZeile() else Row(
                        Modifier.fillMaxWidth().graphicsLayer { translationY = if (symbol == gezogen) zug else 0f }.zIndex(if (symbol == gezogen) 1f else 0f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) { assetZeile() }
                        ZiehGriff(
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
                                        lokal = app.tryfolio.engine.WatchAnsicht.verschieben(akt, von, nach)
                                        // Das gezogene Feld liegt nun an der Stelle des anderen: Versatz zur neuen Lage
                                        zug += if (nach > von) -ziel.size.toFloat() else (ich.offset - ziel.offset).toFloat()
                                    }
                                }
                            },
                            onEnde = { lokal?.let { state.watchlisteOrdnen(i, it) }; gezogen = null; zug = 0f },
                        )
                    }
                }
            }
            if (hebel.isNotEmpty()) hebelZeilen(state, hebel, account, metric, frischeKurse, altKurse, onOpen)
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
                if (zi > 0) Trennlinie()
                WatchlistNewsZeile(
                    state, e, app.tryfolio.engine.NachrichtenListe.genannteWerte(e.titel, symbole, namenListe), quotes, gemerktIds,
                ) { offeneNews = e }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
    offeneNews?.let { n ->
        NachrichtBlatt(state, n, onOpen = { s -> onOpen(s) }, symbole = app.tryfolio.engine.NachrichtenListe.genannteWerte(n.titel, symbole, namenListe)) { offeneNews = null }
    }
}

// Aktionspille, wie sie unten ueber den Listen schwebt: voll abgerundet, gefuellt weiss mit
// schwarzer Schrift oder als ruhige Variante in Dunkelgrau. accent faerbt die Pille (Derivate).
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
        accent != null && filled -> aufFarbe(accent)
        filled -> MaterialTheme.colorScheme.surface
        else -> MaterialTheme.colorScheme.onSurface
    }
    val alpha = if (enabled) 1f else 0.4f
    val grund = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surface, background, alpha)
    // Abgeschaltet: Schrift nach der gemischten Flaeche gewaehlt (hell auf dunkel, dunkel auf hell), sonst steht schwarz auf Dunkelgrau
    val content = if (enabled) contentSoll else aufFarbe(grund)
    Row(
        modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(Radius.chip))
            // Abgeschaltet: Farbe mit dem Untergrund gemischt statt durchsichtig, damit nichts durch den Knopf scheint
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

// [0.84] Zeilen der beobachteten Hebelprodukte einer Liste: Kurs des Produkts in Euro, Veraenderung nach der gewaehlten
// Kennzahl der Liste. Ein Tipp oeffnet die Produktseite (dort steht auch das Entfernen), der Basiswert gibt das Logo.
private fun androidx.compose.foundation.lazy.LazyListScope.hebelZeilen(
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
        // Kurs des Basiswerts wie bei den Werten: bis der frische da ist, der gemerkte des letzten Starts mit Zeitangabe
        val alt = altKurse[d.underlying]?.takeIf { d.underlying !in frischeKurse }
        val frisch = if (alt != null) frischeKurse + (d.underlying to alt.quote) else frischeKurse
        val name = kurzName(d.underlying, d.underlyingName) + " " + app.tryfolio.engine.Derivatives.label(d, app.tryfolio.i18n.I18n.locale)
        val jetzt = System.currentTimeMillis()
        val q = app.tryfolio.engine.Watchlisten.hebelQuote(d, frisch, jetzt, state.riskFree, name)
        val meta = account.watchMeta[d.id]
        val abgelaufen = app.tryfolio.engine.Watchlisten.hebelAbgelaufen(d, jetzt)
        val change = q?.takeIf { it.prevClose > 0 || metric.isSinceAdded || metric.isSinceFirst }?.let { watchChange(it, meta, metric) }
        val seit = when {
            d.isKnockedOut -> S.knockedOut
            abgelaufen -> app.tryfolio.engine.Watchlisten.verfallRest(d, jetzt).let { rest ->
                if (rest == null || rest <= 0) app.tryfolio.i18n.Hebel084Texte.t("hb.abgelaufen")
                else app.tryfolio.i18n.AlarmRadar0812Texte.t(if (rest == 1) "wl.verfall.eins" else "wl.verfall.n", rest.toString())
            }
            alt != null -> standText(alt.abgerufen)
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
