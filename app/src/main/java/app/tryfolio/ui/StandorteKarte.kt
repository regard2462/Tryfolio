package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.GlobusFarbe
import app.tryfolio.engine.GlobusKarte
import app.tryfolio.engine.GlobusLand
import app.tryfolio.isFinderCountryHighRisk
import app.tryfolio.loadFinderCountryRisk
import app.tryfolio.companySites
import app.tryfolio.storedCompanySites
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.i18n.StandorteTexte
import app.tryfolio.market.FirmaStandorte
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

// Locations of a company (security page, background): subsidiaries by jurisdiction (Exhibit 21, GLEIF, Wikidata) and
// countries from Item 2 of the annual report. The card only loads when the background section is open; without data the
// section is omitted. A tap opens the globe with the company's countries (LocationsGlobeSheet).
@Composable
internal fun LocationsCard(state: AppState, symbol: String, name: String, onOpenRoute: (String) -> Unit, merker: SeitenMerker? = null) {
    var daten by remembered<FirmaStandorte.Daten?>(merker, "standorte/daten") { null }
    var karte by remembered<GlobusKarte?>(merker, "standorte/karte") { null }
    var risiko by remembered(merker, "standorte/risiko") { 0 }
    var geladen by remembered(merker, "standorte/geladen") { false }
    var globus by remembered(merker, "standorte/globus") { false }
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    LaunchedEffect(symbol, settings.secKontakt) {
        val lade: suspend CoroutineScope.() -> Unit = {
            try {
                if (daten == null) daten = withContext(Dispatchers.IO) { state.storedCompanySites(symbol) }
                karte = state.globeMap()
                val neu = state.companySites(symbol, name)
                if (neu != null) daten = neu
                try { state.loadFinderCountryRisk() } catch (e: CancellationException) { throw e } catch (_: Exception) { }
                risiko++
            } finally {
                if (isActive) geladen = true
            }
        }
        if (geladen) return@LaunchedEffect
        if (merker != null) merker.fetchUntilDone("standorte", { geladen }, lade) else lade()
    }
    val deutsch = I18n.lang == Lang.DE
    val zeilen = remember(daten, karte, risiko, deutsch) {
        daten?.takeIf { !FirmaStandorte.emptyOne(it) }?.let { d ->
            FirmaStandorte.linesFor(d, { a2 -> karte?.landByA2(a2)?.name(deutsch)?.let { shortCountryName(it) } ?: a2 }, { isFinderCountryHighRisk(it) })
        }
    }
    val modell = remember(daten, zeilen, deutsch) {
        val d = daten
        if (d == null || zeilen == null) null else locationsListModel(d, zeilen, name) { globus = true }
    }
    // The rows and the globe sheet are outside this load entry (listSection, LocationsSheet): the sheet needs
    // the rows in the Merker because the load entry drops out of view when scrolling
    val zeilenZiel = merker?.zustand<List<FirmaStandorte.Zeile>?>("standorte/zeilen") { null }
    SideEffect { if (zeilenZiel != null && zeilenZiel.value !== zeilen) zeilenZiel.value = zeilen }
    ModelOutput(merker, "standorte", modell)
    val d = daten
    if (modell != null && d != null) {
        val t = FirmaStandorte.subsidiaryCounts(d)
        val quellen = buildList {
            if (d.ex21.isNotEmpty() || FirmaStandorte.itemTwoEntries(d).isNotEmpty()) add(QuelleLink(StandorteTexte.t("quelleSec"), "https://www.sec.gov/edgar/search/"))
            if (d.gleif.isNotEmpty()) add(QuelleLink(StandorteTexte.t("quelleGleif"), "https://www.gleif.org/en/about/open-data"))
            if (d.wikidata.isNotEmpty() || d.sitz.isNotEmpty()) add(QuelleLink(StandorteTexte.t("quelleWikidata"), "https://www.wikidata.org/wiki/Wikidata:Licensing"))
            if (FirmaStandorte.taxHavenSubsidiaries(t) > 0 || FirmaStandorte.STEUERLISTE.any { it in FirmaStandorte.itemTwoEntries(d) }) {
                add(QuelleLink(StandorteTexte.t("quelleSteuer"), "https://data.consilium.europa.eu/doc/document/ST-13854-2026-INIT/en/pdf"))
            }
        }
        ReportSources(*quellen.toTypedArray())
    }
    if (merker == null && globus && zeilen != null) {
        LocationsGlobeSheet(state, StandorteTexte.t("globusTitel", name), zeilen, karte, { onOpenRoute("instrument/$it") }) { globus = false }
    }
}

// Globe sheet of the locations, outside the page's list: a tap on a row sets the state in the Merker, even if
// the card's load entry is currently not in view.
@Composable
internal fun LocationsSheet(state: AppState, name: String, onOpenRoute: (String) -> Unit, merker: SeitenMerker) {
    var offen by remembered(merker, "standorte/globus") { false }
    val zeilen by remembered<List<FirmaStandorte.Zeile>?>(merker, "standorte/zeilen") { null }
    val karte by remembered<GlobusKarte?>(merker, "standorte/karte") { null }
    val z = zeilen
    if (offen && z != null) {
        // Open a stock from the country sheet: globe and country sheet wait under the page and are there again after going back
        ReturnableSheet("standorte-globus") { w ->
            LocationsGlobeSheet(state, StandorteTexte.t("globusTitel", name), z, karte, { w.leave(); onOpenRoute("instrument/$it") }) { w.forgetAll(); offen = false }
        }
    }
}

// Core line of a model as one text, parts separated by a middle dot
internal fun coreLineAsText(k: KernZeile): String = (k.teile + listOfNotNull(k.unten)).joinToString("  ") { it.text }

private fun locationsListModel(d: FirmaStandorte.Daten, zeilen: List<FirmaStandorte.Zeile>, name: String, onGlobus: () -> Unit): ListenModell {
    val t = FirmaStandorte.subsidiaryCounts(d)
    val sl = FirmaStandorte.ownLocationCountries(d)
    val risiko = FirmaStandorte.riskOf(t, { isFinderCountryHighRisk(it) })
    val steuer = FirmaStandorte.taxHavenSubsidiaries(t)
    val teile = ArrayList<KernTeil>()
    if (t.isNotEmpty()) teile += KernTeil(if (t.size == 1) StandorteTexte.t("toechter.1") else StandorteTexte.t("toechter.n", t.size.toString()))
    if (FirmaStandorte.itemTwoEntries(d).isNotEmpty()) teile += KernTeil(StandorteTexte.t("standorte.n", sl.size.toString()))
    if (teile.isEmpty()) teile += KernTeil(StandorteTexte.t("nurSitz", zeilen.firstOrNull { it.sitz }?.name ?: name))
    val unten = when {
        risiko.tochterGesamt > 0 && risiko.tochterHoch > 0 ->
            KernTeil(StandorteTexte.t("risiko", Fmt.pct(risiko.tochterHoch * 100.0 / risiko.tochterGesamt, 0)))
        steuer > 0 -> KernTeil(if (steuer == 1) StandorteTexte.t("steuer.1") else StandorteTexte.t("steuer.n", steuer.toString()))
        else -> null
    }
    val maximum = zeilen.maxOfOrNull { it.toechter }?.coerceAtLeast(1) ?: 1
    return ListenModell(
        titel = StandorteTexte.t("titel"), gross = true, kern = KernZeile(teile, unten),
        info = StandorteTexte.t("info"), immerZu = true,
        vorspann = {
            NavRow(StandorteTexte.t("globus"), "", onGlobus)
            if (risiko.tochterHoch > 0 && steuer > 0) {
                Text(
                    if (steuer == 1) StandorteTexte.t("steuer.1") else StandorteTexte.t("steuer.n", steuer.toString()),
                    style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.warn,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
        },
        zeilen = zeilen.map { z -> ZeilenDaten(z.a2) { LocationRowView(z, maximum, onGlobus) } },
    )
}

private fun locationMarkers(z: FirmaStandorte.Zeile): String {
    val m = listOfNotNull(
        if (z.sitz) StandorteTexte.t("sitz") else null,
        if (z.hoch) StandorteTexte.t("hoch") else null,
        if (z.steuer) StandorteTexte.t("steuerGebiet") else null,
        if (z.toechter == 0 && !z.sitz) StandorteTexte.t("nurStandort") else null,
    )
    return if (m.isEmpty()) "" else " (" + m.joinToString(", ") + ")"
}

@Composable
private fun LocationRowView(z: FirmaStandorte.Zeile, maximum: Int, onClick: () -> Unit) {
    val farbe = if (z.hoch || z.steuer) LocalSignal.current.warn else AnteilsFarben.sequenceOf(0)
    Box(Modifier.padding(horizontal = 20.dp)) {
        // Countries without a number (only named as a location): same row with the name on the left, without value and without bar
        if (z.toechter == 0) {
            Row(Modifier.fillMaxWidth().rowClick(onClick = onClick).padding(vertical = 5.dp)) {
                Text(z.name + locationMarkers(z), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            }
            return@Box
        }
        SituationBarRow(
            name = z.name + locationMarkers(z), wert = if (z.toechter > 0) z.toechter.toString() else "–",
            anteil = z.toechter.toDouble() / maximum, farbe = farbe, onClick = onClick,
        )
    }
}

// Globe with the company's countries: countries with subsidiaries in ocher (the more, the stronger), countries with high risk
// or on the EU list in the warning color, pure locations pale. Tapping a country opens the country sheet.
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun LocationsGlobeSheet(
    state: AppState, titel: String, zeilen: List<FirmaStandorte.Zeile>, karte: GlobusKarte?, onOpen: (String) -> Unit, onDismiss: () -> Unit,
) {
    val signal = LocalSignal.current
    val gp = signal.globus
    val ocker = Kategorie.ocker.toArgb()
    val rot = signal.down.toArgb()
    // The open country as a code, so that it survives waiting under the page (rememberSaveable in the ReturnableSheet)
    var landA3 by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val land = landA3?.let { karte?.landByA3(it) }
    val staende by state.globusStaende.collectAsStateWithLifecycle()
    // The levels of the lead indices are not loaded here by the globe page: without a fetch the country sheet shows only a dash
    LaunchedEffect(Unit) { app.tryfolio.market.rethrowCancellation { state.globeIndices() } }
    val imf = remember { state.storedImf() }
    val jahr = remember { java.time.LocalDate.now().year }
    val maximum = zeilen.maxOfOrNull { it.toechter }?.coerceAtLeast(1) ?: 1
    val nachA2 = remember(zeilen) { zeilen.associateBy { it.a2 } }
    val farben = remember(karte, nachA2, signal) {
        val k = karte
        if (k == null) emptyArray<Color>() else Array(k.laender.size) { i ->
            val z = nachA2[k.laender[i].a2]
            Color(
                when {
                    z == null -> gp.ohneDaten
                    z.hoch || z.steuer -> GlobusFarbe.blendColors(gp.nullwert, rot, 0.45f + 0.55f * (z.toechter.toFloat() / maximum))
                    else -> GlobusFarbe.blendColors(gp.nullwert, ocker, if (z.toechter > 0) 0.4f + 0.6f * (z.toechter.toFloat() / maximum) else 0.3f)
                },
            )
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetStateFor(false),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        LazyColumn(Modifier.fillMaxWidth()) {
            item(key = "titel", contentType = "kopf") {
                Text(titel, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            item(key = "kugel", contentType = "kugel") {
                if (karte == null) Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color(gp.hintergrund)), contentAlignment = Alignment.Center) {
                    Text(S.loading, style = MaterialTheme.typography.bodyMedium, color = Color(gp.ladeSchrift))
                } else GlobeViewSurface(karte, farben, null, emptyList(), {}) { landA3 = it.a3 }
            }
            item(key = "legende", contentType = "legende") {
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LegendeEintrag(Color(ocker), StandorteTexte.t("legendeNormal"))
                    if (zeilen.any { it.hoch }) LegendeEintrag(signal.down, StandorteTexte.t("hoch"))
                }
            }
            items(zeilen, key = { "z-" + it.a2 }, contentType = { "zeile" }) { z ->
                LocationRowView(z, maximum) { karte?.landByA2(z.a2)?.let { landA3 = it.a3 } }
            }
            item(key = "abstand", contentType = "abstand") { Box(Modifier.size(24.dp)) }
        }
    }
    land?.let { l ->
        // Scroll position survives waiting under the page (rememberSaveable in the ReturnableSheet)
        val scroll = androidx.compose.runtime.saveable.rememberSaveable(l.a3, saver = LazyListState.Saver) { LazyListState() }
        CountrySheet(
            state, l, staende, imf, jahr, scroll, LocalBlattRueck.current?.sofort == true,
            onOpen = { s -> onOpen(s) },
        ) { landA3 = null }
    }
}

@Composable
private fun LegendeEintrag(farbe: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(farbe, CircleShape))
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 6.dp))
    }
}
