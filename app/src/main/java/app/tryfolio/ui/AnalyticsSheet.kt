package app.tryfolio.ui

import app.tryfolio.plattform.mausWischen
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.lerp
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import app.tryfolio.ui.umbruch.Text
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.data.ValuedPosition
import app.tryfolio.i18n.S
import app.tryfolio.market.Symbols
import kotlin.math.abs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

private enum class SortBy { VALUE, NAME, PROFIT }

// Analytics: Reiter Assets und Positionen mit Donut und sortierbarer Aufschluesselung, dazu Gesamtrendite, groesster
// Rueckgang und groesste Position. Der dritte Reiter enthaelt Werkzeuge fuer das ganze Depot, siehe PortfolioToolSheet.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsSheet(
    state: AppState,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    // 0 Assets, 1 Positionen, 2 Werkzeuge. onSeite meldet jeden Wechsel, damit das Blatt dort wiederkommt.
    seite: Int = 0,
    onSeite: (Int) -> Unit = {},
    // PortfolioTool-Name oder WERKZEUG_VERLAUF, bleibt gemerkt, solange eine Seite darueber liegt.
    werkzeug: String? = null,
    onWerkzeug: (String?) -> Unit = {},
    // Ganz offen statt hereinzugleiten, bei der Rueckkehr aus einer Seite (siehe Wiederkehr).
    sofort: Boolean = false,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = blattZustand(sofort),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        AnalyticsContent(state, onOpen, Modifier, seite, onSeite, werkzeug, onWerkzeug, sofort)
    }
}

// Depotverlauf als eigenes Blatt ueber Analytics.
const val WERKZEUG_VERLAUF = "VERLAUF"

// Bild des Analytics-Blatts unter einer daraus geoeffneten Seite. Beim Wegwischen der Seite erscheint darunter das Blatt,
// zu dem es zurueckgeht, nicht das Depot (siehe BlattBild).
@Composable
fun ColumnScope.AnalyticsBild(state: AppState, seite: Int, werkzeug: String?) {
    val tool = werkzeug?.let { w -> PortfolioTool.entries.firstOrNull { it.name == w } }
    when {
        werkzeug == WERKZEUG_VERLAUF -> DepotVerlaufScreen(state, onBack = {}, onOpen = {}, imBlatt = true)
        tool != null -> PortfolioToolInhalt(state, tool, onOpen = {})
        else -> AnalyticsContent(state, onOpen = {}, modifier = Modifier, seite = seite)
    }
}

@Composable
private fun AnalyticsContent(
    state: AppState,
    onOpen: (String) -> Unit,
    modifier: Modifier,
    seite: Int = 0,
    onSeite: (Int) -> Unit = {},
    werkzeug: String? = null,
    onWerkzeug: (String?) -> Unit = {},
    sofort: Boolean = false,
) = ProvideBetraegeVerdeckt(state) { AnalyticsInhalt(state, onOpen, modifier, seite, onSeite, werkzeug, onWerkzeug, sofort) }

@Composable
private fun AnalyticsInhalt(
    state: AppState,
    onOpen: (String) -> Unit,
    modifier: Modifier,
    seite: Int,
    onSeite: (Int) -> Unit,
    werkzeug: String?,
    onWerkzeug: (String?) -> Unit,
    sofort: Boolean,
) {
    // Innerhalb von LocalFremdesDepot (Watchlist als Portfolio) rechnet Analytics mit diesem Depot
    val valuation = depotBewertung(state)
    val account = depotKonto(state)
    val fremdDepot = LocalFremdesDepot.current != null
    val pager = rememberPagerState(initialPage = seite.coerceIn(0, 2)) { 3 }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { onSeite(it) } }
    // Welches Werkzeug offen ist, merkt sich der Aufrufer fuer die Wiederkehr nach einer Seite
    // Der Aktienfinder ist eine eigene Seite, kein Blatt mehr
    val tool = werkzeug?.let { w -> PortfolioTool.entries.firstOrNull { it.name == w && it != PortfolioTool.FINDER } }
    // Beim Wegwischen des Depotverlaufs bleibt Analytics stehen wie bei den anderen Werkzeugen
    val verlauf = werkzeug == WERKZEUG_VERLAUF
    val scope = rememberCoroutineScope()
    // Sortierung und Scrollstand bleiben, wenn das Blatt nach einer geoeffneten Seite wiederkommt
    var sort by rememberMerk("analytics", "sort", SortBy.VALUE)
    val total = valuation.securities
    // Anteile beziehen sich auf das eingesetzte Volumen (Summe der Betraege). Verkaufte Optionen haben ein eigenes Stueck im
    // Ring, ihr Anteil traegt wie ihr Wert ein Minus.
    val brutto = remember(valuation) { valuation.positions.sumOf { kotlin.math.abs(it.value) } }

    val classes = remember(valuation) {
        valuation.positions.groupBy { classOf(it) }.map { (k, v) -> k to v.sumOf { it.value } }.sortedByDescending { it.second }
    }
    // Volumen je Klasse (Summe der Betraege) fuer Anteil und Ring
    val klassenVolumen = remember(valuation) {
        valuation.positions.groupBy { classOf(it) }.mapValues { (_, v) -> v.sumOf { kotlin.math.abs(it.value) } }
    }
    val positions = remember(valuation, sort) {
        when (sort) {
            SortBy.VALUE -> valuation.positions.sortedByDescending { it.value }
            SortBy.NAME -> valuation.positions.sortedBy { it.position.name.lowercase() }
            SortBy.PROFIT -> valuation.positions.sortedByDescending { it.profitPct }
        }
    }
    // Frohere Toene als in den Datenkarten (seit 5.92)
    val palette = Kategorie.froh
    // Farbe nach Groesse der Position, damit sie beim Umsortieren gleich bleibt
    val farbeVon = remember(valuation) {
        valuation.positions.sortedByDescending { it.value }.mapIndexed { i, vp -> vp.key to palette[i % palette.size] }.toMap()
    }

    // Der Wert aus Portfolio Performance im Zeitraum Max, wie im Widget (AppState.maxRueckgang).
    // Bis die Rechnung aus der Kurve steht, kein Platzhalter aus dem aufgezeichneten Verlauf (der zeigte kurz einen
    // ganz anderen Wert, etwa -10,70 % statt -0,12 %), sondern ein Strich
    var drawdown by remember { mutableStateOf<Double?>(state.rueckgangStand(account)) }
    LaunchedEffect(account.transactions.size, account.positions.size, account.history.size.coerceAtMost(1)) {
        drawdown = state.maxRueckgang()
        // Fehlen die Kurse noch, nach einer Pause erneut rechnen (bis zu dreimal), statt einen anderen Wert zu zeigen
        var versuche = 0
        while (drawdown == null && versuche < 3) {
            kotlinx.coroutines.delay(6_000L)
            drawdown = state.maxRueckgang()
            versuche++
        }
    }
    val sortLabel = when (sort) { SortBy.VALUE -> S.sortTotal; SortBy.NAME -> S.sortName; SortBy.PROFIT -> S.widgetZeitKauf }

    run {
        Column(Modifier.fillMaxWidth()) {
            // Langes Druecken auf die Ueberschrift bietet das Widget mit Rendite, Rueckgang und groesster Position an (nur Android)
            var widgetMenue by remember { mutableStateOf(false) }
            val haptik = androidx.compose.ui.platform.LocalHapticFeedback.current
            Box(
                Modifier.padding(start = 20.dp, top = 4.dp).then(
                    if (state.widgetAnheftbar) Modifier.pointerInput(Unit) {
                        detectTapGestures(onLongPress = {
                            haptik.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            widgetMenue = true
                        })
                    } else Modifier,
                ),
            ) {
                Text(S.analytics, style = MaterialTheme.typography.headlineLarge)
                if (state.widgetAnheftbar) KategorieMenue(state, app.tryfolio.data.WidgetKarten.ANALYTICS, widgetMenue) { widgetMenue = false }
            }
            val pos = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, 2f)
            // Die Pille (clip) liegt mit eigenem Innenabstand um das Wort; ohne ihn schnitten die runden Ecken die Buchstabenenden ab
            Row(Modifier.padding(start = 10.dp, top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(S.assets, S.positions, S.toolsTitle).forEachIndexed { i, label ->
                    val active = MaterialTheme.colorScheme.onSurface
                    val inactive = MaterialTheme.colorScheme.onSurfaceVariant
                    WidgetLangDruck(state, app.tryfolio.data.WidgetVorgabe.Vorgabe(app.tryfolio.data.WidgetKarten.ANALYTICS)) {
                        Text(
                            label, style = MaterialTheme.typography.titleMedium,
                            color = lerp(inactive, active, (1f - kotlin.math.abs(pos - i)).coerceIn(0f, 1f)),
                            maxLines = 1, softWrap = false,
                            modifier = Modifier.textKlick(10.dp) { scope.launch { pager.animateScrollToPage(i) } }.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            HorizontalPager(state = pager, beyondViewportPageCount = 2, modifier = Modifier.fillMaxWidth().weight(1f, fill = false).mausWischen(pager).then(modifier)) { page ->
                val assetsPage = page == 0
                if (page == 2) {
                    LazyColumn(Modifier.fillMaxSize(), state = rememberMerkListe("analytics", "seite2")) {
                        // Bei einem gedachten Depot (Watchlist) nur die Werkzeuge, die fuer fremde Depots rechnen
                        if (fremdDepot) item {
                            Column { personenZeilen().forEach { (titel, unter, start) -> NavRow(titel, unter) { buendelNeuOeffnen(start.name); onWerkzeug(start.name) } } }
                        } else item {
                            PortfolioToolsList(
                                state, onDepotVerlauf = { onWerkzeug(WERKZEUG_VERLAUF) },
                                // Aktienfinder und Optionen sind Seiten: dieselbe wie hinter der Kachel bzw. in der Suche
                                onSeite = { onOpen(SEITEN_PRAEFIX + it) },
                            ) { onWerkzeug(it.name) }
                        }
                        item { Spacer(Modifier.height(40.dp)) }
                    }
                    return@HorizontalPager
                }
                LazyColumn(Modifier.fillMaxSize(), state = rememberMerkListe("analytics", "seite$page")) {
                    item {
                        Spacer(Modifier.height(20.dp))
                        val slices = if (assetsPage) classes.map { klassenVolumen[it.first] ?: 0.0 } else positions.map { kotlin.math.abs(it.value) }
                        val farben = if (assetsPage) classes.indices.map { palette[it % palette.size] } else positions.map { farbeVon[it.key] ?: palette[0] }
                        Box(Modifier.fillMaxWidth().height(230.dp), contentAlignment = Alignment.Center) {
                            Donut(slices, farben, Modifier.size(210.dp))
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(verdecktMoney(total), style = MaterialTheme.typography.headlineSmall)
                                Text(S.total, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    // Depot-Profil direkt unter dem Ring, nur auf der Seite der Assets
                    if (assetsPage) item(key = "depotprofil", contentType = "depotprofil") {
                        DepotProfilKarte(state, valuation, account, onOpen) { w -> buendelNeuOeffnen(w); onWerkzeug(w) }
                    }
                    item {
                        // Die Sortierung gilt nur den Positionen, die Anlageklassen stehen immer nach Groesse
                        if (assetsPage) SectionHeader(S.breakdown)
                        else SectionHeader(S.breakdown, trailing = app.tryfolio.i18n.Runde6Texte.t("sort.nach", sortLabel), trailingPfeil = false, onTrailingClick = { sort = SortBy.entries[(sort.ordinal + 1) % SortBy.entries.size] })
                        // Mit verkaufter Option summieren sich die Anteile nicht auf 100 %: ein Satz sagt warum
                        if (positions.any { it.value < 0 }) Text(
                            app.tryfolio.i18n.Runde9bTexte.t("anteil.netto"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 4.dp),
                        )
                    }
                    if (assetsPage) {
                        itemsIndexed(classes, key = { _, k -> "klasse-" + k.first }, contentType = { _, _ -> "klasse" }) { zi, (key, value) ->
                            val i = classes.indexOfFirst { it.first == key }
                            MitTrenner(zi > 0) { BreakdownRow(color = palette[i % palette.size], title = S.assetClass(key), subtitle = verdecktMoney(value), share = if (brutto > 0) (klassenVolumen[key] ?: 0.0) / brutto * 100 * (if (value < 0) -1 else 1) else 0.0) }
                        }
                    } else {
                        itemsIndexed(positions, key = { _, it -> it.key }, contentType = { _, _ -> "position" }) { zi, vp ->
                            MitTrenner(zi > 0) { BreakdownRow(
                                color = farbeVon[vp.key] ?: palette[0], title = positionsName(vp.position), subtitle = verdecktMoney(vp.value),
                                share = if (brutto > 0) vp.value / brutto * 100 else 0.0,
                                change = if (sort == SortBy.PROFIT) vp.profitPct else null,
                                logo = vp.position.symbol,
                            ) { onOpen(vp.position.symbol) } }
                        }
                    }
                    item {
                        SectionHeader(S.keyFigures)
                        KeyValueRow(S.positions, valuation.positions.size.toString())
                        // Einsatz: Einstand der gekauften und Praemie der verkauften Positionen
                        val einsatz = valuation.positions.sumOf { abs(it.invested) }
                        val signal = LocalSignal.current
                        val gewinn = valuation.positions.sumOf { it.profit }
                        KeyValueRow(
                            S.resultSinceBuy, verdecktSignedMoney(gewinn), valueColor = signal.forChange(gewinn),
                            hint = Fmt.signedPct(einsatz.takeIf { it > 0 }?.let { gewinn / it * 100 } ?: 0.0) + " " + app.tryfolio.i18n.Runde6Texte.t("ergebnis.einstand"),
                        )
                        val rueck = drawdown
                        if (!fremdDepot) KeyValueRow(S.maxDrawdown, if (rueck == null) "–" else Fmt.signedPct(-abs(rueck)), valueColor = if (rueck != null && rueck != 0.0) signal.down else null, onClick = { buendelNeuOeffnen(PortfolioTool.PERFORMANCE.name); onWerkzeug(PortfolioTool.PERFORMANCE.name) })
                        // Gerechnet ab: fehlen die aeltesten Buchungen oder ist das Depot jung (unter 30 Tagen), steht der Beginn der Rechnung da
                        app.tryfolio.engine.Runde9bLogik.rechenBeginn(
                            app.tryfolio.engine.Rueckgang.unvollstaendigAb(account), app.tryfolio.engine.Trading.firstPurchase(account), System.currentTimeMillis(),
                        )?.let {
                            Text(S.maxDrawdownAb(Fmt.date(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp))
                        }
                        positions.maxByOrNull { it.value }?.let { NamenWertZeile(S.largestPosition, positionsKandidaten(it.position.symbol, it.position.name), Fmt.pct(if (brutto > 0) it.value / brutto * 100 else 0.0)) }
                        KeyValueRow(S.assetClasses, classes.size.toString())
                        Spacer(Modifier.height(40.dp))
                    }
                }
            }
        }
    }
    // Das Werkzeug bleibt gemerkt und kommt nach dem Zurueck mit Analytics wieder
    tool?.let { t -> PortfolioToolSheet(state, t, onDismiss = { BlattMerker.vergessen("analytics-werkzeug-" + t.name); onWerkzeug(null) }, onOpen = onOpen, sofort = sofort, merk = "analytics-werkzeug-" + t.name) }
    if (verlauf) DepotVerlaufBlatt(state, onDismiss = { BlattMerker.vergessen("analytics-verlauf"); onWerkzeug(null) }, onOpen = onOpen, sofort = sofort)
}

internal fun classOf(vp: ValuedPosition): String = when {
    vp.position.derivative != null -> "DERIVATIVES"
    else -> when (Symbols.typeOf(vp.position.symbol)) {
        AssetType.ETF -> "ETFS"
        AssetType.CRYPTO -> "CRYPTO"
        AssetType.INDEX -> "INDEX"
        AssetType.BOND -> "BONDS"
        AssetType.CURRENCY -> "CURRENCY"
        else -> "STOCKS"
    }
}

// colors je Anteil in derselben Reihenfolge wie values.
@Composable
private fun Donut(values: List<Double>, colors: List<Color>, modifier: Modifier) {
    val total = values.sum()
    val empty = MaterialTheme.colorScheme.surfaceContainerHigh
    Canvas(modifier) {
        val stroke = 26.dp.toPx()
        val rect = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(stroke / 2, stroke / 2)
        if (total <= 0 || colors.isEmpty()) {
            drawArc(empty, 0f, 360f, false, topLeft, rect, style = Stroke(stroke, cap = StrokeCap.Butt))
            return@Canvas
        }
        var start = -90f
        values.forEachIndexed { i, v ->
            val sweep = (v / total * 360f).toFloat()
            drawArc(colors[i % colors.size], start, (sweep - 2f).coerceAtLeast(0.5f), false, topLeft, rect, style = Stroke(stroke, cap = StrokeCap.Butt))
            start += sweep
        }
    }
}

@Composable
private fun BreakdownRow(color: Color, title: String, subtitle: String, share: Double, change: Double? = null, logo: String? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (logo != null) InstrumentLogo(logo, title, size = 36) else Box(Modifier.size(36.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (logo != null) { Box(Modifier.size(8.dp).clip(CircleShape).background(color)); Spacer(Modifier.width(6.dp)) }
                // Immer einzeilig, lange Namen gekuerzt
                NamenText(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall)
            }
            PunktText(subtitle)
        }
        if (change != null) MetricValue(change, Fmt.pct(abs(change)))
        // Verkaufte Optionen sind eine Verpflichtung: Anteil mit Minus wie ihr Wert
        else Text((if (share < -0.05) "−" else "") + Fmt.pct(abs(share), 1), style = MaterialTheme.typography.titleSmall)
    }
}
