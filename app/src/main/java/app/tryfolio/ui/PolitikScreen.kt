package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.engine.KongressBestand
import kotlinx.coroutines.launch
import app.tryfolio.AppState
import app.tryfolio.i18n.S
import app.tryfolio.market.Kongress
import app.tryfolio.market.Politik
import app.tryfolio.market.Portfolioverlauf

// Copytrading: Senate and government and the shared page of a trading person (House of Representatives,
// Senate, president). The data comes from Politik (bundled snapshots) and Kongress (runtime fetch).

// Trades with ticker from the latest filings, newest first.
private fun latestTrades(daten: List<Pair<Kongress.Meldung, List<Kongress.Geschaeft>?>>, anzahl: Int) =
    daten.flatMap { (m, g) -> g.orEmpty().filter { it.kuerzel != null && it.art != Kongress.Art.TAUSCH }.map { m to it } }
        .sortedWith(compareByDescending<Pair<Kongress.Meldung, Kongress.Geschaeft>> { it.second.datum }.thenByDescending { it.first.datum })
        .take(anzahl)

// Senate

// Cache results per data version so that the politics tabs do not recompute people and trades on every
// switch. The data version is compared by identity.
internal object ListenMerker {
    private val merk = java.util.concurrent.ConcurrentHashMap<String, Pair<Any, Any?>>()

    @Suppress("UNCHECKED_CAST")
    fun <T> von(name: String, stand: Any, rechnen: () -> T): T {
        merk[name]?.let { (s, w) -> if (s === stand) return w as T }
        val w = rechnen()
        merk[name] = stand to w
        return w
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> isAvailableNow(name: String, stand: Any): T? = merk[name]?.takeIf { it.first === stand }?.second as T?

    fun rememberIt(name: String, stand: Any, wert: Any?) { merk[name] = stand to wert }
}

@Composable
internal fun SenateList(state: AppState, gefolgt: Set<String>, liste: LazyListState, oeffnen: (String) -> Unit) {
    val d = state.senat
    var suche by rememberSaveable { mutableStateOf("") }
    val personen = remember(d) { d?.let { s -> ListenMerker.von("senat-personen", s) { Politik.personsOf(s, System.currentTimeMillis()) } }.orEmpty() }
    // Members and former members (5.96); the search also finds hidden former members
    val bestand = remember(d) { state.congressMembers() }
    val verzeichnis = remember(d) { state.congressDirectory() }
    val (gezeigt, ehemalige) = remember(personen, suche, verzeichnis) {
        val q = suche.trim()
        val treffer = if (q.isEmpty()) personen else personen.filter { app.tryfolio.engine.Runde9a.isSeriesNameMatch(it.name, q) }
        KongressBestand.splitByActivity(
            treffer, { p -> verzeichnis?.senatorHit(p.schluessel.substringBefore('|'), p.schluessel.substringAfter('|', "")) },
            { it.letzte }, System.currentTimeMillis(), q.isNotEmpty(),
        )
    }
    val neueste = remember(d) { d?.let { s -> ListenMerker.von("senat-neueste", s) { latestTrades(Politik.daten(s.meldungen.take(40)), 25) } }.orEmpty() }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        val einleitung = S.ersSenatIntro(d?.stand?.let { Fmt.date(Politik.dayOf(it)) } ?: "")
        if (d == null || personen.isEmpty()) {
            item { EmptyHint(S.copyUnavailable) }
            item { CopyNote(einleitung) }
            return@LazyColumn
        }
        item {
            OutlinedTextField(
                value = suche, onValueChange = { suche = it.take(40) }, singleLine = true,
                placeholder = { Text(S.sortName) },
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        if (suche.isBlank()) {
            item { NavRow(S.cuTitel, S.cuNavUnter) { oeffnen(CopyRouten.overviewOf("SENAT")) } }
            item { SectionHeader(S.copyLatestTrades) }
            itemsIndexed(neueste, key = { i, (m, _) -> "sn-$i-${m.docId}" }, contentType = { _, _ -> "geschaeft" }) { zi, (m, g) ->
                WithDivider(zi > 0) { CongressTradeRow(state, g, untertitel = Fmt.date(g.datum), person = m.name) { oeffnen(CopyRouten.senator(Politik.SenatMeldung("", m.vorname, m.nachname, eingang = "").person)) } }
            }
            item { SectionHeader(S.copySenators) }
        }
        // Search without hits: note that only senators with filings are listed (round 9a, 2504)
        if (suche.isNotBlank() && gezeigt.isEmpty() && ehemalige.isEmpty()) item(key = "keine-treffer") { EmptyHint(app.tryfolio.i18n.Runde9aTexte.t("sn.keine")) }
        itemsIndexed(gezeigt, key = { _, it -> "sp-" + it.schluessel }, contentType = { _, _ -> "senator" }) { zi, p -> WithDivider(zi > 0) { SenatorRow(state, bestand, p, gefolgt, oeffnen) } }
        // Former members with their previous filings (5.96)
        if (ehemalige.isNotEmpty()) {
            item { SectionHeader(S.copyFormer) }
            itemsIndexed(ehemalige, key = { _, it -> "se-" + it.schluessel }, contentType = { _, _ -> "senator" }) { zi, p -> WithDivider(zi > 0) { SenatorRow(state, bestand, p, gefolgt, oeffnen) } }
        }
        item { CopyFooter(einleitung, S.copySenateNote + " " + S.copyMitgliederNote) }
        item { SourcesAppendix(listOf(CONGRESS_TRADING_MONITOR)) }
    }
}

// Row of a senator, for former members with period (5.96).
@Composable
private fun SenatorRow(state: AppState, bestand: Any?, p: Politik.Person, gefolgt: Set<String>, oeffnen: (String) -> Unit) {
    val info = remember(bestand, p.schluessel) { Infos.von(state, "n:${p.schluessel}") }
    val foto = remember(bestand, p.schluessel) { Fotos.von(state, "n:${p.schluessel}") }
    val unter = remember(info, p.meldungen.size, p.letzte) {
        listOfNotNull(Infos.shortForm(info), Infos.periodFor(info), S.copyFilings(p.meldungen.size), S.copyLast(Fmt.date(p.letzte))).joinToString("  ")
    }
    PersonRow(
        name = p.name,
        unter = unter,
        gefolgt = "n:${p.schluessel}" in gefolgt,
        foto = foto,
    ) { oeffnen(CopyRouten.senator(p.schluessel)) }
}

@Composable
fun SenatorScreen(state: AppState, schluessel: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val meldungen = remember(schluessel) { state.senat?.meldungen?.filter { it.person == schluessel }.orEmpty() }
    val daten = remember(meldungen) { Politik.daten(meldungen) }
    val name = meldungen.maxByOrNull { Politik.dayOf(it.eingang) }?.name ?: schluessel.split('|').let { "${it.getOrElse(1) { "" }} ${it[0]}".trim() }
    PoliticianPage(
        state = state, titel = name, untertitel = S.copySenatorOf.takeIf { Infos.von(state, "n:$schluessel") == null }, folgeKey = "n:$schluessel",
        daten = daten, meldungenText = S.copyFilingsAll, papier = daten.filter { it.second == null },
        verlaufBereit = true, verlauf = { alle -> VerlaufLader.congressOf(state, "n:$schluessel", alle) },
        hinweis = null, notiz = S.copySenateNote, anhang = listOf(CONGRESS_TRADING_MONITOR), onBack = onBack, onOpen = onOpen, foto = Fotos.von(state, "n:$schluessel"),
        info = Infos.von(state, "n:$schluessel"),
    )
}

// Government

@Composable
internal fun GovernmentList(state: AppState, gefolgt: Set<String>, liste: LazyListState, oeffnen: (String) -> Unit) {
    val d = state.regierung
    // Further members via OGE and White House (since 5.91), refreshed at most once a day
    val oge by state.ogeRegierung.collectAsStateWithLifecycle()
    var ogeLaedt by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { runCatching { state.loadOge() }; ogeLaedt = false }
    val praesidial = rememberPresidential()
    val praesidialLaedt by PraesidialStatus.laedt.collectAsStateWithLifecycle()
    val netzPd by state.market.netzZaehler.collectAsStateWithLifecycle()
    LaunchedEffect(netzPd) { if (netzPd > 0 && praesidial == null) PraesidialStatus.retryPresidential() }
    var praesidialOffen by rememberSaveable { mutableStateOf(PraesidialStart.takePendingOpen()) }
    var praesidialAlle by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), state = liste) {
        if (d == null) {
            item { EmptyHint(S.copyUnavailable) }
            ogePeopleItems(state, oge, ogeLaedt, gefolgt, oeffnen)
            return@LazyColumn
        }
        item { NavRow(S.cuTitel, S.cuNavUnter) { oeffnen(CopyRouten.overviewOf("REGIERUNG")) } }
        // If fetching the presidential documents fails, a hint with a retry is shown instead of nothing
        // On retry „Lädt“ (loading) is shown (the button visibly does something), then again the hint with the button
        if (praesidial == null) item(key = "praesidial-fehler") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                if (praesidialLaedt) {
                    Text(S.loading, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(app.tryfolio.i18n.Runde11Texte.t("pd.fehler"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(S.erneutVersuchen, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                        modifier = Modifier.textClick(0.dp) { PraesidialStatus.retryPresidential() }.padding(vertical = 4.dp))
                }
            }
        }
        presidentialSection(state, praesidial, praesidialOffen, { praesidialOffen = !praesidialOffen }, praesidialAlle, { praesidialAlle = !praesidialAlle })
        // The vice president (holdings from the annual report) is also in the list: the filter on people without holdings left
        // only the president (2510); a tap on him opens the holdings page.
        itemsIndexed(ListenMerker.von("regierung-personen", d) { d.personen }, key = { _, it -> "r-" + it.id }, contentType = { _, _ -> "regierung-person" }) { zi, p ->
            val foto = remember(p.id) { Fotos.von(state, "r:${p.id}") }
            val anzahl = remember(p) { p.meldungen.sumOf { it.geschaefte.size } }
            val letzte = remember(p) { p.meldungen.maxOfOrNull { Politik.dayOf(it.eingang.ifBlank { it.unterschrieben }) } ?: 0L }
            // Wealth per annual filing, as far as evaluated (since 5.92, for the president); office on its own line as for
            // the further members
            val punkte = listOfNotNull(
                p.vermoegen?.let { shortAssetsText(it) },
                if (anzahl > 0) S.copyTradesCount(anzahl) else null,
                if (letzte > 0) S.copyLast(Fmt.date(letzte)) else p.bestand?.let { S.copyHoldingsAsOf(Fmt.date(Politik.dayOf(it.stichtag))) },
            )
            WithDivider(zi > 0) { GovernmentRow(p.name, officeInfo(p.id), punkte, "r:${p.id}" in gefolgt, foto) { oeffnen(CopyRouten.parseGovernment(p.id)) } }
        }
        ogePeopleItems(state, oge, ogeLaedt, gefolgt, oeffnen)
        item { CopyFooter(S.copyGovIntro, S.copyGovNote(Fmt.date(Politik.dayOf(d.stand))) + " " + S.copyPhotosCommons) }
    }
}

// Office of the person; after the end of the term (copytrading/amt.json) with date instead of present tense.
private fun officeInfo(id: String): String? {
    val a = app.tryfolio.market.RegierungOge.amt
    val titel = when (id) {
        a.praesidentId -> S.copyPresident
        a.vizeId -> S.copyVicePresident
        else -> return null
    }
    val heute = app.tryfolio.engine.Uhr.heute().toString()
    return if (a.isOver(heute)) S.copyAmtBis(titel, Fmt.date(Politik.dayOf(a.bis))) else titel
}

@Composable
fun GovernmentScreen(state: AppState, id: String, onBack: () -> Unit, onOpen: (String) -> Unit, oeffnen: (String) -> Unit = {}) {
    val p = state.regierung?.personen?.firstOrNull { it.id == id }
    // With holdings from the annual report (vice president): holdings page, his few trades below
    if (p?.bestand != null) {
        HoldingsPage(state, p, onBack, onOpen)
        return
    }
    val daten = remember(p) { p?.let { Politik.daten(it) }.orEmpty() }
    // New filings at the OGE that are not yet extracted in the app (checked at most once a day)
    val neu by state.regierungNeu.collectAsStateWithLifecycle()
    LaunchedEffect(id) { runCatching { state.checkGovernmentFilings(id) } }
    // Only filings newer than the last known one (an annual filing from 17 months ago is not „neu“ (new); round 9a, 2512)
    val bekanntBis = p?.meldungen?.maxOfOrNull { Politik.dayOf(it.eingang.ifBlank { it.unterschrieben }) } ?: 0L
    val offen = neu[id].orEmpty().filter { Politik.dayOf(it.tag) > bekanntBis }
    val laden = rememberPdfLoader(state)
    PoliticianPage(
        state = state, titel = p?.name ?: id, untertitel = officeInfo(id), folgeKey = "r:$id",
        daten = daten, meldungenText = S.copyFilingsAll, papier = emptyList(),
        verlaufBereit = p != null, verlauf = { alle -> VerlaufLader.congressOf(state, "r:$id", alle) },
        hinweis = null,
        notiz = S.copyGovNote(Fmt.date(Politik.dayOf(state.regierung?.stand ?: ""))), onBack = onBack, onOpen = onOpen, foto = Fotos.von(state, "r:$id"),
        // For the president: wealth per annual filing and his Truth Social posts from an independent archive
        zusatz = if (id == app.tryfolio.market.RegierungOge.amt.praesidentId || offen.isNotEmpty() || p?.vermoegen != null) {
            {
                p?.vermoegen?.let { AssetsRow(it, S.vmHinweisOge) }
                if (offen.isNotEmpty()) {
                    NavRow(S.copyOgeNewFilings(offen.size, Fmt.date(Politik.dayOf(offen.first().tag))), S.pdfLaden) { laden(offen.first().pdf) }
                }
                if (id == app.tryfolio.market.RegierungOge.amt.praesidentId) NavRow(S.truthTitle) { oeffnen(CopyRouten.TRUTH) }
            }
        } else null,
        info = Infos.von(state, "r:$id"),
        // Filing header r-<id>-<number>: number in the list of filings
        pdf = { m -> m.docId.substringAfterLast('-').toIntOrNull()?.let { p?.meldungen?.getOrNull(it)?.datei }?.takeIf { it.startsWith("http") } },
    )
}

// Holdings per annual report (vice president): securities with range, share by the midpoint of the range, replicate.
@Composable
private fun HoldingsPage(state: AppState, p: Politik.RPerson, onBack: () -> Unit, onOpen: (String) -> Unit) {
    isCatalogReady()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val b = p.bestand ?: return
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    var nachbilden by rememberSheetOpen("PolitikScreen:nachbilden#1")
    val summe = remember(b) { b.positionen.sumOf { it.mitte }.coerceAtLeast(1.0) }
    val sortiertePositionen = remember(b) { b.positionen.sortedByDescending { it.mitte } }
    val gewichte = remember(b) { Politik.weightsOf(b, 20) }
    val daten = remember(p) { Politik.daten(p).filter { !it.second.isNullOrEmpty() } }
    val importListe = remember(gewichte) { app.tryfolio.engine.Watchlisten.weightsFromPositions(gewichte.map { CopyRouten.symbolFor(it.first) to it.second }, 20) }
    val folgeKey = "r:${p.id}"
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item {
            ScreenHeader(p.name, officeInfo(p.id), onBack, trailing = {
                Row {
                    BellButton(state, folgeKey, p.name)
                    FollowButton(folgeKey in state.followedPeople(settings)) { state.setFollowing(folgeKey, it) }
                }
            })
        }
        item { PersonHeaderImage(Fotos.von(state, "r:${p.id}"), p.name) }
        item { NoteInfo(S.copyVanceNote(Fmt.date(Politik.dayOf(b.stichtag)))) }
        item {
            Kennzahlen(
                listOf(
                    S.copyAsOf to Fmt.date(Politik.dayOf(b.stichtag)),
                    S.positions to b.positionen.size.toString(),
                    S.value to spreadOf(b.positionen.sumOf { it.von }, if (b.positionen.any { it.bis == null }) null else b.positionen.sumOf { it.bis ?: 0L }),
                    S.calTrades to p.meldungen.sumOf { it.geschaefte.size }.toString(),
                ),
            )
        }
        if (gewichte.isNotEmpty()) item { ActionLineWide(S.copyReplicate) { nachbilden = true } }
        if (importListe.isNotEmpty()) item { ActionLineWide(app.tryfolio.i18n.Runde24Texte.t("cw.knopf")) { state.watchlistFromSymbols(p.name, importListe.map { it.first }, importListe.toMap()) } }
        item { SectionHeader(S.copyHoldings) }
        itemsIndexed(sortiertePositionen, key = { _, pos -> "b-" + pos.n + pos.k }, contentType = { _, _ -> "bestand" }) { zeile, pos ->
            val k = remember(pos.k) { Politik.tickerOf(pos.k) }
            val sym = remember(k) { k?.let { CopyRouten.symbolFor(it) } }
            val name = remember(k, pos.n) { CopyRouten.name(k, pos.n) }
            val anteil = pos.mitte / summe
            Column {
            if (zeile > 0) SeparatorLine()
            Row(
                Modifier.fillMaxWidth().clickable(enabled = sym != null) { sym?.let(onOpen) }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (sym != null) InstrumentLogo(state, sym, name, size = 36) else InstrumentAvatar(name, name, size = 36)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    NameText(name, style = MaterialTheme.typography.titleSmall, zusatz = k?.let { " ($it)" } ?: "")
                    Text(undivided(spreadOf(pos.von, pos.bis)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                        Box(Modifier.fillMaxWidth(anteil.toFloat().coerceIn(0.01f, 1f)).fillMaxSize().background(positionColor(pos.n + pos.k)))
                    }
                }
                Text(Fmt.pct(anteil * 100, 1), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 12.dp), maxLines = 1, softWrap = false)
            }
            }
        }
        if (daten.isNotEmpty()) item { SectionHeader(S.copyAllTrades) }
        daten.forEach { (m, g) ->
            itemsIndexed(g.orEmpty(), key = { i, _ -> "bg-${m.docId}-$i" }, contentType = { _, _ -> "geschaeft" }) { zi, t ->
                WithDivider(zi > 0) { CongressTradeRow(state, t, untertitel = Fmt.date(t.datum)) { t.kuerzel?.let { onOpen(CopyRouten.symbolFor(it)) } } }
            }
        }
        item { Footnote(S.copyGovNote(Fmt.date(Politik.dayOf(state.regierung?.stand ?: "")))) }
    }
    if (nachbilden) {
        ReplicateSheet(
            state = state, titel = p.name, mitAnzahl = false, notiz = S.copyNote(p.name),
            gewichte = { n -> Politik.weightsOf(b, maxOf(n, 20)).map { CopyRouten.symbolFor(it.first) to it.second } },
            namen = { sym -> b.positionen.firstOrNull { Politik.tickerOf(it.k)?.let { k -> CopyRouten.symbolFor(k) } == sym }?.let { CopyRouten.name(Politik.tickerOf(it.k), it.n) } },
            hochgerechnet = true,
            onDismiss = { nachbilden = false },
        )
    }
}

// Shared person page

// Prefix for onOpen: opens the derivatives page instead of a security page.
internal const val DERIVAT_ROUTE = "derivat:"

// Short description of a derivative: type, strike, expiry and number of contracts, as far as reported.
internal fun derivativeText(d: app.tryfolio.market.Derivate.Derivat): String = when (d.art) {
    app.tryfolio.market.Derivate.Art.STRUKTUR -> S.derivStructured
    app.tryfolio.market.Derivate.Art.SONST -> S.derivOther
    else -> listOfNotNull(
        if (d.art == app.tryfolio.market.Derivate.Art.CALL) S.call else S.put,
        d.strike?.let { S.derivStrike(Fmt.num(it, if (it % 1.0 == 0.0) 0 else 2)) },
        d.verfall?.let { S.derivExpiry(Fmt.date(it)) },
        d.kontrakte?.let { S.derivContracts(Fmt.num(it.toDouble(), 0)) },
    ).joinToString("  ")
}

// Page of a trading person (House of Representatives, Senate, president): metrics, history from the trades,
// most traded securities, all trades per filing, replicate. daten null means: still loading.
@Composable
internal fun PoliticianPage(
    state: AppState,
    titel: String,
    untertitel: String?,
    folgeKey: String,
    daten: List<Pair<Kongress.Meldung, List<Kongress.Geschaeft>?>>?,
    meldungenText: String,
    papier: List<Pair<Kongress.Meldung, List<Kongress.Geschaeft>?>>,
    verlaufBereit: Boolean,
    verlauf: suspend (List<Kongress.Geschaeft>) -> Portfolioverlauf.KongressVerlauf?,
    hinweis: String?,
    notiz: String?,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    // Sources with mandatory attribution, collapsed at the end of the page.
    anhang: List<QuelleLink> = emptyList(),
    meldungenAnzahl: Int = daten?.size ?: 0,
    leer: Boolean = false,
    foto: app.tryfolio.market.Personenbilder.Foto? = null,
    // Own row below the metrics.
    zusatz: (@Composable () -> Unit)? = null,
    // Party, state and committees (since 5.92).
    info: app.tryfolio.market.Personeninfo.Info? = null,
    // Address of the original of a filing as PDF, null if none (since 5.92).
    pdf: ((Kongress.Meldung) -> String?)? = null,
) {
    isCatalogReady()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val alle = remember(daten) {
        daten.orEmpty().flatMap { (m, g) -> g.orEmpty().map { if (it.eingereicht > 0 || m.datum <= 0) it else it.copy(eingereicht = m.datum) } }
    }
    val posten = remember(alle) { Kongress.itemOf(alle) }
    // Trades per filing, newest first; sorted once (almost 10,000 for the president)
    val nachMeldung = remember(daten) { daten.orEmpty().filter { (_, g) -> !g.isNullOrEmpty() }.map { (m, g) -> m to g.orEmpty().sortedByDescending { it.datum } } }
    val kaufSumme = remember(alle) { alle.filter { it.kauf }.sumOf { it.mitte } }
    // Reporting delay (0.76): days from the trade to publication of the filing
    val verzug = remember(alle) { app.tryfolio.engine.KongressKennzahlen.disclosureDelay(alle.map { app.tryfolio.engine.KongressKennzahlen.Eintrag(it.datum, it.oeffentlich, it.mitte) }, System.currentTimeMillis()) }
    // Options are sub-branches under the current positions; in the list of trades they open the warrant
    val derivatScope = androidx.compose.runtime.rememberCoroutineScope()
    val verkaufSumme = remember(alle) { alle.filter { it.verkauf }.sumOf { it.mitte } }
    var nachbilden by rememberSheetOpen("PolitikScreen:nachbilden#2")
    var alleGehandelt by rememberSaveable { mutableStateOf(false) }
    var pv by remember { mutableStateOf<Portfolioverlauf.KongressVerlauf?>(null) }
    var pvLaedt by remember { mutableStateOf(true) }
    LaunchedEffect(folgeKey, verlaufBereit, daten != null) {
        if (!verlaufBereit || daten == null) return@LaunchedEffect
        pv = runCatching { verlauf(alle) }.getOrNull()
        pvLaedt = false
    }
    val pvMarken = remember(pv) { pv?.let { congressMarkers(it) }.orEmpty() }
    var werkzeuge by remember { mutableStateOf(false) }
    var personWerkzeug by remember { mutableStateOf<PortfolioTool?>(null) }
    val werkzeugRueck = rememberReturnState()
    // Net value of the stocks/ETFs/options (without bonds): used for precomputed holdings (president),
    // so that Apple and others show the same real USD/EUR value as in trading instead of being inflated by bonds.
    val aktienSumme = remember(alle, kaufSumme, verkaufSumme) {
        Portfolioverlauf.stockNetUsd(alle).takeIf { it > 0 } ?: (kaufSumme - verkaufSumme).takeIf { it > 0 } ?: kaufSumme
    }
    val aktuelleWerte = remember(pv, aktienSumme) {
        val v = pv
        when {
            v == null -> emptyList()
            v.werte.isNotEmpty() -> v.werte.sortedByDescending { it.usd }
            v.bestand.isNotEmpty() && aktienSumme > 0 -> Portfolioverlauf.valuesFromHoldings(v.bestand, aktienSumme)
            else -> emptyList()
        }
    }
    var posAlle by remember { mutableStateOf(false) }
    var posEingeklappt by remember { mutableStateOf(emptySet<String>()) }
    val fremdesDepot = rememberForeignPortfolio(state, titel, pv, aktienSumme)
    // [0.82] Estimated holdings (value in dollars, without holding values the share) as a watchlist with these weights
    val importListe = remember(pv) {
        val v = pv
        val paare: List<Pair<String?, Double>> = if (v == null) emptyList()
            else v.werte.takeIf { it.isNotEmpty() }?.map { CopyRouten.symbolFor(it.kuerzel) to it.usd } ?: v.bestand.map { CopyRouten.symbolFor(it.first) to it.second }
        app.tryfolio.engine.Watchlisten.weightsFromPositions(paare, 20)
    }
    val signal = LocalSignal.current
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    val laden = rememberPdfLoader(state)

    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item {
            ScreenHeader(titel, untertitel, onBack, trailing = {
                Row {
                    BellButton(state, folgeKey, titel)
                    FollowButton(folgeKey in state.followedPeople(settings)) { state.setFollowing(folgeKey, it) }
                }
            })
        }
        item { PersonHeaderImage(foto, titel) }
        info?.let { i -> item(key = "info") { PersonInfoBlock(i) } }
        hinweis?.let { item { CopyNote(it) } }
        item {
            Kennzahlen(
                listOf(
                    meldungenText to Fmt.num(meldungenAnzahl.toDouble(), 0),
                    S.calTrades to (if (daten == null) "…" else Fmt.num(alle.size.toDouble(), 0)),
                    S.copyBuysEst to Fmt.compactDollar(kaufSumme),
                    S.copySalesEst to Fmt.compactDollar(verkaufSumme),
                ),
            )
        }
        if (daten != null && verzug.median != null && verzug.spaet != null) item(key = "meldeverzug") {
            Kennzahlen(
                listOf(
                    S.mvMedian to S.mvDays(verzug.median),
                    S.mvSpaet to Fmt.pct(verzug.spaet * 100, 0),
                    S.mvGeschaefte90 to verzug.geschaefte90.toString(),
                    S.mvVolumen90 to Fmt.compactDollar(verzug.volumen90),
                ),
                erklaerungen = mapOf(
                    S.mvMedian to app.tryfolio.i18n.Offene3011Texte.t("mv.medianInfo"),
                    S.mvSpaet to app.tryfolio.i18n.Offene3011Texte.t("mv.spaetInfo"),
                ),
            )
        }
        zusatz?.let { z -> item { z() } }
        if (daten == null && meldungenAnzahl > 0) item { CopyLoading() }
        if (posten.any { it.netto > 0 }) item { ActionLineWide(S.copyReplicate) { nachbilden = true } }
        if (importListe.isNotEmpty()) item { ActionLineWide(app.tryfolio.i18n.Runde24Texte.t("cw.knopf")) { state.watchlistFromSymbols(titel, importListe.map { it.first }, importListe.toMap()) } }
        if (meldungenAnzahl > 0) {
            item { SectionHeader(S.pvTitle) }
            item {
                val v = pv
                PortfolioChartCard(
                    state, titel = titel, haupt = v?.reihe?.takeIf { it.size >= 2 }?.let { it to Portfolioverlauf.Waehrung.USD },
                    laedt = pvLaedt && v == null, hinweis = v?.hinweis ?: app.tryfolio.i18n.Runde9aTexte.pvNote(v?.gemeldet?.takeIf { it >= 0 } ?: alle.size, v?.imVerlauf ?: 0, v?.ohneKurs ?: 0, v?.ohneBestand ?: 0, v?.unstimmig ?: 0),
                    eigener = folgeKey, marken = pvMarken, standardZeitraum = VerlaufZeitraum.MAX,
                    leerText = if (v != null && v.reihe.isEmpty()) (if (v.handel.isEmpty() && alle.isNotEmpty()) app.tryfolio.i18n.Runde9aTexte.t("pv.keinKurs", alle.size.toString()) else S.pvCongressNoBuys) else S.pvNone,
                    kalender = if (alle.isEmpty()) null else { { TradesCalendar(state, alle, onOpen) } },
                )
            }
        }
        // Trading day against filing day: how much of the move is left if you only replicate after the filing
        pv?.takeIf { it.abMeldung.size >= 2 }?.let { v -> item(key = "meldetag") { FilingDayCard(v) } }
        // Current positions (virtualized in the LazyColumn) and tools with the estimated holdings
        pv?.let { v ->
            if (aktuelleWerte.isNotEmpty() || v.bestand.isNotEmpty()) {
                currentPositions(
                    state = state,
                    werte = aktuelleWerte,
                    bestand = v.bestand,
                    alle = posAlle,
                    onAlle = { posAlle = !posAlle },
                    eingeklappt = posEingeklappt,
                    onUmschalten = { kuerzel -> posEingeklappt = if (kuerzel in posEingeklappt) posEingeklappt - kuerzel else posEingeklappt + kuerzel },
                    onOpen = onOpen,
                )
                item(key = "werkzeuge", contentType = "nav") { NavRow(S.toolsTitle, S.copyToolsRow) { werkzeuge = true } }
            }
        }
        // Evaluation of the trades once they are loaded
        if (daten != null && alle.isNotEmpty()) item(key = "auswertung") { TradeAnalysisCard(state, alle) }
        // Priced in? (5.92): run of the latest purchases since the filing
        if (daten != null && alle.any { it.kauf }) item(key = "impreis") { PurchasesPricedIn(state, alle, onOpen) }
        // Bought securities that today are below the entry price
        if (daten != null && alle.any { it.kauf || it.verkauf }) item(key = "einstieg") { Column { BelowEntryPrice(state, alle, onOpen) } }
        if (posten.isNotEmpty()) {
            item { SectionHeader(S.copyMostTraded) }
            itemsIndexed(if (alleGehandelt) posten else posten.take(12), key = { _, p -> "m-" + p.kuerzel }, contentType = { _, _ -> "posten" }) { zeile, p ->
                val gesamt = (p.kaeufe + p.verkaeufe).coerceAtLeast(1.0)
                val sym = remember(p.kuerzel) { CopyRouten.symbolFor(p.kuerzel) }
                val name = remember(p.kuerzel, p.name) { CopyRouten.name(p.kuerzel, p.name) }
                Column {
                if (zeile > 0) SeparatorLine()
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(sym) }.padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InstrumentLogo(state, sym, name, size = 36)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        NameText(name, zusatz = " (${p.kuerzel})", style = MaterialTheme.typography.titleSmall)
                        DotSeparatedText(
                            S.copyBuySellEst(Fmt.compactDollar(p.kaeufe), Fmt.compactDollar(p.verkaeufe), p.anzahl) + if (p.optionen) "  " + S.copyTypeOption else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(4.dp).clip(RoundedCornerShape(2.dp))) {
                            if (p.kaeufe > 0) Box(Modifier.weight((p.kaeufe / gesamt).toFloat()).fillMaxSize().background(signal.up))
                            if (p.verkaeufe > 0) Box(Modifier.weight((p.verkaeufe / gesamt).toFloat()).fillMaxSize().background(signal.down))
                        }
                    }
                }
                }
            }
            if (posten.size > 12) item(key = "meistgehandelt-mehr", contentType = "pfeil") {
                ListArrow(alleGehandelt, label = if (alleGehandelt) S.less else "${S.more} (${posten.size - 12})") { alleGehandelt = !alleGehandelt }
            }
        }
        if (nachMeldung.isNotEmpty()) item { SectionHeader(S.copyAllTrades) }
        nachMeldung.forEach { (m, g) ->
            item(key = "h-${m.docId}", contentType = "meldung-kopf") {
                // With a known original: a tap downloads the PDF
                val url = pdf?.invoke(m)
                Row(
                    Modifier.fillMaxWidth().then(if (url != null) Modifier.clickable { laden(url) } else Modifier)
                        .padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        S.copyFiledOn(Fmt.date(m.datum)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (url != null) {
                        Text(S.pdfKurz, style = MaterialTheme.typography.labelSmall, color = LocalSignal.current.link)
                        androidx.compose.material3.Icon(
                            androidx.compose.material.icons.Icons.Outlined.FileDownload, S.pdfLaden,
                            tint = LocalSignal.current.link, modifier = Modifier.padding(start = 4.dp).size(16.dp),
                        )
                    }
                }
            }
            itemsIndexed(g.orEmpty(), key = { i, _ -> "g-${m.docId}-$i" }, contentType = { _, _ -> "geschaeft" }) { zi, t ->
                val d = remember(t) { app.tryfolio.market.Derivate.aus(t) }
                WithDivider(zi > 0) { CongressTradeRow(state, t, untertitel = Fmt.date(t.datum)) {
                    val basis = (d?.basis ?: t.kuerzel)?.let { CopyRouten.symbolFor(it) }
                    // Option with strike and expiry: the matching warrant of the app, otherwise the underlying
                    if (basis != null && d != null && d.bewertbar) derivatScope.launch {
                        val id = state.derivativeForOption(basis, d.art == app.tryfolio.market.Derivate.Art.CALL, d.strike!!, d.verfall!!)
                        onOpen(if (id != null) DERIVAT_ROUTE + id else basis)
                    } else basis?.let { onOpen(it) }
                } }
            }
        }
        if (papier.isNotEmpty()) item { CopyNote(S.copyPaper(papier.size, papier.joinToString(", ") { Fmt.date(it.first.datum) })) }
        if (leer) item { EmptyHint(S.copyNoFilings) }
        if (!notiz.isNullOrBlank()) item { Footnote(notiz) }
        if (anhang.isNotEmpty()) item { SourcesAppendix(anhang) }
    }

    // Tools of the person: after an opened security the same tool again. [0.75] The sheet opens immediately, even
    // while the prices of the holdings are missing (it then shows that it is loading); closed, it does not pop up later.
    if (werkzeuge) {
        val d = fremdesDepot
        ReturnableSheet("personwerkzeuge", werkzeugRueck) { PersonTools(
            state, titel, d, onDismiss = { werkzeuge = false; personWerkzeug = null; werkzeugRueck.forgetAll() },
            onOpen = { werkzeugRueck.leave(); onOpen(it) },
            werkzeug = personWerkzeug, onWerkzeug = { personWerkzeug = it }, sofort = werkzeugRueck.sofort,
        ) }
        if (d != null) SheetSnapshot(werkzeugRueck, "personwerkzeuge") { PersonToolsPage(state, d, personWerkzeug) }
    }
    if (nachbilden) {
        ReplicateSheet(
            state = state,
            titel = titel,
            gewichte = { n -> Kongress.weightsOf(posten, n).map { CopyRouten.symbolFor(it.first) to it.second } },
            namen = { sym -> posten.firstOrNull { CopyRouten.symbolFor(it.kuerzel) == sym }?.let { CopyRouten.name(it.kuerzel, it.name) } },
            hochgerechnet = true,
            mitAnzahl = true,
            notiz = S.copyNote(titel),
            onDismiss = { nachbilden = false },
        )
    }
}

// Download the PDF of a filing to the download folder (since 5.92), with a short feedback.
@Composable
internal fun rememberPdfLoader(state: AppState): (String) -> Unit {
    val laden = app.tryfolio.plattform.rememberDownloader { ok -> state.showToast(if (ok) S.pdfGestartet else S.pdfFehler) }
    return { url -> laden(url, Politik.fileNameFor(url)) }
}

// Newer Senate filings come from the Congress Trading Monitor (MIT license, requires the license notice).
private val CONGRESS_TRADING_MONITOR = QuelleLink("Congress Trading Monitor (MIT)", "https://github.com/kadoa-org/congress-trading-monitor")

// Return of the replicated portfolio on the trading day and on the filing day, over the common period; the gap measures how well
// the portfolio can be replicated after the filing (small = good).
@Composable
private fun FilingDayCard(v: Portfolioverlauf.KongressVerlauf) {
    val a = remember(v) { Portfolioverlauf.disclosureGap(v.reihe, v.abMeldung) } ?: return
    val signal = LocalSignal.current
    SectionHeader(app.tryfolio.i18n.Runde6Texte.t("mt.titel"))
    Kennzahlen(
        listOf(
            app.tryfolio.i18n.Runde6Texte.t("mt.handel") to Fmt.signedPct(a.handelstag * 100, 1),
            app.tryfolio.i18n.Runde6Texte.t("mt.melde") to Fmt.signedPct(a.meldetag * 100, 1),
            // The gap is the difference of the shown returns rounded to one decimal (64,7 minus 61,1 is 3,6)
            app.tryfolio.i18n.Runde6Texte.t("mt.abstand") to app.tryfolio.i18n.Runde6Texte.t("mt.punkte", Fmt.num(kotlin.math.abs(Portfolioverlauf.shownGap(a)), 1)),
        ),
    )
    Text(
        app.tryfolio.i18n.Runde6Texte.t("mt.erkl", Fmt.date(a.ab)),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
    )
}
