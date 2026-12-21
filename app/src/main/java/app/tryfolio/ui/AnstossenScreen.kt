package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.FinderLauf
import app.tryfolio.RadarSpeicher
import app.tryfolio.engine.ComexLager
import app.tryfolio.engine.Tagesrueckblick
import app.tryfolio.i18n.S
import app.tryfolio.market.LagerDatei
import app.tryfolio.market.LmeLagerAbruf
import app.tryfolio.plattform.rememberRawFileOpener
import app.tryfolio.loadRadar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Runs of the collection point that continue when the page is closed.
private object AnstossenLauf {
    val kongress = MutableStateFlow<Float?>(null)
    val radar = MutableStateFlow<Float?>(null)
    val rueckblick = MutableStateFlow(false)
}

// Collection point for everything the person has to trigger themselves: load completely, read in files, sources only in the
// browser. Each row calls the same function as the original spot in the app.
@Composable
fun ConnectSourcesScreen(state: AppState, onBack: () -> Unit, oeffnen: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    isCatalogReady()

    val lesen by state.meldungenStand.collectAsStateWithLifecycle()
    val offen by produceState<Int?>(null, lesen?.fertig) { value = withContext(Dispatchers.IO) { runCatching { state.openFilingCount() }.getOrNull() } }
    val finder by FinderLauf.zustand.collectAsStateWithLifecycle()
    val kongressLauf by AnstossenLauf.kongress.collectAsStateWithLifecycle()
    val radarLauf by AnstossenLauf.radar.collectAsStateWithLifecycle()
    val rueckblickLauf by AnstossenLauf.rueckblick.collectAsStateWithLifecycle()
    val archiv by state.rueckblicke.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { runCatching { state.loadDailyReviews() } }

    var lme by remember { mutableStateOf<LmeLagerAbruf.Ergebnis?>(null) }
    var comex by remember { mutableStateOf<ComexLager.Stand?>(null) }
    LaunchedEffect(Unit) {
        lme = state.lmeStockState()
        comex = withContext(Dispatchers.Default) { state.comexStockState() }
    }

    // Take over self-downloaded register data, as under Profile, Advanced
    val registerImport = rememberRawFileOpener { _, daten ->
        scope.launch { state.showToast(if (daten == null) S.imUnbekannt else state.registerImport(daten)) }
    }
    // Read in an LME or COMEX stock file; the app recognises the type by the content
    val lagerEinlesen = rememberRawFileOpener { _, daten ->
        scope.launch {
            val art = if (daten == null) LagerDatei.Art.KEINE else withContext(Dispatchers.Default) { LagerDatei.readIn(daten, state.lmeLager, state.comexLager).art }
            when (art) {
                LagerDatei.Art.LME -> lme = state.lmeStockState()
                LagerDatei.Art.COMEX -> comex = withContext(Dispatchers.Default) { state.comexStockState() }
                LagerDatei.Art.KEINE -> state.showToast(S.lmeUnbekannt)
            }
        }
    }
    val depotImport = rememberPortfolioImport(state)

    val heute = Tagesrueckblick.dayOf(System.currentTimeMillis())
    val rueckblickHeute = archiv?.tage?.any { it.tag == heute } == true
    val letzterComex = comex?.tag
    val radarAm = RadarSpeicher.stand?.am
    val kongressAm = state.readyCongressData()?.am

    fun stateOf(e: Anstossen.Eintrag): Anstossen.Stand = when (e) {
        Anstossen.Eintrag.MELDUNGEN -> Anstossen.messagesOf(lesen?.fertig == false, lesen?.gelesen ?: 0, lesen?.gesamt ?: 0, offen)
        Anstossen.Eintrag.KONGRESS -> Anstossen.isStageLoaded(kongressLauf, kongressAm)
        Anstossen.Eintrag.FINDER -> Anstossen.isStageLoaded(finder.laedt, finder.stand.takeIf { finder.daten.isNotEmpty() })
        Anstossen.Eintrag.RADAR -> Anstossen.isStageLoaded(radarLauf, radarAm)
        Anstossen.Eintrag.RUECKBLICK -> Anstossen.lookBack(rueckblickLauf, rueckblickHeute)
        Anstossen.Eintrag.LME_DATEI -> Anstossen.lmeState(lme?.tage?.map { it.tag }.orEmpty())
        Anstossen.Eintrag.COMEX_DATEI -> Anstossen.comexState(letzterComex)
        else -> Anstossen.Stand.Keiner
    }

    fun name(e: Anstossen.Eintrag): String = when (e) {
        Anstossen.Eintrag.MELDUNGEN -> S.anMeldungen
        Anstossen.Eintrag.KONGRESS -> S.anKongress
        Anstossen.Eintrag.FINDER -> S.anFinder
        Anstossen.Eintrag.RADAR -> S.anRadar
        Anstossen.Eintrag.RUECKBLICK -> S.rbTitel
        Anstossen.Eintrag.REGISTER -> S.imTitel
        Anstossen.Eintrag.LME_DATEI -> S.lmeTitel
        Anstossen.Eintrag.COMEX_DATEI -> S.comexTitel
        Anstossen.Eintrag.DEPOT -> S.importPortfolioJson
        Anstossen.Eintrag.POSITION -> S.importPosition
        Anstossen.Eintrag.SELBSTABRUF -> S.saTitel
    }

    fun tapSourceEntry(e: Anstossen.Eintrag) {
        if (stateOf(e) is Anstossen.Stand.Laeuft) return
        when (e) {
            // Every tap gets an answer: message when there is nothing to do, on error and on success (910, 911)
            Anstossen.Eintrag.MELDUNGEN -> if (stateOf(e) == Anstossen.Stand.Alle) state.showToast(app.tryfolio.i18n.Runde8aTexte.t("an.alle")) else state.startReadingAllFilings()
            Anstossen.Eintrag.KONGRESS -> state.hintergrundScope.launch(Dispatchers.Default) {
                AnstossenLauf.kongress.value = 0f
                val r = runCatching { state.loadCongressData { AnstossenLauf.kongress.value = it } }
                AnstossenLauf.kongress.value = null
                state.showToast(app.tryfolio.i18n.Runde8aTexte.t(if (r.isFailure || state.readyCongressData() == null) "an.fehler" else "an.fertig", name(Anstossen.Eintrag.KONGRESS)))
            }
            Anstossen.Eintrag.FINDER -> kickOffFinder(state)
            Anstossen.Eintrag.RADAR -> state.hintergrundScope.launch {
                AnstossenLauf.radar.value = 0f
                val r = runCatching { state.loadRadar { AnstossenLauf.radar.value = it } }
                AnstossenLauf.radar.value = null
                state.showToast(app.tryfolio.i18n.Runde8aTexte.t(if (r.isFailure || RadarSpeicher.stand == null) "an.fehler" else "an.fertig", name(Anstossen.Eintrag.RADAR)))
            }
            Anstossen.Eintrag.RUECKBLICK -> state.hintergrundScope.launch {
                AnstossenLauf.rueckblick.value = true
                runCatching { state.createReviewNow() }
                runCatching { state.loadDailyReviews() }
                AnstossenLauf.rueckblick.value = false
            }
            Anstossen.Eintrag.REGISTER -> registerImport()
            Anstossen.Eintrag.LME_DATEI, Anstossen.Eintrag.COMEX_DATEI -> lagerEinlesen()
            Anstossen.Eintrag.DEPOT -> depotImport()
            Anstossen.Eintrag.POSITION -> oeffnen("import")
            Anstossen.Eintrag.SELBSTABRUF -> oeffnen("selbstabruf")
        }
    }

    val gruppen = listOf(
        Anstossen.Gruppe.LADEN to S.anGruppeLaden,
        Anstossen.Gruppe.DATEIEN to S.anGruppeDateien,
        Anstossen.Gruppe.BROWSER to S.anGruppeBrowser,
    )
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item(key = "kopf", contentType = "kopf") { ScreenHeader(S.anTitel, null, onBack) }
        gruppen.forEach { (g, titel) ->
            item(key = "gruppe-$g", contentType = "gruppe") { SectionHeader(titel) }
            itemsIndexed(Anstossen.listEntries(g), key = { _, it -> it.name }, contentType = { _, _ -> "zeile" }) { zi, e ->
                WithDivider(zi > 0) { NavRow(name(e), Anstossen.text(stateOf(e)) { Fmt.date(it) }) { tapSourceEntry(e) } }
            }
        }
        item(key = "ende", contentType = "ende") { Spacer(Modifier.height(40.dp)) }
    }
}
