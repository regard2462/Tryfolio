package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.GlobusKarte
import app.tryfolio.engine.KonfliktWiki
import app.tryfolio.engine.Konflikte
import app.tryfolio.engine.Sanktionen
import app.tryfolio.engine.Spannungen
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Konflikte084Texte
import app.tryfolio.i18n.S
import app.tryfolio.knownConflictWiki
import app.tryfolio.conflictLink
import app.tryfolio.liveConflictWiki
import app.tryfolio.market.MarketApi
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.launch

// [Engpaesse] Tension areas in the world situation: density of reporting over the last seven days against the weeks before (GDELT), sheet
// with conflicts (UCDP), sanctions, securities and headlines. Loading only happens once the section is expanded.
@Composable
internal fun TensionSection(state: AppState, onOpen: (String) -> Unit) {
    var offen by rememberSaveable { mutableStateOf(false) }
    var werte by remember { mutableStateOf<Map<String, Spannungen.Wert>>(emptyMap()) }
    var fertig by remember { mutableStateOf(false) }
    var gewaehlt by rememberSaveable { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    val deutsch = I18n.locale.language == "de"
    var wikiStand by remember { mutableStateOf(state.knownConflictWiki(deutsch)) }
    var ucdpStand by remember { mutableStateOf<Konflikte.Stand?>(null) }
    var karte by remember { mutableStateOf(state.knownGlobeMap()) }
    // Loaded in the background (stored state first), so that the highest areas are already visible while collapsed
    LaunchedEffect(Unit) {
        fertig = false
        // GDELT allows one request every five seconds: area by area, each appears as soon as it is there
        for (g in Spannungen.GEBIETE) rethrowCancellation { state.tensionValue(g) }.getOrNull()?.let { werte = werte + (g.id to it) }
        fertig = true
    }
    LaunchedEffect(deutsch) {
        if (karte == null) karte = rethrowCancellation { state.globeMap() }.getOrNull()
        if (ucdpStand == null) ucdpStand = rethrowCancellation { state.conflictState() }.getOrNull()
        rethrowCancellation { state.liveConflictWiki(deutsch) }.getOrNull()?.let { wikiStand = it }
    }
    Row(
        Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                S.spTitel, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f, fill = false)
                    .textClick(0.dp, role = androidx.compose.ui.semantics.Role.Button) { info = S.spTitel to S.spErklaerung },
            )
        }
        ExpandArrow(offen)
    }
    // Collapsed, the three highest areas with factor; expanded, all
    val sortiert = Spannungen.sortiert(werte.values.toList())
    // Bars relative to the highest factor (at least 3x), mark at 1x (as in the weeks before)
    val skala = (sortiert.maxOfOrNull { it.faktor } ?: 1.0).coerceAtLeast(3.0)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        for (w in if (offen) sortiert else sortiert.take(3)) {
            // Warning color from the same threshold as in the situation view
            val hoch = w.faktor >= app.tryfolio.engine.Lagebild.SPANNUNG_HOCH
            SituationBarRow(
                S.spName(w.id), Fmt.num(w.faktor, 1) + "×", (w.faktor / skala).coerceIn(0.0, 1.0),
                if (hoch) LocalSignal.current.warn else Kategorie.blau, { gewaehlt = w.id }, marke = 1.0 / skala,
            )
        }
    }
    if (!offen && werte.isNotEmpty()) { } else if (!fertig) Text(S.loading, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    else if (werte.isEmpty()) Text(app.tryfolio.i18n.Runde7dTexte.t("sp.leer"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    val weitereWiki = remember(wikiStand, ucdpStand, karte) {
        wikiStand?.let { KonfliktWiki.reconcile(it.eintraege, ucdpStand, karte) }.orEmpty()
    }
    if (offen && weitereWiki.isNotEmpty() && wikiStand != null) {
        MoreConflictsCard(weitereWiki, wikiStand!!.listeUrl, Modifier.padding(top = 8.dp), state = state)
    }
    gewaehlt?.let { id -> TensionSheet(state, id, werte[id], onOpen) { gewaehlt = null } }
    info?.let { (titel, text) -> MarketInfoSheet(titel, text) { info = null } }
}

private class SpannungsDaten(
    val karte: GlobusKarte?,
    val konflikte: Konflikte.Stand?,
    val sanktionen: Sanktionen.Liste?,
    val meldungen: List<app.tryfolio.engine.LaenderZusatz.Meldung>,
)

// Sheet for a tension area for other pages (situation view): fetches the area's value itself (cached) and opens the sheet.
@Composable
internal fun OpenTensionSheet(state: AppState, id: String, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    var wert by remember { mutableStateOf<Spannungen.Wert?>(null) }
    LaunchedEffect(id) {
        Spannungen.GEBIETE.firstOrNull { it.id == id }?.let { g -> wert = rethrowCancellation { state.tensionValue(g) }.getOrNull() }
    }
    TensionSheet(state, id, wert, onOpen, onDismiss)
}

// After the opened security or the impact network, the sheet is there again
@Composable
private fun TensionSheet(state: AppState, id: String, wert: Spannungen.Wert?, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    ReturnableSheet("spannung-" + id) { w -> TensionSheetContent(state, id, wert, { s -> w.leave(); onOpen(s) }, onDismiss) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TensionSheetContent(state: AppState, id: String, wert: Spannungen.Wert?, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    val g = Spannungen.rateArea(id) ?: return
    val deutsch = I18n.locale.language == "de"
    var daten by remember(id) { mutableStateOf<SpannungsDaten?>(null) }
    var info by remember(id) { mutableStateOf<Pair<String, String>?>(null) }
    var konfliktDetail by remember(id) { mutableStateOf<Pair<String, List<Konflikte.Konflikt>>?>(null) }
    var artikel by remember(id) { mutableStateOf<MarketApi.NewsItem?>(null) }
    // If the user consents to Google News, the headlines load right after
    val ausWahl by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsState()
    val quelleAus = app.tryfolio.engine.QuelleLeer.isGoogleNewsOff().also { ausWahl.size }
    LaunchedEffect(id, quelleAus) {
        val k = rethrowCancellation { state.globeMap() }.getOrNull()
        val c = rethrowCancellation { state.conflictState() }.getOrNull()
        val s = rethrowCancellation { state.sanctionsList() }.getOrNull()
        daten = SpannungsDaten(k, c, s, emptyList())
        val m = rethrowCancellation { state.chokepointNews("sp$id", S.spSearch(id)) }.getOrDefault(emptyList())
        daten = SpannungsDaten(k, c, s, m)
    }
    val d = daten
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = localSheetState(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(S.spName(id), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(horizontal = 20.dp))
            if (wert != null) {
                Text(
                    S.spVsBefore(Fmt.num(wert.faktor, 1) + "×"), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp), maxLines = 1, softWrap = false,
                )
                KeyValueRow(S.spFaktor, Fmt.num(wert.faktor, 1) + "×", onClick = { info = S.spFaktor to S.spFaktorInfo })
                KeyValueRow(S.spArtikel, Fmt.num(wert.artikel.toDouble(), 0), onClick = { info = S.spArtikel to S.spArtikelInfo })
                Text(
                    S.engAsOf(Fmt.date(wert.bis * 86_400_000L + 43_200_000L)), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            // Conflicts of the states involved (bundled UCDP data)
            val c = d?.konflikte
            val karte = d?.karte
            var konflikteGezeigt = false
            if (c != null && karte != null) {
                val zeilen = g.laender.mapNotNull { a3 -> karte.landByA3(a3)?.let { l -> Konflikte.forItem(c, l).takeIf { it.isNotEmpty() }?.let { l to it } } }
                if (zeilen.isNotEmpty()) {
                    konflikteGezeigt = true
                    DependencySectionHeader(S.spConflicts(c.jahr))
                    for ((l, liste) in zeilen) {
                        val name = l.name(deutsch)
                        KeyValueRow(name, S.spConflictCount(liste.size), onClick = { konfliktDetail = name to liste })
                    }
                }
            }
            val gprGezeigt = GprCountries(g.laender, karte, deutsch)
            SanctionRows(g.laender, karte, d?.sanktionen) { info = it }
            if (g.werte.isNotEmpty()) {
                DependencySectionHeader(S.engWerte)
                SecuritiesList(g.werte, onOpen)
            }
            NavRow(S.wnTitel, S.abhWirkungUnter) { onOpen(WIRKUNG_PRAEFIX + "spannung:" + id) }
            HeadlineList(d?.meldungen.orEmpty(), onOpen) { artikel = it }
            SourcesAppendix(
                listOfNotNull(
                    QuelleLink("GDELT", "https://www.gdeltproject.org").takeIf { wert != null },
                    QuelleLink("UCDP (CC BY 4.0)", "https://ucdp.uu.se").takeIf { konflikteGezeigt },
                    QuelleLink("Geopolitical Risk Index (CC BY), Caldara und Iacoviello", "https://www.matteoiacoviello.com/gpr.htm").takeIf { gprGezeigt },
                ),
                Modifier.padding(top = 8.dp),
            )
        }
    }
    info?.let { (titel, text) -> MarketInfoSheet(titel, text) { info = null } }
    konfliktDetail?.let { (landName, liste) -> TensionConflictSheet(state, landName, liste, deutsch) { konfliktDetail = null } }
    artikel?.let { NewsSheet(it, onDismiss = { artikel = null }) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TensionConflictSheet(state: AppState, landName: String, liste: List<Konflikte.Konflikt>, deutsch: Boolean, onDismiss: () -> Unit) {
    val uri = appLinks()
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text(landName, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            for (k in liste) {
                val zeile = S.spConflictLine(Konflikte.pageFor(k.seiteA, deutsch), Konflikte.pageFor(k.seiteB, deutsch), k.stufe)
                val schluessel = k.seiteA + "|" + k.seiteB
                Text(zeile, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    Konflikte084Texte.t("link.artikel"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable(role = Role.Button) { scope.launch { runCatching { uri.openUri(state.conflictLink(schluessel, deutsch)) } } }
                        .padding(top = 2.dp, bottom = 10.dp),
                )
            }
            Text(S.spKonfliktInfo, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
