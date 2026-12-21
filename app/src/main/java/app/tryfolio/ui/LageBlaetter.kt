package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.Durchbrueche
import app.tryfolio.i18n.I18n
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ohneAbbruch

// [0.78] Sheets that open from the situation on top of the situation: country sheet and breakthrough topic. Closing or
// back leads into the situation again at the same place; from the sheet you only get further by an explicit tap.

// Country sheet of a country (alpha-3) over the situation. If a tap in the sheet opens a page (stock, impact network), the
// sheet closes and comes back at the same place after returning (as in the globe).
@Composable
internal fun LaenderBlattUeberLage(state: AppState, a3: String, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    var karte by remember { mutableStateOf(state.globusKarteBekannt()) }
    var imf by remember { mutableStateOf(state.imfGespeichert()) }
    val staende by state.globusStaende.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        if (karte == null) karte = ohneAbbruch { state.globusKarte() }.getOrNull()
        ohneAbbruch { state.imfDaten() }.getOrNull()?.let { imf = it }
        ohneAbbruch { state.globusIndizes() }
        ohneAbbruch { state.imfDatenVoll() }.getOrNull()?.let { imf = it }
    }
    val land = karte?.nachA3(a3)
    if (land == null) {
        // Country without an outline on the map: nothing to show, the situation stays without a sheet
        if (karte != null) LaunchedEffect(a3) { onDismiss() }
        return
    }
    val jahr = remember { java.time.LocalDate.now().year }
    val rueck = rememberWiederkehr()
    val halter = rememberSaveableStateHolder()
    val scroll = rememberSaveable(a3, saver = LazyListState.Saver) { LazyListState() }
    val schluessel = "lage-laender-$a3"
    if (!rueck.wartet) halter.SaveableStateProvider(schluessel) {
        LaenderBlatt(state, land, staende, imf, jahr, scroll, rueck.sofort, onOpen = { s -> rueck.verlassen(); onOpen(s) }) {
            rueck.vergessen()
            halter.removeState(schluessel)
            onDismiss()
        }
    }
    BlattBild(rueck, schluessel) { LaenderBlattInhalt(state, land, staende, imf, jahr, scroll, {}) }
}

// Breakthrough topic over the situation: the same table as in the trends tab (newly open), with funds and path to the impact
@Composable
internal fun DurchbruchBlattOeffnen(state: AppState, id: String, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    // After the opened paper the sheet is there again, with scroll position and expanded section
    WiederkehrBlatt("durchbruch-$id") { w -> DurchbruchBlattInnen(state, id, { s -> w.verlassen(); onOpen(s) }, onDismiss) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DurchbruchBlattInnen(state: AppState, id: String, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    val thema = Durchbrueche.thema(id) ?: return
    val deutsch = I18n.lang == Lang.DE
    var meldungen by remember { mutableStateOf(state.durchbruecheStand()) }
    // If the user consents to Google News, the breakthroughs reload right away
    val ausWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsState()
    val googleAus = app.tryfolio.engine.QuelleLeer.googleNewsAus().also { ausWahl.size }
    LaunchedEffect(googleAus) { if (!googleAus) ohneAbbruch { state.durchbrueche() }.getOrNull()?.let { meldungen = it } }
    var inhalt by remember { mutableStateOf(state.durchbruecheInhaltBekannt()) }
    LaunchedEffect(Unit) { if (inhalt == null) inhalt = ohneAbbruch { state.durchbruecheInhalt() }.getOrNull() }
    val jetzt = remember { System.currentTimeMillis() }
    val block = remember(inhalt, meldungen) {
        Durchbrueche.ansicht(inhalt, meldungen.orEmpty(), jetzt).firstOrNull { it.thema.id == id } ?: Durchbrueche.Block(thema, emptyList(), null, jetzt)
    }
    var unter by rememberSaveable(id) { mutableStateOf<String?>("n") }
    var artikel by remember { mutableStateOf<MarketApi.NewsItem?>(null) }
    val links = appLinks()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = blattZustandHier(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().rollenMitStand().padding(bottom = 24.dp)) {
            Text(thema.name(deutsch), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(horizontal = 20.dp))
            Spacer(Modifier.height(12.dp))
            DurchbruchTabelle(
                state, block, jetzt, deutsch, if (meldungen != null) NeuStand.GELADEN else NeuStand.FEHLT, unter, { k -> unter = if (unter == k) null else k },
                { s -> onOpen(s) }, { artikel = it }, { links.openUri(it) }, einzug = PaddingValues(start = 20.dp, end = 20.dp),
            )
        }
    }
    artikel?.let { NewsSheet(it, onDismiss = { artikel = null }) }
}
