package app.tryfolio.ui

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import app.tryfolio.plattform.horizontalMouseScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.impactHoldings
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.engine.Boersenzeiten
import app.tryfolio.engine.Fruehindikator
import app.tryfolio.engine.Konjunkturphase
import app.tryfolio.engine.GlobusEbenen
import app.tryfolio.engine.Engpaesse
import app.tryfolio.engine.WeltRezession
import app.tryfolio.engine.GlobusAnsicht
import app.tryfolio.engine.GlobusFarbe
import app.tryfolio.engine.GlobusGesamt
import app.tryfolio.engine.GlobusKarte
import app.tryfolio.engine.GlobusLand
import app.tryfolio.engine.GlobusModus
import app.tryfolio.engine.Hauspreise
import app.tryfolio.engine.HistorieJst
import app.tryfolio.engine.GlobusPfad
import app.tryfolio.engine.GlobusZeichner
import app.tryfolio.engine.Imf
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.i18n.Verstaendnis081Texte
import app.tryfolio.i18n.r2
import app.tryfolio.market.GlobusIndizes
import app.tryfolio.market.rethrowCancellation
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt

// Compose Path as target of the common drawing functions
private class ComposePfad(val pfad: Path) : GlobusPfad {
    override fun nach(x: Float, y: Float) = pfad.moveTo(x, y)
    override fun lineFor(x: Float, y: Float) = pfad.lineTo(x, y)
    override fun closeIt() = pfad.close()
}

private const val ZOOM_MIN = 0.85f
private const val ZOOM_MAX = 8f
private const val BREITE_MAX = 85.0

private fun globeModeTitle(m: GlobusModus) = when (m) {
    GlobusModus.GESAMT -> S.globusGesamt
    GlobusModus.BOERSE -> S.globusBoerse
    GlobusModus.WACHSTUM -> S.globusWachstum
    GlobusModus.AUSBLICK -> S.globusAusblick
    GlobusModus.INFLATION -> S.globusInflation
    GlobusModus.ARBEITSLOS -> S.globusArbeitslos
    GlobusModus.SCHULDEN -> S.globusSchulden
    GlobusModus.LEISTUNG -> S.globusLeistung
    GlobusModus.PHASE -> S.globusPhase
    GlobusModus.BOERSENZEIT -> S.globusBoerseZeit
    GlobusModus.DEPOT -> S.globusDepot
    GlobusModus.ENGPAESSE -> S.globusEngpaesse
    GlobusModus.HAUSPREISE -> S.globusHaus
    GlobusModus.AKTIEN1870 -> S.globusAktien1870
    GlobusModus.AKTIEN1950 -> S.globusAktien1950
    GlobusModus.PREISNIVEAU -> S.kkPreisniveau
    GlobusModus.KKP -> S.globusKkp
    GlobusModus.HDI -> S.globusHdi
    GlobusModus.GINI -> S.globusGini
}

// „Globus“ tab of the markets: rotatable globe, colored by exchange today, growth, outlook or inflation, with
// country sheet on tap and a world overview below. Loading starts only when the tab is selected (active).
@Composable
fun GlobeTab(
    state: AppState, liste: LazyListState, aktiv: Boolean, onOpen: (String) -> Unit, zuStimmung: () -> Unit, startEbene: String? = null, startLand: String? = null, startAbschnitt: String? = null,
    // Open a section in the Outlook tab (reference of the recession signs)
    zuAusblick: (String) -> Unit = {},
) {
    var modus by rememberSaveable { mutableIntStateOf(GlobusModus.entries.indexOfFirst { it.name.equals(startEbene, ignoreCase = true) }.coerceAtLeast(0)) }
    val m = GlobusModus.entries[modus]
    var karte by remember { mutableStateOf<GlobusKarte?>(null) }
    var imf by remember { mutableStateOf(state.storedImf()) }
    // [Globus Boersen 0.73] Data per country fills in gradually: Yahoo immediately, direct exchanges in the background; only fresh data is colored
    // [Speicher] The data arrives in the background from about forty exchanges, each report rebuilt the whole tab (about
    // thirty times on first opening). It is only read where it is needed: in the Exchange today layer and in the country sheet.
    val staendeZustand = state.globusStaende.collectAsStateWithLifecycle()
    val indizes by remember { derivedStateOf { app.tryfolio.market.IndexStand.freshPercentChanges(staendeZustand.value, java.time.LocalDate.now()) } }
    var fehlt by remember { mutableStateOf(false) }
    var land by remember { mutableStateOf<GlobusLand?>(null) }
    val jahr = remember { java.time.LocalDate.now().year }
    // [Globus Trend und Ebenen] chosen year of the IMF layers, leading indicator, recession signs, portfolio, time of day
    var waehlJahr by rememberSaveable { mutableIntStateOf(jahr) }
    var cli by remember { mutableStateOf(state.storedLeadingIndicator()) }
    var rez by remember { mutableStateOf(state.storedRecession()) }
    // Yield curve and Sahm rule of the recession signs come from the early warning signs of the sentiment
    var fruehwarn by remember { mutableStateOf(state.knownEarlyWarnings()) }
    // World Bank estimate of unemployment (ILO) as fallback for countries without an IMF value
    var wbAlos by remember { mutableStateOf<app.tryfolio.engine.Weltbank.Reihe?>(null) }
    var jetztMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // [Engpaesse] State of the bottlenecks (only loaded when the layer is selected) and the opened bottleneck
    var engpass by remember { mutableStateOf<Engpaesse.Uebersicht?>(null) }
    // [Globus Gesamtbild 0.73] Numbers of the overall picture apart from the IMF (World Bank, conflicts, sanctions, travel advice)
    var gesamtZusatz by remember { mutableStateOf(state.storedGlobeExtras()) }
    // [Laender Historie 0.78] Data of the layers House prices and Real stocks, only loaded when one of them is selected; the
    // returns of the Real stocks layers are fetched by the device from the source when needed (first stored data, then fresh)
    var hist by remember { mutableStateOf(HistorieLader.storedValue()) }
    LaunchedEffect(m) {
        if (m == GlobusModus.AKTIEN1870 || m == GlobusModus.AKTIEN1950) HistorieLader.levelsOf { hist = it }
        else if (hist == null && m == GlobusModus.HAUSPREISE) hist = HistorieLader.loadFrom(false)
    }
    // [Waehrung und Kaufkraft 0.78] Rankings of the HDI and Gini layers, base country of the Price level layer
    var ranglisten by remember { mutableStateOf(WaehrungLader.storedValue()?.rang) }
    LaunchedEffect(m) {
        if (ranglisten == null && (m == GlobusModus.HDI || m == GlobusModus.GINI)) ranglisten = WaehrungLader.loadFrom().rang
        if (m == GlobusModus.HDI || m == GlobusModus.GINI) WaehrungLader.refreshFinder()?.let { ranglisten = it.rang }
    }
    var gesamtOffen by rememberSaveable { mutableStateOf(false) }
    // [Globale Institutionen 0.81] Id of the institution whose members are marked on the globe
    var markiert by rememberSaveable { mutableStateOf<String?>(null) }
    var instDatei by remember { mutableStateOf(InstitutionenLader.storedValue()) }
    LaunchedEffect(markiert) { if (markiert != null && instDatei == null) instDatei = InstitutionenLader.loadFrom() }
    val markiertMit = remember(markiert, instDatei) { markiert?.let { id -> instDatei?.karten?.firstOrNull { k -> k.id == id }?.mitglieder3 } }
    // Ranking of the layer: first the five highest and five lowest, all countries on request
    var rangAlle by rememberSaveable(modus) { mutableStateOf(false) }
    var gesamtGebiete by rememberSaveable { mutableStateOf(false) }
    var stelle by rememberSaveable { mutableStateOf<String?>(null) }
    val bewertung by state.valuation.collectAsStateWithLifecycle()
    val katalog = rememberCatalog()
    val scope = rememberCoroutineScope()
    val monat = remember { java.time.YearMonth.now() }

    LaunchedEffect(aktiv) {
        if (!aktiv) return@LaunchedEffect
        if (karte == null) karte = rethrowCancellation { state.globeMap() }.getOrNull()
        val d = rethrowCancellation { state.imfData(erzwingen = true) }.getOrNull()
        if (d != null) imf = d
        fehlt = d == null && imf == null
        rethrowCancellation { state.globeIndices() }
        wbAlos = rethrowCancellation { state.worldBankSeries("SL.UEM.TOTL.ZS") }.getOrNull()
    }
    // [Speicher] Leading indicator, recession signs and early warning signs (together several fetches from FRED, OECD, Treasury and Yahoo)
    // only fill the world overview further below and the Phase layer. They load as soon as one of the two is needed, not on opening.
    var weltBedarf by remember { mutableStateOf(false) }
    LaunchedEffect(m) { if (m == GlobusModus.PHASE) weltBedarf = true }
    LaunchedEffect(aktiv, weltBedarf) {
        if (!aktiv || !weltBedarf) return@LaunchedEffect
        rethrowCancellation { state.leadingIndicatorData() }.getOrNull()?.let { cli = it }
        rethrowCancellation { state.recessionData() }.getOrNull()?.let { rez = it }
        rethrowCancellation { state.earlyWarning() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { fruehwarn = it }
    }
    // [Globus Gesamtbild 0.73] first the bundled part, the rest follows and completes the picture
    LaunchedEffect(aktiv) {
        if (!aktiv) return@LaunchedEffect
        rethrowCancellation { state.globeExtras { gesamtZusatz = it } }
        // Load the fallback chain for countries without IMF series (World Bank, UN, Factbook)
        rethrowCancellation { state.fullImfData() }.getOrNull()?.let { imf = it }
    }
    // [Engpaesse] first the stored data, then the fetch
    LaunchedEffect(aktiv, m == GlobusModus.ENGPAESSE) {
        if (!aktiv || m != GlobusModus.ENGPAESSE) return@LaunchedEffect
        if (engpass == null) engpass = rethrowCancellation { state.storedChokepoints() }.getOrNull()
        rethrowCancellation { state.chokepointOverview() }.getOrNull()?.let { engpass = it }
    }
    // Target from outside: world situation under the Bottlenecks layer (ENSO and areas of tension)
    var sprungErledigt by remember { mutableStateOf(startAbschnitt == null) }
    LaunchedEffect(aktiv, m, sprungErledigt) {
        if (!aktiv || sprungErledigt || m != GlobusModus.ENGPAESSE || startAbschnitt != "weltlage") return@LaunchedEffect
        sprungErledigt = true
        liste.scrollToKey("globus-weltlage")
    }
    // The exchange hours compute with the clock: anew every minute while the layer is open
    LaunchedEffect(aktiv, m) {
        if (!aktiv || m != GlobusModus.BOERSENZEIT) return@LaunchedEffect
        while (true) { jetztMs = System.currentTimeMillis(); delay(60_000) }
    }

    val jahre = remember(imf, jahr) { imfYearRange(imf, jahr) }
    val wj = waehlJahr.coerceIn(jahre)
    val laenderDepot = remember(katalog) {
        val aus = HashMap<String, String>()
        katalog?.aktien?.forEach { if (it.c.isNotBlank()) aus[it.s] = it.c }
        katalog?.basiswerte?.forEach { if (it.c.isNotBlank()) aus.putIfAbsent(it.s, it.c) }
        katalog?.ipos?.abgeschlossen?.forEach { if (it.c.isNotBlank()) aus.putIfAbsent(it.s, it.c) }
        aus
    }
    // [Globus Depot 0.70] Country of activity instead of domicile, ETFs by index on request
    var etfEin by rememberSaveable { mutableStateOf(true) }
    var herkunft by remember { mutableStateOf<Map<String, app.tryfolio.engine.Taetigkeit.Herkunft>>(emptyMap()) }
    var etfDaten by remember { mutableStateOf<Pair<Map<String, Map<String, Double>>, Map<String, Double>>?>(null) }
    val herkunftWahl = state.account.collectAsStateWithLifecycle().value.herkunftWahl
    LaunchedEffect(aktiv, m == GlobusModus.DEPOT, bewertung.positions.map { it.position.symbol }.toSet(), herkunftWahl) {
        if (!aktiv || m != GlobusModus.DEPOT) return@LaunchedEffect
        rethrowCancellation { state.portfolioOrigin() }.getOrNull()?.let { herkunft = it }
        rethrowCancellation { state.etfCountries() }.getOrNull()?.let { etfDaten = it }
    }
    // [Speicher] Positions only count in the Portfolio layer: the running price reports of the positions otherwise recomputed diversification, values and colors
    // of every layer on each report (several hundred megabytes on the first loading of the globe)
    val depotPositionen = if (m == GlobusModus.DEPOT) bewertung.positions else null
    val depot = remember(depotPositionen, laenderDepot, herkunft, etfEin, etfDaten) {
        val etfs = etfDaten?.first
        app.tryfolio.engine.DepotStreuung.sharesOf(
            // Sold options (negative value) are not an investment in a country
            depotPositionen.orEmpty().filter { it.value > 0 }.map { Triple(it.position.symbol, it.value, etfs?.containsKey(it.position.symbol) == true || app.tryfolio.market.Symbols.typeOf(it.position.symbol) == app.tryfolio.data.AssetType.ETF) },
            { herkunft[it]?.land ?: laenderDepot[it] }, if (etfEin && etfs != null) { s -> etfs[s] } else null,
        )
    }
    val bilanz = remember(depot, etfDaten) {
        app.tryfolio.engine.DepotStreuung.balanceOf(depot, etfDaten?.second.orEmpty(), app.tryfolio.engine.Regionen.aktuell)
    }
    val minute = jetztMs / 60_000L

    val signal = LocalSignal.current
    val ocker = Kategorie.ocker
    // Each layer depends only on its own numbers: the benchmark indices arrive in the background and do not recompute the colors of the overall picture
    val indizesW = if (m == GlobusModus.BOERSE) indizes else null
    val cliW = if (m == GlobusModus.PHASE) cli else null
    val wbAlosW = if (m == GlobusModus.ARBEITSLOS) wbAlos else null
    val zusatzW = if (m == GlobusModus.GESAMT) gesamtZusatz else null
    val histW = if (m == GlobusModus.AKTIEN1870 || m == GlobusModus.AKTIEN1950 || m == GlobusModus.HAUSPREISE) hist else null
    val ranglistenW = if (m == GlobusModus.HDI || m == GlobusModus.GINI) ranglisten else null
    // [Globus Gesamtbild 0.73] Ranking of the current year, becomes more complete with the numbers loaded later
    // [Ruckeln] The globe shares the ranking with the country sheets (GesamtRangCache)
    val gesamtAlle = remember(imf, gesamtZusatz, wj) { imf?.let { GesamtRangCache.allOf(it, gesamtZusatz.orEmpty(), wj) } }.orEmpty()
    // [Speicher] The points of the Overall picture layer are those of the ranking: compute once instead of twice per country
    val gesamtAlleW = if (m == GlobusModus.GESAMT) gesamtAlle else null
    val werte = remember(karte, m, indizesW, imf, wj, depot, monat, wbAlosW, zusatzW, histW, ranglistenW, gesamtAlleW) {
        val k = karte
        val basis = k?.landByA2(app.tryfolio.engine.Regionen.aktuell)?.a3
        if (k != null && gesamtAlleW != null) {
            val punkte = HashMap<String, Double>(gesamtAlleW.size * 2)
            for (r in gesamtAlleW) punkte[r.code] = r.wert
            k.laender.map { punkte[it.a3] }
        } else if (k == null) emptyList() else k.laender.map { claimValue(m, it, indizesW.orEmpty(), imf, wj, cli, monat, depot, wbAlos, jahr, gesamtZusatz, hist, ranglisten, basis) }
    }
    val rangSortiert = remember(karte, werte) { rankValues(karte, werte) }
    val gp = signal.globus
    val imfPhase = if (m == GlobusModus.PHASE) imf else null
    val farben = remember(karte, m, werte, cliW, imfPhase, jahr, depot, monat, minute, signal, markiertMit) {
        val k = karte
        val up = signal.up.toArgb(); val down = signal.down.toArgb(); val neutral = ocker.toArgb()
        val jetzt = java.time.Instant.ofEpochMilli(minute * 60_000L)
        if (k == null) emptyArray<Color>() else Array(k.laender.size) { i ->
            val l = k.laender[i]
            Color(if (markiertMit != null) (if (l.a3 in markiertMit) neutral else gp.gedimmt) else when (m) {
                GlobusModus.PHASE -> GlobusFarbe.phase(Konjunkturphase.von(cli, imf, l.a3, monat, jahr)?.phase, up, down, neutral, gp)
                GlobusModus.BOERSENZEIT -> GlobusFarbe.tradeOf(Boersenzeiten.openOnes(l.a2, jetzt), up, gp)
                GlobusModus.DEPOT -> GlobusFarbe.shareOf(depot.nachLand[l.a2], neutral, gp)
                GlobusModus.ENGPAESSE -> gp.gedimmt
                else -> GlobusFarbe.colorFor(m, werte[i], up, down, neutral, gp)
            })
        }
    }
    val punkte = remember(engpass, m, signal) {
        if (m != GlobusModus.ENGPAESSE) emptyList() else {
            val up = signal.up.toArgb(); val down = signal.down.toArgb()
            Engpaesse.STELLEN.map { GlobusEbenen.Punkt(it.id, it.lon, it.lat, GlobusFarbe.bottleneckColor(engpass?.lage?.get(it.id)?.abw, up, down, gp)) }
        }
    }
    val sonne = remember(m, minute) {
        if (m == GlobusModus.BOERSENZEIT) Boersenzeiten.sunPosition(java.time.Instant.ofEpochMilli(minute * 60_000L)) else null
    }

    val gesamtRang = remember(imf, gesamtZusatz, wj, gesamtAlle, gesamtGebiete) {
        if (gesamtGebiete) gesamtAlle else imf?.let { GesamtRangCache.rankedCountries(it, gesamtZusatz.orEmpty(), wj) } ?: GlobusGesamt.onlyStates(gesamtAlle)
    }

    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        item(key = "globus-wahl") {
            Row(
                Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlobusModus.entries.forEachIndexed { i, x -> Chip(globeModeTitle(x), i == modus) { modus = i } }
            }
        }
        item(key = "globus-kugel") {
            val k = karte
            if (k == null) Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color(gp.hintergrund)), contentAlignment = Alignment.Center) {
                Text(S.loading, style = MaterialTheme.typography.bodyMedium, color = Color(gp.ladeSchrift))
            } else GlobeViewSurface(k, farben, sonne, punkte, { stelle = it }) { land = it }
        }
        // With marked members the color scale does not apply, then only the line of the marking is there
        if (markiert == null) item(key = "globus-legende") { GlobeLegend(m, hist?.jst != null, Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) }
        if (markiert != null) item(key = "globus-markierung") { InstitutionHighlight(markiert!!) { markiert = null } }
        if (m == GlobusModus.ENGPAESSE) {
            item(key = "globus-engpass-liste") { BottleneckList(engpass) { stelle = it } }
            item(key = "globus-weltlage") { WorldSituationBox(state, onOpen) }
        }
        // [0.73] If the IMF data is missing entirely or partly, that is stated, with another attempt
        val imfLuecke = imf?.let { app.tryfolio.engine.Imf.isDatasetIncomplete(it) } == true
        if ((fehlt || imfLuecke) && m.mitJahr) item(key = "globus-fehlt") {
            EmptyHint(if (fehlt) S.globusFehlt else S.globusFehltTeil, S.globusNeuLaden to {
                scope.launch {
                    val n = rethrowCancellation { state.imfData(erzwingen = true) }.getOrNull()
                    if (n != null) imf = n
                    fehlt = n == null && imf == null
                }
            })
        }
        val d = imf
        val k = karte
        if (m.mitJahr) item(key = "globus-jahr") { if (d != null) YearSlider(wj, jahre, jahr) { waehlJahr = it } else androidx.compose.foundation.layout.Spacer(Modifier.height(35.dp)) }
        if (m == GlobusModus.DEPOT) item(key = "globus-depot") {
            GlobePortfolioNote(depot, k, Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        if (m == GlobusModus.DEPOT) item(key = "globus-depot-streuung") {
            PortfolioDiversificationArea(etfEin, { etfEin = it }, bilanz, depot.unzuordenbar, herkunft, bewertung.positions.filter { it.value > 0 }, k, herkunftWahl) { s, l -> state.chooseOrigin(s, l) }
        }
        // [Globale Institutionen 0.81] Info cards on UN, WHO, IMF and others, members can be marked on the globe
        item(key = "globus-institutionen", contentType = "globus-institutionen") { Column(Modifier.fillMaxWidth()) { LoadingSkeleton("globus-institutionen", ix("inst.titel"), 92.dp) { GlobeInstitutions(markiert) { markiert = it } } } }
        if (k != null && m != GlobusModus.BOERSENZEIT && m != GlobusModus.PHASE && m != GlobusModus.ENGPAESSE) {
            rankList(globeModeTitle(m), m, rangSortiert, k, rangAlle, { rangAlle = it }, { economicValueText(m, it) }) { land = it }
        }
        // [Globus Gesamtbild 0.73] Strongest countries overall (overall picture of the current year) under every layer, full list expandable
        if (k != null && gesamtRang.isNotEmpty()) {
            item(key = "globus-gesamtrang") { OverallTopRanking(gesamtRang, k, gesamtOffen, { gesamtOffen = it }, gesamtGebiete, { gesamtGebiete = it }) { land = it } }
            if (gesamtOffen) itemsIndexed(gesamtRang.drop(GESAMT_OBEN), key = { _, r -> "globus-gesamtrang-" + r.code }) { i, r ->
                OverallRankRow(GESAMT_OBEN + i + 1, r, k, trenner = i > 0) { land = it }
            }
        }
        if (d != null && k != null) item(key = "globus-welt") {
            LaunchedEffect(Unit) { weltBedarf = true }
            WorldOverview(d, k, jahr, cli, rez, fruehwarn, monat, zuStimmung, zuAusblick) { land = it }
        }
        item(key = "globus-quelle") {
            // [Globus Gesten 0.70] Sources collected at the end of the tab
            SourcesAppendix(
                listOf(worldOutlookSource(), QuelleLink("OECD (CC BY 4.0)", "https://data-explorer.oecd.org/")) +
                    (if (m == GlobusModus.ENGPAESSE) listOf(QuelleLink(S.quelleIwfPortWatch, Engpaesse.SEITE)) else emptyList()) +
                    (if (m == GlobusModus.HAUSPREISE) listOfNotNull(requiredSource(LaenderQuellen.dallas().first, LaenderQuellen.dallas().second)) else emptyList()) +
                    (if (m == GlobusModus.AKTIEN1870 || m == GlobusModus.AKTIEN1950) listOfNotNull(requiredSource(LaenderQuellen.jst().first, LaenderQuellen.jst().second)) else emptyList()) +
                    (if (m == GlobusModus.HDI) listOf(WaehrungQuellen.undp()) else emptyList()) +
                    (if (m == GlobusModus.GINI) listOf(WaehrungQuellen.worldBankSeries()) else emptyList()) +
                    if (gesamtZusatz == null) emptyList() else listOf(
                        LaenderQuellen.worldBankSeries("").let { QuelleLink(it.first + " (CC BY 4.0)", it.second) },
                        LaenderQuellen.ucdp().let { QuelleLink(it.first + " (CC BY 4.0)", it.second) },
                    ),
                Modifier.padding(top = 12.dp),
            )
            Spacer(Modifier.height(40.dp))
        }
    }
    // [0.73] If a security is opened from the country sheet, the sheet closes (otherwise the stock would stay invisible behind
    // it) and comes back at the same place after going back: country, scroll position and expanded sections remain.
    var landA3 by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(land) { land?.let { landA3 = it.a3 } }
    LaunchedEffect(karte) { if (land == null) landA3?.let { a -> land = karte?.landByA3(a) } }
    // [0.73] Jump from the impact network and the card "Abhaengigkeiten" (Dependencies): open the country (alpha-2) once
    var startLandOffen by rememberSaveable { mutableStateOf(startLand) }
    LaunchedEffect(karte) { startLandOffen?.let { a2 -> karte?.landByA2(a2)?.let { land = it; startLandOffen = null } } }
    val landRueck = rememberReturnState()
    val landHalter = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val landScroll = rememberSaveable(land?.a3, saver = LazyListState.Saver) { LazyListState() }
    land?.let { l ->
        val schluessel = "laender-" + l.a3
        if (!landRueck.wartet) landHalter.SaveableStateProvider(schluessel) {
            CountrySheet(
                state, l, staendeZustand.value, imf, wj, landScroll, landRueck.sofort,
                onOpen = { s -> landRueck.leave(); onOpen(s) },
            ) { land = null; landA3 = null; landRueck.forgetAll(); landHalter.removeState(schluessel) }
        }
        SheetSnapshot(landRueck, "laender") { CountrySheetContent(state, l, staendeZustand.value, imf, wj, landScroll, {}) }
    }
    // A security from a bottleneck sheet: the sheet closes (otherwise the stock would stay invisible behind it) and
    // comes back at the same place after going back
    stelle?.let { id -> ReturnableSheet("engpass-$id") { w -> BottleneckSheet(state, id, engpass, karte, { s -> w.leave(); onOpen(s) }) { stelle = null } } }
}

private fun claimValue(
    m: GlobusModus, l: GlobusLand, indizes: Map<String, Double>, d: Imf.Datensatz?, jahr: Int,
    cli: Fruehindikator.Datensatz?, monat: java.time.YearMonth, depot: GlobusEbenen.Anteile,
    alos: app.tryfolio.engine.Weltbank.Reihe?, heute: Int, zusatz: Map<String, GlobusGesamt.Zusatz>?,
    hist: HistorieLader.Stand? = null, ranglisten: app.tryfolio.engine.Ranglisten.Datei? = null, basis: String? = null,
): Double? = when (m) {
    GlobusModus.PREISNIVEAU -> d?.let { app.tryfolio.engine.Preisniveau.priceLevel(it, l.a3, app.tryfolio.engine.Preisniveau.basisOf(it, basis, jahr), jahr) }
    GlobusModus.KKP -> d?.let { app.tryfolio.engine.Preisniveau.priceLevel(it, l.a3, app.tryfolio.engine.Preisniveau.USA, jahr) }
        ?.let { app.tryfolio.engine.Preisniveau.valuationOf(it) }
    GlobusModus.HDI -> ranglisten?.let { app.tryfolio.engine.Ranglisten.valueFor(it, app.tryfolio.engine.Ranglisten.Index.HDI, l.a3) }
    GlobusModus.GINI -> ranglisten?.let { app.tryfolio.engine.Ranglisten.valueFor(it, app.tryfolio.engine.Ranglisten.Index.GINI, l.a3) }
    GlobusModus.HAUSPREISE -> hist?.haus?.let { h -> h.laender[l.a3]?.let { Hauspreise.coreOf(h, it).abweichung } }
    GlobusModus.AKTIEN1870 -> hist?.jst?.laender?.get(l.a3)?.let { HistorieJst.stockReturn(it) }
    GlobusModus.AKTIEN1950 -> hist?.jst?.laender?.get(l.a3)?.let { HistorieJst.stockReturn(it, 1950) }
    GlobusModus.GESAMT -> d?.let { GlobusGesamt.calculateIt(it, l.a3, jahr, zusatz?.get(l.a3))?.punkte }
    GlobusModus.BOERSE -> indizes[l.a2]
    // Phase and Exchange hours have no number for a ranking
    GlobusModus.PHASE, GlobusModus.BOERSENZEIT, GlobusModus.ENGPAESSE -> null
    GlobusModus.DEPOT -> depot.nachLand[l.a2]?.times(100.0)
    GlobusModus.ARBEITSLOS -> d?.let { Imf.countryOf(it, l.a3, jahr) }?.arbeitslosigkeit
        // Fallback without IMF value: latest World Bank estimate, in the current year or in the year of the estimate
        ?: alos?.werte?.get(l.a3)?.takeIf { jahr == heute || it.jahr == jahr }?.wert
    else -> d?.let { Imf.countryOf(it, l.a3, jahr) }?.let {
        when (m) {
            GlobusModus.WACHSTUM -> it.wachstum
            GlobusModus.AUSBLICK -> it.ausblick
            GlobusModus.ARBEITSLOS -> it.arbeitslosigkeit
            GlobusModus.SCHULDEN -> it.schulden
            GlobusModus.LEISTUNG -> it.leistungsbilanz
            else -> it.inflation
        }
    }
}

// [Globus Trend und Ebenen] Years of the slider: from 2000 (as far as the IMF data set reaches back) to the last forecast year.
private fun imfYearRange(d: Imf.Datensatz?, jahr: Int): IntRange {
    val alle = d?.werte?.get(Imf.WACHSTUM)?.values?.flatMap { it.keys }.orEmpty()
    if (alle.isEmpty()) return jahr..jahr
    return maxOf(2000, alle.min())..alle.max()
}

// Number of a layer for the ranking
private fun economicValueText(m: GlobusModus, v: Double): String = when (m) {
    // Total score from 0 to 100
    GlobusModus.GESAMT -> v.roundToInt().toString()
    GlobusModus.BOERSE, GlobusModus.WACHSTUM, GlobusModus.AUSBLICK, GlobusModus.LEISTUNG, GlobusModus.AKTIEN1870, GlobusModus.AKTIEN1950 -> Fmt.signedPct(v, 1)
    GlobusModus.HAUSPREISE, GlobusModus.KKP -> Fmt.signedPct(v, 0)
    GlobusModus.PHASE, GlobusModus.GINI -> Fmt.num(v, 1)
    GlobusModus.HDI -> Fmt.num(v, 3)
    GlobusModus.SCHULDEN, GlobusModus.PREISNIVEAU -> Fmt.pct(v, 0)
    else -> Fmt.pct(v, 1)
}

// The globe itself: dragging rotates (with momentum), two fingers or mouse wheel zoom, a tap selects a country.
@Composable
internal fun GlobeViewSurface(
    karte: GlobusKarte, farben: Array<Color>, sonne: Boersenzeiten.Sonne?, punkte: List<GlobusEbenen.Punkt>, onPunkt: (String) -> Unit, onLand: (GlobusLand) -> Unit,
) {
    var lon by remember { mutableDoubleStateOf(10.0) }
    var lat by remember { mutableDoubleStateOf(28.0) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var groesse by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()
    var schwung by remember { mutableStateOf<Job?>(null) }
    val dichte = LocalDensity.current.density
    val gp = LocalSignal.current.globus
    val ansicht = remember { GlobusAnsicht() }
    val pfade = remember(karte) { Array(karte.laender.size) { Path().also { p -> p.fillType = PathFillType.EvenOdd } } }
    val adapter = remember(pfade) { Array(pfade.size) { ComposePfad(pfade[it]) } }
    val grenzen = remember(karte) { Path() }
    val grenzAdapter = remember(grenzen) { ComposePfad(grenzen) }
    val tmp = remember { DoubleArray(2) }
    val bild = remember { FloatArray(2) }
    val nachtPfad = remember { Path() }
    val nachtAdapter = remember(nachtPfad) { ComposePfad(nachtPfad) }
    // [Speicher] Create drawing styles once instead of in every draw pass (up to sixty times per second while rotating)
    val grenzStil = remember(dichte) { Stroke(width = 0.6f * dichte, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val randStil = remember(dichte) { Stroke(width = 1f * dichte) }
    val punktStil = remember(dichte) { Stroke(width = 1.2f * dichte) }
    // [Globus Gesten 0.70] Country names from a zoom level
    val deutsch = I18n.locale.language == "de"
    val namen = remember(karte, deutsch) { GlobusNamen(karte, deutsch) }
    val messer = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 256)

    fun radius(): Float = min(groesse.width, groesse.height) / 2f * 0.94f * zoom

    fun drehen(dx: Float, dy: Float) {
        val r = radius()
        if (r <= 1f) return
        val grad = Math.toDegrees((1.0 / r))
        var l = lon - dx * grad
        if (l > 180.0) l -= 360.0 else if (l < -180.0) l += 360.0
        lon = l
        lat = (lat + dy * grad).coerceIn(-BREITE_MAX, BREITE_MAX)
    }

    fun handleGlobeTap(p: Offset) {
        if (groesse.width == 0) return
        ansicht.setValueOf(lon, lat, groesse.width / 2f, groesse.height / 2f, radius())
        // Bottlenecks layer: the nearest point within about a thumb's radius wins over the country
        if (punkte.isNotEmpty()) {
            var bester: String? = null
            var abstand = 34f * dichte
            for (pt in punkte) {
                if (!ansicht.projectToScreen(pt.lon, pt.lat, bild)) continue
                val d = kotlin.math.hypot(bild[0] - p.x, bild[1] - p.y)
                if (d < abstand) { abstand = d; bester = pt.id }
            }
            if (bester != null) { onPunkt(bester); return }
        }
        if (!ansicht.unprojectFromScreen(p.x, p.y, tmp)) return
        // About a finger's width of leeway for small states
        val tol = Math.toDegrees(10.0 * dichte / radius().toDouble()).coerceAtMost(4.0)
        karte.landAt(tmp[0], tmp[1], tol)?.let(onLand)
    }

    // [Globus Gesten 0.73] Dragging on the globe never closes the own page (Markets)
    Box(Modifier.fillMaxWidth().aspectRatio(1f).swipeLock()) {
    Canvas(
        // Own layer: the sphere is only redrawn when it changes itself, not when something next to it scrolls.
        Modifier.fillMaxSize().graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.clipToBounds().background(Color(gp.hintergrund)).onSizeChanged { groesse = it }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        if (e.type == PointerEventType.Scroll) {
                            val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                            zoom = (zoom * exp(-dy * 0.12f)).coerceIn(ZOOM_MIN, ZOOM_MAX)
                            e.changes.forEach { it.consume() }
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    schwung?.cancel()
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    var bewegt = false
                    var gesamt = Offset.Zero
                    while (true) {
                        val ev = awaitPointerEvent()
                        val offen = ev.changes.filter { it.pressed }
                        if (offen.isEmpty()) {
                            val up = ev.changes.firstOrNull()
                            if (!bewegt && up != null && up.changedToUp()) handleGlobeTap(down.position)
                            else if (bewegt) {
                                val v = tracker.calculateVelocity()
                                if (abs(v.x) + abs(v.y) > 200f) {
                                    schwung = scope.launch {
                                        var vx = v.x; var vy = v.y
                                        var zuletzt = System.nanoTime()
                                        while (abs(vx) + abs(vy) > 25f) {
                                            delay(16)
                                            val jetzt = System.nanoTime()
                                            val dt = (jetzt - zuletzt) / 1e9f
                                            zuletzt = jetzt
                                            drehen(vx * dt, vy * dt)
                                            val f = exp(-3.2f * dt)
                                            vx *= f; vy *= f
                                        }
                                    }
                                }
                            }
                            break
                        }
                        if (offen.size >= 2) {
                            bewegt = true
                            val a = offen[0].position; val b = offen[1].position
                            val abstand = (a - b).getDistance()
                            val pa = offen[0].previousPosition; val pb = offen[1].previousPosition
                            val vorher = (pa - pb).getDistance()
                            if (vorher > 1f && abstand > 1f) zoom = (zoom * abstand / vorher).coerceIn(ZOOM_MIN, ZOOM_MAX)
                            offen.forEach { it.consume() }
                            continue
                        }
                        val c = offen[0]
                        tracker.addPosition(c.uptimeMillis, c.position)
                        if (c.positionChanged()) {
                            val delta = c.position - c.previousPosition
                            gesamt += delta
                            if (!bewegt && gesamt.getDistance() > slop) bewegt = true
                            if (bewegt) { drehen(delta.x, delta.y); c.consume() }
                        }
                    }
                }
            },
    ) {
        val r = min(size.width, size.height) / 2f * 0.94f * zoom
        ansicht.setValueOf(lon, lat, size.width / 2f, size.height / 2f, r)
        val mitte = Offset(size.width / 2f, size.height / 2f)
        drawCircle(Color(gp.kugel), r, mitte)
        val mindest = 0.8f
        for (i in pfade.indices) {
            val p = pfade[i]
            p.rewind()
            if (GlobusZeichner.areaOf(karte.laender[i], ansicht, adapter[i], mindest)) {
                drawPath(p, farben.getOrElse(i) { Color(gp.ohneDaten) })
            }
        }
        // Night side (Exchange hours layer): darker hemisphere from the position of the sun
        if (sonne != null) {
            nachtPfad.rewind()
            if (Boersenzeiten.nightPath(sonne, ansicht, nachtAdapter)) drawPath(nachtPfad, Color(gp.nacht))
        }
        grenzen.rewind()
        GlobusZeichner.lineSet(karte.linien, ansicht, grenzAdapter, mindest)
        drawPath(
            grenzen, Color(gp.grenze).copy(alpha = 0.75f),
            style = grenzStil,
        )
        // Points of the Bottlenecks layer: ring and filled dot
        for (pt in punkte) {
            if (!ansicht.projectToScreen(pt.lon, pt.lat, bild)) continue
            val o = Offset(bild[0], bild[1])
            drawCircle(Color(pt.farbe).copy(alpha = 0.3f), 11f * dichte, o)
            drawCircle(Color(pt.farbe), 6f * dichte, o)
            drawCircle(Color.White.copy(alpha = 0.85f), 6f * dichte, o, style = punktStil)
        }
        namen.drawAll(this, messer, ansicht, zoom, r, Color(gp.schrift), Color(gp.schriftRand))
        drawCircle(Color(gp.rand), r, mitte, style = randStil)
    }
    }
}

// Small legend per layer: gradient from weak to strong, color boxes (phases, exchange) and „Keine Daten“ (No data).
@Composable
private fun GlobeLegend(m: GlobusModus, aktienGeladen: Boolean, modifier: Modifier) {
    val signal = LocalSignal.current
    val gp = signal.globus
    // Middle of the gradients as on the map (GlobusFarbe.neutralGray)
    val grau = Color(GlobusFarbe.neutralGray(gp))
    val schrift = MaterialTheme.typography.labelSmall
    val keine = Color(gp.ohneDaten)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (m) {
            GlobusModus.PHASE -> {
                val phasen = Fruehindikator.Phase.entries
                val farbe = { p: Fruehindikator.Phase ->
                    Color(GlobusFarbe.phase(p, signal.up.toArgb(), signal.down.toArgb(), Kategorie.ocker.toArgb(), gp))
                }
                for (zeile in phasen.chunked(2)) Row(Modifier.fillMaxWidth()) {
                    for (p in zeile) Box(Modifier.weight(1f)) { ColorSwatch(farbe(p), S.trendPhase(p)) }
                }
                ColorSwatch(keine, S.globusKeineDaten)
                Hinweis(S.globusLegPhase)
            }
            GlobusModus.BOERSENZEIT -> {
                Row(Modifier.fillMaxWidth()) {
                    Box(Modifier.weight(1f)) { ColorSwatch(signal.up, S.globusOffen) }
                    Box(Modifier.weight(1f)) { ColorSwatch(grau, S.globusGeschlossen) }
                    Box(Modifier.weight(1f)) { ColorSwatch(keine, S.globusKeineDaten) }
                }
                Hinweis(S.globusLegBoerse)
            }
            GlobusModus.ENGPAESSE -> {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(Fmt.signedPct(-Engpaesse.VOLL_PROZENT, 0), style = schrift, maxLines = 1, softWrap = false)
                    Box(Modifier.padding(horizontal = 8.dp).weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Brush.horizontalGradient(listOf(signal.down, Color(gp.punktOhne), signal.up))))
                    Text(Fmt.signedPct(Engpaesse.VOLL_PROZENT, 0), style = schrift, maxLines = 1, softWrap = false)
                }
                ColorSwatch(Color(gp.punktOhne), S.engOhneVergleich)
                Hinweis(S.globusLegEngpaesse)
            }
            GlobusModus.DEPOT -> {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(Fmt.pct(0.0, 0), style = schrift, maxLines = 1, softWrap = false)
                    Box(Modifier.padding(horizontal = 8.dp).weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Brush.horizontalGradient(listOf(grau, Kategorie.ocker))))
                    Text(Fmt.pct(GlobusFarbe.ANTEIL_VOLL * 100, 0), style = schrift, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(16.dp))
                    ColorSwatch(keine, S.globusKeineDaten)
                }
                Hinweis(S.globusLegDepot)
            }
            GlobusModus.GESAMT -> {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("0", style = schrift, maxLines = 1, softWrap = false)
                    Box(Modifier.padding(horizontal = 8.dp).weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Brush.horizontalGradient(listOf(signal.down, grau, signal.up))))
                    Text("100", style = schrift, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(16.dp))
                    ColorSwatch(keine, S.globusKeineDaten)
                }
                Hinweis(app.tryfolio.i18n.Runde7dTexte.t("gl.gesamt"))
            }
            else -> {
                val voll = GlobusFarbe.fullValue(m)
                val mitte = GlobusFarbe.middleOf(m)
                val farben = when {
                    m == GlobusModus.INFLATION -> listOf(grau, Kategorie.ocker)
                    GlobusFarbe.noVerdictReason(m) -> listOf(Color(GlobusFarbe.ERHOLUNG), grau, Kategorie.ocker)
                    GlobusFarbe.isLowGood(m) -> listOf(signal.up, grau, signal.down)
                    else -> listOf(signal.down, grau, signal.up)
                }
                val vorzeichen = m == GlobusModus.BOERSE || m == GlobusModus.WACHSTUM || m == GlobusModus.AUSBLICK || m == GlobusModus.LEISTUNG ||
                    m == GlobusModus.HAUSPREISE || m == GlobusModus.AKTIEN1870 || m == GlobusModus.AKTIEN1950 || m == GlobusModus.KKP
                fun text(v: Double) = when {
                    m == GlobusModus.HDI -> Fmt.num(v, 1)
                    m == GlobusModus.GINI -> Fmt.num(v, 0)
                    vorzeichen -> Fmt.signedPct(v, 0)
                    else -> Fmt.pct(v, 0)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (m == GlobusModus.INFLATION) text(0.0) else text(mitte - voll), style = schrift, maxLines = 1, softWrap = false)
                    Box(Modifier.padding(horizontal = 8.dp).weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Brush.horizontalGradient(farben)))
                    Text(if (m == GlobusModus.INFLATION) text(voll) else text(mitte + voll), style = schrift, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(16.dp))
                    ColorSwatch(keine, S.globusKeineDaten)
                }
                when (m) {
                    GlobusModus.BOERSE -> Hinweis(S.globusLegBoerseHeute)
                    GlobusModus.WACHSTUM -> Hinweis(Verstaendnis081Texte.t("gl.wachstum"))
                    GlobusModus.AUSBLICK -> Hinweis(Verstaendnis081Texte.t("gl.ausblick"))
                    GlobusModus.INFLATION -> Hinweis(Verstaendnis081Texte.t("gl.inflation"))
                    GlobusModus.ARBEITSLOS -> Hinweis(S.globusLegArbeitslos)
                    GlobusModus.SCHULDEN -> Hinweis(S.globusLegSchulden)
                    GlobusModus.LEISTUNG -> Hinweis(S.globusLegLeistung)
                    GlobusModus.HAUSPREISE -> Hinweis(S.globusLegHaus)
                    GlobusModus.AKTIEN1870 -> Hinweis(if (aktienGeladen) S.globusLegAktien1870 else S.histLaedt)
                    GlobusModus.AKTIEN1950 -> Hinweis(if (aktienGeladen) S.globusLegAktien1950 else S.histLaedt)
                    GlobusModus.PREISNIVEAU -> Hinweis(S.globusLegPreisniveau)
                    GlobusModus.KKP -> Hinweis(S.globusLegKkp)
                    GlobusModus.HDI -> Hinweis(S.globusLegHdi)
                    GlobusModus.GINI -> Hinweis(S.globusLegGini)
                    else -> {}
                }
            }
        }
    }
}

@Composable
private fun ColorSwatch(farbe: Color, text: String) {
    // In the light design the box gets a fine border, otherwise a light box disappears on a light background
    val rand = Modifier.border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f), RoundedCornerShape(3.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(12.dp).height(12.dp).clip(RoundedCornerShape(3.dp)).then(rand).background(farbe))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Hinweis(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// Time slider of the IMF layers: year from 2000 (as far as available) to the last forecast year, forecast years marked in the label.
// [0.71] Collapsed, because a swipe across the globe otherwise tends to get stuck on the slider; a tap on the line expands
// it, and away from the current year a tap on "Zurueck auf ..." (Back to ...) resets the year.
@Composable
private fun YearSlider(wahl: Int, jahre: IntRange, aktuell: Int, onWahl: (Int) -> Unit) {
    if (jahre.first >= jahre.last) return
    var offen by rememberSaveable { mutableStateOf(false) }
    val schrift = MaterialTheme.typography.labelSmall
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val bez = S.globusJahrRegler
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row(
            Modifier.fillMaxWidth().rowClick { offen = !offen }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(S.globusYearText(wahl, wahl >= aktuell), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
            if (wahl != aktuell) {
                Text(
                    S.globusYearBack(aktuell), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false,
                    modifier = Modifier.textClick(8.dp) { onWahl(aktuell) }.padding(horizontal = 8.dp, vertical = 4.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            ExpandArrow(offen)
        }
        if (offen) {
            Slider(
                value = wahl.toFloat(), onValueChange = { onWahl(it.roundToInt().coerceIn(jahre)) },
                valueRange = jahre.first.toFloat()..jahre.last.toFloat(), steps = (jahre.last - jahre.first - 1).coerceAtLeast(0),
                modifier = Modifier.semantics { contentDescription = bez },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${jahre.first}", style = schrift, color = grau, maxLines = 1, softWrap = false)
                Text(S.globusYearText(jahre.last, jahre.last >= aktuell), style = schrift, color = grau, maxLines = 1, softWrap = false)
            }
        }
    }
}

// For the My portfolio layer: share without a country and note if one country is over half.
@Composable
private fun GlobePortfolioNote(depot: GlobusEbenen.Anteile, karte: GlobusKarte?, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (depot.leer) {
            Hinweis(S.globusDepotLeer)
            return@Column
        }
        if (depot.unzuordenbar > 0.0) Hinweis(S.globusPortfolioUnassigned(Fmt.pct(depot.unzuordenbar * 100, 0)))
        val g = depot.groesstes
        if (g != null && g.value > GlobusEbenen.KLUMPEN) {
            val name = karte?.landByA2(g.key)?.name(I18n.locale.language == "de") ?: g.key
            Text(S.globusCluster(name, Fmt.pct(g.value * 100, 0)), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// All countries of the active layer with a value, sorted descending (without duplicates and without invalid values).
private fun rankValues(karte: GlobusKarte?, werte: List<Double?>): List<GlobusEbenen.Rang> {
    val k = karte ?: return emptyList()
    return werte.mapIndexedNotNull { i, w -> w?.takeIf { it.isFinite() }?.let { GlobusEbenen.Rang(k.laender[i].a3, it) } }
        .distinctBy { it.code }.sortedByDescending { it.wert }
}

// This many highest and lowest countries are shown first; the rest behind "Alle n" (All n).
private const val RANG_KURZ = 5

// Color of a bar of the ranking: good green, bad red; layers without judgment and shares neutral.
@Composable
private fun rankColor(m: GlobusModus, wert: Double): Color {
    val signal = LocalSignal.current
    if (GlobusFarbe.noVerdictReason(m) || m == GlobusModus.INFLATION || m == GlobusModus.DEPOT) return AnteilsFarben.sequenceOf(0)
    val gut = if (GlobusFarbe.isLowGood(m)) wert < GlobusFarbe.middleOf(m) else wert > GlobusFarbe.middleOf(m)
    return if (gut) signal.up else signal.down
}

// The five highest and five lowest countries of the active layer as bars, tapping opens the country sheet. "Alle n"
// shows the whole list; each line is a LazyColumn item.
private fun LazyListScope.rankList(
    ebene: String, m: GlobusModus, sortiert: List<GlobusEbenen.Rang>, karte: GlobusKarte, alle: Boolean, onAlle: (Boolean) -> Unit,
    text: (Double) -> String, onLand: (GlobusLand) -> Unit,
) {
    if (sortiert.isEmpty()) return
    val (oben, unten) = GlobusEbenen.rankingOf(sortiert, RANG_KURZ)
    val gruppen: List<Pair<String?, List<GlobusEbenen.Rang>>> =
        if (alle) listOf(null to sortiert) else listOf(S.globusHoechste to oben, S.globusNiedrigste to unten)
    val groesste = sortiert.maxOf { abs(it.wert) }.takeIf { it > 0.0 } ?: 1.0
    item(key = "globus-rang", contentType = "rang-kopf") {
        Text(S.globusRanking(ebene), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 4.dp))
    }
    gruppen.forEachIndexed { gi, (titel, liste) ->
        if (liste.isEmpty()) return@forEachIndexed
        if (titel != null) item(key = "globus-rang-t$gi", contentType = "rang-titel") {
            Text(titel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp))
        }
        items(liste.size, key = { "globus-rang-$gi-" + liste[it].code }, contentType = { "rang-zeile" }) { i ->
            val r = liste[i]
            val l = karte.landByA3(r.code)
            if (l != null) Column {
                if (i > 0) SeparatorLine()
                ShareBar(l.name(I18n.locale.language == "de"), text(r.wert), abs(r.wert) / groesste, rankColor(m, r.wert)) { onLand(l) }
            }
        }
    }
    if (sortiert.size > 2 * RANG_KURZ) item(key = "globus-rang-mehr", contentType = "rang-mehr") {
        ListArrow(alle, label = if (alle) S.less else S.bbAll(sortiert.size)) { onAlle(!alle) }
    }
}

private fun countryNameOf(k: GlobusKarte, code: String) = k.landByA3(code)?.name(I18n.locale.language == "de") ?: code

// Sheet on a country (0.70): header with metrics, then country, economy, structure, market, trend, companies, trade,
// society, risks and news. Rare items are expandable, the sources are collected at the end.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CountrySheet(
    state: AppState, land: GlobusLand, staende: Map<String, app.tryfolio.market.IndexStand.Wert>, imf: Imf.Datensatz?, jahr: Int, scroll: LazyListState, sofort: Boolean,
    onOpen: (String) -> Unit, onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetStateFor(sofort),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        CountrySheetContent(state, land, staende, imf, jahr, scroll, onOpen)
    }
}

// Content of the country sheet without window; also as an image below the page opened from the sheet (SheetSnapshot).
@Composable
internal fun CountrySheetContent(
    state: AppState, land: GlobusLand, staende: Map<String, app.tryfolio.market.IndexStand.Wert>, imf: Imf.Datensatz?, jahr: Int, scroll: LazyListState,
    onOpen: (String) -> Unit,
) {
    val signal = LocalSignal.current
    val z = remember(land, imf) { imf?.let { Imf.countryOf(it, land.a3, jahr) } }
    val index = GlobusIndizes.NACH_LAND[land.a2] ?: GlobusIndizes.DIREKT[land.a2]
    val stand = staende[land.a2]
    val geladen = rememberCountryData(state, land)
    var indexInfo by remember(land) { mutableStateOf<Pair<String, String>?>(null) }
    val sammler = remember(land) { androidx.compose.runtime.mutableStateListOf<QuelleLink>() }
    val blattSpeicher = remember(land) { BlattSpeicher() }
    androidx.compose.runtime.CompositionLocalProvider(LocalQuellenSammler provides sammler, LocalBlattSpeicher provides blattSpeicher) {
        KeepScrollPosition(scroll)
        // [R25] Each section is its own item with key and contentType; scrolling is via the LazyListState
        LazyColumn(Modifier.fillMaxWidth(), state = scroll, contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "kopf", contentType = "kopf") {
                Column(Modifier.fillMaxWidth()) {
                    Text(land.name(I18n.locale.language == "de"), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(horizontal = 20.dp))
                    CountryIndexRow(state, land.a2, index, stand) { indexInfo = it }
                }
            }
            // [Globus Gesamtbild 0.73] Points per country with the five areas
            item(key = "gesamt", contentType = "gesamt") { Column(Modifier.fillMaxWidth()) { CountryOverall(state, land, imf, jahr) } }
            item(key = "land-kopf", contentType = "land-kopf") { Column(Modifier.fillMaxWidth()) { CountryHeader(land, z, imf, jahr, geladen) } }
            item(key = "steckbrief", contentType = "steckbrief") { Column(Modifier.fillMaxWidth()) { CountryProfile(state, land, geladen) } }
            // [Politik je Land 0.80] Political system and authorities as an organization chart
            item(key = "politik", contentType = "politik") { Column(Modifier.fillMaxWidth()) { CountryPoliticalSystem(state, land) } }
            // [Regierung und Agenda 0.81] Governing parties with position on economic issues
            item(key = "regierung", contentType = "regierung") { Column(Modifier.fillMaxWidth()) { CountryGovernment(land) } }
            item(key = "behoerden", contentType = "behoerden") { Column(Modifier.fillMaxWidth()) { CountryAuthorities(state, land) } }
            // [Boerse und Institutionen 0.81] Exchange system, independence of supervision, judiciary and central bank
            item(key = "boerse-inst", contentType = "boerse-inst") { Column(Modifier.fillMaxWidth()) { CountryExchangeInstitutions(land) } }
            item(key = "wirtschaft", contentType = "wirtschaft") { Column(Modifier.fillMaxWidth()) { CountryEconomy(land, z, imf, jahr) } }
            item(key = "schulden", contentType = "schulden") { Column(Modifier.fillMaxWidth()) { CountryDebt(state, land, imf) } } // [0.78] Debt sustainability
            item(key = "waehrung", contentType = "waehrung") { Column(Modifier.fillMaxWidth()) { CountryCurrency(state, land, imf, jahr) } } // [Currency and purchasing power 0.78]
            item(key = "hauspreise", contentType = "hauspreise") { Column(Modifier.fillMaxWidth()) { CountryHousePrices(land) } } // [Laender Historie 0.78]
            item(key = "historie", contentType = "historie") { Column(Modifier.fillMaxWidth()) { CountryHistory(land) } }
            item(key = "langreihen", contentType = "langreihen") { Column(Modifier.fillMaxWidth()) { CountryLongSeries(land) } } // [Lange Reihen 0.78]
            item(key = "konflikt-reihe", contentType = "konflikt-reihe") { Column(Modifier.fillMaxWidth()) { CountryConflictSeries(land) } } // [Lange Lage] Conflicts since 1946
            item(key = "gpr-land", contentType = "gpr-land") { Column(Modifier.fillMaxWidth()) { CountryGpr(land) } } // [Lange Lage] Geopolitical risk since 1900
            item(key = "struktur", contentType = "struktur") { Column(Modifier.fillMaxWidth()) { CountryStructure(state, land, jahr, geladen) } }
            item(key = "leitzins", contentType = "leitzins") { Column(Modifier.fillMaxWidth()) { CountryPolicyRate(state, land) } } // [Leitzins 0.78]
            item(key = "markt", contentType = "markt") { Column(Modifier.fillMaxWidth()) { CountryMarketSection(land, jahr, onOpen, geladen) } }
            item(key = "trend", contentType = "trend") { Column(Modifier.fillMaxWidth()) { CountryTrend(state, land, imf, jahr) } }
            item(key = "unternehmen", contentType = "unternehmen") { Column(Modifier.fillMaxWidth()) { CountryCompanies(state, land, onOpen) } }
            item(key = "handel", contentType = "handel") { Column(Modifier.fillMaxWidth()) { CountryTrade(land, geladen) } }
            item(key = "risiken", contentType = "risiken") { Column(Modifier.fillMaxWidth()) { CountryRisks(state, land) } }
            // [Laender Strukturen 0.70], with the structural metrics from the risks
            item(key = "strukturen", contentType = "strukturen") { Column(Modifier.fillMaxWidth()) { LaenderStrukturen(state, land) } }
            if (land.a2.isNotEmpty()) item(key = "wirkung", contentType = "wirkung") {
                // The page shows the own securities that are domiciled or do business in this country; without such a security it does not exist
                val hatWerte by androidx.compose.runtime.produceState(false, land.a2) {
                    value = runCatching {
                        val (d, w) = state.impactHoldings()
                        (d + w).any { it.wert.land == land.a2 || it.wert.sitz == land.a2 }
                    }.getOrDefault(false)
                }
                if (hatWerte) NavRow(S.wnTitel, S.abhWirkungUnter) { onOpen(WIRKUNG_PRAEFIX + "land:" + land.a2) }
            }
            // [Laenderblatt 0.70] Here follows the section "Strukturelle Probleme" (Structural problems)
            // Electricity: wholesale price (ENTSO-E, with token) and for Germany generation and consumption (SMARD)
            if (app.tryfolio.engine.StromMarkt.zone(land.a2) != null) item(key = "strom", contentType = "strom") { Column(Modifier.fillMaxWidth()) { CountryPower(state, land, onOpen) } }
            item(key = "eea", contentType = "eea") { Column(Modifier.fillMaxWidth()) { EuropeEnergyAgricultureCard(land) } }
            item(key = "klima-laender", contentType = "klima-laender") { Column(Modifier.fillMaxWidth()) { ClimateCountryCard(state, land) } }
            item(key = "mehr", contentType = "mehr") { Column(Modifier.fillMaxWidth()) { CountryMore(land, geladen) } }
            item(key = "quellen", contentType = "quellen") {
                Column(Modifier.fillMaxWidth()) {
                    SourcesAppendix(sammler.toList())
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
    indexInfo?.let { (titel, text) -> MarketInfoSheet(titel, text) { indexInfo = null } }
}

// Collapsible world overview: world growth with path, recessions, climbers and decliners, risks.
@Composable
private fun WorldOverview(
    d: Imf.Datensatz, karte: GlobusKarte, jahr: Int, cli: Fruehindikator.Datensatz?, rez: WeltRezession.Daten?,
    fruehwarn: List<app.tryfolio.engine.Fruehwarnung.Zeichen>,
    monat: java.time.YearMonth, zuStimmung: () -> Unit, zuAusblick: (String) -> Unit, onLand: (GlobusLand) -> Unit,
) {
    var offen by rememberSaveable { mutableStateOf(true) }
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    val welt = remember(cli, d, monat, jahr) { Konjunkturphase.worldBasis(cli, d, monat, jahr) }
    val u = remember(d, jahr) { Imf.economyOverview(d, jahr) }
    val signal = LocalSignal.current
    Row(
        Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(S.globusWelt, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        ExpandArrow(offen)
    }
    if (!offen) return
    // [Globus Gesten 0.70] Growth per year, drivers, shares and climbers in a separate file
    WorldOutlookBox(d, karte, jahr, onLand)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (u.laender > 0) {
            // [0.73] Own heading, lines and bullet points are indented equally
            LbSubHeader(S.wwRezTitel)
            LbRow(S.lbRezLaender, S.lbShareOf(u.rezession, u.laender, Fmt.pct(u.rezession * 100.0 / u.laender, 0))) { info = S.rezTitelWachstum to S.rezInfoWachstum }
            u.rezessionAnteil?.let { LbRow(S.lbRezBip, Fmt.pct(it * 100, 0)) { info = S.rezTitelWachstum to S.rezInfoWachstum } }
        }
        if (u.abschwaecher.isNotEmpty()) RankRow(S.globusAbschwaecher, u.abschwaecher.map { rankPathText(countryNameOf(karte, it.code), it) }, signal.down)
        val risiken = ArrayList<String>()
        if (u.hoheInflationAnzahl > 0) risiken += S.globusHighInflation(u.hoheInflationAnzahl, u.hoheInflation.joinToString(", ") { countryNameOf(karte, it.code) })
        if (u.schuldenSchwachAnzahl > 0) risiken += S.globusDebtWeak(u.schuldenSchwachAnzahl, u.schuldenSchwach.joinToString(", ") { countryNameOf(karte, it.code) })
        if (risiken.isNotEmpty()) {
            LbSubHeader(S.globusRisiken)
            for (r in risiken) LbBullet(r)
        }
    }
    RecessionSigns(cli, rez, fruehwarn, welt, monat, zuAusblick) { info = it }
    NavRow(S.globusFruehwarn, "", zuStimmung)
    info?.let { (titel, text) -> MarketInfoSheet(titel, text) { info = null } }
}

// [Globus Trend und Ebenen] World recession: four numbers with source and as-of date, each with explanation, without overall verdict.
// Yield curve and Sahm rule show value and traffic light color of the early warning signs (sentiment), without them the remembered FRED value.
// The probability of the current month leads by tap to the recession probability in twelve months in the outlook.
@Composable
private fun RecessionSigns(
    cli: Fruehindikator.Datensatz?, rez: WeltRezession.Daten?, fruehwarn: List<app.tryfolio.engine.Fruehwarnung.Zeichen>,
    welt: Konjunkturphase.Welt, monat: java.time.YearMonth, zuAusblick: (String) -> Unit, onInfo: (Pair<String, String>) -> Unit,
) {
    val anteil = Fruehindikator.downturnShare(cli, monat)
    val zins = remember(fruehwarn, rez) { WeltRezession.yieldCurveDisplay(fruehwarn, rez) }
    val sahm = remember(fruehwarn, rez) { WeltRezession.sahmDisplay(fruehwarn, rez) }
    if (anteil.mitDaten == 0 && welt.mitPhase == 0 && (rez == null || rez.leer) && zins == null && sahm == null) return
    fun pointsOf(v: Double, vorzeichen: Boolean): String =
        (if (vorzeichen) (if (v >= 0) "+" else "−") else "") + Fmt.num(kotlin.math.abs(v), 2) + " " + S.fwPunkte
    fun dayOf(t: Long) = java.time.LocalDate.ofEpochDay(t).let { "%02d.%02d.".format(it.dayOfMonth, it.monthValue) }
    fun yearMonthLabel(t: Long) = java.time.LocalDate.ofEpochDay(t).let { "%02d/%d".format(it.monthValue, it.year) }
    LbSubHeader(S.rezTitel)
    if (anteil.mitDaten > 0) LbRow(
        S.rezAbschwung, S.rezDownturnValue(anteil.abschwung, anteil.mitDaten, Fmt.pct(anteil.abschwung * 100.0 / anteil.mitDaten, 0)),
    ) { onInfo(S.rezAbschwung to S.rezInfoAbschwung) }
    if (welt.mitPhase > 0) {
        LbRow(
            S.rezPhaseWelt, S.rezWorldPhaseValue(welt.abschwung, welt.mitPhase, Fmt.pct(welt.abschwung * 100.0 / welt.mitPhase, 0), null),
        ) { onInfo(S.rezPhaseWelt to S.rezInfoPhaseWelt) }
        welt.bipAnteil?.let { LbRow(S.lbRezBip, Fmt.pct(it * 100, 0)) { onInfo(S.rezPhaseWelt to S.rezInfoPhaseWelt) } }
    }
    zins?.let { LbRow(S.rezZins, pointsOf(it.wert, true) + PUNKT + dayOf(it.tag), it.ampel?.let { a -> earlyWarningLightColor(a) }) { onInfo(S.rezZins to S.rezInfoZins) } }
    sahm?.let { LbRow(S.rezSahm, pointsOf(it.wert, true) + PUNKT + yearMonthLabel(it.tag), it.ampel?.let { a -> earlyWarningLightColor(a) }) { onInfo(S.rezSahm to S.fwExplanation("sahm")) } }
    rez?.wahrscheinlichkeit?.let { LbRow(S.rezWahrsch, Fmt.pct(it.wert, 1) + PUNKT + yearMonthLabel(it.tag)) { zuAusblick("rezession") } }
    // What the colors mean for yield curve and Sahm rule
    if (zins?.ampel != null || sahm?.ampel != null) LbNote(app.tryfolio.i18n.Runde7dTexte.t("rez.farbe"))
}

// Growth in the year and the following year, for example „Irak −20,0 %, danach +15,0 %“ (Iraq -20.0 %, then +15.0 %).
private fun rankPathText(land: String, r: Imf.Rang): String =
    if (r.von != null && r.bis != null) land + " " + Fmt.signedPct(r.von, 1) + ", " + r2("rang.danach") + " " + Fmt.signedPct(r.bis, 1)
    else land + " " + Fmt.signedPct(r.wert, 1)

// [0.71] Bullet points with hanging indent instead of one continuous running text
@Composable
private fun RankRow(titel: String, eintraege: List<String>, farbe: Color) {
    Column(Modifier.padding(horizontal = 0.dp)) {
        Text(titel, style = MaterialTheme.typography.labelLarge, color = farbe, modifier = Modifier.padding(horizontal = 20.dp))
        for (e in eintraege) LbBullet(e)
    }
}

// Small line of world growth over the years, with first and last year.
@Composable
private fun PathLine(werte: List<Double>, jahr: Int, modifier: Modifier, farbe: Color) {
    val text = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.padding(horizontal = 20.dp)) {
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            val lo = werte.min(); val hi = werte.max()
            val spanne = (hi - lo).coerceAtLeast(0.5)
            val pad = 4f
            fun positionOrValue(i: Int) = Offset(pad + (size.width - 2 * pad) * i / (werte.size - 1), pad + (size.height - 2 * pad) * (1f - ((werte[i] - lo) / spanne).toFloat()))
            val p = Path()
            werte.indices.forEach { i -> val o = positionOrValue(i); if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y) }
            drawPath(p, farbe, style = Stroke(width = 2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
            werte.indices.forEach { i -> drawCircle(farbe, 2.5f * density, positionOrValue(i)) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("$jahr", style = MaterialTheme.typography.labelSmall, color = text, maxLines = 1, softWrap = false)
            Text("${jahr + werte.size - 1}", style = MaterialTheme.typography.labelSmall, color = text, maxLines = 1, softWrap = false)
        }
    }
}
