package app.tryfolio.ui

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.animate
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import app.tryfolio.plattform.horizontalMouseScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Statistics
import app.tryfolio.i18n.S
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

object StatColors {
    // From the shared category palette, without green/red signal colors.
    // Each category and subcategory gets a clearly distinguishable color.
    val income: Color get() = Kategorie.farben[3]
    val expenses: Color get() = Kategorie.farben[2]
    val investments: Color get() = Kategorie.farben[0]

    fun forId(id: String, index: Int = 0): Color = when (id) {
        "INCOME" -> Kategorie.farben[3]       // Turquoise
        "EXPENSES" -> Kategorie.farben[2]     // Lavender
        "INVESTMENTS" -> Kategorie.farben[0]  // Blue
        // Income subcategories (SALES, DEPOSITS, EARNINGS, REFUNDS, TAX_REFUNDS)
        "SALES" -> Kategorie.farben[2]        // Lavender
        "DEPOSITS" -> Kategorie.farben[3]     // Turquoise
        "EARNINGS" -> Kategorie.farben[1]     // Ocher
        "REFUNDS" -> Kategorie.farben[0]      // Blue
        "TAX_REFUNDS" -> Kategorie.farben[4]  // Pink
        // Earnings subcategories
        "DIVIDENDS" -> Kategorie.farben[1]    // Ocher
        "INTEREST" -> Kategorie.farben[0]     // Blue
        // Expense subcategories (FEES, TAXES, WITHDRAWALS)
        "FEES" -> Kategorie.farben[2]         // Lavender
        "TAXES" -> Kategorie.farben[1]        // Ocher
        "WITHDRAWALS" -> Kategorie.farben[3]  // Turquoise
        // Investments subcategories (PURCHASES, PLANS)
        "PURCHASES" -> Kategorie.farben[0]    // Blue
        "PLANS" -> Kategorie.farben[1]        // Ocher
        else -> if (id.startsWith("SEC:")) Kategorie.colorFor(index) else Kategorie.colorFor(index + 6)
    }

    // Different palette color per rank within one level
    fun shade(base: Color, index: Int): Color = Kategorie.colorFor(index)
}

// Statistics per period with bubbles by amount, breakable down to the individual security, and comparison
// with the previous period. The period is an index: tap the pill or swipe horizontally over the circles
// (left = next, right = previous). On switching, the page does not move, the circles glide, grow
// or shrink, numbers and bars below cross-fade softly (since 0.80).
// Embedded in the Cash tab (since 5.91): with a heading as a section and without its own list, because it sits in the
// tab's list.
@Composable
fun EmbeddedStatistics(state: AppState, onOpen: (String) -> Unit) =
    StatisticsContent(state, onOpen, Modifier, eingebettet = true)

// State of the swipe gesture over the circles (since 0.81): versatz is the fraction of the width by which the finger has
// dragged the circles towards the next (positive) or previous period (negative). Like the pager position
// of the profile picture, it is a progress between two states: circles, numbers and the pill of the bar read it and
// morph into one another. On release it runs out to 0 (back) or +-1 (switch).
@Stable
internal class WischSteuerung {
    val versatz = mutableFloatStateOf(0f)
    var job: Job? = null
    // Set while a switch completed by swiping is fresh: the circles are then already at the target
    var abgeschlossen = false

    fun cancelIt() { job?.cancel(); job = null; versatz.floatValue = 0f; abgeschlossen = false }
}

// Horizontal swipe gesture for switching periods. draggable consumes only horizontal movement, vertical
// scrolling of the page over the circles stays free. The movement is attached directly to the finger; on release it runs
// to the end with distance and momentum (Statistics.swipeSteps) or springs back.
// How much progress one finger width brings: 2.4 means that a good two fifths of the width already switch the whole period
private const val WISCH_FAKTOR = 2.4f

@Composable
private fun periodSwipe(
    steuerung: WischSteuerung,
    lies: () -> Int,
    anzahl: Int,
    rueckeZu: (Int) -> Unit,
    fertig: () -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val gesamt by rememberUpdatedState(anzahl)
    val melden by rememberUpdatedState(fertig)
    val breite = remember { floatArrayOf(1f) }
    // Since 0.84: when versatz reaches 1, the period advances in the middle of the gesture (Statistics.ziehen), the rest
    // of versatz remains. This way a long swipe runs over several periods, pill and circles follow the finger.
    // Period at the start of the gesture: a swipe advances at most one period, even with a lot of momentum (0.84)
    val beginn = remember { intArrayOf(-1) }
    fun applyTo(rohRelativ: Double) {
        val b = if (beginn[0] >= 0) beginn[0] else lies()
        val roh = ((lies() - b) + rohRelativ).coerceIn(-1.0, 1.0) - (lies() - b)
        val z = Statistics.dragTarget(lies(), roh, gesamt)
        if (z.index != lies()) rueckeZu(z.index)
        steuerung.versatz.floatValue = z.versatz.toFloat()
    }
    val zustand = rememberDraggableState { dx ->
        // More sensitive: a short finger movement lets the whole animation between two periods play out (22.11.)
        applyTo((steuerung.versatz.floatValue - dx * WISCH_FAKTOR / breite[0].coerceAtLeast(1f)).toDouble())
    }
    return Modifier
        .onSizeChanged { breite[0] = it.width.toFloat() }
        .draggable(
            state = zustand,
            orientation = Orientation.Horizontal,
            onDragStarted = { steuerung.job?.cancel(); steuerung.job = null; beginn[0] = lies() },
            onDragStopped = { geschwindigkeit ->
                val tempo = -geschwindigkeit * WISCH_FAKTOR / breite[0].coerceAtLeast(1f)
                val von = steuerung.versatz.floatValue
                val start = lies()
                val b = if (beginn[0] >= 0) beginn[0] else start
                val richtung = Statistics.swipeSteps(von.toDouble(), tempo.toDouble(), start, gesamt).coerceIn(b - 1 - start, b + 1 - start)
                steuerung.job = scope.launch {
                    // The target is versatz relative to the period at release; what has already advanced is subtracted
                    animate(von, richtung.toFloat(), tempo, spring(dampingRatio = 1f, stiffness = 380f)) { w, _ ->
                        applyTo((w - (lies() - start)).toDouble())
                    }
                    steuerung.versatz.floatValue = 0f
                    beginn[0] = -1
                    if (richtung != 0) melden()
                }
            },
        )
}

@Composable
private fun StatisticsContent(state: AppState, onOpen: (String) -> Unit, modifier: Modifier, seite: Int? = null, onSeite: (Int) -> Unit = {}, eingebettet: Boolean = false) =
    ProvideHiddenAmounts(state) { StatisticsBody(state, onOpen, modifier, seite, onSeite, eingebettet) }

@Composable
private fun StatisticsBody(state: AppState, onOpen: (String) -> Unit, modifier: Modifier, seite: Int?, onSeite: (Int) -> Unit, eingebettet: Boolean) {
    val account by state.account.collectAsStateWithLifecycle()
    val now = System.currentTimeMillis()
    val months = remember(account.transactions.size) { Statistics.months(account.transactions, now) }
    val year = YearMonth.now().year
    val periods = remember(months, year) {
        months.map<YearMonth, Statistics.Period> { Statistics.Period.Month(it) } + Statistics.Period.Year(year) + Statistics.Period.All
    }
    val start = periods.indexOf(Statistics.Period.Month(YearMonth.now())).takeIf { it >= 0 } ?: (periods.size - 3).coerceAtLeast(0)
    var index by rememberSaveable { mutableStateOf(seite ?: start) }
    val aktiv = index.coerceIn(0, (periods.size - 1).coerceAtLeast(0))
    LaunchedEffect(aktiv) { onSeite(aktiv) }
    // The white pill glides to the selected period, the bar scrolls along (since 5.92)
    val stand = remember { Animatable(aktiv.toFloat()) }
    LaunchedEffect(aktiv) { stand.animateTo(aktiv.toFloat(), spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow)) }
    val steuerung = remember { WischSteuerung() }
    // Switch after swiping: pill, period and versatz in the same step so that nothing jumps
    // Advance the period in the middle of swiping: pill, period and versatz in the same step so that nothing jumps.
    // snapTo runs immediately (UNDISPATCHED), versatz is reduced by the step right afterwards.
    val szope = rememberCoroutineScope()
    val rueckeZu: (Int) -> Unit = { neu ->
        steuerung.abgeschlossen = true
        szope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { stand.snapTo(neu.toFloat()) }
        index = neu
    }
    LaunchedEffect(aktiv) { steuerung.abgeschlossen = false }
    val wischen = periodSwipe(steuerung, { index.coerceIn(0, (periods.size - 1).coerceAtLeast(0)) }, periods.size, rueckeZu) { }

    Column(Modifier.fillMaxWidth().then(modifier)) {
        if (eingebettet) SectionHeader(S.statistics)
        else Text(S.statistics, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 8.dp))
        // Period: months, then year and total
        TrackingTabs(
            anzahl = periods.size,
            stand = { stand.value + steuerung.versatz.floatValue },
            titel = { i ->
                when (val p = periods[i]) {
                    is Statistics.Period.Month -> Fmt.monthChip(p.ym)
                    is Statistics.Period.Year -> S.year + " ${p.year}"
                    is Statistics.Period.All -> S.allTime
                }
            },
            modifier = Modifier.padding(vertical = 10.dp),
            klein = true,
        ) { i -> steuerung.cancelIt(); index = i }
        val vorige = periods.getOrNull(aktiv - 1)
        val naechste = periods.getOrNull(aktiv + 1)
        if (eingebettet) PeriodPage(account.transactions, periods[aktiv], months, onOpen, eingebettet, wischen, vorige, naechste, steuerung)
        else Box(Modifier.weight(1f, fill = false)) { PeriodPage(account.transactions, periods[aktiv], months, onOpen, eingebettet, wischen, vorige, naechste, steuerung) }
    }
}

// Node at the path, null if a step is missing in this tree
private fun nodeAtPath(root: Statistics.Node, path: List<String>): Statistics.Node? =
    path.fold(root as Statistics.Node?) { node, id -> node?.children?.firstOrNull { it.id == id } }

// Nodes that a period shows as circles on the desired path (the path is truncated to what it knows)
private fun bubblesAlongPath(root: Statistics.Node, wunsch: List<String>): List<Statistics.Node> {
    val k = nodeAtPath(root, validPath(root, wunsch)) ?: root
    return k.children.ifEmpty { listOf(k) }
}

// Longest part of the path that this period's tree knows. This way the sublevel stays
// in place when switching periods, as far as it exists there.
private fun validPath(root: Statistics.Node, wunsch: List<String>): List<String> {
    var knoten = root
    val aus = mutableListOf<String>()
    for (id in wunsch) {
        knoten = knoten.children.firstOrNull { it.id == id } ?: break
        aus += id
    }
    return aus
}

// Rows that are newly added on a period switch grow in; on the first build everything appears immediately.
@Composable
private fun FadeIn(animiert: Boolean, inhalt: @Composable () -> Unit) {
    val sichtbar = remember { MutableTransitionState(!animiert).apply { targetState = true } }
    AnimatedVisibility(sichtbar, enter = fadeIn(tween(350)) + expandVertically(tween(350))) { inhalt() }
}

// The path through the bubbles is kept across period switches, as far as the tree knows it.
@Composable
private fun PeriodPage(
    transactions: List<app.tryfolio.data.Transaction>,
    period: Statistics.Period,
    months: List<YearMonth>,
    onOpen: (String) -> Unit,
    // Without its own list when the page sits in another list (Cash tab)
    eingebettet: Boolean = false,
    // Swipe gesture for switching periods, only over the circle area
    wischen: Modifier = Modifier,
    // Neighboring periods and state of the swipe gesture: the circles move with the finger into their values
    vorige: Statistics.Period? = null,
    naechste: Statistics.Period? = null,
    steuerung: WischSteuerung? = null,
) {
    var wunsch by remember { mutableStateOf(listOf<String>()) }
    val aufgebaut = remember { booleanArrayOf(false) }
    LaunchedEffect(Unit) { aufgebaut[0] = true }

    val root = remember(transactions, period, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) { Statistics.tree(transactions, period) }
    val prevRoot = remember(transactions, period, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) { Statistics.previous(period)?.let { Statistics.tree(transactions, it) } }
    val path = remember(root, wunsch) { validPath(root, wunsch) }
    val current = remember(root, path) { nodeAtPath(root, path) ?: root }
    val prevCurrent = remember(prevRoot, path) { prevRoot?.let { nodeAtPath(it, path) } }
    // Circles of the neighboring periods on the same path, as they appear after the switch. The previous period
    // of the comparison is usually the same one and is not computed twice.
    val rootVor = remember(transactions, vorige, prevRoot, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) {
        if (vorige != null && vorige == Statistics.previous(period)) prevRoot else vorige?.let { Statistics.tree(transactions, it) }
    }
    val rootNach = remember(transactions, naechste, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) { naechste?.let { Statistics.tree(transactions, it) } }
    val kreiseVor = remember(rootVor, wunsch) { rootVor?.let { bubblesAlongPath(it, wunsch) } }
    val kreiseNach = remember(rootNach, wunsch) { rootNach?.let { bubblesAlongPath(it, wunsch) } }

    fun label(node: Statistics.Node): String = if (node.id.startsWith("SEC:")) node.name else S.statNode(node.id)
    fun colorOf(node: Statistics.Node, index: Int): Color = StatColors.forId(node.id, index)

    // The parts of the page; they sit in its own list or embedded one below another
    val blasen: @Composable () -> Unit = {
        if (path.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Crumb(S.overview, false) { wunsch = emptyList() }
                var acc: Statistics.Node? = root
                path.forEachIndexed { i, id ->
                    acc = acc?.children?.firstOrNull { it.id == id }
                    Text("  ›  ", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Crumb(acc?.let { label(it) } ?: id, i == path.lastIndex) { wunsch = path.take(i + 1) }
                }
            }
        }
        val nodes = current.children.ifEmpty { listOf(current) }
        if (current.amount <= 0) {
            // Swiping works even without amounts, otherwise an empty period would only offer the pills
            Box(Modifier.fillMaxWidth().height(if (eingebettet) 120.dp else 200.dp).then(wischen), contentAlignment = Alignment.Center) {
                Text(S.noStatistics, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 30.dp))
            }
        } else {
            BubbleField(
                nodes = nodes,
                color = { n, i -> colorOf(n, i) },
                label = { label(it) },
                modifier = Modifier.fillMaxWidth().then(wischen).padding(horizontal = 12.dp),
                minHoehe = if (eingebettet) 150.dp else 170.dp,
                maxHoehe = if (eingebettet) 280.dp else 340.dp,
                vorNodes = kreiseVor,
                nachNodes = kreiseNach,
                steuerung = steuerung,
                onTap = { n ->
                    when {
                        n.children.isNotEmpty() -> wunsch = path + n.id
                        n.symbol.isNotBlank() -> onOpen(n.symbol)
                    }
                },
            )
        }
    }
    val karten: @Composable () -> Unit = {
        val net = Statistics.net(root)
        val rate = Statistics.investRate(root)
        val monthsIn = when (val p = period) {
            is Statistics.Period.Month -> 1
            is Statistics.Period.Year -> if (p.year == YearMonth.now().year) YearMonth.now().monthValue else 12
            is Statistics.Period.All -> months.size.coerceAtLeast(1)
        }
        val karten = buildList {
            add(Triple(S.netCashflow, maskedEuro(net), if (net >= 0) LocalSignal.current.up else LocalSignal.current.down))
            add(Triple(S.investRate, Fmt.pct(rate, 0), null))
            if (monthsIn > 1) add(Triple(S.averagePerMonth, (if (LocalBetraegeVerdeckt.current) hiddenAmountPlaceholder() else Fmt.compactEuro(root.amount / monthsIn)), null))
        }
        StatCards(karten, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp))
    }
    val titel: @Composable () -> Unit = {
        Text(
            if (path.isEmpty()) S.categories else label(current),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 6.dp),
        )
    }
    val rows = current.children.ifEmpty { listOf(current) }
    val zeile: @Composable (Statistics.Node) -> Unit = { n ->
        val i = rows.indexOf(n)
        val prev = prevCurrent?.let { p -> if (p.id == n.id) p else Statistics.find(p, n.id) }
        val share = if (current.amount > 0 && current.children.isNotEmpty()) n.amount / current.amount * 100 else 100.0
        val delta = prev?.takeIf { it.amount > 0 }?.let { (n.amount / it.amount - 1.0) * 100.0 }
        val expense = n.id == "EXPENSES" || path.firstOrNull() == "EXPENSES"
        FadeIn(aufgebaut[0]) {
            WithDivider(i > 0) {
                CategoryRow(
                    color = colorOf(n, i), title = label(n), amount = n.amount, share = share, delta = delta, count = n.count,
                    invert = expense,
                    logo = n.symbol.takeIf { it.isNotBlank() },
                    onClick = when {
                        n.children.isNotEmpty() -> { { wunsch = path + n.id } }
                        n.symbol.isNotBlank() -> { { onOpen(n.symbol) } }
                        else -> null
                    },
                )
            }
        }
    }

    if (eingebettet) {
        Column(Modifier.fillMaxWidth()) {
            blasen()
            // Without amounts neither metrics nor an empty category list. The height glides when rows are added.
            if (root.amount > 0) {
                Column(Modifier.fillMaxWidth().animateContentSize(tween(400))) {
                    karten()
                    titel()
                    rows.forEach { n -> key(n.id) { zeile(n) } }
                }
            }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item { blasen() }
        item { karten() }
        item { titel() }
        items(rows, key = { it.id }) { n -> zeile(n) }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
private fun Crumb(label: String, current: Boolean, onClick: () -> Unit) {
    Text(
        label, style = MaterialTheme.typography.labelMedium,
        color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 2.dp).textButton(onClick = onClick),
    )
}

// Title and value stay on one line and get smaller if needed instead of breaking in the middle of a word (since 5.92).
@Composable
private fun StatCard(title: String, value: String, color: Color?, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(Radius.card)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 12.dp, vertical = 14.dp)) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        Spacer(Modifier.height(6.dp))
        // Value and color cross-fade on a period switch
        Crossfade(value to (color ?: MaterialTheme.colorScheme.onSurface), animationSpec = tween(350), label = "kachel") { (w, c) ->
            Text(w, style = MaterialTheme.typography.titleSmall, color = c, maxLines = 1, softWrap = false)
        }
    }
}

// Tiles side by side if every title and value fits into its column at full size, otherwise one below another
// across the full width. This way the font always stays the same size.
@Composable
private fun StatCards(karten: List<Triple<String, String, Color?>>, modifier: Modifier) {
    val messer = rememberTextMeasurer()
    val titelStil = MaterialTheme.typography.labelSmall
    val wertStil = MaterialTheme.typography.titleSmall
    BoxWithConstraints(modifier) {
        val dichte = LocalDensity.current
        val abstand = 10.dp
        val spalte = (maxWidth - abstand * (karten.size - 1)) / karten.size - 24.dp
        val breit = with(dichte) {
            karten.maxOf { (t, w, _) ->
                maxOf(
                    messer.measure(t, titelStil, softWrap = false, maxLines = 1).size.width,
                    messer.measure(w, wertStil, softWrap = false, maxLines = 1).size.width,
                )
            }.toDp()
        }
        if (breit <= spalte) {
            // Tiles of equal height
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(abstand)) {
                karten.forEach { (t, w, c) -> StatCard(t, w, c, Modifier.weight(1f).fillMaxHeight()) }
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(abstand)) {
                karten.forEach { (t, w, c) -> StatCard(t, w, c, Modifier.fillMaxWidth()) }
            }
        }
    }
}

/// State of the running circle animation: mapping of old and new circles, envelope of both packings, colors per
// identifier and the progress t (0 = old period, 1 = new).
private class BlasenZustand(
    val liste: List<Statistics.Uebergang>,
    val ziel: List<Statistics.Bubble>,
    val huelleVon: Statistics.Huelle,
    val huelleNach: Statistics.Huelle,
    val farben: Map<String, Color>,
    val t: Animatable<Float, AnimationVector1D>,
) {
    // What is currently visible; starting point in case the next switch already comes in the middle of the animation
    fun nowValue(): List<Statistics.Bubble> = liste.map { it.bei(t.value.toDouble()) }.filter { it.r > 0.001 }
}

// Packings of the two neighboring periods, anchored to the order of the shown packing, with envelope and colors.
// The swipe gesture blends the shown circles proportionally with these.
private class Nachbarn(
    val vor: List<Statistics.Bubble>,
    val nach: List<Statistics.Bubble>,
    val huelleVor: Statistics.Huelle?,
    val huelleNach: Statistics.Huelle?,
    val farben: Map<String, Color>,
)

// One circle of the field: transition of the shown period (null if it does not exist there) and its position in the
// previous and the next period (null if it does not exist there).
private class Kind(val id: String, val u: Statistics.Uebergang?, val vor: Statistics.Bubble?, val nach: Statistics.Bubble?) {
    val knoten: Statistics.Node get() = (u?.nach ?: u?.von ?: nach ?: vor!!).node
}

private class BlasenHalter {
    var aktuell: BlasenZustand? = null
    var nachbarn: Nachbarn? = null
}

// Bubbles by amount in a circle packing. When the node list changes, position and size of the same circles glide to the new
// packing, new ones grow from nothing, dropped ones shrink to zero. The packing is computed once per list,
// the animation runs via the layout and layer phase (graphicsLayer), without recomposing every frame.
// When swiping (since 0.81) the same movement is attached to the finger: versatz of the control is the progress between
// the circles of the shown period and those of the neighbor in swipe direction (circles grow, shrink and move
// proportionally, amounts cross-fade). If the swipe has completed the switch, the new packing is already there.
@Composable
private fun BubbleField(
    nodes: List<Statistics.Node>,
    color: (Statistics.Node, Int) -> Color,
    label: (Statistics.Node) -> String,
    modifier: Modifier,
    minHoehe: Dp,
    maxHoehe: Dp,
    onTap: (Statistics.Node) -> Unit,
    vorNodes: List<Statistics.Node>? = null,
    nachNodes: List<Statistics.Node>? = null,
    steuerung: WischSteuerung? = null,
) {
    val halter = remember { BlasenHalter() }
    // Anchor to the previous order so that equal identifiers lie similarly
    val ziel = remember(nodes) { Statistics.pack(nodes, reihenfolge = halter.aktuell?.ziel?.map { it.node.id }.orEmpty()) }
    if (ziel.isEmpty()) return
    val aus = steuerung?.abgeschlossen == true
    val zustand = remember(ziel) {
        // After a switch by swiping the circles are already at the target: without an animation of their own
        val fertigAm = aus && halter.nachbarn?.let { it.nach == ziel || it.vor == ziel } == true
        val alt = if (fertigAm) ziel else halter.aktuell?.nowValue().orEmpty()
        val huelleZiel = Statistics.bubbleBounds(ziel)!!
        val farbeNeu = ziel.associate { it.node.id to color(it.node, nodes.indexOf(it.node)) }
        val farbeAlt = halter.aktuell?.farben.orEmpty().filterKeys { k -> alt.any { it.node.id == k } }
        BlasenZustand(
            liste = Statistics.isTickerTransition(alt, ziel), ziel = ziel,
            huelleVon = Statistics.bubbleBounds(alt) ?: huelleZiel, huelleNach = huelleZiel,
            farben = farbeAlt + farbeNeu, t = Animatable(if (fertigAm) 1f else 0f),
        ).also { halter.aktuell = it }
    }
    LaunchedEffect(zustand) { zustand.t.animateTo(1f, spring(dampingRatio = 0.9f, stiffness = 260f)) }
    val nachbarn = remember(ziel, vorNodes, nachNodes) {
        val anker = ziel.map { it.node.id }
        val vor = vorNodes?.let { Statistics.pack(it, reihenfolge = anker) }.orEmpty()
        val nach = nachNodes?.let { Statistics.pack(it, reihenfolge = anker) }.orEmpty()
        val farben = HashMap<String, Color>()
        vorNodes?.let { l -> vor.forEach { b -> farben[b.node.id] = color(b.node, l.indexOf(b.node)) } }
        nachNodes?.let { l -> nach.forEach { b -> farben[b.node.id] = color(b.node, l.indexOf(b.node)) } }
        Nachbarn(vor, nach, Statistics.bubbleBounds(vor), Statistics.bubbleBounds(nach), farben).also { halter.nachbarn = it }
    }
    val kinder = remember(zustand, nachbarn) {
        val vorMap = nachbarn.vor.associateBy { it.node.id }
        val nachMap = nachbarn.nach.associateBy { it.node.id }
        val ids = zustand.liste.mapTo(HashSet()) { it.id }
        zustand.liste.map { Kind(it.id, it, vorMap[it.id], nachMap[it.id]) } +
            (vorMap.keys + nachMap.keys).filter { it !in ids }.distinct().map { Kind(it, null, vorMap[it], nachMap[it]) }
    }
    val versatz: () -> Float = { steuerung?.versatz?.floatValue ?: 0f }
    val dichte = LocalDensity.current
    val hMin = with(dichte) { minHoehe.toPx() }
    val hMax = with(dichte) { maxHoehe.toPx() }
    Layout(
        content = { kinder.forEach { k -> key(k.id) { CircleContent(k, zustand, nachbarn, versatz, label, onTap) } } },
        modifier = modifier,
    ) { messbare, constraints ->
        val w = constraints.maxWidth
        val t = zustand.t.value
        val v = versatz().toDouble()
        val p = abs(v)
        // Height follows the aspect ratio of the envelope and glides between old and new
        fun heightForHull(h: Statistics.Huelle) = (w * (h.hoehe / h.breite)).toFloat().coerceIn(hMin, hMax)
        fun scaleFor(h: Statistics.Huelle, hoehe: Float) = minOf(w / h.breite, hoehe / h.hoehe).toFloat()
        val hv = heightForHull(zustand.huelleVon); val hn = heightForHull(zustand.huelleNach)
        val sNach = scaleFor(zustand.huelleNach, hn); val sVon = scaleFor(zustand.huelleVon, hv)
        val hBasis = (hv + (hn - hv) * t).coerceAtLeast(1f)
        val huelleBasis = Statistics.interpolateBounds(zustand.huelleVon, zustand.huelleNach, t.toDouble())
        // Envelope of the neighbor in swipe direction, blended in with the finger
        val huelleZiel = if (v > 0) nachbarn.huelleNach else if (v < 0) nachbarn.huelleVor else null
        val hZiel = huelleZiel?.let { heightForHull(it) }
        val huelle = if (huelleZiel != null) Statistics.interpolateBounds(huelleBasis, huelleZiel, p) else huelleBasis
        val hJetzt = if (hZiel != null) (hBasis + (hZiel - hBasis) * p.toFloat()).coerceAtLeast(1f) else hBasis
        val sJetzt = scaleFor(huelle, hJetzt)
        // Content of a circle that exists only in the neighboring period is built at its target size
        val sNachbarNach = nachbarn.huelleNach?.let { scaleFor(it, heightForHull(it)) } ?: 1f
        val sNachbarVor = nachbarn.huelleVor?.let { scaleFor(it, heightForHull(it)) } ?: 1f
        val platziert = messbare.mapIndexed { i, m ->
            val k = kinder[i]
            val u = k.u
            // The content is built at the target size and is only scaled and moved
            val d = when {
                u?.nach != null -> u.nach!!.r * sNach * 2
                u?.von != null -> u.von!!.r * sVon * 2
                k.nach != null -> k.nach.r * sNachbarNach * 2
                else -> k.vor!!.r * sNachbarVor * 2
            }.roundToInt().coerceAtLeast(1)
            val basis = u?.bei(t.toDouble())?.takeIf { it.r > 1e-6 }
            val b = if (v == 0.0) basis else Statistics.shiftedSeries(basis, if (v > 0) k.nach else k.vor, p)
            val cx = w / 2f + ((b?.x ?: 0.0) - huelle.mitteX).toFloat() * sJetzt
            val cy = hJetzt / 2f + ((b?.y ?: 0.0) - huelle.mitteY).toFloat() * sJetzt
            val s = if (b == null) 0f else ((b.r * sJetzt * 2) / d).toFloat()
            Triple(m.measure(Constraints.fixed(d, d)), Offset(cx - d / 2f, cy - d / 2f), s)
        }
        layout(w, hJetzt.roundToInt()) {
            platziert.forEach { (pl, lage, s) ->
                pl.placeWithLayer(0, 0) {
                    translationX = lage.x; translationY = lage.y
                    scaleX = s; scaleY = s
                }
            }
        }
    }
}

@Composable
private fun CircleContent(
    k: Kind,
    z: BlasenZustand,
    nachbarn: Nachbarn,
    versatz: () -> Float,
    label: (Statistics.Node) -> String,
    onTap: (Statistics.Node) -> Unit,
) {
    val node = k.knoten
    val c = z.farben[k.id] ?: nachbarn.farben[k.id] ?: StatColors.forId(k.id)
    // Amounts as text: in the shown period (before/after during a running switch) and in the neighboring periods
    val tapNach = maskedCompactEuro((k.u?.nach ?: k.u?.von ?: k.nach ?: k.vor!!).node.amount)
    val tapVon = k.u?.von?.let { maskedCompactEuro(it.node.amount) } ?: tapNach
    val basisText = k.u?.nach?.let { maskedCompactEuro(it.node.amount) }
    val vorText = k.vor?.let { maskedCompactEuro(it.node.amount) }
    val nachText = k.nach?.let { maskedCompactEuro(it.node.amount) }
    // Dropped circles can no longer be tapped
    val tippen = k.u?.nach?.let { n -> Modifier.clickable { onTap(n.node) } } ?: Modifier
    // Numbers cross-fade, they do not count up: up to halfway the old amount, after that the new one, faded out
    // in between. If the circle exists on only one side, its amount is shown there without a fade.
    val zeigt by remember(k, z) {
        derivedStateOf {
            val s = versatz()
            if (s != 0f) {
                val ziel = if (s > 0) nachText else vorText
                if (abs(s) < 0.5f) basisText ?: ziel ?: tapNach else ziel ?: basisText ?: tapNach
            } else if (z.t.value < 0.5f) tapVon else tapNach
        }
    }
    val blende: () -> Float = {
        val s = versatz()
        val p: Float
        val a: String?
        val b: String?
        if (s != 0f) { p = abs(s); a = basisText; b = if (s > 0) nachText else vorText } else { p = z.t.value; a = tapVon; b = tapNach }
        if (a == null || b == null || a == b) 1f else abs(2f * p - 1f).coerceIn(0f, 1f)
    }
    BoxWithConstraints(Modifier.clip(CircleShape).background(c).then(tippen)) {
        val r = maxWidth / 2
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val big = r.value >= 44
            // Inner margin by size: text stays within the circle's chord and is made smaller rather than cut off
            val rand = (r * 0.2f).coerceAtLeast(5.dp)
            if (r.value >= 26) {
                ShrinkingText(
                    zeigt, color = contentColorOn(c),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = (if (big) 20 else 14).sp),
                    modifier = Modifier.padding(horizontal = rand).graphicsLayer { alpha = blende() },
                )
            }
            // Medium circles get a smaller label so that no circle remains unnamed
            if (r.value >= 30) {
                ShrinkingText(
                    label(node), color = contentColorOn(c),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = (if (big) 12 else 10).sp, lineHeight = (if (big) 16 else 12).sp),
                    modifier = Modifier.padding(horizontal = rand),
                )
            }
        }
    }
}

@Composable
private fun CategoryRow(color: Color, title: String, amount: Double, share: Double, delta: Double?, count: Int, logo: String?, invert: Boolean = false, onClick: (() -> Unit)?) {
    val signal = LocalSignal.current
    // The bar glides on a period switch; numbers cross-fade, they do not count up (since 0.81)
    val anteilAnim by animateFloatAsState(share.toFloat(), tween(500), label = "anteil")
    val anteilZeigt = if (anteilAnim == share.toFloat()) share else anteilAnim.toDouble()
    val blende = tween<Float>(350)
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (logo != null) InstrumentLogo(logo, title, size = 36) else Box(Modifier.size(28.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            NameText(title, style = MaterialTheme.typography.titleSmall)
            Crossfade(maskedEuro(amount) + (if (count > 0) "  " + S.bookingsCount(count) else ""), animationSpec = blende, label = "betrag") { text ->
                DotSeparatedText(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Share of the total as a bar in the category's color (like the bubble above)
            SituationBar((anteilZeigt / 100.0).coerceIn(0.0, 1.0), color, Modifier.padding(top = 6.dp))
        }
        Column(horizontalAlignment = Alignment.End) {
            Crossfade(share, animationSpec = blende, label = "anteilText") { a ->
                Text(Fmt.pct(a, 0), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            }
            Crossfade(delta, animationSpec = blende, label = "delta") { d ->
                if (d != null) {
                    // For expenses a rise is bad (red); multiplications are shown capped
                    val tone = signal.forChange(if (invert) -d else d)
                    val text = if (abs(d) > 999) "> " + Fmt.pct(999.0, 0) else Fmt.pct(abs(d), 0)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DirectionTriangle(d, width = 8.dp, color = tone)
                        Spacer(Modifier.width(4.dp))
                        Text(text, style = MaterialTheme.typography.labelSmall, color = tone, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        if (onClick != null) { Spacer(Modifier.width(10.dp)); ExpandArrow(false) }
    }
}

private fun Double.roundTo(d: Int): Double { val f = Math.pow(10.0, d.toDouble()); return (this * f).roundToInt() / f }
