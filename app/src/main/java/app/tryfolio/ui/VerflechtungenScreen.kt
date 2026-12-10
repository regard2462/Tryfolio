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
import app.tryfolio.netzAuto
import app.tryfolio.plattform.ZurueckTaste
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton

// [0.79] Vollbildansicht der Verflechtungen: die Firma in der Mitte, Nachbarn ringsum, Pfeile in Richtung der Kante, Art und Betrag
// an der Kante, Guete-Marke daneben. Ein Tipp auf einen Knoten laedt dessen Meldungen (SEC, GLEIF, Wikidata) und erweitert das Netz um
// seine Nachbarn, so weit man will; ist alles sichtbar, oeffnet der Tipp die Wertpapierseite (ohne Aktienseite das Firmenblatt), ebenso
// ein langes Druecken. Ein Tipp auf eine Kante zeigt Einzelheiten und Quelle. Verschieben und Zoomen mit Gesten, Filter nach Art der
// Kante, Kreislaeufe lassen sich hervorheben, Zurueck nimmt die letzte Erweiterung zurueck. Ein Doppeltipp wechselt zwischen dem
// ganzen Netz und der lesbaren Groesse.

// Kleinste Skala der ersten Anordnung, bei der Namen und Beschriftungen lesbar bleiben
private const val LESBAR_SKALA = 0.8f

// Unter dieser Skala sind die Beschriftungen der Kanten zu klein zum Lesen und werden nicht gezeichnet (Kanten bleiben antippbar)
private const val BESCHRIFTUNG_AB_SKALA = 0.4f

// Zustand der Vollbildansicht ueber das Verlassen der Seite hinaus (solange die App laeuft): Aussagenkasten, Standard eingeklappt
internal object NetzAnsicht {
    var aussagenOffen by mutableStateOf(false)
}

private val KI_START =listOf("NVDA", "OPENAI", "MSFT", "AMZN", "GOOGL", "ANTHROPIC", "AMD", "ORCL", "CRWV", "META", "AVGO", "SOFTBANK")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VerflechtungenScreen(state: AppState, schluessel: String?, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val basis = remember { Netz.basis() }
    val heute = remember { NetzAnzeige.heute() }
    val ki = schluessel == null || schluessel == "ki"
    val startKnoten = remember(schluessel, basis) {
        if (ki) basis.knoten["NVDA"] ?: Netz.Knoten("NVDA", Netz.Typ.FIRMA, "Nvidia", symbole = listOf("NVDA"))
        else netzKnoten(basis, schluessel!!, Symbols.name(schluessel))
    }
    val startErgebnis = remember(schluessel, basis, startKnoten) {
        if (ki) null else NetzBasis.ergaenzen(startKnoten, netzGraph(basis, startKnoten, null), heute)
    }
    var graph by remember(schluessel) { mutableStateOf(startErgebnis?.graph ?: netzGraph(basis, startKnoten, null)) }
    var istBasis by remember(schluessel) { mutableStateOf(startErgebnis?.istBasis == true) }
    var leerGrund by remember(schluessel) { mutableStateOf(startErgebnis?.grundKey) }
    var ausschnitt by remember(schluessel) {
        mutableStateOf(
            if (ki) NetzAusschnitt.ausListe(startKnoten.id, KI_START.filter { it in graph.knoten })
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
    val farben = netzFarben()

    // Meldungen zum Startknoten (SEC, GLEIF, Wikidata), danach der Ausschnitt mit den neuen Nachbarn oder Basisnetz
    LaunchedEffect(schluessel) {
        if (ki) return@LaunchedEffect
        laden = laden + startKnoten.id
        val rohBasis = netzGraph(basis, startKnoten, null)
        val zus = runCatching { state.netzAuto(startKnoten, rohBasis) }.getOrNull()
        val mitDirekt = if (zus != null && !zus.leer) rohBasis.mit(zus.knoten, zus.kanten) else rohBasis
        val erg = NetzBasis.ergaenzen(startKnoten, mitDirekt, heute)
        // Mit dem aktuellen Stand verschmelzen: Kanten, die ein Tipp waehrend des Abrufs geladen hat, gehen nicht verloren
        val stand = graph
        graph = erg.graph.mit(
            stand.knoten.values.filter { !it.id.startsWith(NetzBasis.PRAEFIX) },
            stand.kanten.filter { !NetzBasis.istBasisKante(it) },
        )
        istBasis = erg.istBasis
        leerGrund = erg.grundKey
        if (ausschnitt.schritte.isEmpty()) ausschnitt = NetzAusschnitt.start(graph, startKnoten.id, filter, heute)
        else ausschnitt = ausschnitt.ohneFehlende(graph)
        geladen = geladen + startKnoten.id
        laden = laden - startKnoten.id
    }

    val sichtbar = ausschnitt.sichtbar
    val ids = remember(sichtbar) { sichtbar.toList() }
    val kanten = remember(graph, sichtbar, filter) { graph.kanten.filter { it.von in sichtbar && it.nach in sichtbar && it.art.gruppe in filter } }

    // Anordnung: bei jeder Aenderung des Ausschnitts, der Kanten oder des Filters; bekannte Plaetze bleiben nahezu stehen
    LaunchedEffect(ids, kanten, sprache) {
        for (id in ids) if (id !in groessen) groessen[id] = messeKnoten(schrift, graph, id)
        val kaesten = ids.map { NetzLayout.Kasten(it, groessen.getValue(it).b, groessen.getValue(it).h) }
        val paare = kanten.map { it.von to it.nach }
        val alt = positionen
        // Sollabstand wachsen lassen, damit die Beschriftungen zwischen den Knoten Platz haben
        val beschriftung = kanten.filter { NetzAnzeige.beschriftet(it) }.maxOfOrNull { schrift.messer.measure(NetzAnzeige.kantenText(it), schrift.kante).size.width.toFloat() } ?: 0f
        val neu = withContext(Dispatchers.Default) { NetzLayout.berechnen(kaesten, paare, fest = alt, mitte = startKnoten.id, kantenBreite = minOf(beschriftung, 240f * dichte) * 0.8f) }
        positionen = neu
    }

    val kreisKanten = remember(graph, sichtbar, kreiseAn) {
        if (!kreiseAn) null else NetzKreislauf.alle(graph, sichtbar, heute).flatMap { c -> c.kanten.map { it.id } }.toSet()
    }
    val mehr = remember(graph, sichtbar, filter) {
        sichtbar.filter { id -> ausschnitt.rest(graph, id, filter, heute).isNotEmpty() }.toSet()
    }
    val aussagen = remember(graph, sichtbar) { NetzAussagen.ableiten(graph, sichtbar, heute, startKnoten.id) }
    val znetz = remember(positionen, kanten, ids, mehr, kreisKanten, sprache, graph) {
        baueNetz(schrift, graph, ids.filter { it in positionen && it in groessen }, kanten, positionen, groessen, startKnoten.id, mehr, kreisKanten, heute, true)
    }

    // Erste Anordnung: ganz einpassen, solange die Schrift lesbar bleibt. Ist das Netz groesser, steht die Ausgangsfirma in der
    // Mitte in lesbarer Groesse und der Rest liegt per Wischen und Zoomen bereit.
    LaunchedEffect(positionen, flaeche) {
        if (eingepasst || positionen.isEmpty() || flaeche.width == 0 || znetz.knoten.isEmpty()) return@LaunchedEffect
        val rand = 24f * dichte
        val bw = znetz.rechts - znetz.links + 2 * rand
        val bh = znetz.unten - znetz.oben + 2 * rand
        val ganz = minOf(1f, flaeche.width / bw, flaeche.height / bh)
        val a = NetzStart.ansicht(
            znetz.knoten.map { NetzStart.Kasten(it.id, it.x, it.y, it.b, it.h, it.start) }, flaeche.width.toFloat(), flaeche.height.toFloat(), rand, LESBAR_SKALA,
            znetz.kanten.filter { it.label != null }.map { NetzStart.Beschriftung(it.kante.von, it.kante.nach, it.mx, it.my, it.lb, it.lh) },
        )
        if (a != null) { skala = a.skala; versatz = Offset(a.versatzX, a.versatzY) }
        else { skala = ganz.coerceAtLeast(LESBAR_SKALA) }
        eingepasst = true
    }

    // Doppeltipp: aus der lesbaren Groesse ins ganze Netz, aus der Uebersicht an der getippten Stelle zurueck in Lesegroesse
    fun doppeltipp(p: Offset) {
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

    // Ganzes Netz: Skala so, dass alles in die Flaeche passt (Knoten am Rand sind sonst abgeschnitten); der Knopf steht, solange hineingezoomt ist
    val ganzSkala = if (znetz.knoten.isEmpty() || flaeche.width == 0) 1f else {
        val rand = 24f * dichte
        minOf(1f, flaeche.width / (znetz.rechts - znetz.links + 2 * rand), flaeche.height / (znetz.unten - znetz.oben + 2 * rand))
    }
    fun ganzesNetz() {
        val z = znetz
        if (z.knoten.isEmpty() || flaeche.width == 0) return
        skala = ganzSkala
        versatz = Offset((flaeche.width - (z.rechts + z.links) * ganzSkala) / 2f, (flaeche.height - (z.unten + z.oben) * ganzSkala) / 2f)
    }

    fun oeffne(k: Netz.Knoten) {
        val sym = k.symbol
        when {
            sym != null -> onOpen(sym)
            k.typ == Netz.Typ.FIRMA -> firmenblatt = k
            k.typ == Netz.Typ.PERSON -> personenblatt = k
        }
    }

    // Tipp: Meldungen laden, erweitern; ist nichts mehr zu erweitern, die Seite des Knotens oeffnen
    fun tippe(id: String) {
        val k = graph.knoten[id] ?: return
        scope.launch {
            if (k.typ == Netz.Typ.FIRMA && id !in geladen && id !in laden) {
                laden = laden + id
                val zus = runCatching { state.netzAuto(k, graph) }.getOrNull()
                if (zus != null && !zus.leer) graph = graph.mit(zus.knoten, zus.kanten)
                geladen = geladen + id
                laden = laden - id
            }
            val neu = ausschnitt.erweitern(graph, id, filter, heute)
            if (neu !== ausschnitt) ausschnitt = neu else oeffne(k)
        }
    }

    fun zurueck() {
        val vorher = ausschnitt.zurueck()
        if (vorher != null) ausschnitt = vorher else onBack()
    }
    ZurueckTaste(enabled = ausschnitt.schritte.isNotEmpty()) { ausschnitt.zurueck()?.let { ausschnitt = it } }

    val aktuell = rememberUpdatedState(znetz)
    val skalaJetzt = rememberUpdatedState(skala)
    // SVG-Export: immer das ganze Netz mit Beschriftungen in hellen Farben, Buchstabenfelder ohne Farbe (sie bedeuten nichts), unabhaengig vom Zoom
    val logoBilder = remember(schluessel) { NetzLogoSpeicher() }
    val startName = if (ki) NetzTexte.t("start.ki") else NetzAnzeige.name(graph, startKnoten.id)
    // Ablage (Herunterladen, danach Teilen) mit dem Dateinamen, solange sie offen ist; das sichtbare Netz ist die Vorschau
    var svgAblage by remember { mutableStateOf<String?>(null) }
    svgAblage?.let { n -> GrafikAblage({ helleExportFarben().let { hell -> netzSvg(aktuell.value, hell, dichte, true, logoBilder.alle(), false, netzRahmen(aktuell.value, hell, startName, heute, NetzAnzeige.deutsch()), logoBilder.geerbte()) }.encodeToByteArray() }, n, "image/svg+xml") { svgAblage = null } }
    val versatzJetzt = rememberUpdatedState(versatz)

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { zurueck() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, app.tryfolio.i18n.S.back) }
            Text(
                if (ki) NetzTexte.t("start.ki") else NetzAnzeige.name(graph, startKnoten.id),
                style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            // Lade-Hinweis an fester Stelle ausserhalb der Zeichenflaeche: kleiner Fortschritt, weg wenn fertig
            if (laden.isNotEmpty()) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp).semantics { contentDescription = NetzTexte.t("laedt") }, strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
            }
            if (znetz.knoten.isNotEmpty() && skala > ganzSkala + 0.02f) IconButton(onClick = { ganzesNetz() }) {
                Icon(Icons.Outlined.ZoomOutMap, app.tryfolio.i18n.Runde7eTexte.t("netz.ganz"), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
            IconButton(enabled = znetz.knoten.isNotEmpty(), onClick = { svgAblage = netzSvgDateiname(startName, heute) }) {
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
        // Filter nach Art der Kante und Hervorhebung der Kreislaeufe
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Netz.Gruppe.entries.forEach { g ->
                FilterChip(
                    selected = g in filter,
                    onClick = { filter = if (g in filter) filter - g else filter + g },
                    label = { Text(NetzAnzeige.gruppeName(g), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false) },
                    leadingIcon = { Box(Modifier.size(9.dp).clip(CircleShape).background(NetzAnzeige.farbe(g))) },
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
        // Aussagenkasten: eingeklappt eine Zeile (Kernaussage kurz, Zahl der Aussagen, Pfeil), aufgeklappt alle mit vollem Text.
        // Standard eingeklappt, damit das Netz die Hoehe bekommt; der Zustand bleibt gemerkt.
        if (aussagen.isNotEmpty()) {
            val sv = MaterialTheme.colorScheme.onSurfaceVariant
            val offen = NetzAnsicht.aussagenOffen
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer).clickable { NetzAnsicht.aussagenOffen = !offen }.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(aussagenFarbe(aussagen.first(), sv)))
                Spacer(Modifier.width(10.dp))
                Text(NetzAnzeige.aussageKurz(graph, aussagen.first()), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (aussagen.size > 1) {
                    Spacer(Modifier.width(8.dp))
                    Text(NetzTexte.t("aussagen.zahl", aussagen.size.toString()), style = MaterialTheme.typography.labelSmall, color = sv, maxLines = 1, softWrap = false)
                }
                Spacer(Modifier.width(8.dp))
                AufklappPfeil(offen)
            }
            if (offen) Box(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState())) { AussagenBlock(graph, aussagen) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().wischSperre().onSizeChanged { flaeche = it }) {
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { p ->
                                val w = (p - versatzJetzt.value) / skalaJetzt.value
                                val z = aktuell.value
                                val n = z.knotenAn(w.x, w.y)
                                if (n != null) tippe(n.id)
                                else z.kanteAn(w.x, w.y, 14f * dichte / skalaJetzt.value)?.let { gewaehlt = it.kante }
                            },
                            onDoubleTap = { p -> doppeltipp(p) },
                            onLongPress = { p ->
                                val w = (p - versatzJetzt.value) / skalaJetzt.value
                                aktuell.value.knotenAn(w.x, w.y)?.let { n -> graph.knoten[n.id]?.let { oeffne(it) } }
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        // Mausrad (Windows, Linux): zur Mausposition hin zoomen, nach unten heraus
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
                }) { zeichneNetz(znetz, farben, dichte, skala >= BESCHRIFTUNG_AB_SKALA) }
            }
            // Logos aller Knoten des Netzes, dauerhaft komponiert (stabiler key je Knoten-ID); Verschieben und Zoomen bewegen nur die
            // Ebene (graphicsLayer, derselbe Versatz und dieselbe Skala wie der Canvas). Die Ebene selbst clippt, was ausserhalb liegt.
            // Wuerde nur der sichtbare Ausschnitt komponiert, liefen die Logos beim Hereinkommen neu und bliebe kurz der Platzhalter.
            NetzLogos(znetz.knoten, logoBilder) {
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
            kanten.filter { !Lieferketten.istZehnK(it) && !NetzBasis.istIntern(it.quelle.url) }.map { it.quelle }.distinctBy { it.name }.take(20).map { QuelleLink(it.anzeige(), it.url) } +
                (if (kanten.any { Lieferketten.istZehnK(it) }) listOf(QuelleLink(Lieferketten.NAME, Lieferketten.ADRESSE)) else emptyList())
        }
        QuellenAnhang(quellen)
    }

    // [UI-34] Die Legende nennt nur, was im gezeigten Netz vorkommt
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
                app.tryfolio.i18n.Ui2911Texte.t("leg.tochter").takeIf { znetz.kanten.any { !NetzAnzeige.beschriftet(it.kante) } },
            ).joinToString("\n") { "\u2022 $it" }
        }
        MarktInfoBlatt(NetzTexte.t("legende.titel"), legendeText) { legendeOffen = false }
    }
    gewaehlt?.let { k ->
        // Aus dem Kantenblatt etwas oeffnen: das Blatt wartet unter der Seite und steht nach dem Zurueck wieder da
        WiederkehrBlatt("netz-kante") { w ->
            NetzKantenBlatt(
                graph, k, heute, kreislaeufeMit(graph, sichtbar, k, heute), onAndere = { gewaehlt = it },
                oeffnen = { n -> if (n.symbol != null) w.verlassen(); oeffne(n) }, onDismiss = { w.vergessen(); gewaehlt = null },
            )
        }
    }
    firmenblatt?.let { k -> FirmaBlatt(state, FirmaDaten(k.anzeige(NetzAnzeige.deutsch()), "", "", false, null, null, null, "", k, graph)) { firmenblatt = null } }
    personenblatt?.let { k -> NetzPersonBlatt(state, k, graph) { personenblatt = null } }
}
