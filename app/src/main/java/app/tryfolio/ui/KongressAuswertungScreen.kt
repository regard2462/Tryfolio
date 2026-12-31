package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import app.tryfolio.engine.KongressKennzahlen
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Catalog
import app.tryfolio.market.Symbols
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import app.tryfolio.engine.RanglisteSpeicher
import app.tryfolio.plattform.mouseSwipe
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.KongressAuswertung
import app.tryfolio.engine.VermoegenAnzeige
import app.tryfolio.i18n.S
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Vermoegen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Loads trades and prices of all representatives and senators once (see AppState.loadCongressData) and shows
// a progress bar meanwhile.
@Composable
private fun withCongressData(state: AppState): Pair<AppState.KongressDaten?, Float?> {
    var daten by remember { mutableStateOf(state.readyCongressData()) }
    var fortschritt by remember { mutableStateOf<Float?>(if (daten == null) 0f else null) }
    LaunchedEffect(Unit) {
        if (daten != null) return@LaunchedEffect
        daten = withContext(Dispatchers.Default) { runCatching { state.loadCongressData { fortschritt = it } }.getOrNull() }
        fortschritt = null
    }
    return daten to fortschritt
}

@Composable
private fun Laden(f: Float) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
        LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
        Text(S.kaLaedt, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    }
}

// „Kongress kauft“ (Congress buys) strategy: history since 2024 against the S&P 500, today's composition, replicating.
@Composable
fun CongressBuyingScreen(state: AppState, onBack: () -> Unit, onOpen: (String) -> Unit) {
    isCatalogReady()
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    val (daten, fortschritt) = withCongressData(state)
    var ergebnis by remember { mutableStateOf<KongressAuswertung.Strategie?>(null) }
    var gerechnet by remember { mutableStateOf(false) }
    var nachbilden by remember { mutableStateOf(false) }
    var alleGewichte by remember { mutableStateOf(false) }
    // From the purchases of which period the portfolio consists
    var wahl by rememberSaveable { mutableStateOf(0) }
    var eigeneMonate by rememberSaveable { mutableStateOf(24f) }
    val fenster = KongressAuswertung.FENSTER.getOrNull(wahl) ?: (eigeneMonate.toInt() * 30)
    LaunchedEffect(daten, fenster) {
        val d = daten ?: return@LaunchedEffect
        ergebnis = withContext(Dispatchers.Default) { KongressAuswertung.strategyOf(d.handel, d.kurse, d.index, System.currentTimeMillis(), fenster) }
        gerechnet = true
    }
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item { ScreenHeader(S.kaTitel, null, onBack) }
        item { NoteInfo(S.kaText2, modifier = Modifier.padding(vertical = 2.dp)) }
        item(key = "fenster") {
            Text(S.kaFenster, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp))
            TimeBar(KongressAuswertung.FENSTER.map { S.kaWindowShort(it) } + S.kaFensterEigen, selected = wahl,
                onSelect = { wahl = it }, modifier = Modifier.padding(horizontal = 12.dp))
            // Custom period in months
            if (wahl == KongressAuswertung.FENSTER.size) {
                SliderRow(S.kaFensterMonate, S.kaMonths(eigeneMonate.toInt()), eigeneMonate, 1f..36f, 1f) { eigeneMonate = it }
            }
        }
        val e = ergebnis
        when {
            fortschritt != null -> item { Laden(fortschritt) }
            e == null && gerechnet -> item { EmptyHint(S.copyNoHistory) }
            e == null -> item { CopyLoading() }
            else -> {
                item {
                    Kennzahlen(
                        listOf(
                            app.tryfolio.i18n.Runde9aTexte.t("ka.verlauf") to S.copyRange(Fmt.date(e.verlauf.first().first), Fmt.date(e.verlauf.last().first)),
                            S.ptPerYear to (e.renditePa?.let { Fmt.signedPct(it * 100, 1) } ?: "–"),
                            S.kaVergleich to (e.vergleichPa?.let { Fmt.signedPct(it * 100, 1) } ?: "–"),
                            S.copyMaxDrawdown to Fmt.signedPct(e.maxVerlust * 100, 1),
                        ),
                    )
                }
                item {
                    PortfolioChartCard(
                        state, titel = S.kaTitel,
                        haupt = e.verlauf to Portfolioverlauf.Waehrung.USD,
                        laedt = false, hinweis = S.kaHinweisVerlauf, eigener = "kongress-kauft",
                        vorauswahl = listOf("m:sp500"),
                    )
                }
                item { SectionHeader(S.kaJetzt) }
                // Weights as a thin share bar in the calm colours of the dispersion, relative to the largest weight
                val groesstes = e.gewichte.maxOfOrNull { it.second } ?: 0.0
                // The shares of the values shown add up to 100 percent (round 9a, 2526)
                val gewichtSumme = e.gewichte.sumOf { it.second }.takeIf { it > 0 } ?: 1.0
                val gewichteSicht = if (alleGewichte) e.gewichte else e.gewichte.take(30)
                itemsIndexed(gewichteSicht, key = { _, (s, _) -> "g-$s" }, contentType = { _, _ -> "gewicht" }) { i, (sym, w) ->
                    WithDivider(i > 0) { Row(Modifier.fillMaxWidth().clickable { onOpen(sym) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            NameText(CopyRouten.catalogNameOf(sym) ?: sym, style = MaterialTheme.typography.titleSmall)
                            // If the app only knows the ticker, it is not shown twice
                            if (CopyRouten.catalogNameOf(sym) != null) Text(sym, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            SituationBar(if (groesstes > 0) w / groesstes else 0.0, AnteilsFarben.sequenceOf(i))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(Fmt.pct(w / gewichtSumme * 100, 1), style = MaterialTheme.typography.titleSmall, color = AnteilsFarben.sequenceOf(i), maxLines = 1, softWrap = false)
                    } }
                }
                if (e.gewichte.size > 30) item(key = "g-mehr", contentType = "pfeil") {
                    ListArrow(alleGewichte, label = if (alleGewichte) S.less else S.bbAll(e.gewichte.size)) { alleGewichte = !alleGewichte }
                }
                if (e.gewichte.isNotEmpty()) item { ActionLineWide(S.copyReplicate) { nachbilden = true } }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
    val e = ergebnis
    if (nachbilden && e != null) {
        ReplicateSheet(
            state, titel = S.kaTitel, mitAnzahl = true, hochgerechnet = true, notiz = S.copyNote(S.kaTitel), onDismiss = { nachbilden = false },
            gewichte = { n ->
                val teil = e.gewichte.take(n)
                val s = teil.sumOf { it.second }
                if (s <= 0) emptyList() else teil.map { it.first to it.second / s }
            },
        )
    }
}

private enum class RangOrdnung { VORSPRUNG, QUOTE, KAEUFE, MELDEVERZUG, VERMOEGEN }

// Ranking: representatives and senators by how far their purchases are ahead of the S&P 500, by hit rate, number of
// purchases and net worth; one page per ordering, swiping switches (since 5.92). The page immediately shows the stored
// state and recomputes in the background if it is older than six hours.
@Composable
fun RankingScreen(state: AppState, onBack: () -> Unit, oeffnen: (String) -> Unit) {
    val dismiss = rememberSwipeDownDismiss(onBack)
    val scope = rememberCoroutineScope()
    var stand by remember { mutableStateOf(state.storedRanking()) }
    var fortschritt by remember { mutableStateOf<Float?>(null) }
    var fehler by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val alt = stand
        if (alt != null && !RanglisteSpeicher.isOutdated(alt.first, System.currentTimeMillis())) return@LaunchedEffect
        fortschritt = 0f
        val neu = withContext(Dispatchers.Default) {
            val d = runCatching { state.loadCongressData { fortschritt = it } }.getOrNull() ?: return@withContext null
            val i = d.index ?: return@withContext null
            KongressAuswertung.rankingOf(d.handel, d.kurse, i, System.currentTimeMillis())
        }
        if (neu != null) {
            val jetzt = System.currentTimeMillis()
            stand = jetzt to neu
            withContext(Dispatchers.IO) { state.saveRanking(jetzt, neu) }
        } else fehler = true
        fortschritt = null
    }
    val vermoegen = state.vermoegen
    fun vm(r: KongressAuswertung.Rang): Vermoegen.E? = if (r.person.startsWith("k:")) vermoegen[r.person.removePrefix("k:")] else null
    val ordnungen = RangOrdnung.entries
    var gewaehlt by rememberSaveable { mutableStateOf(RangOrdnung.VORSPRUNG.name) }
    val pager = rememberPagerState(initialPage = ordnungen.indexOfFirst { it.name == gewaehlt }.coerceAtLeast(0)) { ordnungen.size }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { i -> ordnungen.getOrNull(i)?.let { gewaehlt = it.name } } }
    val listen = remember { List(ordnungen.size) { LazyListState() } }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { listen.getOrNull(pager.currentPage)?.canScrollBackward != true },
    ) {
        ScreenHeader(S.rgTitel, stand?.let { app.tryfolio.i18n.Runde9aTexte.t("rg.berechnet", Fmt.relative(it.first)) }, onBack)
        TrackingTabs(
            anzahl = ordnungen.size, pager = pager, titel = { i -> S.rgOrder(ordnungen[i].name) },
            modifier = Modifier.padding(vertical = 12.dp),
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        // The first time without a stored state the progress, otherwise a thin line while refreshing
        fortschritt?.let { f ->
            if (stand == null) Laden(f)
            else LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(2.dp))
        }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().mouseSwipe(pager), beyondViewportPageCount = 1) { seite ->
            val ordnung = ordnungen[seite]
            val raenge = stand?.second
            val gezeigt = remember(raenge, ordnung) {
                val l = raenge.orEmpty()
                when (ordnung) {
                    RangOrdnung.VORSPRUNG -> l.filter { it.kaeufe >= app.tryfolio.engine.Runde9a.MIN_KAEUFE_RANG }.sortedByDescending { it.vorsprung }
                    RangOrdnung.QUOTE -> l.filter { it.kaeufe >= app.tryfolio.engine.Runde9a.MIN_KAEUFE_RANG }.sortedWith(compareByDescending<KongressAuswertung.Rang> { it.quote }.thenByDescending { it.kaeufe })
                    RangOrdnung.KAEUFE -> l.sortedByDescending { it.kaeufe }
                    RangOrdnung.MELDEVERZUG -> l.filter { it.verzug != null }.sortedWith(compareByDescending<KongressAuswertung.Rang> { it.verzug }.thenByDescending { it.spaet })
                    RangOrdnung.VERMOEGEN -> l.filter { vm(it) != null }.sortedByDescending { VermoegenAnzeige.middleOf(vm(it)!!) }
                }
            }
            LazyColumn(Modifier.fillMaxSize(), state = listen[seite]) {
                item { Text((if (ordnung == RangOrdnung.VERMOEGEN) S.vmRangErklaerung else S.rgExplanation(ordnung.name)) + (if (ordnung == RangOrdnung.VORSPRUNG || ordnung == RangOrdnung.QUOTE) " " + app.tryfolio.i18n.Runde9aTexte.t("rg.mindest", app.tryfolio.engine.Runde9a.MIN_KAEUFE_RANG.toString()) else ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp)) }
                when {
                    raenge == null && fortschritt == null && fehler -> item { EmptyHint(S.copyNoHistory) }
                    raenge == null -> item { if (fortschritt == null) CopyLoading() }
                    gezeigt.isEmpty() -> item { EmptyHint(S.copyNoHistory) }
                    else -> itemsIndexed(gezeigt, key = { _, r -> r.person }) { i, r -> WithDivider(i > 0) { RankRow(state, i + 1, r, ordnung, vm(r), oeffnen) } }
                }
                item { NoteInfo(S.rgText2, modifier = Modifier.padding(top = 10.dp)) }
                item { Spacer(Modifier.height(40.dp)) }
            }
        }
    }
}

// One row of the ranking: place, picture, name with party and chamber, on the right only the metric of the chosen ordering,
// below it a sentence about it.
@Composable
private fun RankRow(state: AppState, platz: Int, r: KongressAuswertung.Rang, ordnung: RangOrdnung, v: Vermoegen.E?, oeffnen: (String) -> Unit) {
    val signal = LocalSignal.current
    val haus = r.person.startsWith("k:")
    val schluessel = r.person.substringAfter(':')
    val punkte = (if (r.vorsprung >= 0) "+" else "−") + Fmt.num(kotlin.math.abs(r.vorsprung) * 100, 1)
    val (wert, farbe, unter) = when (ordnung) {
        RangOrdnung.VORSPRUNG -> Triple(S.rgPoints(punkte), signal.forChange(r.vorsprung), S.rgFromBuys(r.kaeufe))
        RangOrdnung.QUOTE -> Triple(Fmt.pct(r.quote * 100, 0), null, S.rgHits(Math.round(r.quote * r.kaeufe).toInt(), r.kaeufe))
        RangOrdnung.KAEUFE -> Triple(Fmt.num(r.kaeufe.toDouble(), 0), null, S.rgBuyTotal(Fmt.compactDollar(r.volumen)))
        RangOrdnung.MELDEVERZUG -> Triple(
            r.verzug?.let { S.mvDays(it) } ?: "–", null,
            if (r.verzug == null) "" else S.mvSubtitle(Fmt.pct((r.spaet ?: 0.0) * 100, 0), r.geschaefte90, Fmt.compactDollar(r.volumen90)),
        )
        RangOrdnung.VERMOEGEN -> Triple("", null, "")
    }
    // Chamber only for the Senate, most are in the House of Representatives
    val kopf = listOfNotNull(Infos.shortForm(Infos.von(state, r.person)), if (haus) null else S.copySenate).joinToString("  ")
    Row(
        Modifier.fillMaxWidth().clickable { oeffnen(if (haus) CopyRouten.personOf(schluessel) else CopyRouten.senator(schluessel)) }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(platz.toString(), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(28.dp))
        PersonPicture(Fotos.von(state, r.person), r.name, size = 38)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            NameText(r.name, style = MaterialTheme.typography.titleSmall)
            DotSeparatedText(listOf(kopf, unter).filter { it.isNotBlank() }.joinToString("  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Ranges are too wide for the right side: for net worth, below the name
            if (ordnung == RangOrdnung.VERMOEGEN && v != null) AssetRankRows(v)
        }
        if (ordnung != RangOrdnung.VERMOEGEN) {
            Spacer(Modifier.width(10.dp))
            Text(wert, style = MaterialTheme.typography.titleSmall, color = farbe ?: MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
        }
        if (r.person in state.followedPeople()) Icon(Icons.Filled.Star, S.copyFollowing, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 6.dp).size(16.dp))
    }
}

// Amount without sign, compact in the display currency: from a billion two decimals (Mrd./bn), from a million
// one decimal in Mio./m, otherwise rounded to two significant digits.
internal fun vmAmountText(x: Long): String {
    val (a, _) = Fmt.fromDollar(kotlin.math.abs(x).toDouble())
    return when {
        a >= 1e9 -> Fmt.compact(roundTwoDecimals(a))
        a >= 1_000_000 -> Fmt.num(a / 1_000_000.0, 1) + S.copyMillion
        else -> Fmt.num(roundTwoDecimals(a), 0)
    }
}

// Range in the display currency; bis = null: open upwards.
internal fun vmSpreadText(s: VermoegenAnzeige.Spanne): String {
    val zeichen = Fmt.fromDollar(s.von.toDouble()).second
    return if (s.bis == null) S.copyOver(Fmt.textWithSymbol(vmAmountText(s.von), zeichen))
    else Fmt.textWithSymbol(S.vmRangeText(vmAmountText(s.von), vmAmountText(s.bis)), zeichen)
}

internal fun vmSingleText(x: Long): String = Fmt.textWithSymbol(vmAmountText(x), Fmt.fromDollar(x.toDouble()).second)

// Net range if the sign follows from the reported ranges; otherwise null.
internal fun vmNetText(t: VermoegenAnzeige.Teile): String? = when (t.fall) {
    VermoegenAnzeige.Netto.PLUS -> vmSpreadText(VermoegenAnzeige.Spanne(t.nettoVon!!, t.nettoBis))
    VermoegenAnzeige.Netto.MINUS -> S.vmNegative(vmSpreadText(VermoegenAnzeige.Spanne(-t.nettoBis!!, t.nettoVon?.let { -it })))
    else -> null
}

// For an open outcome: what remains in the most favourable case or how far the debts outweigh in the least favourable one.
internal fun vmUnknownText(t: VermoegenAnzeige.Teile): String? =
    if (t.fall != VermoegenAnzeige.Netto.OFFEN) null
    else S.vmNetOpen(schlecht = t.nettoVon?.let { if (it < 0) vmSingleText(-it) else null }, gut = t.nettoBis?.let { if (it > 0) vmSingleText(it) else null })

// Short form for lists (President, government): net or assets, without prefix when the sign is ambiguous.
internal fun shortAssetsText(v: Vermoegen.E): String {
    val t = VermoegenAnzeige.partsOf(v)
    return when (t.fall) {
        VermoegenAnzeige.Netto.PLUS -> S.rgWealth(vmNetText(t)!!)
        VermoegenAnzeige.Netto.OHNE_SCHULDEN -> S.rgWealth(vmSpreadText(t.werte))
        else -> S.vmWerte + " " + vmSpreadText(t.werte)
    }
}

// Values in running text lines must not wrap.
internal fun undivided(s: String): String = s.replace(' ', '\u00A0')

// Rows of the ranking below the name: assets, debts and net, if the sign is unambiguous.
@Composable
internal fun AssetRankRows(v: Vermoegen.E) {
    val t = VermoegenAnzeige.partsOf(v)
    Text(S.vmWerte + " " + undivided(vmSpreadText(t.werte)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
    Text(S.vmSchulden + " " + undivided(t.schulden?.let { vmSpreadText(it) } ?: S.vmKeineSchulden), style = MaterialTheme.typography.bodyMedium)
    vmNetText(t)?.let { Text(S.vmNetto + " " + undivided(it), style = MaterialTheme.typography.bodyMedium) }
}

// Label and value per row, shared by representatives and government members.
@Composable
internal fun AssetPartRows(t: VermoegenAnzeige.Teile) {
    KeyValueRow(S.vmWerte, vmSpreadText(t.werte))
    KeyValueRow(S.vmSchulden, t.schulden?.let { vmSpreadText(it) } ?: S.vmKeineSchulden)
    vmNetText(t)?.let { KeyValueRow(S.vmNetto, it) }
}

// Row on a representative's page: net worth per the latest annual filing, expandable with the parts.
@Composable
internal fun AssetsRow(state: AppState, person: String) {
    val v = state.vermoegen[person] ?: return
    AssetsRow(v, S.vmHinweis)
}

// The same for an arbitrary range with its own note (since 5.92 also for the President).
@Composable
internal fun AssetsRow(v: Vermoegen.E, hinweis: String) {
    var offen by remember { mutableStateOf(false) }
    val t = VermoegenAnzeige.partsOf(v)
    Column(Modifier.fillMaxWidth().clickable { offen = !offen }.padding(vertical = 8.dp)) {
        Text(S.vmTitle(v.j), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp))
        AssetPartRows(t)
        if (offen) Column(Modifier.padding(horizontal = 20.dp)) {
            Text(listOfNotNull(vmUnknownText(t), S.vmItems(t.posten)).joinToString(" "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            BulletText(hinweis, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

// ------------------------------------------------------------ Congress flow (0.76)

private fun congressSector(k: String): String? =
    Catalog.industryOf(k)?.let { S.industryName(it) } ?: Symbols.find(k)?.sector?.takeIf { it.isNotBlank() }?.let { S.sectorName(it) }

// Bar of buys (green) and sells (red); the length is in proportion to the largest sum on the page.
@Composable
private fun FlowBar(seite: KongressKennzahlen.Seite, max: Double) {
    val gesamt = seite.summe
    if (gesamt <= 0 || max <= 0) return
    val signal = LocalSignal.current
    val breite = (gesamt / max).toFloat().coerceIn(0.03f, 1f)
    val kauf = (seite.kaufSumme / gesamt).toFloat()
    Row(Modifier.fillMaxWidth(breite).height(8.dp).clip(RoundedCornerShape(4.dp))) {
        if (kauf > 0f) Box(Modifier.weight(kauf).fillMaxHeight().background(signal.up))
        if (kauf < 1f) Box(Modifier.weight(1f - kauf).fillMaxHeight().background(signal.down))
    }
}

@Composable
private fun CongressFlowRow(titel: String, seite: KongressKennzahlen.Seite, max: Double) {
    if (seite.leer) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(titel, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        FlowBar(seite, max)
        Spacer(Modifier.height(6.dp))
        // Sum in the colour of the direction, the number of trades grey
        if (seite.kaeufe > 0) Row(verticalAlignment = Alignment.CenterVertically) {
            DirectionTriangle(1.0)
            Spacer(Modifier.width(6.dp))
            Text(Fmt.compactDollar(seite.kaufSumme), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.up, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(8.dp))
            Text(S.flBuys(seite.kaeufe), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
        }
        if (seite.verkaeufe > 0) Row(verticalAlignment = Alignment.CenterVertically) {
            DirectionTriangle(-1.0)
            Spacer(Modifier.width(6.dp))
            Text(Fmt.compactDollar(seite.verkaufSumme), style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.down, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(8.dp))
            Text(S.flSales(seite.verkaeufe), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
        }
    }
}

// Buys and sells of the last 90 days (by trade date): by sector, by chamber, own and family.
@Composable
fun CongressFlowScreen(state: AppState, onBack: () -> Unit) {
    val katalog = isCatalogReady()
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    var handel by remember { mutableStateOf<List<KongressAuswertung.Handel>?>(null) }
    var fehler by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        handel = withContext(Dispatchers.Default) { runCatching { state.tradesOfCongress() }.getOrNull() }
        if (handel == null) fehler = true
    }
    val sprache = I18n.lang
    var alleSektoren by remember { mutableStateOf(false) }
    val fluss = remember(handel, katalog, sprache) {
        handel?.let { KongressKennzahlen.flowOf(it, System.currentTimeMillis(), ::congressSector) }
    }
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item { ScreenHeader(S.flTitel, null, onBack) }
        val f = fluss
        when {
            f == null && !fehler -> item { CopyLoading() }
            f == null || f.gesamt == 0 -> item { EmptyHint(S.vdLeer) }
            else -> {
                if (f.sektoren.isNotEmpty()) {
                    item { WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.congressFlowCard(), Modifier.fillMaxWidth()) { SectionHeader(S.flSektoren) } }
                    val max = f.sektoren.maxOf { it.seite.summe }
                    val sektorenSicht = if (alleSektoren) f.sektoren else f.sektoren.take(12)
                    items(sektorenSicht, key = { "fs-" + it.name }, contentType = { "fluss" }) { CongressFlowRow(it.name, it.seite, max) }
                    if (f.sektoren.size > 12) item(key = "fs-mehr", contentType = "pfeil") {
                        ListArrow(alleSektoren, label = if (alleSektoren) S.less else S.bbAll(f.sektoren.size)) { alleSektoren = !alleSektoren }
                    }
                    if (f.ohneSektor > 0) item { Text(S.flWithoutSector(f.ohneSektor), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) }
                }
                item { SectionHeader(S.flKammern) }
                val maxK = maxOf(f.haus.summe, f.senat.summe)
                item { CongressFlowRow(S.flHaus, f.haus, maxK) }
                item { CongressFlowRow(S.flSenat, f.senat, maxK) }
                if (!f.familie.leer) {
                    item { SectionHeader(S.flEigeneFamilie) }
                    val maxF = maxOf(f.eigene.summe, f.familie.summe)
                    item { CongressFlowRow(S.flEigene, f.eigene, maxF) }
                    item { CongressFlowRow(S.flFamilie, f.familie, maxF) }
                }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}
