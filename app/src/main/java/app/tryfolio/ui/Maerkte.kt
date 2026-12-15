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
import app.tryfolio.market.ohneAbbruch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import app.tryfolio.plattform.mausWischen
import kotlinx.coroutines.launch
import kotlin.math.abs

// Route der Seite „Maerkte“ (Kachel der Startseite, Suche, Widget „Schnellzugriff“).
const val MAERKTE_ROUTE = "maerkte"

// Reiter der Seite in dieser Reihenfolge.
private enum class MaerkteReiter { HEATMAP, GLOBUS, TRENDS, BEWEGUNGEN, STIMMUNG, AUSBLICK, LAGE, ZYKLEN }

// Seite „Maerkte“ (seit 5.91): was am Markt los ist, unabhaengig vom eigenen Depot. Reiter Heatmap, Trends (Branchen,
// Yahoo, Reddit), Bewegungen (groesste Bewegungen, Boersengaenge und Dividenden), Stimmung (Fear & Greed, Marktphase,
// Fruehwarnzeichen, Marktkurven, Terminmaerkte) und Ausblick (was der Markt erwartet, Blasen-Detektor, seit 5.92).
@Composable
fun MaerkteScreen(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit, oeffnen: (String) -> Unit, startReiter: String? = null, startEbene: String? = null, startLand: String? = null, startAbschnitt: String? = null) {
    val reiter = MaerkteReiter.entries
    var gewaehlt by rememberSaveable { mutableIntStateOf(reiter.indexOfFirst { it.name.equals(startReiter, ignoreCase = true) }.coerceAtLeast(0)) }
    val pager = rememberPagerState(initialPage = gewaehlt.coerceIn(0, reiter.size - 1)) { reiter.size }
    // [0.76] Engpass aus dem Ausblick: eigenes Blatt mit Karte statt Sprung in den Globus
    var engpassId by remember { mutableStateOf<String?>(null) }
    engpassId?.let { id -> EngpassBlattOeffnen(state, id, onOpen = onOpen, onDismiss = { engpassId = null }) }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { gewaehlt = it } }
    // [Speicher] Der Pager baut die Nachbarseiten schon vorher auf. Heatmap, Trends, Bewegungen, Stimmung und Ausblick laden ihre Daten
    // beim Aufbau; erst wenn eine Seite vorne gestanden hat, wird sie gefuellt. Sonst holte das Oeffnen einer Seite auch die Zahlen der
    // Nachbarn (beim Globus die ganze Trends-Seite, rund zwei Drittel der Speicherlast beim ersten Oeffnen).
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
        // Langes Druecken auf einen Reiter bietet das Widget dazu an (nur Android)
        val wm = rememberReiterWidgetMenue(state) { i -> app.tryfolio.data.WidgetVorgabe.maerkte(reiter[i].name) }
        MitlaufendeReiter(
            anzahl = reiter.size,
            pager = pager,
            langDruecken = wm.langDruecken,
            menue = { i -> wm.menue(i) },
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
        // Eine eher senkrechte Geste sperrt die waagerechten Pager (aussen und innen) bis zum Loslassen
        val richtung = remember { WischRichtung() }
        CompositionLocalProvider(LocalWischRichtung provides richtung) {
        HorizontalPager(
            state = pager, beyondViewportPageCount = 1, verticalAlignment = Alignment.Top,
            userScrollEnabled = !richtung.senkrecht,
            modifier = Modifier.fillMaxWidth().weight(1f).richtungErkennen(richtung).mausWischen(pager),
        ) { seite ->
            val frei = seite in besucht
            when (reiter[seite]) {
                MaerkteReiter.BEWEGUNGEN -> if (frei) BewegungenReiter(state, listen[seite], onOpen, oeffnen) else SeiteWartet()
                MaerkteReiter.STIMMUNG -> if (frei) StimmungReiter(state, listen[seite], onOpen, oeffnen) else SeiteWartet()
                MaerkteReiter.AUSBLICK -> if (!frei) SeiteWartet() else AusblickReiter(state, listen[seite], oeffnen, onEngpass = { engpassId = it }, startAbschnitt = startAbschnitt)
                MaerkteReiter.ZYKLEN -> ZyklenReiter(state, listen[seite], aktiv = pager.currentPage == seite, onOpen = onOpen, startAbschnitt = startAbschnitt)
                MaerkteReiter.LAGE -> LagebildReiter(state, listen[seite], aktiv = pager.currentPage == seite, oeffnen = oeffnen, onEngpass = { engpassId = it }, onOpen = onOpen)
                MaerkteReiter.TRENDS -> if (!frei) SeiteWartet() else TrendsSeite(state, onOpen, trends, merken = true, mitStimmung = false, startAbschnitt = startAbschnitt, onNews = { oeffnen("news/branche/$it") })
                MaerkteReiter.HEATMAP -> if (frei) HeatmapReiter(state, onOpen, oeffnen, aktiv = pager.currentPage == seite) else SeiteWartet()
                MaerkteReiter.GLOBUS -> GlobusReiter(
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

// Platzhalter einer Seite, die noch nie vorne stand (die Daten laden erst, wenn sie gewaehlt ist)
@Composable
private fun SeiteWartet() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(S.loading, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StimmungReiter(state: AppState, liste: LazyListState, onOpen: (String) -> Unit, oeffnen: (String) -> Unit) {
    val daten = rememberStimmungsStand(state)
    var kurven by rememberBlattOffen("Maerkte:kurven#1")
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        stimmungsAbschnitte(state, daten, onOpen, oeffnen, onKurven = { kurven = true })
        item(key = "stimmung-ende") { Spacer(Modifier.height(40.dp)) }
    }
    if (kurven) MarktkurvenSheet(state) { kurven = false }
}

// Reiter „Bewegungen“: die acht Aktien mit der groessten Tagesaenderung, die Boersengaenge und die Dividenden des
// naechsten Handelstags, jeweils mit dem Weg zur ganzen Liste. Ohne Kurse die groessten Bewegungen unter den
// eingebauten Werten.
@Composable
private fun BewegungenReiter(state: AppState, liste: LazyListState, onOpen: (String) -> Unit, oeffnen: (String) -> Unit) {
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val catalog = rememberCatalog()
    val ipos = catalog?.ipos?.abgeschlossen.orEmpty()
    val alle = rememberBewegungen(state)
    val ipoKurse = rememberSnapshot(state, remember(catalog) { catalog?.ipos?.abgeschlossen?.map { it.s }.orEmpty() })
    // [Rollen] quotes (jede Kursmeldung) zaehlt nur, solange die Liste aus dem Katalog leer ist und der Ersatz aus allen Kursen entsteht
    val bewegungen = remember(alle, if (alle.isEmpty()) quotes else null) {
        alle.ifEmpty {
            app.tryfolio.market.Symbols.all.mapNotNull { i -> quotes[i.symbol]?.takeIf { it.prevClose > 0 }?.let { Triple(i.symbol, i.name, it) } }
        }.sortedByDescending { abs(it.third.sitzungPct) }.take(8)
    }

    // Stand der Prozente, wenn er nicht der heutige Handelstag ist (vorboerslich, letzte Sitzung)
    val bewegungenStand = remember(bewegungen) { app.tryfolio.i18n.BewegungenTexte.beschriftung(app.tryfolio.engine.BewegungenStand.stand(bewegungen.map { it.third }, System.currentTimeMillis())) }

    var iposAlle by rememberSaveable { mutableStateOf(false) }
    // Anleihen von heute aus den Zinskurven
    val anleihenZins by state.anleihenZinsen.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { runCatching { state.zinskurven() } }
    val anleihen = remember(anleihenZins) {
        anleihenItems(anleihenZins, System.currentTimeMillis(), app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE).filter { it.name.contains(" 10 ") && it.group in ANLEIHEN_VORSCHAU }
    }
    val hinweise = rememberMoverHinweise(state, remember(bewegungen) { bewegungen.map { it.first to it.second } })

    // Die naechsten angekuendigten Boersengaenge aus dem Kalender der Nasdaq (5.95)
    var ipoKalender by remember { mutableStateOf<List<IpoKalender.Angebot>?>(null) }
    LaunchedEffect(Unit) { ipoKalender = ohneAbbruch { state.ipoKalender() }.getOrNull() }
    // dazu die groessten anstehenden und eingereichten Angebote, damit grosse Namen nicht fehlen
    val demnaechst = remember(ipoKalender) {
        val l = ipoKalender.orEmpty()
        (l.filter { it.status == IpoKalender.Status.ANGEKUENDIGT }.sortedBy { it.tag ?: Long.MAX_VALUE }.take(3) +
            app.tryfolio.engine.IpoUebersicht.grosse(l, 3)).distinctBy { it.deal }
    }

    // Naechster Handelstag in New York (heute an Werktagen), fuer Quartalszahlen und Dividenden
    // Das Datum in New York wird jede Minute neu gelesen, damit der Tag ueber Mitternacht dort weiterrueckt
    var neuYorkUhr by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); neuYorkUhr = System.currentTimeMillis() } }
    val heuteNeuYork = remember(neuYorkUhr / 60_000L) { java.time.LocalDate.now(java.time.ZoneId.of("America/New_York")) }
    val tag = remember(heuteNeuYork) {
        app.tryfolio.market.Quartalszahlen.woche(heuteNeuYork, 0).first { it >= heuteNeuYork || it.dayOfWeek == java.time.DayOfWeek.FRIDAY }
    }
    var zahlenTag by remember { mutableStateOf<Pair<java.time.LocalDate, List<app.tryfolio.market.Quartalszahlen.Termin>>?>(null) }
    var zahlenFehlt by remember { mutableStateOf(false) }
    var zahlenVersuch by remember { mutableIntStateOf(0) }
    // Ein Tipp auf einen Termin zeigt erst die Uebersicht (5.97); eigene Symbole dafuer wie auf der Seite der Zahlen
    var zahlenBlatt by remember { mutableStateOf<app.tryfolio.market.Quartalszahlen.Termin?>(null) }
    val stand by state.account.collectAsStateWithLifecycle()
    val eigeneSymbole = remember(stand) { (stand.positions.filter { !it.isDerivative }.map { it.symbol } + stand.watchlist).toSet() }
    // Gleiche Wahl Bekannte oder Alle wie auf der Seite der Quartalszahlen (0.68)
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    val zahlenAlle = einstellungen.quartalszahlenAlle
    // Die Termine kommen von Nasdaq (Zustimmungspflicht, nach der Zustimmung zu Yahoo noch aus); mit Schluessel bei Finnhub oder Alpha Vantage geht es auch ohne
    val nasdaqAus = rememberNasdaqAus() && app.tryfolio.market.Quartalszahlen.anbieter(einstellungen.keyFinnhub, einstellungen.keyAlphaVantage) == null
    LaunchedEffect(tag, zahlenVersuch, nasdaqAus) {
        zahlenFehlt = false
        zahlenTag = null
        val l = ohneAbbruch { state.quartalszahlen(listOf(tag))[tag] }.getOrNull()
        val zusatz = ohneAbbruch { state.eigeneZahlentermine(listOf(tag), l.orEmpty().map { it.symbol }.toSet()) }.getOrDefault(emptyList())
        currentCoroutineContext().ensureActive()
        if (l == null && zusatz.isEmpty()) { zahlenFehlt = true; return@LaunchedEffect }
        val konto = state.account.value
        val eigene = (konto.positions.filter { !it.isDerivative }.map { it.symbol } + konto.watchlist).toSet()
        // Alle Termine des Tages; welche gezeigt werden, folgt der Wahl Bekannte oder Alle (0.68)
        zahlenTag = tag to (
            app.tryfolio.market.Quartalszahlen.ohneDoppelteGattungen(l.orEmpty().map { if (it.symbol in eigene) it.copy(eigen = true) else it }) + zusatz
        )
    }

    val qzFuenf = remember(zahlenTag, zahlenAlle) {
        zahlenTag?.let { app.tryfolio.market.Quartalszahlen.vorschau(it.second, zahlenAlle) }.orEmpty()
    }

    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        // Futures auf S&P 500, Nasdaq 100, Russell 2000 und Dow (0.88), vor der US-Eroeffnung hervorgehoben
        item(key = "futures", contentType = "futures") { FuturesLeisteBlock(state, onOpen) }
        // Die elf Sektoren des S&P 500 stehen in Trends unter Branchen und Themen (Zeitraeume heute bis 1 Jahr)
        item(key = "sektoren", contentType = "sektoren") { VerweisText(app.tryfolio.i18n.MarktDaten0812Texte.t("sek.titel"), Modifier.padding(horizontal = 20.dp)) { oeffnen("maerkte/trends/durchbrueche") } }
        // Liveblog der Boerse (0.89): eine Zeile nach „Sektoren“, vor der Ueberschrift der groessten Bewegungen
        item(key = "bewegungen-liveblog") { Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) { LiveblogZeile("boerse-bewegungen") } }
        item(key = "bewegungen-kopf") { WidgetLangDruck(state, app.tryfolio.data.WidgetVorgabe.maerkte("bewegungen"), Modifier.fillMaxWidth()) { SectionHeader(S.topMovers, chevron = true, unten = if (bewegungenStand != null) 2.dp else 12.dp, onClick = { oeffnen("discover/movers") }) } }
        bewegungenStand?.let { text -> item(key = "bewegungen-stand") { BewegungenStandZeile(text) } }
        // Yahoo abgeschaltet: die Liste ist unvollstaendig (Katalogwerte ohne Kurs), der Hinweis steht dabei; leer nur nach der Ladefrist mit Grund
        item(key = "bewegungen-aus") { QuellenAusHinweis(listOf(app.tryfolio.engine.Quellenrang.Q.YAHOO), oeffnen) }
        if (bewegungen.isEmpty()) item(key = "bewegungen-leer") {
            val frist = rememberLadeFrist(true)
            if (frist) KeineKurseHinweis(state, oeffnen, app.tryfolio.i18n.Runde12Texte.t("leer.kurse"), Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) else EmptyHint(S.trLaedt)
        }
        itemsIndexed(bewegungen, key = { _, it -> "m-" + it.first }, contentType = { _, _ -> "mover" }) { zi, (symbol, name, q) ->
            MitTrenner(zi > 0) { MoverZeile(state, MoverEintrag(symbol, name, q, q.sitzungPct), hinweise, onOpen) }
        }

        // Die naechsten angekuendigten Boersengaenge aus dem Kalender der Nasdaq (5.95), darunter die juengsten aus
        // dem Katalog mit Kurs
        if (demnaechst.isNotEmpty() || ipos.isNotEmpty()) {
            item(key = "ipos-kopf") { WidgetLangDruck(state, app.tryfolio.data.WidgetVorgabe.termine(app.tryfolio.data.WidgetVorgabe.TERMIN_IPO), Modifier.fillMaxWidth()) { SectionHeader(S.ipos, chevron = true, onClick = { oeffnen("discover/ipos") }) } }
            itemsIndexed(demnaechst, key = { _, it -> "ik-" + it.deal }, contentType = { _, _ -> "ipo" }) { zi, a ->
                MitTrenner(zi > 0) { IpoZeile(a, null, null) { oeffnen("discover/ipos") } }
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
                ListenPfeil(iposAlle, label = if (iposAlle) S.less else "${S.all} (${ipos.size})") { iposAlle = !iposAlle }
            }
        }

        // Anleihen: je Aussteller die zehnjaehrige Ausgabe von heute, die ganze Liste dahinter (0.81)
        if (anleihen.isNotEmpty()) {
            item(key = "anleihen-kopf") { SectionHeader(app.tryfolio.i18n.AnleihenTexte.text(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE, "titel"), chevron = true, onClick = { oeffnen("discover/filter/BONDS") }) }
            itemsIndexed(anleihen, key = { _, it -> "anl-" + it.symbol }, contentType = { _, _ -> "asset" }) { zi, it ->
                AssetRow(state = state, trenner = zi > 0, symbol = it.symbol, name = it.name, subtitle = it.subtitle.ifBlank { null }, onClick = { onOpen(it.symbol) })
            }
        }

        // Quartalszahlen (5.94): die Werte des naechsten Handelstags (bekannte oder alle, wie gewaehlt), die ganze Woche auf eigener Seite
        item(key = "qz-kopf") { WidgetLangDruck(state, app.tryfolio.data.WidgetVorgabe.termine(app.tryfolio.data.WidgetVorgabe.TERMIN_QUARTALE), Modifier.fillMaxWidth()) { SectionHeader(S.qzTitel, chevron = true, onClick = { oeffnen("discover/earnings") }) } }
        val qz = zahlenTag
        // Nasdaq aus: Hinweis mit Schalter statt "nicht erreichbar"; beim Laden steht der Platz der fertigen Zeilen schon da
        if (nasdaqAus) item(key = "qz-nasdaq-aus") { NasdaqKalenderHinweis(oeffnen) }
        when (KalenderZustand.von(nasdaqAus, qz != null, zahlenFehlt)) {
            KalenderAnsicht.LAEDT -> item(key = "qz-lade", contentType = "kalender-platz") { KalenderPlatzhalter(zeilen = 5, gruppen = 2) }
            KalenderAnsicht.FEHLER -> item(key = "qz-lade") {
                EmptyHint(if (state.market.ohneVerbindung()) S.ohneVerbindung else S.qzFehlt, S.erneutVersuchen to { zahlenVersuch++ })
            }
            else -> Unit
        }
        if (qz != null) {
            item(key = "qz-tag") {
                Text(
                    wochentag(qz.first) + " " + Fmt.dayMonthNum(mittag(qz.first)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            // Die fuenf groessten des Tages aus den bekannten oder allen Werten (eigene zuerst), nach Zeitpunkt geordnet
            // und mit dessen Ueberschrift
            if (qzFuenf.isEmpty()) item(key = "qz-leer") {
                if (qz.second.isEmpty()) EmptyHint(S.qzKeine)
                else Text(
                    S.qzKeineBekannten(qz.second.size),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            for (z in app.tryfolio.market.Quartalszahlen.Zeit.entries) {
                val g = qzFuenf.filter { it.zeit == z }
                if (g.isEmpty()) continue
                // Gleiche Uhrzeit aller Termine steht in der Gruppenueberschrift, sonst je Zeile (5.97)
                val gemeinsam = Zahlenzeit.gemeinsam(g.map { uhrzeitVon(it) })
                item(key = "qz-zeit-$z", contentType = "qz-kopf") {
                    PunktText(
                        listOfNotNull(S.qzZeit(z.ordinal), gemeinsam?.let { uhrKurz(it, qz.first) }).joinToString(PUNKT),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
                    )
                }
                itemsIndexed(g, key = { _, it -> "qz-" + it.symbol }, contentType = { _, _ -> "termin" }) { zi, e ->
                    MitTrenner(zi > 0) { TerminZeile(e, uhr = if (gemeinsam == null) uhrKurz(uhrzeitVon(e), qz.first) else null) { zahlenBlatt = e } }
                }
            }
        }

        // Dividenden (5.95): die Ex-Tage des naechsten Handelstags (bekannte oder alle, wie gewaehlt), die ganze Woche auf eigener Seite
        item(key = "dividenden") { DividendenAbschnitt(state, tag, onOpen, oeffnen, hinweisZeigen = false) }
        // Wirtschaftstermine stehen mit ihrer Wirkung im Ausblick
        item(key = "wirtschaft-weg") { NavRow(S.nkWiTitel, S.maerkteAusblick) { oeffnen("$MAERKTE_ROUTE/ausblick/wirtschaft") } }
        item(key = "bewegungen-ende") { Spacer(Modifier.height(40.dp)) }
    }
    zahlenBlatt?.let { QuartalsUeberblickBlatt(state, it, eigeneSymbole, onDismiss = { zahlenBlatt = null }, onOpen = onOpen) }
}

// Kandidaten fuer die groessten Bewegungen (seit 5.92): alle Aktien des Katalogs und die je 25 groessten Gewinner und
// Verlierer des US-Markts laut Yahoo, nur mit nennenswertem Umsatz (siehe movers). Symbol, Name, Kurs.
@Composable
internal fun rememberBewegungen(state: AppState): List<Triple<String, String, app.tryfolio.data.Quote>> {
    val catalog = rememberCatalog()
    var yahoo by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) { yahoo = runCatching { state.yahooBewegungen() }.getOrDefault(emptyList()) }
    val katalog = remember(catalog) { catalog?.aktien?.map { it.s }.orEmpty() }
    val snapshot = rememberSnapshot(state, remember(katalog, yahoo) { (katalog + yahoo).distinct() })
    // [Rollen] Der Katalog hat tausende Aktien: Filtern und Mischen laeuft bei jeder Kursmeldung, daher im Hintergrund
    // (bis dahin bleibt die letzte Liste stehen) statt im Aufbau der Seite
    val ergebnis by androidx.compose.runtime.produceState(emptyList<Triple<String, String, app.tryfolio.data.Quote>>(), snapshot, catalog, yahoo) {
        value = withContext(Dispatchers.Default) {
            val stocks = catalog?.aktien.orEmpty()
            val bekannt = stocks.mapTo(HashSet()) { it.s }
            val ausKatalog = movers(snapshot, stocks).map { (st, q) -> Triple(st.s, st.n, q) }
            val extra = yahoo.filter { it !in bekannt }.mapNotNull { s ->
                snapshot[s]?.takeIf { it.prevClose > 0 && it.price > 0 && it.price * it.volume >= 2_000_000.0 && app.tryfolio.engine.BewegungenStand.frisch(it, System.currentTimeMillis()) }?.let { Triple(s, it.name.ifBlank { s }, it) }
            }
            ausKatalog + extra
        }
    }
    return ergebnis
}
