package app.tryfolio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.ownershipStructure
import app.tryfolio.engine.OrgGrafik
import app.tryfolio.engine.Struktur
import app.tryfolio.engine.StrukturAktion
import app.tryfolio.engine.StrukturRegeln
import app.tryfolio.curatedStructure
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.StrukturTexte
import app.tryfolio.i18n.S
import kotlin.math.abs

// Owners and rights (background, after "Grosse Halter"): organization chart with holders, share classes and company, the classes with
// their rights, "Deine Rechte" for the class of the page, the annual general meeting (8-K Item 5.07) and activists (Schedule 13D).
// Collapsed it shows a core line. The card loads and computes, the rows come as entries of the page (ownershipSection).

private fun t(key: String, vararg w: String): String = StrukturTexte.t(key, *w)

// Share in percent: under ten with two decimal places, otherwise with one
private fun pct(v: Double): String = Fmt.pct(v, if (abs(v) >= 10.0) 1 else 2)

private fun percentOrDash(v: Double?): String = v?.let { pct(it) } ?: "–"

private fun numberFrom(v: Double): String = Fmt.num(v, if (v % 1.0 == 0.0) 0 else if (v < 1.0) 4 else 3)

private fun dayOf(iso: String): String = runCatching {
    Fmt.date(java.time.LocalDate.parse(iso.take(10)).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli())
}.getOrDefault(iso)

internal fun holderName(h: Struktur.Halter): String = h.name.ifBlank {
    when (h.art) {
        Struktur.Art.GRUPPE -> t("org.gruppe")
        Struktur.Art.INSTITUTIONEN -> t("org.institutionen")
        Struktur.Art.STREUBESITZ -> t("org.uebrige")
        else -> ""
    }
}

// Holder with its own company sheet (Wikidata) when tapped
internal fun isTappableHolder(h: Struktur.Halter): Boolean = h.name.isNotBlank() && h.art in setOf(
    Struktur.Art.HOLDING, Struktur.Art.FONDS, Struktur.Art.STIFTUNG, Struktur.Art.STAAT, Struktur.Art.MUTTER, Struktur.Art.TRUST,
)

// Persons and families have an info sheet with Wikipedia short text, but no level below
internal fun hasPersonSheet(h: Struktur.Halter): Boolean = h.name.isNotBlank() && h.art in setOf(Struktur.Art.PERSON, Struktur.Art.FAMILIE)

private const val PERSON_VORSATZ = "person:"

private fun evidenceLink(e: Struktur.Ergebnis, i: Int): String? = e.belege.getOrNull(i)?.url

// ------------------------------------------------------------ Loader

@Composable
internal fun OwnershipStructureCard(state: AppState, symbol: String, name: String, isin: String, stueck: Double?, merker: SeitenMerker?) {
    var daten by remembered<Struktur.Ergebnis?>(merker, "struktur/$symbol") { null }
    var geladen by remembered<Boolean>(merker, "struktur/$symbol/geladen") { false }
    var blatt by remembered<String?>(merker, "struktur/blatt") { null }
    var grafik by remembered(merker, "struktur/grafik") { false }
    // [0.88] Solicitations to shareholders (PX14A6G) from the list of filings at the SEC (no fetch of its own, the same as the 8-K card)
    var achtk by remembered<app.tryfolio.market.AchtKAbruf.Ergebnis?>(merker, "struktur/$symbol/achtk") { app.tryfolio.market.AchtKAbruf.remembered(symbol) }
    val offen = merker?.zustand<Boolean>("kern/struktur") { false }?.value ?: false
    // Curated information is there without network. The fetches (SEC, Wikidata, GLEIF) only run when the section is expanded,
    // and in the page's scope: this card sits in the shared load entry at the top in the background, which drops out of view when
    // scrolling to the section and is discarded.
    val abruf: () -> Unit = {
        merker?.startOnce("struktur/$symbol/abruf") {
            daten = runCatching { state.ownershipStructure(symbol, name) }.getOrNull() ?: daten
            geladen = true
        }
    }
    LaunchedEffect(symbol, offen) {
        if (daten == null) {
            val heute = java.time.LocalDate.now().toString()
            daten = runCatching { StrukturRegeln.joinTogether(curatedStructure(symbol, isin), null, heute) }.getOrNull()
        }
        if (!offen || geladen) return@LaunchedEffect
        if (merker != null) abruf()
        else {
            daten = runCatching { state.ownershipStructure(symbol, name) }.getOrNull() ?: daten
            geladen = true
        }
    }
    // Duplicate holders (different spelling, two filings) are merged, impossible shares are dropped
    val d = daten?.let { StrukturRegeln.cleaned(it) }
    if (offen && d != null) {
        val quellen = d.belege.map { b -> QuelleLink(if (b.stand.isBlank() || b.name.contains(b.stand)) b.name else b.name + " (" + b.stand + ")", b.url) }
        ReportSources(*quellen.toTypedArray())
    }
    val links = appLinks()
    // Not remembered: the rows read the state of the expand buttons (Merker) and are set anew on every build
    val einstellungen by state.settingsFlow.collectAsState()
    val ohneSec = app.tryfolio.market.SecInsider.identifierOf(einstellungen.secKontakt) == null
    LaunchedEffect(symbol, offen, einstellungen.secKontakt) {
        val kennung = app.tryfolio.market.SecInsider.identifierOf(einstellungen.secKontakt) ?: return@LaunchedEffect
        if (!offen || achtk != null || !app.tryfolio.market.SecRueckfall.US_KUERZEL.matches(symbol)) return@LaunchedEffect
        val cik = runCatching { state.ipoCik(symbol) }.getOrNull() ?: return@LaunchedEffect
        val datei = runCatching { app.tryfolio.plattform.SichereDatei(java.io.File(state.store.ordner, "achtk_gelesen.json")) }.getOrNull()
        achtk = runCatching { app.tryfolio.market.AchtKAbruf.loadFrom(symbol, kennung, cik, java.time.LocalDate.now(java.time.ZoneOffset.UTC), datei) }.getOrNull()
    }
    val pxZusatz = achtk?.zusatz?.takeIf { it.px > 0 && it.pxLetzte != null }
    val pxLink = pxZusatz?.pxLetzte?.let { m -> app.tryfolio.market.SecInsider.filingArchiveUrl(achtk?.cik.orEmpty(), m.accession, m.datei) }.orEmpty()
    val modell = if (d == null || d.leer) emptyGroupModel(geladen, ohneSec, d, abruf)
    else ownershipListModel(state, d, symbol, isin, stueck, merker, { n -> blatt = n }, { u -> runCatching { links.openUri(u) } }, abruf, { grafik = true }, pxZusatz, pxLink)
    ModelOutput(merker, "struktur", modell)
    if (grafik && d != null && !d.leer) {
        val deutsch = I18n.lang == app.tryfolio.data.Lang.DE
        OrgChartSheet(
            state, t("titel"), t("titel") + " " + name, Ident(d),
            modell = { offen ->
                val v = StrukturRegeln.distributionOf(d.gattungen)
                structureOrg(d, holderList(d, v), v, deutsch, offen)
            },
            onZiel = { z -> if (z is OrgGrafik.Ziel.Firma) blatt = z.name },
            onZu = { grafik = false },
            rahmen = { _ ->
                val v = StrukturRegeln.distributionOf(d.gattungen)
                OrgRahmenAngaben(
                    titel = app.tryfolio.i18n.GrafikRahmenTexte.text(deutsch, "org.eigentuemer", listOf(name)),
                    untertitel = app.tryfolio.i18n.GrafikRahmenTexte.text(deutsch, "org.eigentuemer.unter"),
                    stand = d.stand.takeIf { it.isNotBlank() }?.let { NetzAnzeige.dateOf(it) }.orEmpty(), erstellt = Fmt.date(System.currentTimeMillis()),
                    quelle = d.belege.map { it.name }.filter { it.isNotBlank() }.distinct().take(4).joinToString("  ").takeIf { it.isNotEmpty() }
                        ?.let { app.tryfolio.i18n.GrafikRahmenTexte.text(deutsch, "quellen", listOf(it)) },
                    hinweise = structureNotes(d, holderList(d, v), v, deutsch),
                )
            },
        )
    }
    blatt?.let { n ->
        if (n.startsWith(PERSON_VORSATZ)) OrgInfoSheet(state, OrgGrafik.Ziel.Info(n.removePrefix(PERSON_VORSATZ), OrgGrafik.InfoArt.PERSON), onDismiss = { blatt = null })
        else CompanyInfoSheet(state, FirmaDaten(n, "", "", false, null, null, null, "", halter = true)) { blatt = null }
    }
}

// Without data: only the header to expand. Expanded, it says whether it is still loading or nothing was found, and what has been checked.
private fun emptyGroupModel(geladen: Boolean, ohneSec: Boolean, d: Struktur.Ergebnis?, beimOeffnen: () -> Unit): ListenModell {
    val zeilen = listOf(
        ZeilenDaten("leer") {
            if (!geladen) EmptyHint(S.trLaedt)
            else Column {
                NoteText(t("leer"))
                if (ohneSec) NoteText(t("leerOhneSec"))
            }
        },
    )
    return ListenModell(
        titel = t("titel"), gross = true, kern = null, zeilen = zeilen, immerZu = true, kappe = Int.MAX_VALUE, beimOeffnen = beimOeffnen,
        nachspann = { Abdeckung(d?.geprueft.orEmpty()) },
    )
}

// One line at the end: which sources were checked for this stock
@Composable
private fun Abdeckung(geprueft: List<String>) {
    if (geprueft.isEmpty()) return
    NoteText(t("geprueft", geprueft.joinToString(", ") { t("q.$it") }))
}

internal fun LazyListScope.ownershipSection(merker: SeitenMerker) {
    listSection(merker, "struktur")
}

// ------------------------------------------------------------ Model

private fun ownershipListModel(
    state: AppState, e: Struktur.Ergebnis, symbol: String, isin: String, stueck: Double?, merker: SeitenMerker?,
    oeffneFirma: (String) -> Unit, oeffneLink: (String) -> Unit, beimOeffnen: () -> Unit, beiGrafik: () -> Unit,
    px: app.tryfolio.market.AchtK.Zusatz? = null, pxLink: String = "",
): ListenModell {
    val v = StrukturRegeln.distributionOf(e.gattungen)
    val halter = holderList(e, v)
    val rechte = StrukturRegeln.votingRights(e, symbol, isin, stueck)
    val zeilen = ArrayList<ZeilenDaten>()

    // Organization chart
    if (e.leer) zeilen.add(ZeilenDaten("leer") { NoteText(t("leer")) })
    else zeilen.add(ZeilenDaten("organigramm") { OrgChart(state, e, halter, v, merker, oeffneFirma) })
    if (halter.isNotEmpty()) zeilen.add(ZeilenDaten("institutionen") { NoteText(t("org.institutionenSiehe")) })
    // Share classes with rights
    if (e.gattungen.isNotEmpty()) {
        zeilen.add(ZeilenDaten("g-kopf") { IntermediateHeading(t("g.titel")) })
        e.gattungen.forEachIndexed { i, g -> zeilen.add(ZeilenDaten("g-${g.id}-$i") { WithDivider(i > 0) { ShareClassRow(e, g, i, v) } }) }
    }
    e.notizen.forEachIndexed { i, n -> zeilen.add(ZeilenDaten("n-$i") { NoteText(n.je(I18n.lang == app.tryfolio.data.Lang.DE)) }) }
    // Your rights
    if (rechte != null) {
        zeilen.add(ZeilenDaten("r-kopf") { IntermediateHeading(t("r.titel")) })
        rightsRows(e, rechte).forEachIndexed { i, z -> zeilen.add(ZeilenDaten("r-$i", z)) }
    }
    // Annual general meeting
    e.versammlungen.forEachIndexed { i, vs -> meetingRows(vs, i, merker).forEach { zeilen.add(it) } }
    // Activists
    if (e.aktivisten.isNotEmpty()) {
        zeilen.add(ZeilenDaten("a-kopf") { IntermediateHeading(t("akt.titel")) })
        e.aktivisten.forEachIndexed { i, a -> zeilen.add(ZeilenDaten("a-$i") { ActivistRow(e, a, oeffneLink) }) }
    }
    // [0.88] Solicitations from shareholders to other shareholders (PX14A6G, twelve months): number, last date, tap opens the last one
    if (px != null && px.px > 0 && px.pxLetzte != null) {
        if (e.aktivisten.isEmpty()) zeilen.add(ZeilenDaten("a-kopf") { IntermediateHeading(t("akt.titel")) })
        val z = app.tryfolio.i18n.AchtK088Texte
        zeilen.add(ZeilenDaten("px") {
            KeyValueRow(
                z.t("px.label"), px.px.toString(), hint = z.t("px.hint", px.px.toString(), dayOf(px.pxLetzte.eingang)),
                onClick = if (pxLink.isBlank()) null else ({ oeffneLink(pxLink) }),
            )
        })
    }

    // Core line
    val kontrolle = StrukturRegeln.controllingHolder(e.halter, v)
    val kontrollAnteil = e.halter.filter { it.name == kontrolle }.mapNotNull { StrukturRegeln.holderShares(it, v).second }.maxOrNull()
    val teile = ArrayList<KernTeil>()
    when {
        kontrolle != null && kontrollAnteil != null -> teile += KernTeil(t("kern.kontrolle", kontrolle.ifBlank { t("org.gruppe") }, pct(kontrollAnteil)))
        e.halter.any { StrukturRegeln.holderShares(it, v).second != null } -> teile += KernTeil(t("kern.keineKontrolle"))
    }
    val echte = e.gattungen.count { it.art != Struktur.GArt.ADS }
    teile += KernTeil(if (echte > 1) t("kern.gattungen", echte.toString()) else t("kern.eineGattung"))
    val unten = coreBottomPart(e)
    return ListenModell(
        titel = t("titel"),
        gross = true,
        kern = KernZeile(teile, unten),
        zeilen = zeilen,
        immerZu = true,
        kappe = Int.MAX_VALUE,
        beimOeffnen = beimOeffnen,
        // Graphic only with holders, classes or parent: a single company does not make an organization chart
        grafik = if (halter.isNotEmpty() || e.gattungen.any { it.art != Struktur.GArt.ADS } || e.mutter.isNotBlank()) beiGrafik else null,
        nachspann = {
            val stand = when {
                e.gepflegt && e.stand.isNotBlank() -> t("foot.gepflegt", dayOf(e.stand))
                e.stand.isNotBlank() -> t("foot.stand", dayOf(e.stand))
                else -> null
            }
            Abdeckung(e.geprueft)
            InfoRow(listOfNotNull(stand, if (e.veraltet) t("foot.veraltet") else null).joinToString(PUNKT).ifEmpty { null }, t("titel"), t("info"), Modifier.padding(bottom = 6.dp))
        },
    )
}

// Line below the core line: activist, otherwise compensation and proposals of the last annual general meeting
private fun coreBottomPart(e: Struktur.Ergebnis): KernTeil? {
    val a = e.aktivisten.firstOrNull { StrukturAktion.activeOnes(it.aktuell.absicht) }
    if (a != null) {
        val absicht = a.aktuell.absicht.filter { it != Struktur.Absicht.BETEILIGUNG }.take(2).joinToString(if (I18n.lang == app.tryfolio.data.Lang.DE) " und " else " and ") { t("akt.$it") }
        return KernTeil(t("kern.aktivist", a.name, a.aktuell.prozent?.let { pct(it) } ?: "–", absicht))
    }
    val vs = e.versammlungen.firstOrNull() ?: return null
    val k = StrukturAktion.coreOf(vs)
    val teile = listOfNotNull(
        k.verguetung?.let { t("kern.verguetung", Fmt.pct(it, 0)) },
        if (k.angenommen > 0) t("kern.antraegeAngenommen", k.angenommen.toString()) else null,
        if (k.abgelehnt > 0) t("kern.antraegeAbgelehnt", k.abgelehnt.toString()) else null,
    )
    return teile.joinToString(", ").takeIf { it.isNotBlank() }?.let { KernTeil(it) }
}

// Holders for the organization chart: curated and fetched ones, plus the collective row of institutions and the free float
internal fun holderList(e: Struktur.Ergebnis, v: StrukturRegeln.Verteilung): List<Struktur.Halter> {
    val wert = { h: Struktur.Halter -> StrukturRegeln.holderShares(h, v).let { maxOf(it.first ?: 0.0, it.second ?: 0.0) } }
    val benannt = e.halter.filter { it.art != Struktur.Art.INSTITUTIONEN && it.art != Struktur.Art.STREUBESITZ && it.art != Struktur.Art.GRUPPE }
        .sortedByDescending(wert)
    val gruppe = e.halter.filter { it.art == Struktur.Art.GRUPPE }
    val inst = e.halter.filter { it.art == Struktur.Art.INSTITUTIONEN }
    val vorhandenStreu = e.halter.filter { it.art == Struktur.Art.STREUBESITZ }
    val aus = ArrayList<Struktur.Halter>(benannt + gruppe + inst)
    if (vorhandenStreu.isNotEmpty()) aus += vorhandenStreu
    else if (e.halter.isNotEmpty()) {
        val (k, s) = StrukturRegeln.freeFloatShares(e.halter, v)
        if (k != null || s != null) aus += Struktur.Halter("", Struktur.Art.STREUBESITZ, kapital = k, stimmen = s)
    }
    return aus
}

// ------------------------------------------------------------ Org chart

private const val OFFEN = 5

@Composable
private fun OrgChart(state: AppState, e: Struktur.Ergebnis, halter: List<Struktur.Halter>, v: StrukturRegeln.Verteilung, merker: SeitenMerker?, oeffne: (String) -> Unit) {
    // Expanded holders (names); the level below only loads on expanding
    val aufgeklappt = merker?.zustand<List<String>>("struktur/ebenen") { emptyList() } ?: androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(emptyList<String>()) }
    fun isExpanded(name: String) = name in aufgeklappt.value
    fun toggleIt(name: String) { aufgeklappt.value = if (isExpanded(name)) aufgeklappt.value - name else aufgeklappt.value + name }
    val linie = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
    val alle = merker?.zustand<Boolean>("struktur/weitere") { false } ?: androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val sichtbar = if (alle.value) halter else halter.take(OFFEN)
    val echteGattungen = e.gattungen.filter { it.art != Struktur.GArt.ADS }
    // The column „Stimmen“ is only there where it says something additional: for a voting class with equal vote per
    // share the share of votes equals the share of capital, then it is omitted for all rows
    val mitStimmen = halter.any { h -> StrukturRegeln.holderShares(h, v).let { (k, s) -> displayedVotes(k, s) != null } } ||
        echteGattungen.any { g -> displayedVotes(v.kapital[g.id], v.stimmen[g.id]) != null }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        val schmal = maxWidth < 400.dp
        Box(Modifier.fillMaxWidth().drawBehind {
            val x = 30.dp.toPx()
            drawLine(linie, Offset(x, 6.dp.toPx()), Offset(x, size.height - 6.dp.toPx()), 1.5.dp.toPx())
        }) {
            Column(Modifier.fillMaxWidth()) {
                if (e.mutter.isNotBlank()) {
                    Ebene { Knoten(e.mutter, t("org.mutter"), null, null, false, schmal, true) { oeffne(e.mutter) } }
                }
                if (sichtbar.isNotEmpty()) {
                    ColumnHeader(schmal, mitStimmen)
                    sichtbar.forEach { h ->
                        val (k, s) = StrukturRegeln.holderShares(h, v)
                        val unter = listOfNotNull(
                            t("art.${h.art}"),
                            h.gattung?.let { id -> echteGattungen.firstOrNull { it.id == id }?.let { g -> g.kuerzel.ifBlank { g.id } } },
                            h.klasse?.let { t("org.klasse", pct(it)) },
                            h.klassen.takeIf { it.isNotEmpty() }?.let { m -> t("org.klassen", m.entries.joinToString(", ") { it.key + " " + pct(it.value) }) },
                            if (h.aktivist) t("org.aktivist") else null,
                            // [0.81] Source and day of the filing on every number: the same company also appears with a different share among the 13D/13G filings
                            e.belege.getOrNull(h.beleg)?.takeIf { it.stand.isNotBlank() }?.let { b -> t("org.beleg", b.name.substringBefore(","), dayOf(b.stand)) },
                        ).joinToString(PUNKT)
                        val ebene = isTappableHolder(h)
                        Ebene {
                            Knoten(
                                holderName(h), unter, k, displayedVotes(k, s),
                                h.aktivist, schmal, ebene || hasPersonSheet(h), mitStimmen = mitStimmen,
                                pfeil = if (ebene) isExpanded(h.name) else null, onPfeil = { toggleIt(h.name) },
                            ) { oeffne(if (hasPersonSheet(h)) PERSON_VORSATZ + h.name else h.name) }
                        }
                        if (ebene && isExpanded(h.name)) HolderLevelView(state, h.name, "", 1, merker, oeffne)
                    }
                    if (halter.size > OFFEN) ListArrow(alle.value, label = if (alle.value) S.less else t("org.weitere", (halter.size - OFFEN).toString())) { alle.value = !alle.value }
                }
                if (echteGattungen.isNotEmpty()) {
                    echteGattungen.forEach { g ->
                        val kap = v.kapital[g.id]
                        val sti = v.stimmen[g.id]
                        val unter = listOfNotNull(
                            g.kuerzel.ifBlank { null },
                            t("gart.${g.art}"),
                            g.stimmen?.let { t("g.stimmenJe") + " " + numberFrom(it) },
                        ).joinToString(PUNKT)
                        Ebene { Knoten(g.titel.ifBlank { g.id }, unter, kap, displayedVotes(kap, sti), false, schmal, false, mitStimmen = mitStimmen) {} }
                    }
                }
                Ebene { Knoten(e.firma.ifBlank { t("org.firma") }, t("org.firma"), null, null, false, schmal, false, hervor = true) {} }
            }
        }
    }
}

// A row of the organization chart connected to the vertical line
@Composable
internal fun Ebene(inhalt: @Composable () -> Unit) {
    val linie = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
    Row(
        Modifier.fillMaxWidth().drawBehind {
            val y = size.height / 2
            drawLine(linie, Offset(30.dp.toPx(), y), Offset(44.dp.toPx(), y), 1.5.dp.toPx())
        }.padding(start = 46.dp, end = 20.dp, top = 3.dp, bottom = 3.dp),
    ) { inhalt() }
}

private val SPALTE: Dp = 64.dp

// Share of votes of a row, only if it differs from the share of capital (or there is no share of capital)
private fun displayedVotes(kapital: Double?, stimmen: Double?): Double? =
    if (StrukturRegeln.doesDeviate(kapital, stimmen) || kapital == null) stimmen else null

@Composable
private fun ColumnHeader(schmal: Boolean, mitStimmen: Boolean) {
    if (schmal) return
    // Columns exactly as in the boxes: outer margin 20 dp plus inner padding 12 dp, columns SPALTE wide, 12 dp spacing;
    // header and values centered in the column so that the heading is exactly above the number
    Row(Modifier.fillMaxWidth().padding(start = 46.dp, end = 20.dp + 12.dp, top = 6.dp)) {
        Spacer(Modifier.weight(1f))
        Text(t("org.kapital"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1, softWrap = false, modifier = Modifier.width(SPALTE))
        if (mitStimmen) {
            Spacer(Modifier.width(12.dp))
            Text(t("org.stimmen"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1, softWrap = false, modifier = Modifier.width(SPALTE))
        }
    }
}

// Node: name (wraps), below it kind and share class; on the right capital and votes side by side, on narrow screens below
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Knoten(
    name: String, unter: String?, kapital: Double?, stimmen: Double?, aktivist: Boolean, schmal: Boolean, tippbar: Boolean,
    hervor: Boolean = false, mitStimmen: Boolean = true, pfeil: Boolean? = null, onPfeil: () -> Unit = {}, onClick: () -> Unit,
) {
    NodeFrame(aktivist, hervor, tippbar, onClick) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(name, style = if (hervor) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false))
                    // Arrow for expanding and collapsing the level below (owners, holdings, subsidiaries)
                    if (pfeil != null) {
                        Box(
                            Modifier.padding(start = 4.dp).size(28.dp).clip(RoundedCornerShape(14.dp))
                                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = if (pfeil) S.less else S.more, onClick = onPfeil),
                            contentAlignment = Alignment.Center,
                        ) { ExpandArrow(pfeil) }
                    }
                }
                if (!unter.isNullOrBlank()) DotSeparatedText(unter)
            }
            if (!schmal && (kapital != null || stimmen != null)) {
                Spacer(Modifier.width(12.dp))
                Text(percentOrDash(kapital), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, maxLines = 1, softWrap = false, modifier = Modifier.width(SPALTE))
                if (mitStimmen) {
                    Spacer(Modifier.width(12.dp))
                    Text(stimmen?.let { pct(it) } ?: "", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, maxLines = 1, softWrap = false, modifier = Modifier.width(SPALTE))
                }
            }
        }
        if (schmal && (kapital != null || stimmen != null)) {
            FlowRow(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                kapital?.let { Text(t("org.kapital") + " " + pct(it), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false) }
                stimmen?.let { Text(t("org.stimmen") + " " + pct(it), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false) }
            }
        }
    }
}

// Box of a node: rounded, with a border (activists in the warning color), the company somewhat bolder; tappable where there is a sheet
@Composable
internal fun NodeFrame(aktivist: Boolean, hervor: Boolean, tippbar: Boolean, onClick: () -> Unit, inhalt: @Composable ColumnScope.() -> Unit) {
    val signal = LocalSignal.current
    val rand = if (aktivist) signal.warn else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    val flaeche = if (hervor) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer
    val form = RoundedCornerShape(10.dp)
    Column(
        Modifier.fillMaxWidth().clip(form).background(flaeche).border(BorderStroke(if (aktivist) 1.5.dp else 1.dp, rand), form)
            .then(if (tippbar) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 12.dp, vertical = 8.dp),
        content = inhalt,
    )
}

// ------------------------------------------------------------ Share classes

@Composable
private fun NoteText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
}

@Composable
private fun ShareClassRow(e: Struktur.Ergebnis, g: Struktur.Gattung, index: Int, v: StrukturRegeln.Verteilung) {
    val deutsch = I18n.lang == app.tryfolio.data.Lang.DE
    val ads = g.art == Struktur.GArt.ADS
    val sti = if (ads) null else v.stimmen[g.id]
    val kap = if (ads) null else v.kapital[g.id]
    val unter = listOfNotNull(
        g.kuerzel.ifBlank { null }, t("gart.${g.art}"), if (!g.boerse) t("g.nichtBoerse") else null,
        g.ads?.let { t("g.adsJe", numberFrom(it)) },
        if (sti != null) app.tryfolio.i18n.DiagrammTexte.t("gat.stimmen") else null,
    ).joinToString(PUNKT)
    DependencyCardRow(
        label = g.titel.ifBlank { g.id },
        wert = if (ads) "" else sti?.let { pct(it) } ?: "",
        unter = unter,
        anteil = sti?.let { (it / 100.0).toFloat().coerceIn(0f, 1f) },
        balkenFarbe = AnteilsFarben.sequenceOf(index),
        ohneMarke = true,
        details = {
            if (!ads) {
                DependencyDetailRow(t("g.stimmenJe"), g.stimmen?.let { if (it == 0.0) t("g.keineStimme") else numberFrom(it) } ?: t("g.nichtGeprueft"))
                DependencyDetailRow(t("g.stimmenAnteil"), sti?.let { pct(it) } ?: t("g.nichtGeprueft"))
                DependencyDetailRow(t("g.kapitalAnteil"), if (!g.wirtschaftlich) t("g.ohneAnspruch") else kap?.let { pct(it) } ?: t("g.nichtGeprueft"))
                g.aktien?.let { DependencyDetailRow(t("g.aktien"), Fmt.compact(it)) }
            }
            g.dividende?.let { DependencyDetailRow(t("g.dividende"), it.je(deutsch)) }
            g.board?.let { DependencyDetailRow(t("g.board"), it.je(deutsch)) }
            g.notizen.forEach { DependencyDetailText(it.je(deutsch)) }
            // Holders of this class with percent of the class
            val dazu = e.halter.filter { it.gattung == g.id && it.klasse != null }
            if (dazu.isNotEmpty()) dazu.forEach { h -> DependencyDetailRow(holderName(h), t("org.klasse", pct(h.klasse ?: 0.0))) }
        },
    )
}

// ------------------------------------------------------------ Your rights

private fun rightsRows(e: Struktur.Ergebnis, r: StrukturRegeln.Rechte): List<@Composable () -> Unit> {
    val aus = ArrayList<@Composable () -> Unit>()
    val g = r.gattung
    val deutsch = I18n.lang == app.tryfolio.data.Lang.DE
    aus.add { KeyValueRow(t("r.gattung"), g.titel.ifBlank { g.id }) }
    val je = if (r.ads) r.stimmenJeAktie?.let { it * (r.adsJeAktie ?: 1.0) } else r.stimmenJeAktie
    aus.add { KeyValueRow(if (r.ads) t("r.stimmenJeAds") else t("r.stimmenJe"), je?.let { if (it == 0.0) t("g.keineStimme") else numberFrom(it) } ?: t("r.nichtGeprueft")) }
    aus.add { KeyValueRow(t("r.anteilKlasse"), r.stimmenAnteil?.let { pct(it) } ?: t("r.nichtGeprueft")) }
    val basisG = if (r.ads) e.gattungen.firstOrNull { it.id == g.basis } else g
    val board = basisG?.board?.je(deutsch) ?: when (r.board) {
        StrukturRegeln.Board.JA -> t("r.boardJa")
        StrukturRegeln.Board.NEIN_KONTROLLE -> if (r.kontrolle.isNullOrBlank()) t("r.boardGruppe") else t("r.boardKontrolle", r.kontrolle)
        StrukturRegeln.Board.NEIN_OHNE_STIMME -> t("r.boardOhne")
        StrukturRegeln.Board.UNBEKANNT -> t("r.nichtGeprueft")
    }
    aus.add { KeyValueRow(t("r.board"), board) }
    // Votes: what holders of this class were allowed to vote on at the last annual general meeting
    e.versammlungen.firstOrNull()?.let { vs ->
        val wert = if (r.stimmenJeAktie == 0.0) t("r.abstimmungNein") else t("r.abstimmungJa", vs.beschluesse.size.toString(), dayOf(vs.tag))
        aus.add { KeyValueRow(t("r.abstimmung"), wert) }
    }
    if (r.ads) aus.add { NoteText(t("r.adsText")) }
    if (r.vie) aus.add { NoteText(t("r.vieText")) }
    if (r.vorzugOhneStimme) aus.add { NoteText(t("r.vorzugText")) }
    if (r.genuss) aus.add { NoteText(t("r.genussText")) }
    // Notes from the text of the documents where the number of votes is not verified
    if (r.stimmenJeAktie == null) e.flags.filter { it == Struktur.Flag.MEHRSTIMMEN || it == Struktur.Flag.OHNE_STIMME || it == Struktur.Flag.GOLDEN }.forEach { f -> aus.add { NoteText(t("flag.$f")) } }
    g.notizen.forEach { n -> aus.add { NoteText(n.je(deutsch)) } }
    r.eigen?.let { ei ->
        aus.add { KeyValueRow(t("r.eigenStueck"), Fmt.num(ei.stueck, if (ei.stueck % 1.0 == 0.0) 0 else 4)) }
        aus.add { KeyValueRow(t("r.eigenKapital"), ei.kapital?.let { Fmt.pct(it, 6) } ?: t("r.nichtGeprueft")) }
        aus.add { KeyValueRow(t("r.eigenStimmen"), ei.stimmen?.let { Fmt.pct(it, 6) } ?: t("r.nichtGeprueft")) }
    }
    return aus
}

// ------------------------------------------------------------ Annual general meeting

private fun meetingRows(vs: Struktur.Versammlung, index: Int, merker: SeitenMerker?): List<ZeilenDaten> {
    val aus = ArrayList<ZeilenDaten>()
    aus += ZeilenDaten("hv$index-kopf") { IntermediateHeading(t("hv.titel") + PUNKT + t("hv.stand", dayOf(vs.tag))) }
    val auff = vs.beschluesse.filter { StrukturAktion.isNotable(it) }
    val verg = vs.beschluesse.firstOrNull { it.art == Struktur.BArt.VERGUETUNG }
    val oben = (listOfNotNull(verg) + auff).distinct()
    oben.forEachIndexed { i, b -> aus += ZeilenDaten("hv$index-o$i") { WithDivider(i > 0) { ResolutionRow(b) } } }
    val rest = vs.beschluesse.filter { it !in oben }
    if (rest.isNotEmpty()) {
        val alle = merker?.zustand<Boolean>("struktur/hv$index") { false }
        aus += ZeilenDaten("hv$index-alle") {
            val z = alle ?: remember { androidx.compose.runtime.mutableStateOf(false) }
            ListArrow(z.value, label = if (z.value) S.less else t("hv.alle", vs.beschluesse.size.toString())) { z.value = !z.value }
        }
        if (alle?.value == true) rest.forEachIndexed { i, b -> aus += ZeilenDaten("hv$index-r$i") { WithDivider(i > 0) { ResolutionRow(b) } } }
    }
    return aus
}

@Composable
private fun ResolutionRow(b: Struktur.Beschluss) {
    val signal = LocalSignal.current
    val z = b.zustimmung
    val auff = StrukturAktion.isNotable(b)
    val status = when {
        z == null -> ""
        b.art == Struktur.BArt.ANTRAG -> if (z > 50.0) t("hv.angenommen") else t("hv.abgelehnt")
        b.art == Struktur.BArt.VERGUETUNG -> if (z > 50.0) t("hv.gebilligt") else t("hv.abgelehnt")
        else -> ""
    }
    val unter = listOfNotNull(
        t("hv.${b.art}"), status.ifBlank { null }, if (auff) t("hv.auffaellig") else null,
        if (z != null) app.tryfolio.i18n.DiagrammTexte.t("hv.zust") else null,
    ).joinToString(PUNKT)
    DependencyCardRow(
        label = b.titel,
        wert = z?.let { Fmt.pct(it, 1) } ?: "–",
        unter = unter,
        anteil = z?.let { (it / 100.0).toFloat().coerceIn(0f, 1f) },
        balkenFarbe = if (auff) signal.warn else MaterialTheme.colorScheme.primary,
        ohneMarke = true,
        details = { DependencyDetailText(t("hv.detail", Fmt.compact(b.fuer), Fmt.compact(b.gegen), Fmt.compact(b.enthaltung), Fmt.compact(b.broker))) },
    )
}

// ------------------------------------------------------------ Activists

@Composable
private fun ActivistRow(e: Struktur.Ergebnis, a: Struktur.Aktivist, oeffne: (String) -> Unit) {
    val deutsch = I18n.lang == app.tryfolio.data.Lang.DE
    val und = if (deutsch) " und " else " and "
    fun intentions(l: List<String>) = l.joinToString(und) { t("akt.$it") }
    DependencyCardRow(
        label = a.name,
        wert = a.aktuell.prozent?.let { pct(it) } ?: "–",
        unter = listOf(intentions(a.aktuell.absicht), dayOf(a.aktuell.tag)).joinToString(PUNKT),
        anteil = a.aktuell.prozent?.let { (it / 100.0).toFloat().coerceIn(0f, 1f) },
        balkenFarbe = LocalSignal.current.warn,
        ohneMarke = true,
        details = {
            a.verlauf.forEach { vl -> DependencyDetailRow(dayOf(vl.tag) + PUNKT + intentions(vl.absicht), vl.prozent?.let { pct(it) } ?: "–") }
            evidenceLink(e, a.aktuell.beleg)?.let { u -> LinkText(t("akt.original"), Modifier.padding(top = 2.dp)) { oeffne(u) } }
        },
    )
}
