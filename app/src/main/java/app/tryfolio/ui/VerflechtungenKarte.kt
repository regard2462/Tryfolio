package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.engine.Lieferketten
import app.tryfolio.engine.Netz
import app.tryfolio.engine.NetzAussagen
import app.tryfolio.engine.NetzAusschnitt
import app.tryfolio.engine.NetzBasis
import app.tryfolio.engine.NetzKreislauf
import app.tryfolio.engine.NetzLayout
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.NetzTexte
import app.tryfolio.market.NetzAuto
import app.tryfolio.autoNetwork
import app.tryfolio.storedNetwork
import app.tryfolio.lightNetwork

// [0.79] Card "Verflechtungen" (interconnections) on the security page: who supplies, who buys, who invests or finances, who
// competes, which board members and which state money. At the top the key statements, below a small network (radius 1)
// that leads to the full-screen view, and the lists collapsed with a summary. Without an edge the card does not appear.
// The curated bundle delivers the edges immediately, SEC, GLEIF and Wikidata follow per company (cached for 14 days).

private const val LISTE_MAX = 40

// Network with the filings on a company; the company itself is added as a node if the bundle does not know it
internal fun mergedNetworkGraph(basis: Netz.Graph, firma: Netz.Knoten, zusatz: NetzAuto.Zusatz?): Netz.Graph {
    val eigene = if (basis.knoten[firma.id] == null) listOf(firma) else emptyList()
    return basis.mit(eigene + (zusatz?.knoten ?: emptyList()), zusatz?.kanten ?: emptyList())
}

// Node for a ticker or an identifier (route netz/...): known node of the network, otherwise a company with this ticker
internal fun networkNode(basis: Netz.Graph, schluessel: String, name: String): Netz.Knoten =
    basis.knoten[schluessel] ?: basis.nodeForSymbol(schluessel) ?: Netz.Knoten(schluessel, Netz.Typ.FIRMA, name, symbole = listOf(schluessel))

@Composable
internal fun LinkagesCard(
    state: AppState, symbol: String, name: String, art: AssetType, merker: SeitenMerker, onOpenRoute: (String) -> Unit,
) {
    if (art != AssetType.STOCK) return
    val basis = remember { Netz.basisOf() }
    val firma = remember(symbol, name, basis) { networkNode(basis, symbol, name) }
    val zustand = merker.zustand<NetzAuto.Zusatz?>("netz/zusatz") { null }
    val geladen = merker.zustand("netz/geladen") { false }
    // The number of cycles is only shown once the fetch of the filings has run: otherwise it jumps on expanding
    val abgerufen = merker.zustand("netz/abgerufen") { false }
    val offenZustand = merker.zustand("netz/offen") { false }
    val offen = offenZustand.value
    var gewaehlt by remember { mutableStateOf<Netz.Kante?>(null) }

    // First the stored state, otherwise the major customers from the already stored company report. If nothing is known from this,
    // the page fetches the filings right away (otherwise the card would stay invisible for companies without curated edges), otherwise only on
    // expanding. The fetch runs in the page's scope and at most every 14 days per company.
    val abruf: () -> Unit = {
        merker.startOnce("netz/$symbol/abruf") {
            val frisch = state.autoNetwork(firma, basis)
            if (!frisch.leer) zustand.value = frisch
            abgerufen.value = true
        }
    }
    LaunchedEffect(symbol) {
        if (geladen.value) return@LaunchedEffect
        val gespeichert = state.storedNetwork(firma, basis)?.takeIf { !it.leer }
        val bekannt = gespeichert ?: state.lightNetwork(firma, basis).takeIf { !it.leer }
        zustand.value = bekannt
        geladen.value = true
        if (gespeichert != null) abgerufen.value = true
        if (gespeichert == null) abruf()
    }
    LaunchedEffect(offen) {
        if (offen) abruf()
    }

    val zusatz = zustand.value
    val gDirekt = merker.computed("netz/graph", listOf(Ident(basis), Ident(zusatz), firma.id)) { mergedNetworkGraph(basis, firma, zusatz) }
    val heute = remember { NetzAnzeige.heute() }
    val basisErgebnis = merker.computed("netz/basis", listOf(Ident(gDirekt), firma.id, art)) {
        NetzBasis.supplement(firma, gDirekt, heute, art)
    }
    val g = basisErgebnis.graph
    val istBasis = basisErgebnis.istBasis
    val alle = g.edgesOf(firma.id)
    if (alle.isEmpty()) {
        val grund = NetzTexte.t(basisErgebnis.grundKey ?: "basis.keine.daten")
        val kopf: @Composable () -> Unit = { ExpandHeader(NetzTexte.t("titel"), grund, offen) { offenZustand.value = !offenZustand.value } }
        val zeilen = if (offen) listOf(
            ZeilenDaten("basis-leer") {
                Text(
                    grund,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            },
        ) else emptyList()
        ReportModel(merker, "netz", ListenModell(titel = "", gross = true, kern = null, zeilen = zeilen, kopf = kopf, immerOffen = true))
        return
    }
    // CC BY 4.0: attribution of the dataset on customers and suppliers according to 10-K, as soon as such rows are included
    if (alle.any { Lieferketten.isTenK(it) }) ReportSources(QuelleLink(Lieferketten.NAME, Lieferketten.ADRESSE))
    val zul = g.supplierEdges(firma.id)
    val abn = g.customerEdges(firma.id)
    val kap = g.capitalEdges(firma.id)
    val wett = g.competitorEdges(firma.id)
    val man = g.mandateStatements(firma.id)
    val sg = g.stateMoneyStatements(firma.id)
    val kreise = merker.computed("netz/kreise", listOf(Ident(g), firma.id)) { NetzKreislauf.suche(g, firma.id, heute).size }
    // [0.88 wave 2] Warning signs at partners: serious 8-K warning signs of interconnected companies. First what is in storage; on expanding
    // the page fetches the same filings for at most four partners with a US ticker (the same path as for the stock itself).
    val partnerListe = merker.computed("netz/partner", listOf(Ident(g), firma.id)) { app.tryfolio.engine.Ansteckung.contagionPartners(g, firma.id, heute) }
    val warnungen = merker.zustand<Map<String, List<app.tryfolio.engine.Ansteckung.Warnung>>>("netz/warnungen") { emptyMap() }
    val ansteckungInfo = merker.zustand("netz/ansteckungInfo") { false }
    LaunchedEffect(partnerListe, offen) {
        var m: Map<String, List<app.tryfolio.engine.Ansteckung.Warnung>> = warnungen.value
        val gemerkt = HashMap(m)
        partnerListe.forEach { p -> app.tryfolio.market.AchtKAbruf.remembered(p.symbol)?.let { gemerkt[p.symbol] = app.tryfolio.engine.Ansteckung.contagionWarnings(it.warnzeichen) } }
        if (gemerkt.keys != m.keys) { m = gemerkt; warnungen.value = m }
        val kennung = app.tryfolio.market.SecInsider.identifierOf(state.settingsFlow.value.secKontakt)
        if (!offen || kennung == null) return@LaunchedEffect
        val datei = runCatching { app.tryfolio.plattform.SichereDatei(java.io.File(state.store.ordner, "achtk_gelesen.json")) }.getOrNull()
        for (p in app.tryfolio.engine.Ansteckung.toBeChecked(partnerListe.filter { it.cik != null || '.' !in it.symbol }, m.keys)) {
            val e = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { app.tryfolio.market.AchtKAbruf.loadFrom(p.symbol, kennung, p.cik, java.time.LocalDate.now(java.time.ZoneOffset.UTC), datei) }.getOrNull()
            } ?: continue
            m = m + (p.symbol to app.tryfolio.engine.Ansteckung.contagionWarnings(e.warnzeichen))
            warnungen.value = m
        }
    }
    val treffer = app.tryfolio.engine.Ansteckung.matchFor(partnerListe, warnungen.value, java.time.LocalDate.now().toEpochDay())
    fun companiesOf(l: List<Netz.Kante>) = l.filter { it.activeOnes(heute) }.map { it.oppositeEnd(firma.id) }.distinct().size
    // The header only names numbers once the fetch of the filings has run (the same data set as the content); before that only
    // the topics are shown, so that the number does not change on expanding
    val teile = if (!abgerufen.value) {
        listOfNotNull(
            NetzTexte.t("vorab.zulieferer").takeIf { companiesOf(zul) > 0 },
            NetzTexte.t("vorab.abnehmer").takeIf { companiesOf(abn) > 0 },
        ).ifEmpty {
            listOfNotNull(
                NetzTexte.t("vorab.bet").takeIf { companiesOf(NetzBasis.withoutMemberships(kap)) > 0 },
                NetzTexte.t("vorab.wett").takeIf { companiesOf(wett) > 0 },
            )
        }
    } else listOfNotNull(
        companiesOf(zul).takeIf { it > 0 }?.let { NetzTexte.numberFrom("zulieferer", it) },
        companiesOf(abn).takeIf { it > 0 }?.let { NetzTexte.numberFrom("abnehmer", it) },
        kreise.takeIf { it > 0 }?.let { NetzTexte.numberFrom("kreis", it) },
    ).ifEmpty {
        listOfNotNull(
            companiesOf(NetzBasis.withoutMemberships(kap)).takeIf { it > 0 }?.let { NetzTexte.numberFrom("bet", it) },
            companiesOf(wett).takeIf { it > 0 }?.let { NetzTexte.numberFrom("wett", it) },
        )
    }
    val warnTeil = treffer.size.takeIf { it > 0 }?.let { if (it == 1) app.tryfolio.i18n.Welle2Texte.t("a.kopf1") else app.tryfolio.i18n.Welle2Texte.t("a.kopfN", it.toString()) }
    val unter = ((if (istBasis) listOf(NetzTexte.t("basis.label")) + teile else teile) + listOfNotNull(warnTeil)).joinToString(PUNKT)
    val kopf: @Composable () -> Unit = { ExpandHeader(NetzTexte.t("titel"), unter, offen) { offenZustand.value = !offenZustand.value } }
    if (!offen) {
        ReportModel(merker, "netz", ListenModell(titel = "", gross = true, kern = null, zeilen = emptyList(), kopf = kopf, immerOffen = true))
        return
    }

    val ausschnitt = merker.computed("netz/ausschnitt", listOf(Ident(g), firma.id)) { NetzAusschnitt.start(g, firma.id, NetzAusschnitt.ALLE, heute) }
    val aussagen = merker.computed("netz/aussagen", listOf(Ident(g), firma.id)) { NetzAussagen.deriveFrom(g, ausschnitt.sichtbar, heute, firma.id, kreiseNurMitFokus = true) }
    val route = "netz/" + (firma.symbol ?: firma.id)
    val rows = ArrayList<ZeilenDaten>()
    if (istBasis) {
        rows.add(
            ZeilenDaten("basis-hinweis") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(NetzTexte.t("basis.label"), style = MaterialTheme.typography.labelLarge)
                    Text(
                        NetzTexte.t("basis.hinweis"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            },
        )
    }
    if (aussagen.isNotEmpty()) rows.add(ZeilenDaten("aussagen") { FindingsBlock(g, aussagen) })
    if (treffer.isNotEmpty()) rows.add(ZeilenDaten("ansteckung") {
        ContagionRows(treffer, partnerListe.count { it.symbol in warnungen.value }, partnerListe.size, ansteckungInfo) { onOpenRoute("instrument/$it") }
    })
    rows.add(ZeilenDaten("netz") { MiniNetwork(g, firma.id, ausschnitt.sichtbar.toList(), heute) { onOpenRoute(route) } })
    fun listOfItems(key: String, kanten: List<Netz.Kante>) {
        if (kanten.isEmpty()) return
        rows.add(ZeilenDaten("liste-$key") { NetworkList(NetzTexte.t("liste.$key"), g, firma.id, kanten, heute) { gewaehlt = it } })
    }
    listOfItems("zulieferer", zul); listOfItems("abnehmer", abn); listOfItems("kapital", kap); listOfItems("wettbewerber", wett); listOfItems("mandate", man); listOfItems("staat", sg)
    // Sources of the shown edges collected at the end of the page
    val quellen = alle.filter { !Lieferketten.isTenK(it) && !NetzBasis.isInternalUrl(it.quelle.url) }
        .sortedByDescending { g.weightOf(it) }.map { it.quelle }.distinctBy { it.name }.take(15).map { QuelleLink(it.displayOf(), it.url) }
    ReportSources(*quellen.toTypedArray())
    ReportModel(merker, "netz", ListenModell(titel = "", gross = true, kern = null, zeilen = rows, kopf = kopf, immerOffen = true))
    gewaehlt?.let { k ->
        // Open a stock from the edge sheet: the sheet waits under the page and is there again after going back
        ReturnableSheet("netz-kante") { w ->
            NetworkEdgeSheet(
                g, k, heute, cyclesContaining(g, ausschnitt.sichtbar, k, heute), onAndere = { gewaehlt = it },
                oeffnen = { n -> n.symbol?.let { w.leave(); onOpenRoute("instrument/$it") } }, onDismiss = { w.forgetAll(); gewaehlt = null },
            )
        }
    }
}

// Cycles of the section in which the edge occurs, as name lists
internal fun cyclesContaining(g: Netz.Graph, sichtbar: Set<String>, k: Netz.Kante, heute: String): List<String> =
    NetzKreislauf.allOf(g, sichtbar, heute).filter { c -> c.kanten.any { it.id == k.id } }
        .map { c -> NetzTexte.t("kreis.name", c.knoten.joinToString(", ") { NetzAnzeige.name(g, it) }) }

// The card as entries of the LazyColumn
internal fun LazyListScope.linkagesSection(merker: SeitenMerker) {
    listSection(merker, "netz")
}

// "What the network shows": key statements as bullet points; details of quality B and C carry a small line
@Composable
internal fun FindingsBlock(g: Netz.Graph, aussagen: List<NetzAussagen.Aussage>, modifier: Modifier = Modifier) {
    if (aussagen.isEmpty()) return
    var info by rememberSheetOpen("VerflechtungenKarte:info#1")
    val sv = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().clickable { info = true }.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(NetzTexte.t("aussagen.titel"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        aussagen.forEach { a ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                Box(Modifier.padding(top = 7.dp).size(7.dp).clip(CircleShape).background(findingColor(a, sv)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(NetzAnzeige.statementOf(g, a), style = MaterialTheme.typography.bodyMedium)
                    if (a.gemischt) Text(NetzTexte.t("a.gemischt"), style = MaterialTheme.typography.labelSmall, color = sv, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
    if (info) MarketInfoSheet(NetzTexte.t("aussagen.titel"), NetzTexte.t("aussagen.info")) { info = false }
}

// Dot per statement: yellow cycle, orange conditional commitments, gray everything else
internal fun findingColor(a: NetzAussagen.Aussage, grau: androidx.compose.ui.graphics.Color): androidx.compose.ui.graphics.Color = when (a.typ) {
    NetzAussagen.Typ.KREISLAUF -> androidx.compose.ui.graphics.Color(0xFFF5C33B)
    NetzAussagen.Typ.BEDINGT -> androidx.compose.ui.graphics.Color(0xFFE5883A)
    else -> grau
}

private val S_INFO: String get() = app.tryfolio.i18n.S.infoErklaerung

// Small network (radius 1): the company in the middle, on the left the neighbors with an edge to the company, on the right the rest, up to eight in
// two columns. The names are in full-size font without logo, the boxes wrap the name at word boundaries and fit into
// the width; only edges from and to the company run. A tap opens the full-screen view.
// Up to eight neighbors for the small image, in turn from the groups (suppliers, customers, holdings, competitors,
// board seats, state), per group the weightiest first. This way 28 subsidiaries do not crowd out the four suppliers.
internal fun miniSelection(g: Netz.Graph, id: String, sichtbar: List<String>, heute: String, max: Int = 8): List<String> {
    val gruppen = listOf(g.supplierEdges(id), g.customerEdges(id), g.capitalEdges(id), g.competitorEdges(id), g.mandateStatements(id), g.stateMoneyStatements(id)).map { l ->
        l.sortedWith(compareByDescending<Netz.Kante> { it.activeOnes(heute) }.thenBy { isShellEntity(g, it.oppositeEnd(id)) }.thenByDescending { g.weightOf(it) })
            .map { it.oppositeEnd(id) }.filter { it != id && g.knoten[it] != null }.distinct().toMutableList()
    }
    val aus = LinkedHashSet<String>()
    while (aus.size < max && gruppen.any { it.isNotEmpty() }) {
        for (gr in gruppen) {
            while (gr.isNotEmpty() && gr.first() in aus) gr.removeAt(0)
            if (gr.isNotEmpty() && aus.size < max) aus.add(gr.removeAt(0))
        }
    }
    for (s in sichtbar) if (aus.size < max && s != id) aus.add(s)
    return listOf(id) + aus
}

@Composable
private fun MiniNetwork(g: Netz.Graph, id: String, sichtbar: List<String>, heute: String, onOpen: () -> Unit) {
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current.density
    val typo = MaterialTheme.typography
    val schrift = remember(messer, dichte, typo) { ZSchrift(messer, typo.labelMedium, typo.labelSmall, typo.labelSmall, dichte) }
    val sprache = I18n.lang
    val ids = remember(g, sichtbar, id, heute) { miniSelection(g, id, sichtbar, heute) }
    val kanten = remember(g, ids) { g.kanten.filter { (it.von == id || it.nach == id) && it.von in ids && it.nach in ids } }
    val farben = networkColors()
    val pad = 14f * dichte
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        val breite = constraints.maxWidth.toFloat()
        val aufbau = remember(g, ids, kanten, sprache, schrift, breite) {
            val nutz = breite - 2 * pad
            val luecke = 26f * dichte
            val mitte = measureNode(schrift, g, id, maxBox = nutz * 0.38f, logo = false)
            val spalte = (nutz - mitte.b - 2 * luecke) / 2f
            val gr = ids.associateWith { if (it == id) mitte else measureNode(schrift, g, it, maxBox = spalte, logo = false) }
            val pos = NetzLayout.fanLayout(ids.map { NetzLayout.Kasten(it, gr.getValue(it).b, gr.getValue(it).h) }, kanten.map { it.von to it.nach }, id, luecke, 10f * dichte)
            buildNet(schrift, g, ids, kanten, pos, gr, id, emptySet(), null, heute, false)
        }
        val bw = aufbau.rechts - aufbau.links + 2 * pad
        val bh = aufbau.unten - aufbau.oben + 2 * pad
        val s = minOf(1f, breite / bw, 340f * dichte / bh)
        val hoch = with(LocalDensity.current) { (bh * s).toDp() }
        val versatzX = (breite - bw * s) / 2f
        Box(
            Modifier.fillMaxWidth().height(hoch).clickable(role = Role.Button, onClick = onOpen)
                .semantics { contentDescription = NetzTexte.t("bild", NetzAnzeige.name(g, id)) },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                translate(versatzX, 0f) {
                    scale(s, s, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                        translate(-aufbau.links + pad, -aufbau.oben + pad) { drawNet(aufbau, farben, dichte, false) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun networkColors(): ZFarben {
    val cs = MaterialTheme.colorScheme
    val sig = LocalSignal.current
    return ZFarben(cs.onSurface, cs.surfaceContainer, cs.outline, cs.onSurfaceVariant, sig.up, sig.warn, sig.down, cs.primary, cs.surfaceContainerHigh, cs.onPrimary, cs.background)
}

// One list of the card, collapsed: label with number, below it the first names; expanded one row per edge
@Composable
private fun NetworkList(titel: String, g: Netz.Graph, aus: String, kanten: List<Netz.Kante>, heute: String, onKante: (Netz.Kante) -> Unit) {
    val sortiert = remember(kanten) {
        kanten.sortedWith(compareByDescending<Netz.Kante> { it.activeOnes(heute) }.thenBy { isShellEntity(g, it.oppositeEnd(aus)) }.thenByDescending { g.weightOf(it) }).take(LISTE_MAX)
    }
    val gegen = remember(sortiert) { sortiert.map { it.oppositeEnd(aus) }.distinct() }
    // Number of all counterparts, also beyond those shown
    val zahl = remember(kanten) { kanten.map { it.oppositeEnd(aus) }.distinct().size }
    val namen = gegen.take(3).joinToString(", ") { NetzAnzeige.name(g, it) }
    val unter = if (zahl > 3) namen + ", " + NetzTexte.numberFrom("weitere", zahl - 3).replace(" ", "\u00A0") else namen
    DependencyCardRow(label = titel, wert = zahl.toString(), unter = unter, details = {
        sortiert.forEach { k -> NetworkEdgeRow(g, k, aus, heute) { onKante(k) } }
    })
}

// Special purpose vehicle for bonds among the counterparts of an edge (sorting: the companies with their own business first)
private fun isShellEntity(g: Netz.Graph, id: String): Boolean =
    g.knoten[id]?.takeIf { it.typ == Netz.Typ.FIRMA }?.let { NetzBasis.isSpecialPurposeEntity(it.name) } == true

// Row of an edge in the expanded list: counterpart, amount on the right, below it role, part, status and quality
@Composable
private fun NetworkEdgeRow(g: Netz.Graph, k: Netz.Kante, aus: String, heute: String, onClick: () -> Unit) {
    val sv = MaterialTheme.colorScheme.onSurfaceVariant
    val rolle = if (k.art.gruppe == Netz.Gruppe.LIEFERUNG && k.art != Netz.Art.LIZENZ) NetzAnzeige.relationKindName(k.art)
        else if (k.art == Netz.Art.KONKURRIERT) null else NetzAnzeige.roleOf(k, aus)
    val status = k.status.takeIf { it != Netz.Status.DEFINITIV && it != Netz.Status.ZUGESAGT }?.let { NetzAnzeige.statusName(k) }
    val zehnK = Lieferketten.captionFor(k, aus, NetzAnzeige.inGerman())
    val sub = if (zehnK != null) {
        listOf(zehnK, Lieferketten.yearFor(k), NetzTexte.t("d.guete") + " " + k.guete.name).joinToString(PUNKT)
    } else listOfNotNull(
        rolle, k.teil?.let { NetzAnzeige.partOf(it) }, k.rolle, status, if (k.guete != Netz.Guete.A || k.art == Netz.Art.TOCHTER) NetzTexte.t("d.guete") + " " + k.guete.name else null,
        NetzTexte.t("d.zweck").takeIf { isShellEntity(g, k.oppositeEnd(aus)) },
    ).joinToString(PUNKT)
    Column(Modifier.fillMaxWidth().alpha(if (k.activeOnes(heute)) 1f else 0.55f).clickable(role = Role.Button, onClick = onClick).padding(vertical = 5.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(NetzAnzeige.name(g, k.oppositeEnd(aus)), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            val w = NetzAnzeige.scopeText(k.umfang)
            if (w != null) {
                Spacer(Modifier.width(12.dp))
                Text(w, style = MaterialTheme.typography.bodySmall, softWrap = false, maxLines = 1, textAlign = TextAlign.End)
            }
        }
        if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.labelSmall, color = sv)
    }
}

// Details of an edge: kind, amount, status, date, source (link), quality with warning line, part of cycles, further
// connections between the two companies and the way to the companies
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NetworkEdgeSheet(
    g: Netz.Graph, k: Netz.Kante, heute: String, kreise: List<String>, onAndere: (Netz.Kante) -> Unit, oeffnen: (Netz.Knoten) -> Unit, onDismiss: () -> Unit,
) {
    val sv = MaterialTheme.colorScheme.onSurfaceVariant
    val warn = LocalSignal.current.warn
    val links = appLinks()
    val andere = remember(g, k) { g.kanten.filter { it.id != k.id && ((it.von == k.von && it.nach == k.nach) || (it.von == k.nach && it.nach == k.von)) } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = localSheetState(),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text(NetzAnzeige.relationKindName(k), style = MaterialTheme.typography.headlineSmall)
            Text(
                NetzTexte.t("liste.und", NetzAnzeige.name(g, k.von), NetzAnzeige.name(g, k.nach)), style = MaterialTheme.typography.bodyMedium, color = sv,
                modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
            )
            if (k.art.gerichtet) {
                SheetDetailRow(NetzTexte.t("d.von"), NetzAnzeige.name(g, k.von))
                SheetDetailRow(NetzTexte.t("d.nach"), NetzAnzeige.name(g, k.nach))
            }
            NetzAnzeige.scopeText(k.umfang)?.let { SheetDetailRow(NetzTexte.t("d.umfang"), it + (if (k.bedingt) PUNKT + NetzTexte.t("bedingt") else "")) }
            SheetDetailRow(NetzTexte.t("d.status"), NetzAnzeige.statusName(k))
            val zeitraum = when {
                k.seit != null && k.bis != null -> NetzTexte.t("d.von.bis", NetzAnzeige.dateOf(k.seit), NetzAnzeige.dateOf(k.bis))
                k.seit != null -> NetzTexte.t("d.seit", NetzAnzeige.dateOf(k.seit))
                else -> null
            }
            zeitraum?.let { SheetDetailRow(NetzTexte.t("d.zeitraum"), it) }
            k.rolle?.let { SheetDetailRow(NetzTexte.t("d.rolle"), it) }
            NetzAnzeige.programName(k)?.let { SheetDetailRow(NetzTexte.t("d.programm"), it) }
            k.teil?.let { SheetDetailRow(NetzAnzeige.relationKindName(k), NetzAnzeige.partOf(it)) }
            SheetDetailRow(NetzTexte.t("d.stand"), NetzAnzeige.dateOf(k.stand) + (if (k.isUnverified(heute)) PUNKT + NetzTexte.t("d.ungeprueft", NetzAnzeige.dateOf(k.ablauf.orEmpty())) else ""))
            SheetDetailRow(NetzTexte.t("d.guete"), NetzTexte.t("guete." + k.guete.name))
            kreise.forEach { SheetDetailRow(NetzTexte.t("d.teilvon"), it) }
            // Letter of intent or conditional: warning box
            if (k.status == Netz.Status.ABSICHT || k.bedingt) {
                Text(
                    NetzTexte.t(if (k.status == Netz.Status.ABSICHT) "d.absicht.warn" else "d.bedingt.warn"), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(12.dp)).background(warn.copy(alpha = 0.16f)).padding(12.dp),
                )
            }
            // The note of quality B speaks of "the number": without a number in the connection (such as a board seat) it is omitted
            if (k.guete != Netz.Guete.A && !(k.guete == Netz.Guete.B && k.umfang == null)) Text(NetzTexte.t("warn." + k.guete.name), style = MaterialTheme.typography.bodySmall, color = warn, modifier = Modifier.padding(top = 6.dp))
            if (k.herkunft == Netz.Herkunft.GEMELDET) Text(NetzTexte.t("d.gemeldet"), style = MaterialTheme.typography.bodySmall, color = sv, modifier = Modifier.padding(top = 4.dp))
            NetzAnzeige.noteFor(k)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp)) }
            if (andere.isNotEmpty()) {
                Text(
                    NetzTexte.t("d.weitere.verb", NetzTexte.t("liste.und", NetzAnzeige.name(g, k.von), NetzAnzeige.name(g, k.nach))),
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp),
                )
                andere.forEach { o ->
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onAndere(o) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(width = 18.dp, height = 3.dp).background(NetzAnzeige.colorFor(o.art)))
                        Spacer(Modifier.width(10.dp))
                        Text(NetzAnzeige.edgeText(o), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Text(NetzAnzeige.statusName(o) + PUNKT + o.guete.name, style = MaterialTheme.typography.labelSmall, color = sv, softWrap = false)
                    }
                }
            }
            listOf(k.nach, k.von).distinct().mapNotNull { g.knoten[it] }.filter { it.typ == Netz.Typ.FIRMA && it.symbol != null }.forEach { n ->
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { oeffnen(n) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(NetzTexte.t("aktion.firma", n.displayOf(NetzAnzeige.inGerman())), style = MaterialTheme.typography.bodyLarge, color = LocalSignal.current.link, modifier = Modifier.weight(1f))
                    ChevronRight()
                }
            }
            Text(NetzTexte.t("d.quelle"), style = MaterialTheme.typography.labelLarge, color = sv, modifier = Modifier.padding(top = 10.dp))
            (listOf(k.quelle) + k.weitere).forEach { q ->
                if (NetzBasis.isInternalUrl(q.url)) {
                    Text(q.displayOf(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                } else Text(
                    q.displayOf(), style = MaterialTheme.typography.bodyMedium, color = LocalSignal.current.link, textDecoration = TextDecoration.Underline,
                    modifier = Modifier.padding(top = 4.dp).textClick(0.dp, role = Role.Button) { runCatching { links.openUri(q.url) } },
                )
            }
        }
    }
}

@Composable
private fun SheetDetailRow(label: String, wert: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(wert, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, modifier = Modifier.weight(2f))
    }
}
