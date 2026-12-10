package app.tryfolio.ui

import app.tryfolio.plattform.mausWischen
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import app.tryfolio.plattform.horizontalScrollMaus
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

// Schlagzeilen aus freien Feeds. Die Reiter sind die Anbieter, man wischt zwischen ihnen. Anbieter mit mehreren
// Feeds haben Unterkategorien. Die Reiter nennen die Zahl neuer Schlagzeilen seit dem letzten Besuch. Wichtige
// Meldungen (Rss.wichtige) tragen links eine Markierung und ihre Uhrzeit. Die Seite laedt beim Oeffnen neu und danach
// jede Minute. Nachrichten zu einzelnen Werten stehen auf deren Wertpapierseite.
@Composable
fun NewsScreen(
    state: AppState, onBack: () -> Unit, onZugaenge: () -> Unit = {}, onRueckblick: () -> Unit = {},
    // Seite einer Aktie aus der Einordnung (5.94)
    onOpen: (String) -> Unit = {},
    // Aus einer Mitteilung: diese Schlagzeile gleich oeffnen (WidgetZiel.nachrichtKennung)
    startKennung: String? = null,
    // Aus einer Sammelmitteilung: Marke der gespeicherten Schlagzeilen (WidgetZiel.sammel), das Blatt zeigt alle
    startSammel: String? = null,
    onMitteilungen: () -> Unit = {},
    // Verweise auf andere Seiten (Reiter „Trump“: Truth-Seite, Praesidialdokumente)
    oeffnen: (String) -> Unit = {},
    // Aus der Zeile "Nachrichten" in den Trends: Kennung der Branche oder des Themas (NewsBranchen.THEMEN), die Liste startet unter "Alle"
    startBranche: String? = null,
) {
    val standRoh by state.news.stand.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    // Schalter „Promo ausblenden“ (ab Werk aus): Werbung und Kauflisten fehlen in allen Listen, der Zaehler steht im Quellenblatt
    val stand = remember(standRoh, settings.newsPromoAus) {
        if (settings.newsPromoAus) standRoh.copy(eintraege = standRoh.eintraege.filterNot { app.tryfolio.market.Wichtig.promo(it) }) else standRoh
    }
    val scope = rememberCoroutineScope()
    val signal = LocalSignal.current

    // Was vor diesem Besuch ungelesen war, behaelt seinen Punkt, bis die Seite geschlossen wird.
    val gelesenBis = remember { settings.newsGelesenBis }
    var suche by rememberSaveable { mutableStateOf<String?>(null) }
    var quellenBlatt by rememberBlattOffen("NewsScreen:quellenBlatt#1")
    // Blatt eines eigenen Feeds: null zu, "" neu anlegen, sonst Kennung (5.96)
    var feedEditor by remember { mutableStateOf<String?>(null) }
    var offen by remember { mutableStateOf<Rss.Eintrag?>(null) }
    // Schlagzeile aus der Mitteilung oeffnen, sobald sie geladen ist (einmal)
    var startErledigt by rememberSaveable(startKennung) { mutableStateOf(startKennung == null) }
    // Sammelmitteilung: mehrere Kennungen, die Schlagzeilen stehen dann in einem Blatt zur Auswahl
    val startKennungen = remember(startKennung) { startKennung?.split(',')?.filter { it.isNotBlank() }.orEmpty() }
    var sammlung by remember { mutableStateOf<List<Rss.Eintrag>?>(null) }
    // Neue Sammelmitteilungen: die Schlagzeilen liegen unter der Marke gespeichert, das Blatt steht sofort da, ohne auf die Feeds zu warten
    var sammelErledigt by rememberSaveable(startSammel) { mutableStateOf(startSammel == null) }
    LaunchedEffect(startSammel) {
        if (sammelErledigt || startSammel == null) return@LaunchedEffect
        sammelErledigt = true
        state.newsSammelLesen(startSammel).takeIf { it.isNotEmpty() }?.let { sammlung = it }
    }
    LaunchedEffect(stand.eintraege, startKennung) {
        if (startErledigt) return@LaunchedEffect
        if (startKennungen.size > 1) {
            val treffer = startKennungen.mapNotNull { k -> stand.eintraege.firstOrNull { app.tryfolio.data.WidgetZiel.nachrichtKennung(it.id) == k } }
            // Alle da: sofort zeigen. Sonst eine Weile auf den Abruf warten und dann zeigen, was vorliegt.
            if (treffer.size == startKennungen.size) { sammlung = treffer; startErledigt = true; return@LaunchedEffect }
            if (treffer.isNotEmpty()) {
                delay(6_000L)
                if (!startErledigt) { sammlung = treffer; startErledigt = true }
            }
            return@LaunchedEffect
        }
        stand.eintraege.firstOrNull { app.tryfolio.data.WidgetZiel.nachrichtKennung(it.id) == startKennung }?.let {
            offen = it
            startErledigt = true
        }
    }
    val gemerkt = remember(settings.newsGemerkt) { state.newsGemerkt(settings) }
    val gemerktIds = remember(gemerkt) { gemerkt.mapTo(HashSet()) { it.id } }
    val quellen = remember(settings.newsAus, settings.newsEigene, settings.sprache, settings.newsFeedKategorien, settings.newsNurEnglisch) { state.newsQuellen(settings) }
    val feeds = remember(settings.newsFeedKategorien) { state.newsFeeds(settings) }
    // Zugaenge der eigenen Feeds bilden keinen Anbieter-Reiter
    val tabQuellen = remember(quellen) { quellen.filterNot { EigenerFeed.istZugang(it) } }

    LaunchedEffect(Unit) {
        state.newsGelesen()
        runCatching { state.newsLaden(neu = stand.geladenAm < System.currentTimeMillis() - 60_000L) }
        while (true) {
            delay(60_000L)
            runCatching { state.newsLaden() }
        }
    }

    // Anbieter mit mindestens einem eingeschalteten Feed, „Gemerkt“ nur mit Gemerktem. Nach den eigenen Feeds
    // „Wichtigste“, „Depot“, „Alle“ und „Gemerkt“, danach die Anbieter (5.95).
    val hatGemerkt = gemerkt.isNotEmpty()
    val reiter = remember(hatGemerkt, tabQuellen) {
        val vorne = listOf(Rss.Anbieter.WICHTIG, Rss.Anbieter.DEPOT, Rss.Anbieter.ALLE, Rss.Anbieter.GEMERKT)
        (vorne + Rss.Anbieter.entries.filter { it !in vorne }).filter { a ->
            when (a) {
                Rss.Anbieter.ALLE, Rss.Anbieter.WICHTIG, Rss.Anbieter.DEPOT -> true
                Rss.Anbieter.GEMERKT -> hatGemerkt
                // Dienste mit eigenem Schluessel stehen immer da. Ohne Schluessel zeigt der Reiter, wie man ihn eintraegt.
                Rss.Anbieter.GUARDIAN, Rss.Anbieter.FINNHUB, Rss.Anbieter.ALPHAVANTAGE -> true
                else -> tabQuellen.any { it.anbieter == a }
            }
        }
    }
    // Start aus den Trends (startBranche): Reiter "Alle" und eine neue Seitenverwaltung ohne gemerkte Seite des letzten Besuchs;
    // sonst bleibt der gemerkte Reiter
    val gewaehltZustand = if (startBranche != null) remember { mutableStateOf(Rss.Anbieter.ALLE.name) } else rememberSaveable { mutableStateOf(Rss.Anbieter.WICHTIG.name) }
    var gewaehlt by gewaehltZustand
    // Eigene Feeds stehen als eigene Reiter ganz vorne, in der Reihenfolge des Anlegens (5.97); geoeffnet wird der gewaehlte Reiter, anfangs „Wichtigste“
    val gesamt = reiter.size + feeds.size
    val name: (Int) -> String = { i -> feeds.getOrNull(i)?.let { "feed:" + it.kennung } ?: reiter.getOrNull(i - feeds.size)?.name ?: i.toString() }
    val startSeite = (0 until gesamt).firstOrNull { name(it) == gewaehlt } ?: 0
    val gesamtAktuell = androidx.compose.runtime.rememberUpdatedState(gesamt)
    val pager = if (startBranche != null) remember { androidx.compose.foundation.pager.PagerState(startSeite, 0f) { gesamtAktuell.value } }
        else rememberPagerState(initialPage = startSeite) { gesamt }
    // Der gewaehlte Reiter bleibt, auch wenn Reiter dazukommen oder wegfallen.
    // Der Sammler liest immer die aktuelle Reiterliste, auch nach Anlegen oder Loeschen eines eigenen Feeds.
    val namen = remember(reiter, feeds) { List(gesamt) { name(it) } }
    val namenAktuell = androidx.compose.runtime.rememberUpdatedState(namen)
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { i -> namenAktuell.value.getOrNull(i)?.let { gewaehlt = it } } }
    LaunchedEffect(namen) {
        val i = namen.indexOf(gewaehlt).coerceAtLeast(0)
        if (i != pager.currentPage) pager.scrollToPage(i)
    }
    // null = alle Feeds des Anbieters
    val unterWahl = remember { mutableStateMapOf<Rss.Anbieter, String>() }
    // Aufgeklappte Dubletten-Gruppen je Hauptmeldung (0.84)
    val faltungOffen = remember { mutableStateMapOf<String, Boolean>() }

    val zone = remember { ZoneId.systemDefault() }
    val heute = remember(zone, stand.geladenAm) { LocalDate.now(zone) }
    // Wichtige Schlagzeilen: Punkte je Ereignis, Zuschlag fuer Werte aus Depot und Merkliste.
    val konto by state.account.collectAsStateWithLifecycle()
    val depot = remember(konto.positions, konto.watchlist) {
        app.tryfolio.market.Wichtig.depotBegriffe(
            konto.positions.map { it.name } + konto.watchlist.mapNotNull { app.tryfolio.market.Symbols.find(it)?.name },
            konto.positions.map { it.symbol } + konto.watchlist,
        )
    }
    var wichtige by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Themen des Reiters „Wichtigste“: je Geschichte eine Zeile, die Kategorien im Wechsel (engine/WichtigThemen)
    var themen by remember { mutableStateOf<List<app.tryfolio.engine.WichtigThemen.Thema>>(emptyList()) }
    // Erst nach der ersten Auswahl zeigt der Reiter „Wichtigste“ einen leeren Hinweis, vorher „Lädt …“
    var wichtigeFertig by remember { mutableStateOf(false) }
    val nurEnglisch = settings.wichtigNurEnglisch
    // Unterkategorie „Durchbrüche“ im Reiter „Wichtigste“: Meldungen der Themen aus Maerkte, Trends, eingeklappt
    var durchbruchMeldungen by remember { mutableStateOf(state.durchbruecheStand()) }
    var durchbruchOffen by rememberSaveable { mutableStateOf(false) }
    var durchbruchGruppe by rememberSaveable { mutableStateOf<String?>(null) }
    val deutschAbruf = settings.sprache == app.tryfolio.data.Lang.DE
    // Solange der erste Abruf laeuft, steht eine Ladezeile statt nichts
    var durchbruchFertig by remember { mutableStateOf(state.durchbruecheStand() != null) }
    LaunchedEffect(deutschAbruf) {
        app.tryfolio.market.ohneAbbruch { state.durchbrueche() }.getOrNull()?.let { durchbruchMeldungen = it }
        durchbruchFertig = true
    }
    val durchbruchTeil = remember(durchbruchMeldungen) { app.tryfolio.engine.WichtigThemen.durchbrueche(durchbruchMeldungen, System.currentTimeMillis()) }
    LaunchedEffect(stand.eintraege, depot, nurEnglisch) {
        val neu = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            app.tryfolio.engine.WichtigThemen.themen(stand.eintraege, depot, nurEnglisch)
        }
        themen = neu
        wichtige = neu.mapTo(HashSet()) { it.kopf.id }
        if (stand.eintraege.isNotEmpty()) wichtigeFertig = true
    }
    // Eintraege je eigenem Feed aus allen Schlagzeilen (5.96)
    val feedEintraege = remember(stand.eintraege, feeds, quellen) { feeds.associate { it.kennung to EigenerFeed.eintraege(stand.eintraege, it, quellen) } }
    // Jeder Reiter hat seine eigene Liste. Nach unten wegwischen, wenn die Liste oben steht.
    val listen = remember(gesamt) { List(gesamt) { LazyListState() } }
    val dismiss = rememberSwipeDownDismiss(onBack)
    // Art der Schlagzeile und Mindestbewegung der genannten Aktie
    var artWahl by rememberSaveable { mutableStateOf<String?>(null) }
    var kursAb by rememberSaveable { mutableStateOf(0) }
    // Themen-Marke als Filter (0.81)
    var themaWahl by rememberSaveable { mutableStateOf<String?>(null) }
    val thema = themaVon(themaWahl)
    // Kategorie der Themen im Reiter Wichtigste (0.88)
    var katWahl by rememberSaveable { mutableStateOf<String?>(null) }
    val kat = app.tryfolio.engine.NewsFilterPillen.katVon(katWahl)
    // Branche oder Thema (0.86), zum Start aus den Trends
    val brancheZustand = if (startBranche != null) remember { mutableStateOf(startBranche.takeIf { app.tryfolio.engine.NewsBranchen.thema(it) != null }) }
        else rememberSaveable { mutableStateOf<String?>(null) }
    var brancheWahl by brancheZustand
    // Nach einer neuen Filterwahl beginnt die Liste oben (sonst steht sie mitten im Verlauf, die oberste Zeile angeschnitten)
    LaunchedEffect(artWahl, themaWahl, kursAb, brancheWahl, katWahl) { listen.forEach { runCatching { it.scrollToItem(0) } } }
    // Reiter „Depot“ (0.77): Nachrichten je Wert aus dem Depot, erst geladen, wenn der Reiter offen ist
    val depotPositionen = remember(konto.positions) { konto.positions.filter { !it.isDerivative && !it.isKnockedOut } }
    val depotNur = remember(depotPositionen) {
        app.tryfolio.market.Wichtig.depotBegriffe(depotPositionen.map { it.name }, depotPositionen.map { it.symbol })
    }
    var depotJeWert by remember { mutableStateOf<List<Rss.Eintrag>>(emptyList()) }
    var depotGeladen by remember { mutableStateOf(false) }
    val depotOffen = namen.getOrNull(pager.currentPage) == Rss.Anbieter.DEPOT.name
    LaunchedEffect(depotOffen, depotPositionen) {
        if (!depotOffen) return@LaunchedEffect
        depotJeWert = if (depotPositionen.isEmpty()) emptyList() else runCatching { state.depotNachrichten() }.getOrDefault(emptyList())
        // Ohne eine einzige Schlagzeile (Abruf gerade gescheitert) ein zweiter Versuch nach kurzer Pause, bevor "keine Schlagzeilen" steht
        if (depotJeWert.isEmpty() && depotPositionen.isNotEmpty()) {
            kotlinx.coroutines.delay(5_000)
            depotJeWert = runCatching { state.depotNachrichten() }.getOrDefault(emptyList())
        }
        depotGeladen = true
    }
    val depotStufenSymbole = remember(depotPositionen) {
        depotPositionen.map { it.symbol }.distinct().filter { Symbols.typeOf(it) == app.tryfolio.data.AssetType.STOCK }.take(30)
    }
    // Aeltere Schlagzeilen der Arten Zahlen, Analyst, Uebernahme und Kapitalmassnahme (0.77), je Art einmal geholt
    val archivArt = remember(artWahl) {
        artWahl?.let { runCatching { app.tryfolio.engine.NachrichtArt.Art.valueOf(it) }.getOrNull() }
            ?.takeIf { it in app.tryfolio.engine.NachrichtenListe.ARCHIV_ARTEN }
    }
    var archiv by remember { mutableStateOf<Map<app.tryfolio.engine.NachrichtArt.Art, List<Rss.Eintrag>>>(emptyMap()) }
    // Gibt der Nutzer die Zustimmung zu Google News, laden Archiv und Branche gleich neu (0.89)
    val googleAusWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    val googleAus = app.tryfolio.engine.QuelleLeer.googleNewsAus().also { googleAusWahl.size }
    LaunchedEffect(archivArt, settings.sprache, googleAus) {
        val a = archivArt ?: return@LaunchedEffect
        archiv = archiv + (a to runCatching { state.newsArchiv(a) }.getOrDefault(emptyList()))
    }
    val archivLaedt = archivArt != null && archivArt !in archiv
    val archivListe = archivArt?.let { archiv[it] }.orEmpty()
    // Aeltere Schlagzeilen zur gewaehlten Branche (Google News, eine Stunde gemerkt); nur unter "Alle"
    var brancheExtra by remember { mutableStateOf<List<Rss.Eintrag>>(emptyList()) }
    // Kennung der Branche, deren Abruf gerade laeuft (ein abgebrochener Abruf setzt den Zustand der neuen Wahl nicht zurueck)
    var brancheLaedtFuer by remember { mutableStateOf<String?>(null) }
    val brancheLaedt = brancheWahl != null && brancheLaedtFuer == brancheWahl
    LaunchedEffect(brancheWahl, settings.sprache, googleAus) {
        brancheExtra = emptyList()
        val id = brancheWahl ?: return@LaunchedEffect
        if (app.tryfolio.engine.Quellenwahl.nutzerAus(app.tryfolio.engine.Quellenrang.Q.GOOGLENEWS)) return@LaunchedEffect
        brancheLaedtFuer = id
        try {
            brancheExtra = try { app.tryfolio.market.BrancheNachrichten.holen(id, deutschAbruf) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        } finally {
            if (brancheLaedtFuer == id) brancheLaedtFuer = null
        }
    }
    // Zuordnung der Schlagzeilen zu Branchen, im Hintergrund, nur mit gewaehlter Branche
    val brancheListe = remember(stand.eintraege, gemerkt, depotJeWert, archivListe, brancheExtra, brancheWahl) {
        if (brancheWahl == null) emptyList() else (stand.eintraege + gemerkt + depotJeWert + archivListe + brancheExtra).distinctBy { it.id }
    }
    val brancheZuordnung = rememberBrancheZuordnung(brancheWahl != null, brancheListe)
    // Die Koepfe des Reiters Wichtigste kommen immer dazu, auch wenn sie nicht zu den juengsten gehoeren (Kurszeile, Symbol)
    val wichtigeEintraege = remember(stand.eintraege, wichtige) { stand.eintraege.filter { it.id in wichtige } }
    val infos = rememberNewsInfos(stand.eintraege, remember(archivListe, depotJeWert, wichtigeEintraege) { archivListe + depotJeWert + wichtigeEintraege })
    val infoKurse = rememberSnapshot(state, remember(infos) { infos.values.mapNotNull { it.symbol }.distinct() })

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { listen.getOrNull(pager.currentPage)?.canScrollBackward != true },
    ) {
        ScreenHeader(S.news, null, onBack, trailing = {
            // Eigenen Feed anlegen (5.96)
            NewsSymbol(S.feedErstellen, state, { feedEditor = "" }) { Icon(Icons.Filled.Add, S.feedErstellen) }
            // Gesammelte Tages- und Wochenrueckblicke.
            NewsSymbol(S.rbTitel, state, onRueckblick) { Icon(ZeitungIcon, S.rbTitel) }
            NewsSymbol(S.newsSearch, state, { suche = if (suche == null) "" else null }) {
                Icon(if (suche == null) Icons.Filled.Search else Icons.Filled.Close, S.newsSearch)
            }
            NewsSymbol(S.refreshNow, state, { scope.launch { runCatching { state.newsLaden(neu = true) }; state.showToast(if (state.market.ohneVerbindung()) app.tryfolio.i18n.Runde12Texte.t("news.netz") else app.tryfolio.i18n.Runde10aTexte.t("news.aktuell", Fmt.time(System.currentTimeMillis()))) } }) {
                if (stand.laedt) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.Filled.Refresh, S.refreshNow)
            }
            NewsSymbol(S.newsSources, state, { quellenBlatt = true }) { Icon(Icons.Filled.Tune, S.newsSources) }
        })
        // Gespeicherter Stand vom letzten Start: seine Zeit steht dort, bis der Abruf neue Schlagzeilen bringt oder
        // ausbleibt. Die Zeile hat immer dieselbe Hoehe, damit nichts springt.
        Text(
            if (stand.gespeichert) standText(stand.geladenAm) else "",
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
        // Langes Druecken auf einen Reiter legt das News-Widget mit diesem Inhalt an (nur Android)
        val wm = rememberReiterWidgetMenue(state) { i ->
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
        MitlaufendeReiter(
            anzahl = gesamt,
            pager = pager,
            langDruecken = wm.langDruecken,
            menue = { i -> wm.menue(i) },
            titel = { i -> feeds.getOrNull(i)?.name ?: reiter.getOrNull(i - feeds.size)?.let { S.newsAnbieter(it) } ?: "" },
            modifier = Modifier.padding(vertical = 12.dp),
            zusatz = { i ->
                // Der Zaehler nennt ungelesene Meldungen, nicht Treffer: waehrend einer Suche steht er nicht da, damit er nie von der Liste abweicht
                if (!suche.isNullOrBlank()) null else ungelesen.getOrNull(i)
            },
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().mausWischen(pager), beyondViewportPageCount = 1, key = { name(it) }) { seite ->
            val feed = feeds.getOrNull(seite)
            val anbieter: Rss.Anbieter? = if (feed != null) null else reiter.getOrElse(seite - feeds.size) { Rss.Anbieter.ALLE }
            val unterkategorien = remember(anbieter, tabQuellen) {
                if (anbieter == null || anbieter == Rss.Anbieter.ALLE || anbieter == Rss.Anbieter.WICHTIG || anbieter == Rss.Anbieter.DEPOT || anbieter == Rss.Anbieter.GEMERKT) emptyList() else Rss.unterkategorien(anbieter, tabQuellen)
            }
            val unter = anbieter?.let { a -> unterWahl[a]?.takeIf { u -> unterkategorien.any { it.unter == u } } }
            val basis = remember(feed, anbieter, feedEintraege, gemerkt, stand.eintraege, tabQuellen, wichtige, depotJeWert, depotNur, archivListe, brancheExtra, unter) {
                when {
                    feed != null -> feedEintraege[feed.kennung].orEmpty()
                    anbieter == Rss.Anbieter.GEMERKT -> gemerkt
                    // Nur die wichtigsten (5.94): die markierten Schlagzeilen aus „Alle“
                    anbieter == Rss.Anbieter.WICHTIG -> Rss.filter(stand.eintraege, Rss.Anbieter.ALLE, tabQuellen).filter { it.id in wichtige }
                    // Depot: Schlagzeilen, die einen Depotwert nennen, dazu die Nachrichten je Wert und die passenden aelteren
                    anbieter == Rss.Anbieter.DEPOT -> app.tryfolio.engine.NachrichtenListe.depotListe(
                        stand.eintraege,
                        depotJeWert + archivListe.filter { app.tryfolio.engine.NachrichtenListe.imDepot(it.titel, depotNur) },
                        depotNur, System.currentTimeMillis(),
                    )
                    // Alle mit den aelteren Schlagzeilen der gewaehlten Art
                    anbieter == Rss.Anbieter.ALLE && (archivListe.isNotEmpty() || brancheExtra.isNotEmpty()) -> Rss.zusammen(
                        listOf(Rss.filter(stand.eintraege, Rss.Anbieter.ALLE, tabQuellen), archivListe, brancheExtra),
                        System.currentTimeMillis(), app.tryfolio.engine.NachrichtenListe.ARCHIV_TAGE,
                    )
                    else -> Rss.filter(stand.eintraege, anbieter ?: Rss.Anbieter.ALLE, tabQuellen, unter)
                }
            }
            // 5.95: derStandard nimmt hoechstens ein Drittel jeder Ansicht ein, die Grenze greift nach der Suche (Rss.drittel)
            val gezeigtRoh = remember(basis, suche) { Rss.drittel(Rss.suche(basis, suche.orEmpty())) }
            val gezeigt = remember(gezeigtRoh, artWahl, kursAb, infos, infoKurse, thema, brancheWahl, brancheZuordnung) {
                newsBrancheFilter(
                    newsThemaFilter(newsFilter(gezeigtRoh, artWahl?.let { runCatching { app.tryfolio.engine.NachrichtArt.Art.valueOf(it) }.getOrNull() }, kursAb, infos, infoKurse), thema),
                    brancheWahl, brancheZuordnung,
                )
            }
            val gefaltet = remember(gezeigt, anbieter) {
                if (anbieter == Rss.Anbieter.WICHTIG || anbieter == Rss.Anbieter.GEMERKT) gezeigt.map { app.tryfolio.engine.NewsFaltung084.Gefaltet(it) }
                else app.tryfolio.engine.NewsFaltung084.falten(gezeigt)
            }
            val nachTag = remember(gefaltet) { gefaltet.groupBy { g -> if (g.haupt.zeit > 0) Instant.ofEpochMilli(g.haupt.zeit).atZone(zone).toLocalDate() else null } }
            // „Wichtigste“: die gezeigten Schlagzeilen als Themen, neueste zuerst (die Uhrzeit steht an der Zeile)
            val themenZeilenAlle = remember(themen, gezeigt, anbieter) {
                if (anbieter != Rss.Anbieter.WICHTIG) emptyList()
                else gezeigt.mapTo(HashSet()) { it.id }.let { ids -> themen.filter { it.kopf.id in ids }.sortedByDescending { it.kopf.zeit } }
            }
            val themenZeilen = remember(themenZeilenAlle, kat) { app.tryfolio.engine.NewsFilterPillen.nachKategorie(themenZeilenAlle, kat) }
            // Pillen der Themen (0.88): nur Themen, die in der Liste dieses Reiters vorkommen, haeufigste zuerst; gezaehlt im Hintergrund
            val themenZaehlung by androidx.compose.runtime.produceState(emptyMap<app.tryfolio.engine.NewsThemen.Thema, Int>(), gezeigtRoh) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    app.tryfolio.engine.NewsFilterPillen.zaehlen(gezeigtRoh.map { NewsThemenCache.von(it) })
                }
            }
            val themenPillen = remember(themenZaehlung, thema) { app.tryfolio.engine.NewsFilterPillen.themen(themenZaehlung, thema) }
            val katPillen = remember(themenZeilenAlle, kat) { app.tryfolio.engine.NewsFilterPillen.kategorien(themenZeilenAlle.map { it.kat }.toSet(), kat) }
            val deutschSeite = settings.sprache == app.tryfolio.data.Lang.DE
            // Filterleiste je Seite (0.84): sie wischt mit ihrer Seite mit, statt mitten im Wischen zu erscheinen oder zu
            // verschwinden. Bei Diensten mit eigenem Schluessel, den es noch nicht gibt, hat sie nichts zu filtern.
            val ohneSchluessel = anbieter in setOf(Rss.Anbieter.GUARDIAN, Rss.Anbieter.FINNHUB, Rss.Anbieter.ALPHAVANTAGE) && tabQuellen.none { it.anbieter == anbieter }
            Column(Modifier.fillMaxSize()) {
            if (!ohneSchluessel) NewsArtenLeiste(
                artWahl?.let { runCatching { app.tryfolio.engine.NachrichtArt.Art.valueOf(it) }.getOrNull() }, kursAb,
                onArt = { artWahl = it?.name }, onKurs = { kursAb = it },
                thema = thema, onThema = { themaWahl = it?.name }, themenListe = themenPillen,
                kategorien = katPillen, kat = if (anbieter == Rss.Anbieter.WICHTIG) kat else null,
                onKat = if (anbieter == Rss.Anbieter.WICHTIG) { { katWahl = it?.name } } else null,
                branche = brancheWahl, brancheEintraege = stand.eintraege, onBranche = { brancheWahl = it },
            )
            LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listen.getOrElse(seite) { rememberLazyListState() }) {
                // Kopf des eigenen Feeds: Quellennamen und Stift zum Bearbeiten (5.96)
                if (feed != null) {
                    item(key = "feed-kopf") {
                        FeedKopf(feed, quellen, settings.sprache == app.tryfolio.data.Lang.DE) { feedEditor = feed.kennung }
                    }
                }
                // Nur wenn der Anbieter mehr als einen Feed hat. Eigene Feeds haben keine Unterkategorien.
                if (unterkategorien.size > 1 && anbieter != null) {
                    item(key = "unter") {
                        val chipRoll = rememberScrollState()
                        Row(
                            Modifier.fillMaxWidth().randVerlauf(chipRoll).horizontalScrollMaus(chipRoll).padding(horizontal = 20.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Chip(S.all, active = unter == null) { unterWahl.remove(anbieter) }
                            unterkategorien.forEach { q ->
                                Chip(unterName(q), active = unter == q.unter) { unterWahl[anbieter] = q.unter }
                            }
                        }
                    }
                }
                // Dienste mit eigenem Schluessel: Hinweis ohne Schluessel, Meldung des Anbieters, Verbrauch.
                val dienst = when (anbieter) {
                    Rss.Anbieter.GUARDIAN -> Rss.Art.GUARDIAN
                    Rss.Anbieter.FINNHUB -> Rss.Art.FINNHUB
                    Rss.Anbieter.ALPHAVANTAGE -> Rss.Art.ALPHAVANTAGE
                    else -> null
                }
                if (dienst != null && anbieter != null) {
                    val mitSchluessel = tabQuellen.any { it.anbieter == anbieter }
                    item(key = "dienst") {
                        DienstHinweis(state, dienst, S.newsAnbieter(anbieter), mitSchluessel, stand.meldungen[dienst.gruppe], onZugaenge)
                    }
                    if (!mitSchluessel) return@LazyColumn
                }
                // Google News abgeschaltet: die Meldungen darunter sind gemerkt, der Hinweis fuehrt zu den Datenquellen
                // Yahoo abgeschaltet: "Alle", "Wichtig" und der Reiter Yahoo bekommen weniger Meldungen, der Hinweis steht dabei
                if (anbieter == null || anbieter == Rss.Anbieter.ALLE || anbieter == Rss.Anbieter.WICHTIG || anbieter == Rss.Anbieter.YAHOO || anbieter == Rss.Anbieter.DEPOT)
                    item(key = "yahoo-aus") { QuellenAusHinweis(listOf(app.tryfolio.engine.Quellenrang.Q.YAHOO), oeffnen) }
                // Aeltere Schlagzeilen zu Art oder Branche kommen aus der Suche bei Google News: ohne Zustimmung steht derselbe Hinweis
                if ((anbieter == null || anbieter == Rss.Anbieter.ALLE || anbieter == Rss.Anbieter.DEPOT) && (archivArt != null || brancheWahl != null) && googleAus)
                    item(key = "quelle-aus-suche") { QuellenAusHinweis(listOf(app.tryfolio.engine.Quellenrang.Q.GOOGLENEWS), oeffnen) }
                // Feeds ueber Google News (Barron's, Zacks, Kitco, AP) in anderen Reitern: derselbe Hinweis
                if (anbieter == Rss.Anbieter.GOOGLE || (anbieter != null && anbieter != Rss.Anbieter.REUTERS && quellen.any { it.anbieter == anbieter && it.google })) item(key = "quelle-aus") { QuellenAusHinweis(listOf(app.tryfolio.engine.Quellenrang.Q.GOOGLENEWS), oeffnen) }
                if (anbieter == Rss.Anbieter.DEPOT && depotStufenSymbole.isNotEmpty()) {
                    item(key = "depot-stufen") { DepotStufen(state, depotStufenSymbole, onOpen) }
                }
                if (anbieter == Rss.Anbieter.TRUMP) {
                    // [0.83] Keine Hinweiszeile mehr unter den Verweisen: die Luft zwischen Truth Social und den Beitraegen entfaellt
                    item(key = "trump-verweise") { TrumpVerweise(oeffnen) }
                }
                if (anbieter == Rss.Anbieter.WICHTIG && durchbruchTeil == null && !durchbruchFertig && suche.isNullOrBlank() && artWahl == null && kursAb == 0 && thema == null && brancheWahl == null && kat == null) {
                    item(key = "durchbrueche-laedt") {
                        Text(
                            app.tryfolio.i18n.Runde10aTexte.t("news.durchLaedt"), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                }
                // Durchbrüche als Unterkategorie von „Wichtigste“, nur ohne Suche und ohne Filter der Schlagzeilen
                if (anbieter == Rss.Anbieter.WICHTIG && durchbruchTeil != null && suche.isNullOrBlank() && artWahl == null && kursAb == 0 && thema == null && brancheWahl == null && kat == null) {
                    wichtigDurchbrueche(
                        durchbruchTeil, deutschSeite, System.currentTimeMillis(), durchbruchOffen, durchbruchGruppe,
                        onOffen = { durchbruchOffen = !durchbruchOffen },
                        onGruppe = { g -> durchbruchGruppe = if (durchbruchGruppe == g) null else g },
                        onArtikel = { offen = it },
                        onThema = { t -> oeffnen(app.tryfolio.engine.WichtigThemen.wegZumThema(t)) },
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
                                brancheWahl != null && (brancheLaedt || !brancheZuordnung.fertig(brancheListe)) -> S.newsLoading
                                brancheWahl != null -> app.tryfolio.i18n.NewsBranchenTexte.t("bn.leer", brancheName(brancheWahl.orEmpty(), deutschSeite))
                                // Ein gewaehlter Filter (Art, Thema, Mindestbewegung) bleibt beim Reiterwechsel stehen: er wird genannt
                                artWahl != null || themaWahl != null || kursAb > 0 || (kat != null && anbieter == Rss.Anbieter.WICHTIG) -> app.tryfolio.i18n.Runde10aTexte.t("news.leerFilter")
                                else -> S.newsEmpty
                            },
                        )
                    }
                }
                if (anbieter == Rss.Anbieter.WICHTIG) {
                    itemsIndexed(themenZeilen, key = { _, th -> "t-${th.kopf.id}" }, contentType = { _, _ -> "thema" }) { i, th ->
                        if (i > 0) Trennlinie()
                        NewsZeile(
                            th.kopf,
                            art = infos[th.kopf.id]?.arten?.firstOrNull(),
                            artSymbol = infos[th.kopf.id]?.symbol,
                            artAenderung = infos[th.kopf.id]?.symbol?.let { s -> infoKurse[s]?.heutePct(System.currentTimeMillis()) },
                            themen = NewsThemenCache.von(th.kopf), themaGewaehlt = thema, onThema = { themaWahl = if (thema == it) null else it.name },
                            wichtig = true,
                            gemerkt = th.kopf.id in gemerktIds,
                            linkFarbe = signal.link,
                            onMerken = { state.newsMerken(th.kopf) },
                            // Farbige Kategorie nur auf Wunsch (Einstellung, 0.79); Standard schlicht wie vorher
                            etikett = if (settings.newsWichtigFarbig) WichtigTexte.kat(deutschSeite, th.kat) to app.tryfolio.ui.Kategorie.farbe(th.kat.ordinal) else null,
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
                    // Duenne Linie zwischen den Nachrichten eines Tages (5.92)
                    itemsIndexed(eintraege, key = { _, g -> "n-${g.haupt.id}" }, contentType = { _, g -> if (g.weitere.isEmpty()) "news" else "news-gefaltet" }) { i, g ->
                        val e = g.haupt
                        if (i > 0) Trennlinie()
                        val info = infos[e.id]
                        NewsZeile(
                            e,
                            art = info?.arten?.firstOrNull(),
                            artSymbol = info?.symbol,
                            artAenderung = info?.symbol?.let { s -> infoKurse[s]?.heutePct(System.currentTimeMillis()) },
                            themen = NewsThemenCache.von(e), themaGewaehlt = thema, onThema = { themaWahl = if (thema == it) null else it.name },
                            wichtig = e.id in wichtige,
                            gemerkt = e.id in gemerktIds,
                            linkFarbe = signal.link,
                            onMerken = { state.newsMerken(e) },
                            trumpHinweis = anbieter != Rss.Anbieter.TRUMP,
                        ) { offen = e }
                        if (g.weitere.isNotEmpty()) {
                            val offenJetzt = faltungOffen[e.id] == true
                            NewsFaltungWeitere(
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
                // Logo des Guardian (Bedingung der Open Platform: auf derselben Seite wie dessen Inhalte), klein ganz am Ende
                if (gezeigt.any { NachrichtenApis.istGuardian(it.link) }) {
                    item(key = "guardian-logo") { GuardianLogo(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) }
                }
                item { Spacer(Modifier.height(40.dp)) }
            }
            }
        }
    }

    offen?.let { e -> NachrichtBlatt(state, e, onOpen, symbole = listOfNotNull(infos[e.id]?.symbol)) { offen = null } }
    sammlung?.let { l -> SammelBlatt(l, onWahl = { offen = it }, onDismiss = { sammlung = null }) }
    // Mitteilungen aus dem Blatt: das Blatt wartet unter der Seite und steht nach dem Zurueck wieder da
    if (quellenBlatt) WiederkehrBlatt("quellen") { w -> QuellenBlatt(state, onMitteilungen = { w.verlassen(); onMitteilungen() }, onFeedNeu = { feedEditor = "" }, onDismiss = { quellenBlatt = false }) }
    // Nach dem Speichern springt die Seite ueber LaunchedEffect(namen) zum neuen Reiter (5.96)
    feedEditor?.let { k ->
        NewsFeedBlatt(state, feeds.firstOrNull { it.kennung == k }, onGespeichert = { kennung -> gewaehlt = "feed:$kennung" }, onDismiss = { feedEditor = null })
    }
}

// Unter einer Nachricht (5.94): fuer welche Aktie oder welchen Markt sie eher bullish oder bearish ist, eine genannte
// Aktie zum Antippen. Ohne klares Signal nichts.
@Composable
private fun einordnungFuss(titel: String, onOpen: (String) -> Unit): (@Composable () -> Unit)? {
    val katalog = remember { app.tryfolio.market.Catalog.get().aktien.map { it.s to it.n } }
    val liste = remember(titel, katalog) { app.tryfolio.engine.NachrichtEinordnung.einordnen(titel, katalog) }
    if (liste.isEmpty()) return null
    return {
        Column(Modifier.fillMaxWidth()) {
            ZeilenTitel(S.nwEinordnung)
            liste.forEach { e ->
                Row(
                    Modifier.fillMaxWidth().then(if (e.symbol != null) Modifier.clickable { onOpen(e.symbol) } else Modifier).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TendenzZeile(e.lage, Modifier.weight(1f))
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

// Ohne Schluessel Erklaerung und Weg zu den Zugaengen, sonst Meldungen des Anbieters und beim Guardian der Pflichthinweis.
@Composable
private fun DienstHinweis(state: AppState, dienst: Rss.Art, name: String, mitSchluessel: Boolean, meldung: String?, onZugaenge: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.card))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) {
        if (!mitSchluessel) {
            Text(S.newsKeyMissing(name), style = MaterialTheme.typography.bodyMedium)
            AufklappText(S.zgTerms(dienst.gruppe), Modifier.padding(top = 6.dp), flaeche = MaterialTheme.colorScheme.surfaceContainer)
            Text(
                S.newsKeyEnter, style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link,
                modifier = Modifier.padding(top = 8.dp).textKnopf(onClick = onZugaenge),
            )
        } else {
            // Ohne Abrufzaehler. Der Hinweis zum Guardian ist Pflicht.
            if (dienst == Rss.Art.GUARDIAN) Text(S.newsGuardianNote, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (meldung != null) Text(dienstMeldung(meldung), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 4.dp))
        }
    }
}

// „Powered by The Guardian“ ist neben Inhalten der Content API vorgeschrieben.
@Composable
fun GuardianLogo(modifier: Modifier = Modifier) {
    val dunkel = MaterialTheme.colorScheme.background.luminance() < 0.5f
    if (Vorfuehrung.aktiv) {
        Text("Powered by The Guardian", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
        return
    }
    app.tryfolio.plattform.LogoBild(
        if (dunkel) NachrichtenApis.GUARDIAN_LOGO_DUNKEL else NachrichtenApis.GUARDIAN_LOGO_HELL, "Powered by The Guardian",
        modifier.height(24.dp).width(140.dp), androidx.compose.ui.layout.ContentScale.Fit, onSuccess = {}, onError = {},
    )
}

// Blatt zu einer Schlagzeile wie auf der Nachrichtenseite (Guardian, Truth Social, Volltext aus dem Feed, sonst die Seite); auch fuer den Tagesrueckblick.
@Composable
internal fun NachrichtBlatt(state: AppState, e: Rss.Eintrag, onOpen: (String) -> Unit, symbole: List<String> = emptyList(), ohneSymbol: String? = null, onDismiss: () -> Unit) {
    // Wertpapierseite aus dem Blatt: das Blatt wartet unter der Seite und steht nach dem Zurueck wieder mit demselben Artikel da
    WiederkehrBlatt("nachricht-" + e.id) { rueck -> NachrichtBlattInnen(state, e, onOpen, symbole, ohneSymbol, rueck, onDismiss) }
}

@Composable
private fun NachrichtBlattInnen(state: AppState, e: Rss.Eintrag, onOpen: (String) -> Unit, symbole: List<String>, ohneSymbol: String?, rueck: Wiederkehr, onDismiss: () -> Unit) {
    val schliessen = onDismiss
    @Suppress("NAME_SHADOWING")
    val onDismiss: () -> Unit = { rueck.vergessen(); schliessen() }
    val zurAktie: (String) -> Unit = { s -> rueck.verlassen(); onOpen(s) }
    if (NachrichtenApis.istGuardian(e.link)) GuardianBlatt(state, e, symbole, zurAktie) { onDismiss() }
    else if (Rss.Kategorie.TRUMP in e.kategorien) NewsSheet(
        MarketApi.NewsItem(title = e.titel, link = e.link, published = e.zeit, summary = "", source = e.quellenText),
        onDismiss = { onDismiss() },
        symbole = symbole, onOpenSymbol = zurAktie, ohneSymbol = ohneSymbol,
        text = e.zusammenfassung.lines().filter { it.isNotBlank() },
        fuss = if (e.themen.isNotEmpty()) { { Text(S.truthRelevant(e.themen.map { S.truthThema(it) }), style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.warn) } } else null,
    )
    else NewsSheet(
        MarketApi.NewsItem(title = e.titel, link = e.link, published = e.zeit, summary = e.zusammenfassung, source = e.quellenText, summaryGekuerzt = e.zusammenfassungGekuerzt),
        onDismiss = { onDismiss() },
        symbole = symbole, onOpenSymbol = zurAktie, ohneSymbol = ohneSymbol,
        // Ganzer Beitrag aus dem Feed: ohne Seitenabruf
        text = e.absaetze.takeIf { it.isNotEmpty() },
        ohneText = if (Rss.nurImBrowser(e.link)) S.newsBrowserOnly else null,
        // Artikel der STANDARD-Quelle: Zeile unter dem Text, daneben die Einordnung
        fuss = einordnungFuss(e.titel) { s -> zurAktie(s) }.let { einordnung ->
            if (Rss.istStandard(e)) {
                {
                    Text(S.q5StandardArtikel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    if (einordnung != null) einordnung()
                }
            } else einordnung
        },
    )
}

// Text ueber die Content API mit Autorenzeile, Copyright und Logo. Ohne Schluessel oder Kontingent nur Ueberschrift,
// Anriss und der Weg in den Browser, die Website liest die App nicht aus.
@Composable
private fun GuardianBlatt(state: AppState, e: Rss.Eintrag, symbole: List<String>, onOpenSymbol: (String) -> Unit, onDismiss: () -> Unit) {
    var artikel by remember(e.link) { mutableStateOf<NachrichtenApis.Artikel?>(null) }
    var fertig by remember(e.link) { mutableStateOf(false) }
    LaunchedEffect(e.link) {
        artikel = runCatching { state.guardianArtikel(e.link) }.getOrNull()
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

// Rubrik eines Feeds aus seiner Adresse („Dealbook“, „Markets“), fuer Feeds desselben Hauses mit gleicher Kategorie.
internal fun feedRubrik(adresse: String): String =
    adresse.substringBefore('?').trimEnd('/').substringAfterLast('/').substringBeforeLast('.').replaceFirstChar { it.uppercase() }

// Das Thema oder bei Haeusern und eigenen Feeds deren Kurzname.
@Composable
private fun unterName(q: Rss.Quelle): String =
    if (q.unter == q.schluessel || q.gruppe.isNotEmpty()) q.kurz else S.newsCategory(q.kategorie)


// Besonders wichtige Meldungen tragen links einen schmalen Balken und ueber dem Titel ihre Uhrzeit,
// in der ersten Stunde relativ.
@Composable
internal fun NewsZeile(
    e: Rss.Eintrag,
    art: app.tryfolio.engine.NachrichtArt.Art?,
    artSymbol: String?,
    artAenderung: Double?,
    // Themen-Marken der Meldung (0.81) und das gewaehlte Filterthema
    themen: List<app.tryfolio.engine.NewsThemen.Thema>,
    themaGewaehlt: app.tryfolio.engine.NewsThemen.Thema?,
    onThema: (app.tryfolio.engine.NewsThemen.Thema) -> Unit,
    wichtig: Boolean,
    gemerkt: Boolean,
    linkFarbe: androidx.compose.ui.graphics.Color,
    onMerken: () -> Unit,
    // Kategorie als kleines farbiges Etikett vor der Uhrzeit (Reiter „Wichtigste“)
    etikett: Pair<String, androidx.compose.ui.graphics.Color>? = null,
    // Uhrzeit auch bei einer unwichtigen Zeile, mit Datum, wenn sie nicht von heute ist
    zeitZeigen: Boolean = wichtig,
    mitDatum: Boolean = false,
    // Beitrag des Praesidenten auf Truth Social kennzeichnen (nicht im Reiter Trump, dort sind alle von ihm)
    trumpHinweis: Boolean = false,
    onClick: () -> Unit,
) {
    val jetzt = System.currentTimeMillis()
    // Wichtige Meldungen in der Warnfarbe, getrennt von Gewinn und Verlust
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
            Text(e.titel, style = MaterialTheme.typography.titleSmall.schlagzeile(), lineHeight = 22.sp)
            // Artikel der STANDARD-Quelle: Hinweis unter dem Titel
            if (trumpHinweis && Rss.Kategorie.TRUMP in e.kategorien) Text(app.tryfolio.i18n.Runde10aTexte.t("truth.beitrag"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            if (Rss.istStandard(e)) Text(S.q5StandardArtikel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            NewsArtZeile(art, artSymbol, artAenderung, Modifier.padding(top = 3.dp))
            NewsThemenMarken(themen, themaGewaehlt, onThema, Modifier.padding(top = 4.dp))
            // Finanziell relevante Beitraege von Trump: Themen und genannte Unternehmen.
            if (e.themen.isNotEmpty()) {
                Text(
                    S.truthRelevant(e.themen.map { S.truthThema(it) }), style = MaterialTheme.typography.labelSmall,
                    color = WICHTIG_FARBE, modifier = Modifier.padding(top = 3.dp),
                )
            }
            // Autorenzeile, beim Guardian vorgeschrieben.
            if (e.autor.isNotBlank()) Text(e.autor, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
        Spacer(Modifier.width(10.dp))
        QuellenLogo(if (Rss.istStandard(e) || Rss.nurSchlagzeile(e.link, e.quellenText)) "" else Rss.domain(e), e.herausgeber.ifBlank { e.quelle })
        if (!Rss.nurAnsicht(e)) IconButton(onClick = onMerken) {
            Icon(
                if (gemerkt) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                if (gemerkt) S.newsUnsave else S.newsSave,
                tint = if (gemerkt) linkFarbe else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        } else Spacer(Modifier.size(48.dp)) // Platz des Lesezeichens, damit die Logos untereinander stehen
    }
}

// Kompakter Hinweis auf gefaltete weitere Quellen einer Schlagzeile (0.84) und aufklappbare Liste darunter.
@Composable
private fun NewsFaltungWeitere(
    weitere: List<Rss.Eintrag>,
    offen: Boolean,
    deutsch: Boolean,
    linkFarbe: androidx.compose.ui.graphics.Color,
    onUmschalten: () -> Unit,
    onArtikel: (Rss.Eintrag) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp)) {
        Text(
            app.tryfolio.i18n.News084Texte.weitereQuellen(deutsch, weitere.size, offen),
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
                    QuellenLogo(if (Rss.istStandard(w) || Rss.nurSchlagzeile(w.link, w.quellenText)) "" else Rss.domain(w), w.herausgeber.ifBlank { w.quelle }, groesse = 16.dp)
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

// Symbol der eigenen Domain der Quelle: erst das grosse Apple-Symbol, dann das Favicon; auch fuer die uebergeordnete
// Domain (feeds.example.com zu example.com). Ohne Logo bleibt der Kreis mit dem Anfangsbuchstaben.
internal fun quellenLogoUrls(domain: String): List<String> {
    val d = domain.trim().lowercase().removePrefix("www.")
    if (d.isEmpty() || !d.contains('.') || d.contains(' ') || d.contains('/') || Rss.ohneQuellenLogo(d)) return emptyList()
    val hosts = buildList {
        add(d)
        val teile = d.split('.')
        if (teile.size > 2 && teile.last().length > 2) add(teile.takeLast(2).joinToString("."))
    }.distinct()
    return hosts.flatMap { listOf("https://$it/apple-touch-icon.png", "https://$it/favicon.ico") }
}

@Composable
internal fun QuellenLogo(domain: String, name: String, groesse: androidx.compose.ui.unit.Dp = 18.dp, onBild: ((LogoPixel?) -> Unit)? = null, onKeinBild: (() -> Unit)? = null) {
    val urls = remember(domain) { if (Vorfuehrung.aktiv) emptyList() else quellenLogoUrls(domain) }
    var index by remember(urls) { mutableStateOf(0) }
    // Keine Quelle liefert ein Bild: der Aufrufer kann auf ein anderes Logo ausweichen
    if (onKeinBild != null && urls.isNotEmpty() && index > urls.lastIndex) androidx.compose.runtime.LaunchedEffect(index) { onKeinBild() }
    var geladen by remember(urls) { mutableStateOf(false) }
    // Darstellung wie bei den Wertpapier-Logos: Schwarz-weiss mit eigener Flaeche ueber LogoSw, ohne Hintergrund nur das
    // Zeichen (LogoTinte), farbig im Sepia-Modus warm getoent
    val farbig = LogoAnzeige.farbig
    val url = urls.getOrNull(index)
    val nurZeichen = !farbig && LogoAnzeige.hintergrundEntfernen && url != null
    var sw by remember(url, farbig) { mutableStateOf(if (!farbig && url != null) LogoSw.gemerkt(url) else null) }
    var maske by remember(url, nurZeichen) { mutableStateOf(if (nurZeichen) LogoTinte.gemerkt(url!!) else null) }
    var maskeFehlt by remember(url, nurZeichen) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val dunkel = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val sepia = farbig && LocalSignal.current.sepia
    val ohneKreis = nurZeichen && !maskeFehlt
    Box(
        // Im Sepia-Design steht das Zeichen auf hellem Grund und nur leicht getönt, damit es nicht verblasst (918)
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
            app.tryfolio.plattform.LogoBild(
                url = url, contentDescription = null,
                modifier = Modifier.fillMaxSize().then(
                    when {
                        // unsichtbar laden, bis die Maske gerechnet ist
                        ohneKreis -> Modifier.graphicsLayer { alpha = 0f }
                        !farbig -> Modifier.graphicsLayer {
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(tintenMatrix(dunkel))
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
                        else scope.launch { LogoTinte.holen(url, bild, look).let { if (it != null) maske = it else maskeFehlt = true } }
                    } else if (bild != null && look != null && look.fill) {
                        scope.launch { LogoSw.holen(url, bild)?.let { sw = it } }
                    }
                },
                onError = { index += 1 },
            )
        }
    }
}

// Die Schlagzeilen einer Sammelmitteilung („6 neue Schlagzeilen“), jede zum Antippen
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SammelBlatt(eintraege: List<Rss.Eintrag>, onWahl: (Rss.Eintrag) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = blattZustandHier(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            Text(S.newsNotifMany(eintraege.size), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            eintraege.forEachIndexed { i, e ->
                if (i > 0) Trennlinie()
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
private fun QuellenBlatt(state: AppState, onMitteilungen: () -> Unit, onFeedNeu: () -> Unit, onDismiss: () -> Unit) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val deutsch = settings.sprache == app.tryfolio.data.Lang.DE
    // Ist Yahoo abgeschaltet, sagt das Blatt es bei den Yahoo-Feeds, statt sie auf "An" ohne Wirkung stehen zu lassen (3309)
    val ausWahlQuellen by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
    ausWahlQuellen.size
    val yahooAus = app.tryfolio.engine.Quellenwahl.hauptquelleAus()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = blattZustandHier(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            // Erklaerung hinter dem Info-Symbol am Titel
            var info by rememberBlattOffen("NewsScreen:info#1")
            Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { info = true }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.newsSources, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            }
            if (info) MarktInfoBlatt(S.newsSources, S.newsSourcesHint + "\n• " + S.feedBuendel) { info = false }
            NavRow(S.notifications, S.newsNotifyOption(settings.newsMitteilung).takeIf { settings.newsMitteilung in listOf(MITTEILUNG_WICHTIGE, MITTEILUNG_ALLE, MITTEILUNG_AUS) } ?: S.feedMeldeOption(settings.newsMitteilung), onClick = onMitteilungen)
            MarktInfoKopf(S.newsImportantTitle, S.newsImportantExplain)
            ToggleRowMitInfo(S.newsWichtigFarbig, settings.newsWichtigFarbig, info = app.tryfolio.i18n.Runde7bTexte.t("b.news.farbigInfo")) { state.newsWichtigFarbigSetzen(it) }
            if (!deutsch) ToggleRow(S.newsWichtigEnglisch, settings.newsWichtigEnglisch, hint = S.newsWichtigEnglischHinweis) { state.newsWichtigEnglischSetzen(it) }
            if (!deutsch) ToggleRow(S.newsNurEnglisch, settings.newsNurEnglisch) { state.newsNurEnglischSetzen(it) }
            // Promo ausblenden mit Zaehler, Werbesperre der Seitenansicht (0.88)
            val roh by state.news.stand.collectAsStateWithLifecycle()
            val promoZahl = remember(roh.eintraege) { roh.eintraege.count { app.tryfolio.market.Wichtig.promo(it) } }
            val sc = rememberCoroutineScope()
            val nt = app.tryfolio.i18n.Nachrichten0812Texte
            ToggleRowMitInfo(
                nt.t("promo.schalter"), settings.newsPromoAus, info = nt.t("promo.info"),
                hint = nt.t(if (promoZahl == 1) "promo.zahl.eins" else "promo.zahl", promoZahl.toString()),
            ) { v -> sc.launch { state.settings.update { it.copy(newsPromoAus = v) } } }
            ToggleRowMitInfo(nt.t("sperre.schalter"), settings.leserWerbeSperre, info = nt.t("sperre.info")) { v -> sc.launch { state.settings.update { it.copy(leserWerbeSperre = v) } } }
            // Stufenansicht: nach Haus oder nach Rang (Flaggschiffe, Amtliches, Presse, Analysen, Portale)
            var nachRang by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
            Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(nt.t("stufe.haus"), active = !nachRang) { nachRang = false }
                Chip(nt.t("stufe.rang"), active = nachRang) { nachRang = true }
            }
            // Themenbündel „Chips und KI“ (0.81): ein Schalter für alle Feeds des Bündels, sie stehen auch einzeln unter Presse
            val kiChips = app.tryfolio.market.NachrichtenZusatz.KI_CHIPS
            ToggleRowMitInfo(
                app.tryfolio.i18n.NewsThemenTexte.buendel(deutsch), kiChips.all { it !in settings.quellenAus },
                info = app.tryfolio.i18n.Runde7bTexte.t("b.news.buendelInfo"),
                hint = app.tryfolio.i18n.NewsThemenTexte.buendelQuellen,
            ) { an -> kiChips.forEach { k -> if ((k !in settings.quellenAus) != an) state.newsQuelleSchalten(k, an) } }
            // Nach Anbietern geordnet wie die Reiter der Seite.
            val sichtbareQuellen = Rss.nurEnglisch(Rss.eingebaut(deutsch), settings.nurEnglischeQuellen).filter { Rss.hierLesbar(it) }
            val quellenGruppen: List<Triple<Rss.Anbieter?, String, List<Rss.Quelle>>> =
                if (nachRang) app.tryfolio.engine.QuellenStufe.gruppiert(sichtbareQuellen).map { (s, l) -> Triple(null, nt.t("stufe." + s.name.lowercase()), l) }
                else sichtbareQuellen.groupBy { it.anbieter }.map { (a, l) -> Triple(a, S.newsAnbieter(a), l) }
            quellenGruppen.forEach { (anbieter, kopf, feeds) ->
                SectionHeader(kopf)
                if (anbieter == Rss.Anbieter.YAHOO && yahooAus) Text(
                    app.tryfolio.i18n.Runde15Texte.t("news.feedsAus", app.tryfolio.i18n.Runde12Texte.quelleName(app.tryfolio.engine.Quellenrang.Q.YAHOO)),
                    style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )
                // Mehrere Feeds desselben Hauses tragen denselben Titel: darunter steht dann die Kategorie
                val namen = ArrayList<String>()
                for (q in feeds) namen += unterName(q)
                feeds.forEachIndexed { i, q ->
                    // Tragen mehrere Feeds denselben Titel, steht ihr eigener Name vorn und die Kategorie darunter (nicht Teile der Adresse)
                    val eindeutig = namen.count { it == namen[i] } <= 1
                    QuellenSchalter(if (eindeutig) namen[i] else q.name, if (eindeutig) q.name else S.newsCategory(q.kategorie), q.schluessel !in settings.quellenAus) { state.newsQuelleSchalten(q.schluessel, it) }
                }
            }
            // Eigene Feeds legt man im Feed-Blatt an und verwaltet sie dort (Stift im Reiter des Feeds). Adressen, die
            // frueher hier eingetragen wurden, bleiben Quellen der App und lassen sich hier entfernen.
            SectionHeader(S.newsOwnFeeds)
            settings.eigeneFeeds.forEach { (name, url) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(name.ifBlank { Rss.domain(url) }, style = MaterialTheme.typography.titleSmall)
                        Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { state.newsFeedEntfernen(url) }) { Text(S.newsRemove, color = MaterialTheme.colorScheme.error) }
                }
            }
            NavRow(S.feedErstellen, onClick = onFeedNeu)
        }
    }
}

@Composable
private fun QuellenSchalter(titel: String, unter: String, an: Boolean, onChange: (Boolean) -> Unit) =
    // Derselbe Name steht nicht zweimal untereinander
    ToggleRow(titel, an, hint = unter.takeIf { !it.equals(titel, ignoreCase = true) }, onChange = onChange)

// Dezente Trennlinie zwischen Listenzeilen (News, Insider, Laender u. a.); 1,5 dp stark (0.78, vorher 1 dp).
// Mit Trennlinien Aus bleibt der Platz, die Linie ist unsichtbar. Parameter wie HorizontalDivider, Vorgabe ist die Listenlinie.
@Composable
internal fun Trennlinie(
    modifier: Modifier = Modifier.padding(horizontal = 20.dp),
    thickness: androidx.compose.ui.unit.Dp = 1.5.dp,
    color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
) {
    val farbe = if (!app.tryfolio.engine.LogoDarstellung.linieSichtbar(LogoAnzeige.trennlinien)) androidx.compose.ui.graphics.Color.Transparent
        else if (color == androidx.compose.ui.graphics.Color.Unspecified) MaterialTheme.colorScheme.outline.copy(alpha = 0.5f) else color
    androidx.compose.material3.HorizontalDivider(modifier, thickness = thickness, color = farbe)
}

// Zeile einer Liste mit Trennlinie darueber (ab der zweiten Zeile eines Abschnitts), folgt der Einstellung Trennlinien (0.80).
@Composable
internal fun MitTrenner(trenner: Boolean, inhalt: @Composable () -> Unit) {
    // Immer eine Spalte: ohne Trenner lagen mehrere Teile des Inhalts in einer umgebenden Box sonst uebereinander
    androidx.compose.foundation.layout.Column { if (trenner) Trennlinie(); inhalt() }
}

