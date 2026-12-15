package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import app.tryfolio.plattform.horizontalScrollMaus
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

// Entdecken und Suchen. Das Eingabefeld liegt unten am Daumen, darueber die Vorschlaege: groesste Bewegungen, beliebte
// Werte, dann nach Gattung sortiert. Boersengaenge und Stimmung stehen auf der Seite „Maerkte“.
@Composable
fun SearchScreen(state: AppState, onOpen: (String) -> Unit, onBack: () -> Unit, onDiscover: (String) -> Unit = {}) {
    // Beim Oeffnen eines Werts schliesst die Tastatur
    val tastatur = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val fokus = androidx.compose.ui.platform.LocalFocusManager.current
    val oeffnen = onOpen
    @Suppress("NAME_SHADOWING")
    val onOpen: (String) -> Unit = { s -> fokus.clearFocus(); tastatur?.hide(); oeffnen(s) }
    // Aus den Vorschlaegen geoeffnete Werte kommen ebenfalls in den Verlauf
    val oeffnenMerken: (String) -> Unit = { s -> state.suchverlaufMerken(s, verlaufName(s)); onOpen(s) }
    // Ebenso beim Wechsel zu Maerkten und Listen, sonst bleibt die Tastatur ueber der naechsten Seite offen (0.69)
    val entdecken = onDiscover
    @Suppress("NAME_SHADOWING")
    val onDiscover: (String) -> Unit = { r -> fokus.clearFocus(); tastatur?.hide(); entdecken(r) }
    val quotes by state.quotes.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    // Suchverlauf (0.68): Anzeige mischt zuletzt und oft gesuchte Werte, siehe Suchverlauf.rangfolge
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val verlaufAlle = remember(settings.suchverlauf) { Suchverlauf.lesen(settings.suchverlauf) }
    var verlaufOffen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var loeschFrage by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val verlauf = remember(verlaufAlle, verlaufOffen, settings.suchverlaufAus) {
        if (settings.suchverlaufAus) emptyList()
        else Suchverlauf.rangfolge(verlaufAlle, System.currentTimeMillis(), if (verlaufOffen) Suchverlauf.MAX_AUFGEKLAPPT else Suchverlauf.MAX_ANGEZEIGT)
    }
    val konto by state.account.collectAsStateWithLifecycle()
    // Eingabe lesen: ISIN, WKN oder Freitext, siehe Wertsuche.auswerten
    val eingabe = remember(query) { Wertsuche.auswerten(query) }
    // Das Suchfeld hat beim Oeffnen den Fokus, die Tastatur steht sofort da
    val fokusAnfrage = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) {
        delay(100)
        runCatching { fokusAnfrage.requestFocus(); tastatur?.show() }
    }
    var remote by remember { mutableStateOf<List<MarketApi.SearchHit>>(emptyList()) }

    var searching by remember { mutableStateOf(false) }
    // [0.81] Begriff, fuer den die Netzsuche fertig ist: bis dahin zeigt die Seite die Ladeanzeige, auch im ersten Bild nach dem Tippen
    var fertigFuer by remember { mutableStateOf("") }
    var searchError by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    // Anleihen von heute aus den Zinskurven (0.80); sie stehen auch unter den Treffern, wenn danach gefragt wird
    val anleihenZins by state.anleihenZinsen.collectAsStateWithLifecycle()
    // Treffer ohne Netz, schon ab dem ersten Zeichen: eigene Werte (Verlauf, Depot, Watchlist), dann Katalog
    // Die Suche im Katalog und die Aehnlichkeitssuche laufen im Hintergrund und brechen beim naechsten Buchstaben ab,
    // der Hauptfaden macht je Taste nur noch die Eingabe
    val lokal by androidx.compose.runtime.produceState(emptyList<Wertsuche.Vorschlag>(), eingabe, verlaufAlle, konto.positions, konto.watchlist, anleihenZins) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val eigene = Wertsuche.eigene(
            eingabe.begriff, verlaufAlle,
            konto.positions.filter { !it.isDerivative }.map { it.symbol to it.name },
            konto.watchlist.map { it to (Symbols.find(it)?.name ?: quotes[it]?.name ?: it) },
        )
        // Genaues Kuerzel eines bekannten US-ETFs steht vor allem anderen („SPY“, „QQQ“)
        val etf = if (eingabe.art == Wertsuche.Art.TEXT) Runde2Logik.bekannterEtf(eingabe.begriff)?.let { (s, n) ->
            listOf(Wertsuche.Vorschlag(s, n, Wertsuche.Herkunft.KATALOG, 0, typeLabel(AssetType.ETF) + "  " + s))
        }.orEmpty() else emptyList()
        // Staatsanleihen nach Name, Aussteller und Laufzeit („Treasury“, „Bundesanleihe“, „US 10Y“)
        val anleihen = if (eingabe.art == Wertsuche.Art.TEXT) Runde2Logik.anleiheFrage(eingabe.begriff)?.let { f ->
            anleihenItems(anleihenZins, System.currentTimeMillis(), I18n.lang == Lang.DE).filter { item ->
                val a = app.tryfolio.engine.Anleihen.parse(item.symbol)
                a != null && (f.aussteller.isEmpty() || a.aussteller.code in f.aussteller) && (f.laufzeit == null || a.laufzeit == f.laufzeit)
            }.map { Wertsuche.Vorschlag(it.symbol, it.name, Wertsuche.Herkunft.KATALOG, 0, it.subtitle) }
        }.orEmpty() else emptyList()
        val katalog = Runde2Logik.ordneWaehrungen(eingabe.begriff, Wertsuche.katalog(eingabe, Symbols.alle())) { it.symbol }.map {
            // Kuerzel statt ISIN; die ISIN steht nur dabei, wenn danach gesucht wurde
            val mitIsin = it.isin.isNotBlank() && (eingabe.art == Wertsuche.Art.ISIN || eingabe.art == Wertsuche.Art.ISIN_TEIL || eingabe.art == Wertsuche.Art.ISIN_PRUEFZIFFER)
            Wertsuche.Vorschlag(it.symbol, it.name, Wertsuche.Herkunft.KATALOG, 0, typeLabel(it.type) + "  " + app.tryfolio.engine.Rest081Logik.anzeigeKuerzel(it.symbol, it.type == AssetType.CRYPTO) + if (mitIsin) "  ${it.isin}" else "")
        }
        // Eigene Unternehmensanleihen aus Importen nach Name oder ISIN
        val eigeneAnleihen = if (eingabe.begriff.length >= 3) eigeneAnleihenItems(System.currentTimeMillis(), I18n.lang == Lang.DE).filter {
            it.name.contains(eingabe.begriff, ignoreCase = true) || it.isin.contains(eingabe.begriff, ignoreCase = true)
        }.map { Wertsuche.Vorschlag(it.symbol, it.name, Wertsuche.Herkunft.KATALOG, 0, it.subtitle) } else emptyList()
        // [0.90] Ein genaues Kuerzel steht vor eigenen Treffern und Katalog
        Wertsuche.genauZuerst(eingabe.begriff, Wertsuche.mischen(eigene, etf + anleihen + eigeneAnleihen + katalog, emptyList())) { it.symbol }
        }
    }
    // Ohne Treffer: aehnliche Namen im eingebauten Katalog („Teslla“ gibt „Tesla“)
    val aehnlich by androidx.compose.runtime.produceState(emptyList<Pair<String, String>>(), eingabe.begriff, lokal.isEmpty()) {
        value = if (lokal.isEmpty() && eingabe.art == Wertsuche.Art.TEXT) {
            kotlinx.coroutines.delay(150)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Runde2Logik.unscharf(eingabe.begriff, Symbols.alle().map { it.symbol to it.name }) }
        } else emptyList()
    }
    val lokalSymbole = remember(lokal) { lokal.map { it.symbol }.toSet() }
    val abrufe = remember { Wertsuche.Abruffolge() }

    LaunchedEffect(Unit) { state.market.track(Symbols.all.map { it.symbol }) }

    // Kuerzlich gesucht (0.68): Kurse der Verlaufswerte nachladen
    LaunchedEffect(verlauf) { if (verlauf.isNotEmpty()) state.market.track(verlauf.map { it.symbol }) }

    // Kurse der angezeigten Treffer nachladen
    LaunchedEffect(lokal) { if (lokal.isNotEmpty()) state.market.track(lokal.take(12).map { it.symbol }) }

    // Gleiche Aktie an verschiedenen Plaetzen (gleicher Name, passender Euro-Kurs) teilt sich das Logo
    LaunchedEffect(remote, quotes) {
        if (remote.isEmpty()) return@LaunchedEffect
        val treffer = lokal.map { it.symbol to it.name } + remote.map { it.symbol to it.name }
        app.tryfolio.market.Gleichwerte.gruppen(treffer) { quotes[it]?.price }
            .forEach { app.tryfolio.market.Gleichwerte.verbinden(it) }
    }

    // [0.84] ISIN der App (ZZTRY...): ein Hebelprodukt der App, nie ein Wertpapier der Boerse. Sie geht nicht ins Netz; gefunden werden
    // Produkte, die die App kennt (Depot, Orders, Watchlisten, seit dem Start erzeugte), siehe AppState.derivatNachIsin.
    // [0.88] Auch die ISIN eines selbst eingegebenen Hebelprodukts, wenn die App es kennt
    val appIsin = eingabe.art == Wertsuche.Art.ISIN && (app.tryfolio.engine.Derivatives.istAppIsin(eingabe.kennung) || state.derivatNachIsin(eingabe.kennung) != null)
    val hebelTreffer = remember(eingabe.kennung, appIsin, konto.positions, konto.orders, konto.hebelAlle) {
        if (appIsin) state.derivatNachIsin(eingabe.kennung) else null
    }
    LaunchedEffect(hebelTreffer?.underlying) { hebelTreffer?.let { runCatching { state.market.track(listOf(it.underlying)) } } }

    // Netzsuche mit Entprellung. Jeder Lauf hat eine Nummer; eine verspaetete Antwort schreibt nichts mehr, wenn
    // inzwischen ein neuerer Lauf begonnen hat.
    LaunchedEffect(eingabe.begriff) {
        val nr = abrufe.neu()
        remote = emptyList(); searchError = false
        val art = eingabe.art
        // Anfang oder falsche Pruefziffer einer ISIN gehen nicht ins Netz (Katalog und Hinweis genuegen)
        val netz = (art == Wertsuche.Art.ISIN && !appIsin) || art == Wertsuche.Art.WKN || (art == Wertsuche.Art.TEXT && Wertsuche.netzAb(eingabe.begriff))
        searching = netz
        listState.scrollToItem(0)
        if (!netz) { fertigFuer = eingabe.begriff; return@LaunchedEffect }
        try {
            delay(if (art == Wertsuche.Art.TEXT) 350 else 120)
            val hits = when (art) {
                Wertsuche.Art.ISIN -> state.market.kennungSuche(eingabe.kennung, false, settings.land)
                Wertsuche.Art.WKN -> state.market.kennungSuche(eingabe.kennung, true, settings.land)
                else -> {
                    // Kuerzelvariante und Hauptabfrage gleichzeitig
                    kotlinx.coroutines.coroutineScope {
                        val k = async { Wertsuche.kuerzelVariante(eingabe.begriff)?.let { k -> runCatching { state.market.search(k) }.getOrDefault(emptyList()) }.orEmpty() }
                        val h = async { state.market.search(Wertsuche.netzBegriff(eingabe.begriff)) }
                        k.await() + h.await()
                    }
                }
            }
            if (!abrufe.aktuell(nr)) return@LaunchedEffect
            remote = Wertsuche.genauZuerst(eingabe.begriff, ((if (art == Wertsuche.Art.TEXT) state.firmenListeSuche(query) else emptyList()) + hits).distinctBy { it.symbol }) { it.symbol }.take(12)
            if (remote.isNotEmpty()) state.market.track(remote.map { it.symbol })
            // Ein Name ueberall: der volle Name aus Katalog, Kurs oder Profil ersetzt einen gekuerzten oder anders
            // geschriebenen Namen der Suchquelle (nur wenn er denselben Namen ausschreibt)
            if (remote.isNotEmpty()) {
                val aktuell = remote
                val namen = kotlinx.coroutines.coroutineScope {
                    aktuell.take(8).map { h ->
                        async {
                            h.symbol to (kotlinx.coroutines.withTimeoutOrNull(4_000) { vollerName(state, h) } ?: h.name)
                        }
                    }.map { it.await() }
                }.toMap()
                if (abrufe.aktuell(nr)) remote = remote.map { h -> namen[h.symbol]?.let { h.copy(name = it) } ?: h }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (abrufe.aktuell(nr)) searchError = true }
        finally { if (abrufe.aktuell(nr)) { searching = false; fertigFuer = eingabe.begriff } }
    }
    val netzGeplant = (eingabe.art == Wertsuche.Art.ISIN && !appIsin) || eingabe.art == Wertsuche.Art.WKN || (eingabe.art == Wertsuche.Art.TEXT && Wertsuche.netzAb(eingabe.begriff))
    val suchtAnzeige = searching || (netzGeplant && fertigFuer != eingabe.begriff)

    // Entdecken: Kurse fuer den ganzen Katalog einmal gesammelt, daraus „Beliebt“
    val catalog = rememberCatalog()
    val stocks = catalog?.aktien.orEmpty()
    val snapshot = rememberSnapshot(state, remember(catalog) {
        catalog?.let { c -> c.aktien.map { it.s } + c.etfs.map { it.s } + c.basiswerte.map { it.s } }.orEmpty()
    })
    val popular = remember(snapshot, stocks, app.tryfolio.engine.Regionen.aktuell) { popularStocks(snapshot, stocks) }
    // Vorschau „Aktien“: die drei beliebtesten Werte (wie „Beliebt“, ohne die deutschen Zusatzplaetze)
    // Nicht dieselben wie in „Beliebt“ darueber: die naechstbeliebten (Rang nach Umsatz), sonst die ersten des Katalogs
    val topStocks = remember(popular, stocks, snapshot) {
        val schon = popular.map { it.first }.toSet()
        stocks.filter { (it.c == "US" || it.c == "DE") && it.s !in schon }
            .mapNotNull { s -> snapshot[s.s]?.popularity()?.takeIf { it > 0 }?.let { s to it } }
            .sortedByDescending { it.second }.take(3).map { it.first }
    }

    // Vorschau der Einstiege Indizes, Rohstoffe und Waehrungen: je die drei ersten Basiswerte des Katalogs
    val einstiege = remember(catalog) {
        listOf("INDEX" to DiscoverKind.INDICES, "ROHSTOFF" to DiscoverKind.COMMODITIES, "WAEHRUNG" to DiscoverKind.CURRENCIES).map { (klasse, kind) ->
            Triple(klasse, kind, catalog?.basiswerte.orEmpty().filter { it.k == klasse }.take(3))
        }
    }
    LaunchedEffect(Unit) { runCatching { state.zinskurven() } }
    val anleihenVorschau = remember(anleihenZins) {
        anleihenItems(anleihenZins, System.currentTimeMillis(), I18n.lang == Lang.DE).filter { it.name.contains(" 10 ") && it.group in ANLEIHEN_VORSCHAU }
    }
    // Groesste Bewegungen des Tages (gleicher Datenweg wie die Seite „Maerkte“): die fuenf mit dem groessten Ausschlag
    val bewegungenAlle = rememberBewegungen(state)
    var bewegungenFertig by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(5_000L); bewegungenFertig = true }
    val bewegungen = remember(bewegungenAlle) { bewegungenAlle.sortedByDescending { abs(it.third.sitzungPct) }.take(5) }
    // Stand der Prozente, wenn er nicht der heutige Handelstag ist (vorboerslich, letzte Sitzung)
    val bewegungenStand = remember(bewegungen) { app.tryfolio.i18n.BewegungenTexte.beschriftung(app.tryfolio.engine.BewegungenStand.stand(bewegungen.map { it.third }, System.currentTimeMillis())) }

    // Nach unten wischen schliesst die Suche, wie die Wertpapierseite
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

                // Kuerzlich gesucht (0.68): zuletzt und oft geoeffnete Treffer, siehe Suchverlauf.rangfolge
                if (verlauf.isNotEmpty()) {
                    item { AufklappKopf(S.svVerlauf, "", verlaufOffen) { verlaufOffen = !verlaufOffen } }
                    itemsIndexed(verlauf, key = { _, e -> "verlauf-" + e.symbol }, contentType = { _, _ -> "verlauf" }) { zi, e ->
                        val q = quotes[e.symbol]
                        // [7b] Ein Eintrag, der nur das Kuerzel als Namen traegt (frueher gemerkt), zeigt den Namen aus Liste oder Katalog
                        val anzeige = e.name.takeIf { it.isNotBlank() && it != e.symbol } ?: verlaufName(e.symbol)
                        // Anleihen tragen eine interne Kennung und keine Tagesaenderung (860): Unterzeile und Prozent entfallen
                        val anleihe = Symbols.istAnleihe(e.symbol)
                        MitTrenner(zi > 0) { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                AssetRow(
                                    state = state,
                                    symbol = e.symbol,
                                    name = anzeige,
                                    subtitle = if (anleihe) null else app.tryfolio.engine.Rest081Logik.anzeigeKuerzel(e.symbol, Symbols.typeOf(e.symbol) == AssetType.CRYPTO),
                                    change = if (anleihe) null else q?.changePct,
                                    changeText = if (anleihe) null else q?.let { Fmt.pct(abs(it.changePct)) },
                                    onClick = { state.suchverlaufMerken(e.symbol, e.name); onOpen(e.symbol) },
                                )
                            }
                            IconButton(onClick = { state.suchverlaufEntfernen(e.symbol) }, modifier = Modifier.padding(end = 8.dp)) {
                                Icon(Icons.Filled.Close, S.svEntfernen(anzeige), modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } }
                    }
                    item(key = "verlauf-knoepfe") {
                        // Die Knoepfe Verlauf loeschen und ausschalten stehen nur, wenn der Verlauf aufgeklappt ist (22.11.)
                        if (verlaufOffen) Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            VerlaufKnopf(S.svLoeschen, Modifier.weight(1f)) { loeschFrage = true }
                            VerlaufKnopf(S.svAus, Modifier.weight(1f)) { state.suchverlaufAusSetzen(true); verlaufOffen = false }
                        }
                        if (loeschFrage) androidx.compose.material3.AlertDialog(
                            onDismissRequest = { loeschFrage = false },
                            title = { Text(Runde8aTexte.t("sv.frage")) },
                            text = { Text(Runde8aTexte.t("sv.text", verlaufAlle.size.toString())) },
                            confirmButton = { androidx.compose.material3.TextButton(onClick = { state.suchverlaufLeeren(); verlaufOffen = false; loeschFrage = false }) { Text(S.delete) } },
                            dismissButton = { androidx.compose.material3.TextButton(onClick = { loeschFrage = false }) { Text(S.cancel) } },
                        )
                    }
                }

                // Groesste Bewegungen, Boersengaenge, Stimmung und Heatmap auf einer eigenen Seite
                item { NavRow(S.maerkteTitel) { onDiscover(MAERKTE_ROUTE) } }
                // [0812] Entdeckungsgruppen aus dem Katalog
                item(key = "entdecken") { EntdeckenBlock(state, oeffnenMerken) }

                // Groesste Bewegungen mit Prozent, die ganze Liste auf der Seite dahinter
                // Überschrift und fünf Platzhalterzeilen stehen sofort da; erst wenn nach der Ladefrist nichts kommt, entfällt der Abschnitt
                if (bewegungen.isNotEmpty() || !bewegungenFertig) {
                    item(key = "bewegungen-kopf") { SectionHeader(S.topMovers, chevron = true, unten = if (bewegungenStand != null) 2.dp else 12.dp, onClick = { onDiscover("discover/movers") }) }
                    bewegungenStand?.let { text -> item(key = "bewegungen-stand") { BewegungenStandZeile(text) } }
                    if (bewegungen.isEmpty()) repeat(5) { i -> item(key = "bew-platz-$i") { PlatzhalterZeile(trenner = i > 0, mitUnterzeile = false) } }
                    bewegungen.forEachIndexed { i, (symbol, name, q) ->
                        item(key = "bew-$symbol") {
                            Column {
                                if (i > 0) Trennlinie()
                                AssetRow(state = state, symbol = symbol, name = name, change = q.sitzungPct, changeText = Fmt.pct(abs(q.sitzungPct)), onClick = { state.suchverlaufMerken(symbol, name.ifBlank { verlaufName(symbol) }); onOpen(symbol) })
                            }
                        }
                    }
                }

                // Beliebt, siehe popularStocks
                item(key = "beliebt") {
                    SectionHeader(S.popular)
                    BeliebtBlock(state, popular, snapshot, oeffnenMerken)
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
                // Anleihen: je Aussteller die zehnjaehrige Ausgabe von heute, die Liste mit Pillen je Aussteller dahinter
                item(key = "kopf-anleihen") { SectionHeader(app.tryfolio.i18n.AnleihenTexte.text(I18n.lang == Lang.DE, "titel"), chevron = true, onClick = { onDiscover("discover/filter/BONDS") }) }
                itemsIndexed(anleihenVorschau, key = { _, it -> "anleihe-" + it.symbol }, contentType = { _, _ -> "asset" }) { zi, it ->
                    AssetRow(state = state, trenner = zi > 0, symbol = it.symbol, name = it.name, subtitle = it.subtitle.ifBlank { null }, onClick = { oeffnenMerken(it.symbol) })
                }
                // Krypto: Vorschau, die Listen zum Entdecken stehen auf der eigenen Seite
                item(key = "kopf-krypto") { SectionHeader(S.crypto, chevron = true, onClick = { onDiscover(KRYPTO_ROUTE) }) }
                itemsIndexed(Symbols.crypto.take(3), key = { _, inst -> "krypto-" + inst.symbol }, contentType = { _, _ -> "asset" }) { zi, inst ->
                    val q = quotes[inst.symbol]
                    AssetRow(
                        state = state, trenner = zi > 0, symbol = inst.symbol, name = inst.name, subtitle = inst.symbol.substringBefore('-'),
                        change = q?.changePct, changeText = q?.let { Fmt.pct(abs(it.changePct)) }, onClick = { oeffnenMerken(inst.symbol) },
                    )
                }

                // Derivate haengen an einem Basiswert: der Hinweis sagt, wo Calls, Puts, Knock-outs und Faktoren liegen
                item(key = "kopf-derivate") { SectionHeader(S.derivatives, chevron = true, onClick = { onDiscover("discover/filter/DERIVATIVES") }) }
                item(key = "hinweis-derivate") {
                    Text(
                        app.tryfolio.i18n.Runde3Texte.t("su.derivate"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }

            } else {

                // [0.90] Genaues Kuerzel zuerst: steht es nur im Netz, oben ueber dem Katalog; die Reihenfolge der Quelle sonst unveraendert
                val ansicht = Wertsuche.trefferAnsicht(eingabe.begriff, lokal, remote)
                val genauNetz = ansicht.genau
                val fern = ansicht.genau + ansicht.fern
                // Tippfehler: aehnliche Namen aus dem Katalog mit Vorschlag, aber nur ohne genauen Treffer und erst, wenn die Netzsuche fertig ist
                val aehnlichZeigen = aehnlich.isNotEmpty() &&
                    app.tryfolio.engine.Runde7Logik.vorschlagZeigen(eingabe.begriff, lokal.isEmpty(), fern.map { it.symbol to it.name }, suchtAnzeige)
                if (aehnlichZeigen) {
                    item(key = "kopf-aehnlich") { SectionHeader(Runde2Texte.t("su.meintest")) }
                    itemsIndexed(aehnlich, key = { _, v -> "aehnlich-" + v.first }, contentType = { _, _ -> "asset" }) { zi, v ->
                        val q = quotes[v.first]
                        AssetRow(
                            state = state, trenner = zi > 0, symbol = v.first, name = v.second, subtitle = v.first,
                            change = q?.changePct, changeText = q?.let { Fmt.pct(abs(it.changePct)) },
                            onClick = { state.suchverlaufMerken(v.first, v.second); onOpen(v.first) },
                        )
                    }
                }
                if (hebelTreffer != null) {
                    item(key = "kopf-hebel") { SectionHeader(S.results) }
                    item(key = "treffer-hebel") {
                        val jetzt = System.currentTimeMillis()
                        val d = hebelTreffer
                        val name = kurzName(d.underlying, d.underlyingName) + " " + app.tryfolio.engine.Derivatives.label(d, I18n.locale)
                        val q = app.tryfolio.engine.Watchlisten.hebelQuote(d, quotes, jetzt, state.riskFree, name)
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
                if (lokal.isEmpty() && fern.isEmpty() && !aehnlichZeigen && hebelTreffer == null && suchtAnzeige) item(key = "laedt") { SuchLadezeile(Modifier.padding(horizontal = 20.dp, vertical = 24.dp)) }
                if (lokal.isEmpty() && fern.isEmpty() && !aehnlichZeigen && hebelTreffer == null && !suchtAnzeige) {
                    item(key = "leer") {
                        EmptyHint(
                            when {
                                // Eine ISIN der App ging nie an eine Quelle: "nichts gefunden" ist hier die ganze Wahrheit
                                appIsin -> S.noResults
                                eingabe.art == Wertsuche.Art.ISIN_PRUEFZIFFER -> S.isinPruefziffer
                                eingabe.art == Wertsuche.Art.ISIN_TEIL -> S.isinUnvollstaendig
                                searchError -> S.searchUnavailable
                                // Ohne Netz oder bei abgeschaltetem Yahoo ist "nichts gefunden" nicht die Wahrheit: nur der Katalog wurde durchsucht
                                state.market.ohneVerbindung() -> app.tryfolio.i18n.Runde12Texte.t("su.netz")
                                app.tryfolio.engine.Quellenwahl.hauptquelleAus() -> app.tryfolio.i18n.Runde12Texte.t("su.aus", app.tryfolio.i18n.Runde12Texte.quelleName(app.tryfolio.engine.Quellenrang.Q.YAHOO))
                                else -> S.noResults
                            },
                        )
                    }
                    if (!appIsin) item(key = "leer-quelle-aus") { QuellenAusHinweis(listOf(app.tryfolio.engine.Quellenrang.Q.YAHOO), onDiscover) }
                }
                // Treffer nur aus dem Katalog: ohne Netz oder bei abgeschaltetem Yahoo steht dabei, dass nichts weiter gesucht wurde (3310)
                if (lokal.isNotEmpty() && fern.isEmpty() && !suchtAnzeige && (state.market.ohneVerbindung() || app.tryfolio.engine.Quellenwahl.hauptquelleAus())) item(key = "nur-katalog") {
                    Text(
                        if (state.market.ohneVerbindung()) app.tryfolio.i18n.Runde12Texte.t("su.netz")
                        else app.tryfolio.i18n.Runde12Texte.t("su.aus", app.tryfolio.i18n.Runde12Texte.quelleName(app.tryfolio.engine.Quellenrang.Q.YAHOO)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                }
                // [0.90] Genauer Kuerzeltreffer der Netzsuche, den der Katalog nicht kennt (etwa GLD): ganz oben
                if (genauNetz.isNotEmpty()) {
                    item(key = "kopf-treffer-genau") { SectionHeader(S.results) }
                    itemsIndexed(genauNetz, key = { _, hit -> "genau-" + hit.symbol }, contentType = { _, _ -> "asset" }) { zi, hit ->
                        val q = quotes[hit.symbol]
                        AssetRow(
                            state = state, trenner = zi > 0,
                            symbol = hit.symbol,
                            name = hit.name,
                            subtitle = "${app.tryfolio.engine.Rest081Logik.anzeigeKuerzel(hit.symbol, Symbols.typeOf(hit.symbol) == AssetType.CRYPTO)}  ${hit.exchange}",
                            change = q?.changePct,
                            changeText = q?.let { Fmt.pct(abs(it.changePct)) },
                            rightCaption = q?.takeIf { it.price.isFinite() && it.price > 0 }?.let { Fmt.quotePreis(it) },
                            onClick = { state.suchverlaufMerken(hit.symbol, hit.name); onOpen(hit.symbol) },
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
                            subtitle = v.unterzeile.ifBlank { app.tryfolio.engine.Rest081Logik.anzeigeKuerzel(v.symbol, Symbols.typeOf(v.symbol) == AssetType.CRYPTO) },
                            change = q?.changePct,
                            changeText = q?.let { Fmt.pct(abs(it.changePct)) },
                            rightCaption = q?.takeIf { it.price.isFinite() && it.price > 0 }?.let { Fmt.quotePreis(it) },
                            onClick = { state.suchverlaufMerken(v.symbol, v.name); onOpen(v.symbol) },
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
                            subtitle = "${app.tryfolio.engine.Rest081Logik.anzeigeKuerzel(hit.symbol, Symbols.typeOf(hit.symbol) == AssetType.CRYPTO)}  ${hit.exchange}",
                            change = q?.changePct,
                            changeText = q?.let { Fmt.pct(abs(it.changePct)) },
                            rightCaption = q?.takeIf { it.price.isFinite() && it.price > 0 }?.let { Fmt.quotePreis(it) },
                            onClick = { state.suchverlaufMerken(hit.symbol, hit.name); onOpen(hit.symbol) },
                        )
                    }
                    if (app.tryfolio.market.SecRueckfall.ausCoinGecko(fern)) item(key = "coingecko") { CoinGeckoNennung() }
                }
            }

            // Katalogtreffer stehen sofort da; die Treffer aus dem Netz kommen darunter, ohne dass etwas springt
            if (query.isNotBlank() && searching && lokal.isNotEmpty()) item(key = "laedt-netz") {
                SuchLadezeile(Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
            }
            item { Spacer(Modifier.height(120.dp)) }
        }

        // Suchfeld unten, in Daumenreichweite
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

// Name fuer den Suchverlauf: Liste der Instrumente, sonst Katalog, sonst das Kuerzel
private fun verlaufName(symbol: String): String {
    Symbols.name(symbol).takeIf { it != symbol }?.let { return it }
    val c = Catalog.loaded() ?: return symbol
    return c.aktien.firstOrNull { it.s == symbol }?.n ?: c.etfs.firstOrNull { it.s == symbol }?.n ?: symbol
}

// Kleiner Knopf mit Rand fuer die Verlauf-Aktionen
@Composable
private fun VerlaufKnopf(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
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

// Netzsuche laeuft: kleine Ladeanzeige mit Text, auch wenn noch kein Treffer da ist
@Composable
private fun SuchLadezeile(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(S.searching, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Voller Name eines Suchtreffers: Katalog, Kurs der Quelle, bei einem gekuerzten Namen das Profil. Ein Kandidat zaehlt nur,
// wenn er denselben Namen schreibt (gleich bis auf Gross- und Kleinschreibung) oder ihn verlaengert (der Treffername ist sein Anfang).
internal suspend fun vollerName(state: AppState, h: MarketApi.SearchHit): String {
    fun passt(k: String?): Boolean = k != null && k.isNotBlank() && (k.equals(h.name, true) || (k.length > h.name.length && k.startsWith(h.name, true)))
    Symbols.find(h.symbol)?.name?.takeIf { passt(it) }?.let { return it }
    val q = state.quotes.value[h.symbol] ?: runCatching { state.market.refreshOne(h.symbol, 30_000L) }.getOrNull()
    q?.name?.takeIf { passt(it) }?.let { return it }
    val gekuerzt = h.name.length >= 28 || h.name.none { it.isLowerCase() }
    if (gekuerzt) runCatching { state.profileFor(h.symbol) }.getOrNull()?.longName?.takeIf { passt(it) }?.let { return it }
    return h.name
}
