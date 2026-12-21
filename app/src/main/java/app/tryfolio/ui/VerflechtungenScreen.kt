package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Lieferketten
import app.tryfolio.engine.Netz
import app.tryfolio.engine.NetzAussagen
import app.tryfolio.engine.NetzAusschnitt
import app.tryfolio.engine.NetzBasis
import app.tryfolio.engine.NetzKreislauf
import app.tryfolio.engine.NetzLayout
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.NetzTexte
import app.tryfolio.market.Symbols
import app.tryfolio.autoNetwork
import app.tryfolio.plattform.BackButtonHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton

// [0.79] Full-screen view of the interconnections: the company in the middle, neighbors around it, arrows in the direction of the edge, kind and amount
// on the edge, quality mark next to it. A tap on a node loads its filings (SEC, GLEIF, Wikidata) and extends the network by
// its neighbors, as far as you like; once everything is visible, the tap opens the security page (without a stock page the company sheet), as does
// a long press. A tap on an edge shows details and source. Panning and zooming with gestures, filter by kind of
// edge, cycles can be highlighted, back undoes the last extension. A double tap switches between the
// whole network and the readable size.

// Smallest scale of the first layout at which names and labels stay readable
private const val LESBAR_SKALA = 0.8f

// Below this scale the edge labels are too small to read and are not drawn (edges stay tappable)
private const val BESCHRIFTUNG_AB_SKALA = 0.4f

// State of the full-screen view beyond leaving the page (as long as the app is running): statements box, collapsed by default
internal object NetzAnsicht {
    var aussagenOffen by mutableStateOf(false)
}

private val KI_START =listOf("NVDA", "OPENAI", "MSFT", "AMZN", "GOOGL", "ANTHROPIC", "AMD", "ORCL", "CRWV", "META", "AVGO", "SOFTBANK")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkagesScreen(state: AppState, schluessel: String?, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val basis = remember { Netz.basisOf() }
    val heute = remember { NetzAnzeige.heute() }
    val ki = schluessel == null || schluessel == "ki"
    val startKnoten = remember(schluessel, basis) {
        if (ki) basis.knoten["NVDA"] ?: Netz.Knoten("NVDA", Netz.Typ.FIRMA, "Nvidia", symbole = listOf("NVDA"))
        else networkNode(basis, schluessel!!, Symbols.name(schluessel))
    }
    val startErgebnis = remember(schluessel, basis, startKnoten) {
        if (ki) null else NetzBasis.supplement(startKnoten, mergedNetworkGraph(basis, startKnoten, null), heute)
    }
    var graph by remember(schluessel) { mutableStateOf(startErgebnis?.graph ?: mergedNetworkGraph(basis, startKnoten, null)) }
    var istBasis by remember(schluessel) { mutableStateOf(startErgebnis?.istBasis == true) }
    var leerGrund by remember(schluessel) { mutableStateOf(startErgebnis?.grundKey) }
    var ausschnitt by remember(schluessel) {
        mutableStateOf(
            if (ki) NetzAusschnitt.eventFromList(startKnoten.id, KI_START.filter { it in graph.knoten })
            else NetzAusschnitt.start(graph, startKnoten.id, NetzAusschnitt.ALLE, heute),
        )
    }
    var filter by remember(schluessel) { mutableStateOf(NetzAusschnitt.ALLE) }
    var kreiseAn by remember(schluessel) { mutableStateOf(ki) }
    var positionen by remember(schluessel) { mutableStateOf<Map<String, NetzLayout.Punkt>>(emptyMap()) }
    var geladen by remember(schluessel) { mutableStateOf(setOf<String>()) }
    var laden by remember(schluessel) { mutableStateOf(setOf<String>()) }
    var gewaehlt by remember { mutableStateOf<Netz.Kante?>(null) }
    var legendeOffen by remember { mutableStateOf(false) }
    var firmenblatt by remember { mutableStateOf<Netz.Knoten?>(null) }
    var personenblatt by remember { mutableStateOf<Netz.Knoten?>(null) }
    var skala by remember(schluessel) { mutableStateOf(1f) }
    var versatz by remember(schluessel) { mutableStateOf(Offset.Zero) }
    var flaeche by remember { mutableStateOf(IntSize.Zero) }
    var eingepasst by remember(schluessel) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current.density
    val typo = MaterialTheme.typography
    val schrift = remember(messer, dichte, typo) { ZSchrift(messer, typo.labelLarge, typo.labelSmall, typo.labelSmall, dichte) }
    val sprache = I18n.lang
    val groessen = remember(sprache, schrift) { HashMap<String, ZGroesse>() }
    val farben = networkColors()

    // Filings on the start node (SEC, GLEIF, Wikidata), after that the section with the new neighbors or base network
    LaunchedEffect(schluessel) {
        if (ki) return@LaunchedEffect
        laden = laden + startKnoten.id
        val rohBasis = mergedNetworkGraph(basis, startKnoten, null)
        val zus = runCatching { state.autoNetwork(startKnoten, rohBasis) }.getOrNull()
        val mitDirekt = if (zus != null && !zus.leer) rohBasis.mit(zus.knoten, zus.kanten) else rohBasis
        val erg = NetzBasis.supplement(startKnoten, mitDirekt, heute)
        // Merge with the current state: edges that a tap loaded during the fetch are not lost
        val stand = graph
        graph = erg.graph.mit(
            stand.knoten.values.filter { !it.id.startsWith(NetzBasis.PRAEFIX) },
            stand.kanten.filter { !NetzBasis.isBaseEdge(it) },
        )
        istBasis = erg.istBasis
        leerGrund = erg.grundKey
        if (ausschnitt.schritte.isEmpty()) ausschnitt = NetzAusschnitt.start(graph, startKnoten.id, filter, heute)
        else ausschnitt = ausschnitt.withoutMissingNodes(graph)
        geladen = geladen + startKnoten.id
        laden = laden - startKnoten.id
    }

    val sichtbar = ausschnitt.sichtbar
    val ids = remember(sichtbar) { sichtbar.toList() }
    val kanten = remember(graph, sichtbar, filter) { graph.kanten.filter { it.von in sichtbar && it.nach in sichtbar && it.art.gruppe in filter } }

    // Layout: on every change of the section, the edges or the filter; known positions stay nearly in place
    LaunchedEffect(ids, kanten, sprache) {
        for (id in ids) if (id !in groessen) groessen[id] = measureNode(schrift, graph, id)
        val kaesten = ids.map { NetzLayout.Kasten(it, groessen.getValue(it).b, groessen.getValue(it).h) }
        val paare = kanten.map { it.von to it.nach }
        val alt = positionen
        // Let the target distance grow so that the labels have room between the nodes
        val beschriftung = kanten.filter { NetzAnzeige.isLabeled(it) }.maxOfOrNull { schrift.messer.measure(NetzAnzeige.edgeText(it), schrift.kante).size.width.toFloat() } ?: 0f
        val neu = withContext(Dispatchers.Default) { NetzLayout.calculate(kaesten, paare, fest = alt, mitte = startKnoten.id, kantenBreite = minOf(beschriftung, 240f * dichte) * 0.8f) }
        positionen = neu
    }

    val kreisKanten = remember(graph, sichtbar, kreiseAn) {
        if (!kreiseAn) null else NetzKreislauf.allOf(graph, sichtbar, heute).flatMap { c -> c.kanten.map { it.id } }.toSet()
    }
    val mehr = remember(graph, sichtbar, filter) {
        sichtbar.filter { id -> ausschnitt.rest(graph, id, filter, heute).isNotEmpty() }.toSet()
    }
    val aussagen = remember(graph, sichtbar) { NetzAussagen.deriveFrom(graph, sichtbar, heute, startKnoten.id) }
    val znetz = remember(positionen, kanten, ids, mehr, kreisKanten, sprache, graph) {
        buildNet(schrift, graph, ids.filter { it in positionen && it in groessen }, kanten, positionen, groessen, startKnoten.id, mehr, kreisKanten, heute, true)
    }

    // First layout: fit entirely as long as the font stays readable. If the network is larger, the starting company is in the
    // middle at a readable size and the rest is available by swiping and zooming.
    LaunchedEffect(positionen, flaeche) {
        if (eingepasst || positionen.isEmpty() || flaeche.width == 0 || znetz.knoten.isEmpty()) return@LaunchedEffect
        val rand = 24f * dichte
        val bw = znetz.rechts - znetz.links + 2 * rand
        val bh = znetz.unten - znetz.oben + 2 * rand
        val ganz = minOf(1f, flaeche.width / bw, flaeche.height / bh)
        val a = NetzStart.viewFor(
            znetz.knoten.map { NetzStart.Kasten(it.id, it.x, it.y, it.b, it.h, it.start) }, flaeche.width.toFloat(), flaeche.height.toFloat(), rand, LESBAR_SKALA,
            znetz.kanten.filter { it.label != null }.map { NetzStart.Beschriftung(it.kante.von, it.kante.nach, it.mx, it.my, it.lb, it.lh) },
        )
        if (a != null) { skala = a.skala; versatz = Offset(a.versatzX, a.versatzY) }
        else { skala = ganz.coerceAtLeast(LESBAR_SKALA) }
        eingepasst = true
    }

    // Double tap: from the readable size to the whole network, from the overview back to reading size at the tapped position
    fun handleDoubleTap(p: Offset) {
        val z = znetz
        if (z.knoten.isEmpty() || flaeche.width == 0) return
        val rand = 24f * dichte
        val ganz = minOf(1f, flaeche.width / (z.rechts - z.links + 2 * rand), flaeche.height / (z.unten - z.oben + 2 * rand))
        if (skala >= LESBAR_SKALA - 0.01f && ganz < LESBAR_SKALA - 0.01f) {
            skala = ganz
            versatz = Offset((flaeche.width - (z.rechts + z.links) * ganz) / 2f, (flaeche.height - (z.unten + z.oben) * ganz) / 2f)
        } else {
            val ziel = maxOf(1f, skala * 1.5f).coerceAtMost(3f)
            versatz = (versatz - p) * (ziel / skala) + p
            skala = ziel
        }
    }

    // Whole network: scale so that everything fits into the area (nodes at the edge are otherwise cut off); the button is shown as long as zoomed in
    val ganzSkala = if (znetz.knoten.isEmpty() || flaeche.width == 0) 1f else {
        val rand = 24f * dichte
        minOf(1f, flaeche.width / (znetz.rechts - znetz.links + 2 * rand), flaeche.height / (znetz.unten - znetz.oben + 2 * rand))
    }
    fun wholeNetwork() {
        val z = znetz
        if (z.knoten.isEmpty() || flaeche.width == 0) return
        skala = ganzSkala
        versatz = Offset((flaeche.width - (z.rechts + z.links) * ganzSkala) / 2f, (flaeche.height - (z.unten + z.oben) * ganzSkala) / 2f)
    }

    fun openIt(k: Netz.Knoten) {
        val sym = k.symbol
        when {
            sym != null -> onOpen(sym)
            k.typ == Netz.Typ.FIRMA -> firmenblatt = k
            k.typ == Netz.Typ.PERSON -> personenblatt = k
        }
    }

    // Tap: load filings, extend; if nothing is left to extend, open the node's page
    fun tapText(id: String) {
        val k = graph.knoten[id] ?: return
        scope.launch {
            if (k.typ == Netz.Typ.FIRMA && id !in geladen && id !in laden) {
                laden = laden + id
                val zus = runCatching { state.autoNetwork(k, graph) }.getOrNull()
                if (zus != null && !zus.leer) graph = graph.mit(zus.knoten, zus.kanten)
                geladen = geladen + id
                laden = laden - id
            }
            val neu = ausschnitt.expandGraph(graph, id, filter, heute)
            if (neu !== ausschnitt) ausschnitt = neu else openIt(k)
        }
    }

    fun navigateBack() {
        val vorher = ausschnitt.navigateBack()
        if (vorher != null) ausschnitt = vorher else onBack()
    }
    BackButtonHandler(enabled = ausschnitt.schritte.isNotEmpty()) { ausschnitt.navigateBack()?.let { ausschnitt = it } }

    val aktuell = rememberUpdatedState(znetz)
    val skalaJetzt = rememberUpdatedState(skala)
    // SVG export: always the whole network with labels in light colors, letter fields without color (they mean nothing), independent of zoom
    val logoBilder = remember(schluessel) { NetzLogoSpeicher() }
    val startName = if (ki) NetzTexte.t("start.ki") else NetzAnzeige.name(graph, startKnoten.id)
    // Storage (download, then share) with the file name, as long as it is open; the visible network is the preview
    var svgAblage by remember { mutableStateOf<String?>(null) }
    svgAblage?.let { n -> GraphicStorage({ lightExportColors().let { hell -> netSvg(aktuell.value, hell, dichte, true, logoBilder.allOf(), false, netFrame(aktuell.value, hell, startName, heute, NetzAnzeige.inGerman()), logoBilder.inheritedKeys()) }.encodeToByteArray() }, n, "image/svg+xml") { svgAblage = null } }
    val versatzJetzt = rememberUpdatedState(versatz)

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { navigateBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, app.tryfolio.i18n.S.back) }
            Text(
                if (ki) NetzTexte.t("start.ki") else NetzAnzeige.name(graph, startKnoten.id),
                style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            // Loading note at a fixed position outside the drawing area: small progress, gone when finished
            if (laden.isNotEmpty()) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp).semantics { contentDescription = NetzTexte.t("laedt") }, strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
            }
            if (znetz.knoten.isNotEmpty() && skala > ganzSkala + 0.02f) IconButton(onClick = { wholeNetwork() }) {
                Icon(Icons.Outlined.ZoomOutMap, app.tryfolio.i18n.Runde7eTexte.t("netz.ganz"), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
            IconButton(enabled = znetz.knoten.isNotEmpty(), onClick = { svgAblage = netSvgFileName(startName, heute) }) {
                Icon(Icons.Outlined.FileDownload, NetzTexte.t("export.svg"), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
            Text(
                NetzTexte.t("legende.titel"),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { legendeOffen = true }.padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        // Filter by kind of edge and highlighting of the cycles
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Netz.Gruppe.entries.forEach { g ->
                FilterChip(
                    selected = g in filter,
                    onClick = { filter = if (g in filter) filter - g else filter + g },
                    label = { Text(NetzAnzeige.groupDisplayName(g), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false) },
                    leadingIcon = { Box(Modifier.size(9.dp).clip(CircleShape).background(NetzAnzeige.colorFor(g))) },
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
            FilterChip(
                selected = kreiseAn, onClick = { kreiseAn = !kreiseAn },
                label = { Text(NetzTexte.t("filter.kreise"), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false) },
            )
        }
        if (istBasis) {
            Text(
                NetzTexte.t("basis.label"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
        // Statements box: collapsed one line (key statement short, number of statements, arrow), expanded all with full text.
        // Collapsed by default so that the network gets the height; the state stays remembered.
        if (aussagen.isNotEmpty()) {
            val sv = MaterialTheme.colorScheme.onSurfaceVariant
            val offen = NetzAnsicht.aussagenOffen
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer).clickable { NetzAnsicht.aussagenOffen = !offen }.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(findingColor(aussagen.first(), sv)))
                Spacer(Modifier.width(10.dp))
                Text(NetzAnzeige.shortStatement(graph, aussagen.first()), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (aussagen.size > 1) {
                    Spacer(Modifier.width(8.dp))
                    Text(NetzTexte.t("aussagen.zahl", aussagen.size.toString()), style = MaterialTheme.typography.labelSmall, color = sv, maxLines = 1, softWrap = false)
                }
                Spacer(Modifier.width(8.dp))
                ExpandArrow(offen)
            }
            if (offen) Box(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState())) { FindingsBlock(graph, aussagen) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().swipeLock().onSizeChanged { flaeche = it }) {
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { p ->
                                val w = (p - versatzJetzt.value) / skalaJetzt.value
                                val z = aktuell.value
                                val n = z.nodeAt(w.x, w.y)
                                if (n != null) tapText(n.id)
                                else z.edgeAt(w.x, w.y, 14f * dichte / skalaJetzt.value)?.let { gewaehlt = it.kante }
                            },
                            onDoubleTap = { p -> handleDoubleTap(p) },
                            onLongPress = { p ->
                                val w = (p - versatzJetzt.value) / skalaJetzt.value
                                aktuell.value.nodeAt(w.x, w.y)?.let { n -> graph.knoten[n.id]?.let { openIt(it) } }
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        // Mouse wheel (Windows, Linux): zoom in toward the mouse position, downward zooms out
                        awaitPointerEventScope {
                            while (true) {
                                val ev = awaitPointerEvent()
                                if (ev.type != androidx.compose.ui.input.pointer.PointerEventType.Scroll) continue
                                val c = ev.changes.firstOrNull() ?: continue
                                val d = c.scrollDelta.y
                                if (d == 0f) continue
                                val alt = skalaJetzt.value
                                val neu = (alt * kotlin.math.exp(-d * 0.15f)).coerceIn(0.08f, 3f)
                                versatz = (versatzJetzt.value - c.position) * (neu / alt) + c.position
                                skala = neu
                                ev.changes.forEach { it.consume() }
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { mitte, pan, zoom, _ ->
                            val alt = skalaJetzt.value
                            val neu = (alt * zoom).coerceIn(0.08f, 3f)
                            val faktor = neu / alt
                            versatz = (versatzJetzt.value - mitte) * faktor + mitte + pan
                            skala = neu
                        }
                    },
            ) {
                withTransform({
                    translate(versatz.x, versatz.y)
                    scale(skala, skala, pivot = Offset.Zero)
                }) { drawNet(znetz, farben, dichte, skala >= BESCHRIFTUNG_AB_SKALA) }
            }
            // Logos of all nodes of the network, permanently composed (stable key per node ID); panning and zooming only move the
            // layer (graphicsLayer, the same offset and the same scale as the canvas). The layer itself clips what is outside.
            // If only the visible section were composed, the logos would reload when coming into view and the placeholder would remain briefly.
            NetLogos(znetz.knoten, logoBilder) {
                translationX = versatz.x
                translationY = versatz.y
                scaleX = skala
                scaleY = skala
            }
            if (leerGrund != null && kanten.isEmpty() && laden.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        NetzTexte.t(leerGrund!!),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        val quellen = remember(kanten) {
            kanten.filter { !Lieferketten.isTenK(it) && !NetzBasis.isInternalUrl(it.quelle.url) }.map { it.quelle }.distinctBy { it.name }.take(20).map { QuelleLink(it.displayOf(), it.url) } +
                (if (kanten.any { Lieferketten.isTenK(it) }) listOf(QuelleLink(Lieferketten.NAME, Lieferketten.ADRESSE)) else emptyList())
        }
        SourcesAppendix(quellen)
    }

    // [UI-34] The legend names only what occurs in the shown network
    if (legendeOffen) {
        val legendeText = remember(znetz) {
            val stufen = znetz.kanten.filter { it.gut != null }.map { it.kante.guete }.toSet()
            val stufenText = listOf(Netz.Guete.A to "leg.A", Netz.Guete.B to "leg.B", Netz.Guete.C to "leg.C").filter { it.first in stufen }
                .joinToString(", ") { app.tryfolio.i18n.Ui2911Texte.t(it.second) }
            listOfNotNull(
                app.tryfolio.i18n.Ui2911Texte.t("leg.strich").takeIf { znetz.kanten.any { it.kante.status == Netz.Status.ABSICHT } },
                NetzTexte.t("legende.kreis").takeIf { znetz.kanten.any { it.hervor } },
                NetzTexte.t("legende.mehr").takeIf { znetz.knoten.any { it.mehr } },
                app.tryfolio.i18n.Ui2911Texte.t("leg.farbe"),
                app.tryfolio.i18n.Ui2911Texte.t("leg.stufe", stufenText).takeIf { stufenText.isNotEmpty() },
                app.tryfolio.i18n.Ui2911Texte.t("leg.tochter").takeIf { znetz.kanten.any { !NetzAnzeige.isLabeled(it.kante) } },
            ).joinToString("\n") { "\u2022 $it" }
        }
        MarketInfoSheet(NetzTexte.t("legende.titel"), legendeText) { legendeOffen = false }
    }
    gewaehlt?.let { k ->
        // Open something from the edge sheet: the sheet waits under the page and is there again after going back
        ReturnableSheet("netz-kante") { w ->
            NetworkEdgeSheet(
                graph, k, heute, cyclesContaining(graph, sichtbar, k, heute), onAndere = { gewaehlt = it },
                oeffnen = { n -> if (n.symbol != null) w.leave(); openIt(n) }, onDismiss = { w.forgetAll(); gewaehlt = null },
            )
        }
    }
    firmenblatt?.let { k -> CompanyInfoSheet(state, FirmaDaten(k.displayOf(NetzAnzeige.inGerman()), "", "", false, null, null, null, "", k, graph)) { firmenblatt = null } }
    personenblatt?.let { k -> NetPersonSheet(state, k, graph) { personenblatt = null } }
}
