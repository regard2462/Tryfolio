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
import app.tryfolio.plattform.horizontalScrollMaus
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
    // Aus der gemeinsamen Kategorienpalette, ohne Gruen/Rot-Signalfarben.
    // Jede Kategorie und Unterkategorie erhaelt eine klar unterscheidbare Farbe.
    val income: Color get() = Kategorie.farben[3]
    val expenses: Color get() = Kategorie.farben[2]
    val investments: Color get() = Kategorie.farben[0]

    fun forId(id: String, index: Int = 0): Color = when (id) {
        "INCOME" -> Kategorie.farben[3]       // Tuerkis
        "EXPENSES" -> Kategorie.farben[2]     // Lavendel
        "INVESTMENTS" -> Kategorie.farben[0]  // Blau
        // Einnahmen-Unterkategorien (SALES, DEPOSITS, EARNINGS, REFUNDS, TAX_REFUNDS)
        "SALES" -> Kategorie.farben[2]        // Lavendel
        "DEPOSITS" -> Kategorie.farben[3]     // Tuerkis
        "EARNINGS" -> Kategorie.farben[1]     // Ocker
        "REFUNDS" -> Kategorie.farben[0]      // Blau
        "TAX_REFUNDS" -> Kategorie.farben[4]  // Rosa
        // Ertraege-Unterkategorien
        "DIVIDENDS" -> Kategorie.farben[1]    // Ocker
        "INTEREST" -> Kategorie.farben[0]     // Blau
        // Ausgaben-Unterkategorien (FEES, TAXES, WITHDRAWALS)
        "FEES" -> Kategorie.farben[2]         // Lavendel
        "TAXES" -> Kategorie.farben[1]        // Ocker
        "WITHDRAWALS" -> Kategorie.farben[3]  // Tuerkis
        // Investments-Unterkategorien (PURCHASES, PLANS)
        "PURCHASES" -> Kategorie.farben[0]    // Blau
        "PLANS" -> Kategorie.farben[1]        // Ocker
        else -> if (id.startsWith("SEC:")) Kategorie.farbe(index) else Kategorie.farbe(index + 6)
    }

    // Unterschiedliche Palettenfarbe je Rang innerhalb einer Ebene
    fun shade(base: Color, index: Int): Color = Kategorie.farbe(index)
}

// Statistik je Zeitraum mit Blasen nach Betrag, aufschluesselbar bis zum einzelnen Wertpapier, und Vergleich
// mit dem Vorzeitraum. Der Zeitraum ist ein Index: Pille antippen oder ueber den Kreisen waagerecht wischen
// (links = naechster, rechts = vorheriger). Beim Wechsel bewegt sich die Seite nicht, die Kreise gleiten, wachsen
// oder schrumpfen, Zahlen und Balken darunter blenden weich ueber (seit 0.80).
// Eingebettet im Cash-Reiter (seit 5.91): mit Ueberschrift als Abschnitt und ohne eigene Liste, weil sie in der
// Liste des Reiters steht.
@Composable
fun StatistikEingebettet(state: AppState, onOpen: (String) -> Unit) =
    StatisticsContent(state, onOpen, Modifier, eingebettet = true)

// Zustand der Wischgeste ueber den Kreisen (seit 0.81): versatz ist der Anteil der Breite, um den der Finger die
// Kreise Richtung naechster (positiv) oder vorheriger Zeitraum (negativ) gezogen hat. Er ist wie die Pager-Position
// des Profilbilds ein Fortschritt zwischen zwei Zustaenden: Kreise, Zahlen und die Pille der Leiste lesen ihn und
// gehen ineinander ueber. Beim Loslassen laeuft er auf 0 (zurueck) oder +-1 (Wechsel) aus.
@Stable
internal class WischSteuerung {
    val versatz = mutableFloatStateOf(0f)
    var job: Job? = null
    // Gesetzt, solange ein per Wischen abgeschlossener Wechsel frisch ist: die Kreise stehen dann schon am Ziel
    var abgeschlossen = false

    fun abbrechen() { job?.cancel(); job = null; versatz.floatValue = 0f; abgeschlossen = false }
}

// Waagerechte Wischgeste fuer den Zeitraumwechsel. draggable verbraucht nur waagerechte Bewegung, senkrechtes
// Scrollen der Seite ueber den Kreisen bleibt frei. Die Bewegung haengt direkt am Finger; beim Loslassen laeuft sie
// mit Strecke und Schwung zu Ende (Statistics.wischSchritte) oder federt zurueck.
// Wie viel Fortschritt eine Fingerbreite bringt: 2,4 heisst, gut zwei Fuenftel der Breite wechseln schon den ganzen Zeitraum
private const val WISCH_FAKTOR = 2.4f

@Composable
private fun zeitraumWischen(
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
    // Seit 0.84: Erreicht der Versatz 1, rueckt der Zeitraum mitten in der Geste weiter (Statistics.ziehen), der Rest
    // des Versatzes bleibt. So laeuft ein langer Wisch ueber mehrere Zeitraeume, Pille und Kreise folgen dem Finger.
    // Zeitraum beim Beginn der Geste: ein Wisch rueckt hoechstens einen Zeitraum weiter, auch mit viel Schwung (0.84)
    val beginn = remember { intArrayOf(-1) }
    fun anwenden(rohRelativ: Double) {
        val b = if (beginn[0] >= 0) beginn[0] else lies()
        val roh = ((lies() - b) + rohRelativ).coerceIn(-1.0, 1.0) - (lies() - b)
        val z = Statistics.ziehen(lies(), roh, gesamt)
        if (z.index != lies()) rueckeZu(z.index)
        steuerung.versatz.floatValue = z.versatz.toFloat()
    }
    val zustand = rememberDraggableState { dx ->
        // Empfindlicher: Eine kurze Fingerbewegung laesst die ganze Animation zwischen zwei Zeitraeumen ablaufen (22.11.)
        anwenden((steuerung.versatz.floatValue - dx * WISCH_FAKTOR / breite[0].coerceAtLeast(1f)).toDouble())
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
                val richtung = Statistics.wischSchritte(von.toDouble(), tempo.toDouble(), start, gesamt).coerceIn(b - 1 - start, b + 1 - start)
                steuerung.job = scope.launch {
                    // Ziel ist der Versatz gegen den Zeitraum beim Loslassen; was schon weitergerueckt ist, zieht ab
                    animate(von, richtung.toFloat(), tempo, spring(dampingRatio = 1f, stiffness = 380f)) { w, _ ->
                        anwenden((w - (lies() - start)).toDouble())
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
    ProvideBetraegeVerdeckt(state) { StatistikInhalt(state, onOpen, modifier, seite, onSeite, eingebettet) }

@Composable
private fun StatistikInhalt(state: AppState, onOpen: (String) -> Unit, modifier: Modifier, seite: Int?, onSeite: (Int) -> Unit, eingebettet: Boolean) {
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
    // Die weisse Pille gleitet zum gewaehlten Zeitraum, die Leiste rollt mit (seit 5.92)
    val stand = remember { Animatable(aktiv.toFloat()) }
    LaunchedEffect(aktiv) { stand.animateTo(aktiv.toFloat(), spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow)) }
    val steuerung = remember { WischSteuerung() }
    // Wechsel nach dem Wischen: Pille, Zeitraum und Versatz im selben Schritt, damit nichts springt
    // Zeitraum weiterrücken mitten im Wischen: Pille, Zeitraum und Versatz im selben Schritt, damit nichts springt.
    // snapTo laeuft sofort (UNDISPATCHED), der Versatz wird gleich danach um den Schritt verringert.
    val szope = rememberCoroutineScope()
    val rueckeZu: (Int) -> Unit = { neu ->
        steuerung.abgeschlossen = true
        szope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { stand.snapTo(neu.toFloat()) }
        index = neu
    }
    LaunchedEffect(aktiv) { steuerung.abgeschlossen = false }
    val wischen = zeitraumWischen(steuerung, { index.coerceIn(0, (periods.size - 1).coerceAtLeast(0)) }, periods.size, rueckeZu) { }

    Column(Modifier.fillMaxWidth().then(modifier)) {
        if (eingebettet) SectionHeader(S.statistics)
        else Text(S.statistics, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 8.dp))
        // Zeitraum: Monate, dann Jahr und Gesamt
        MitlaufendeReiter(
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
        ) { i -> steuerung.abbrechen(); index = i }
        val vorige = periods.getOrNull(aktiv - 1)
        val naechste = periods.getOrNull(aktiv + 1)
        if (eingebettet) PeriodPage(account.transactions, periods[aktiv], months, onOpen, eingebettet, wischen, vorige, naechste, steuerung)
        else Box(Modifier.weight(1f, fill = false)) { PeriodPage(account.transactions, periods[aktiv], months, onOpen, eingebettet, wischen, vorige, naechste, steuerung) }
    }
}

// Knoten am Pfad, null wenn ein Schritt in diesem Baum fehlt
private fun knotenAmPfad(root: Statistics.Node, path: List<String>): Statistics.Node? =
    path.fold(root as Statistics.Node?) { node, id -> node?.children?.firstOrNull { it.id == id } }

// Knoten, die ein Zeitraum auf dem Wunschpfad als Kreise zeigt (der Pfad wird auf das gekuerzt, was er kennt)
private fun kreiseAmPfad(root: Statistics.Node, wunsch: List<String>): List<Statistics.Node> {
    val k = knotenAmPfad(root, gueltigerPfad(root, wunsch)) ?: root
    return k.children.ifEmpty { listOf(k) }
}

// Laengster Teil des Pfads, den der Baum dieses Zeitraums kennt. So bleibt die Unterebene beim Zeitraumwechsel
// stehen, soweit es sie dort gibt.
private fun gueltigerPfad(root: Statistics.Node, wunsch: List<String>): List<String> {
    var knoten = root
    val aus = mutableListOf<String>()
    for (id in wunsch) {
        knoten = knoten.children.firstOrNull { it.id == id } ?: break
        aus += id
    }
    return aus
}

// Zeile, die beim Zeitraumwechsel neu dazukommt, wachsen ein; beim ersten Aufbau erscheint alles sofort.
@Composable
private fun Einblenden(animiert: Boolean, inhalt: @Composable () -> Unit) {
    val sichtbar = remember { MutableTransitionState(!animiert).apply { targetState = true } }
    AnimatedVisibility(sichtbar, enter = fadeIn(tween(350)) + expandVertically(tween(350))) { inhalt() }
}

// Der Pfad durch die Blasen bleibt ueber Zeitraumwechsel hinweg erhalten, soweit der Baum ihn kennt.
@Composable
private fun PeriodPage(
    transactions: List<app.tryfolio.data.Transaction>,
    period: Statistics.Period,
    months: List<YearMonth>,
    onOpen: (String) -> Unit,
    // Ohne eigene Liste, wenn die Seite in einer anderen Liste steht (Cash-Reiter)
    eingebettet: Boolean = false,
    // Wischgeste fuer den Zeitraumwechsel, nur ueber der Kreisflaeche
    wischen: Modifier = Modifier,
    // Nachbarzeitraeume und Zustand der Wischgeste: die Kreise gehen mit dem Finger in deren Werte ueber
    vorige: Statistics.Period? = null,
    naechste: Statistics.Period? = null,
    steuerung: WischSteuerung? = null,
) {
    var wunsch by remember { mutableStateOf(listOf<String>()) }
    val aufgebaut = remember { booleanArrayOf(false) }
    LaunchedEffect(Unit) { aufgebaut[0] = true }

    val root = remember(transactions, period, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) { Statistics.tree(transactions, period) }
    val prevRoot = remember(transactions, period, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) { Statistics.previous(period)?.let { Statistics.tree(transactions, it) } }
    val path = remember(root, wunsch) { gueltigerPfad(root, wunsch) }
    val current = remember(root, path) { knotenAmPfad(root, path) ?: root }
    val prevCurrent = remember(prevRoot, path) { prevRoot?.let { knotenAmPfad(it, path) } }
    // Kreise der Nachbarzeitraeume auf dem gleichen Pfad, wie sie nach dem Wechsel dastehen. Der vorherige Zeitraum
    // des Vergleichs ist meist derselbe und wird nicht zweimal berechnet.
    val rootVor = remember(transactions, vorige, prevRoot, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) {
        if (vorige != null && vorige == Statistics.previous(period)) prevRoot else vorige?.let { Statistics.tree(transactions, it) }
    }
    val rootNach = remember(transactions, naechste, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) { naechste?.let { Statistics.tree(transactions, it) } }
    val kreiseVor = remember(rootVor, wunsch) { rootVor?.let { kreiseAmPfad(it, wunsch) } }
    val kreiseNach = remember(rootNach, wunsch) { rootNach?.let { kreiseAmPfad(it, wunsch) } }

    fun label(node: Statistics.Node): String = if (node.id.startsWith("SEC:")) node.name else S.statNode(node.id)
    fun colorOf(node: Statistics.Node, index: Int): Color = StatColors.forId(node.id, index)

    // Die Teile der Seite; sie stehen in der eigenen Liste oder eingebettet untereinander
    val blasen: @Composable () -> Unit = {
        if (path.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScrollMaus(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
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
            // Auch ohne Betraege geht das Wischen, sonst gaebe es aus einem leeren Zeitraum nur die Pillen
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
            add(Triple(S.netCashflow, verdecktEuro(net), if (net >= 0) LocalSignal.current.up else LocalSignal.current.down))
            add(Triple(S.investRate, Fmt.pct(rate, 0), null))
            if (monthsIn > 1) add(Triple(S.averagePerMonth, (if (LocalBetraegeVerdeckt.current) verdeckterBetrag() else Fmt.compactEuro(root.amount / monthsIn)), null))
        }
        StatKarten(karten, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp))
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
        Einblenden(aufgebaut[0]) {
            MitTrenner(i > 0) {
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
            // Ohne Betraege weder Kennzahlen noch eine leere Kategorienliste. Die Hoehe gleitet, wenn Zeilen dazukommen.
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
        modifier = Modifier.padding(horizontal = 2.dp).textKnopf(onClick = onClick),
    )
}

// Titel und Wert bleiben einzeilig und werden bei Bedarf kleiner, statt mitten im Wort umzubrechen (seit 5.92).
@Composable
private fun StatCard(title: String, value: String, color: Color?, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(Radius.card)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 12.dp, vertical = 14.dp)) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        Spacer(Modifier.height(6.dp))
        // Wert und Farbe blenden beim Zeitraumwechsel ueber
        Crossfade(value to (color ?: MaterialTheme.colorScheme.onSurface), animationSpec = tween(350), label = "kachel") { (w, c) ->
            Text(w, style = MaterialTheme.typography.titleSmall, color = c, maxLines = 1, softWrap = false)
        }
    }
}

// Kacheln nebeneinander, wenn jeder Titel und Wert in voller Groesse in seine Spalte passt, sonst untereinander
// ueber die volle Breite. So bleibt die Schrift immer gleich gross.
@Composable
private fun StatKarten(karten: List<Triple<String, String, Color?>>, modifier: Modifier) {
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
            // Gleich hohe Kacheln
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

/// Zustand der laufenden Kreisanimation: Zuordnung alter und neuer Kreise, Umschlag beider Packungen, Farben je
// Kennung und der Fortschritt t (0 = alter Zeitraum, 1 = neuer).
private class BlasenZustand(
    val liste: List<Statistics.Uebergang>,
    val ziel: List<Statistics.Bubble>,
    val huelleVon: Statistics.Huelle,
    val huelleNach: Statistics.Huelle,
    val farben: Map<String, Color>,
    val t: Animatable<Float, AnimationVector1D>,
) {
    // Was gerade zu sehen ist; Ausgangspunkt, falls mitten in der Animation schon der naechste Wechsel kommt
    fun jetzt(): List<Statistics.Bubble> = liste.map { it.bei(t.value.toDouble()) }.filter { it.r > 0.001 }
}

// Packungen der beiden Nachbarzeitraeume, an der Folge der gezeigten Packung verankert, mit Umschlag und Farben.
// Die Wischgeste mischt die gezeigten Kreise anteilig mit diesen.
private class Nachbarn(
    val vor: List<Statistics.Bubble>,
    val nach: List<Statistics.Bubble>,
    val huelleVor: Statistics.Huelle?,
    val huelleNach: Statistics.Huelle?,
    val farben: Map<String, Color>,
)

// Ein Kreis des Felds: Uebergang des gezeigten Zeitraums (null, wenn es ihn dort nicht gibt) und seine Lage im
// vorherigen und im naechsten Zeitraum (null, wenn es ihn dort nicht gibt).
private class Kind(val id: String, val u: Statistics.Uebergang?, val vor: Statistics.Bubble?, val nach: Statistics.Bubble?) {
    val knoten: Statistics.Node get() = (u?.nach ?: u?.von ?: nach ?: vor!!).node
}

private class BlasenHalter {
    var aktuell: BlasenZustand? = null
    var nachbarn: Nachbarn? = null
}

// Blasen nach Betrag in Kreispackung. Wechselt die Knotenliste, gleiten Lage und Groesse der gleichen Kreise zur neuen
// Packung, neue wachsen aus dem Nichts, wegfallende schrumpfen auf null. Die Packung wird einmal je Liste berechnet,
// die Animation laeuft ueber Layout- und Layer-Phase (graphicsLayer), ohne jedes Bild neu zusammenzusetzen.
// Beim Wischen (seit 0.81) haengt dieselbe Bewegung am Finger: Der Versatz der Steuerung ist der Fortschritt zwischen
// den Kreisen des gezeigten Zeitraums und denen des Nachbarn in Wischrichtung (Kreise wachsen, schrumpfen und wandern
// anteilig, Betraege blenden ueber). Hat die Wischbewegung den Wechsel abgeschlossen, steht die neue Packung schon da.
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
    // Ankern an der vorigen Folge, damit gleiche Kennungen aehnlich liegen
    val ziel = remember(nodes) { Statistics.pack(nodes, reihenfolge = halter.aktuell?.ziel?.map { it.node.id }.orEmpty()) }
    if (ziel.isEmpty()) return
    val aus = steuerung?.abgeschlossen == true
    val zustand = remember(ziel) {
        // Nach einem Wechsel per Wischen stehen die Kreise bereits am Ziel: ohne eigene Animation
        val fertigAm = aus && halter.nachbarn?.let { it.nach == ziel || it.vor == ziel } == true
        val alt = if (fertigAm) ziel else halter.aktuell?.jetzt().orEmpty()
        val huelleZiel = Statistics.huelle(ziel)!!
        val farbeNeu = ziel.associate { it.node.id to color(it.node, nodes.indexOf(it.node)) }
        val farbeAlt = halter.aktuell?.farben.orEmpty().filterKeys { k -> alt.any { it.node.id == k } }
        BlasenZustand(
            liste = Statistics.uebergang(alt, ziel), ziel = ziel,
            huelleVon = Statistics.huelle(alt) ?: huelleZiel, huelleNach = huelleZiel,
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
        Nachbarn(vor, nach, Statistics.huelle(vor), Statistics.huelle(nach), farben).also { halter.nachbarn = it }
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
        content = { kinder.forEach { k -> key(k.id) { KreisInhalt(k, zustand, nachbarn, versatz, label, onTap) } } },
        modifier = modifier,
    ) { messbare, constraints ->
        val w = constraints.maxWidth
        val t = zustand.t.value
        val v = versatz().toDouble()
        val p = abs(v)
        // Hoehe folgt dem Seitenverhaeltnis der Huelle und gleitet zwischen alter und neuer
        fun hoeheFuer(h: Statistics.Huelle) = (w * (h.hoehe / h.breite)).toFloat().coerceIn(hMin, hMax)
        fun skala(h: Statistics.Huelle, hoehe: Float) = minOf(w / h.breite, hoehe / h.hoehe).toFloat()
        val hv = hoeheFuer(zustand.huelleVon); val hn = hoeheFuer(zustand.huelleNach)
        val sNach = skala(zustand.huelleNach, hn); val sVon = skala(zustand.huelleVon, hv)
        val hBasis = (hv + (hn - hv) * t).coerceAtLeast(1f)
        val huelleBasis = Statistics.mische(zustand.huelleVon, zustand.huelleNach, t.toDouble())
        // Huelle des Nachbarn in Wischrichtung, mit dem Finger eingemischt
        val huelleZiel = if (v > 0) nachbarn.huelleNach else if (v < 0) nachbarn.huelleVor else null
        val hZiel = huelleZiel?.let { hoeheFuer(it) }
        val huelle = if (huelleZiel != null) Statistics.mische(huelleBasis, huelleZiel, p) else huelleBasis
        val hJetzt = if (hZiel != null) (hBasis + (hZiel - hBasis) * p.toFloat()).coerceAtLeast(1f) else hBasis
        val sJetzt = skala(huelle, hJetzt)
        // Inhalt eines Kreises, den es nur im Nachbarzeitraum gibt, wird in dessen Zielgroesse aufgebaut
        val sNachbarNach = nachbarn.huelleNach?.let { skala(it, hoeheFuer(it)) } ?: 1f
        val sNachbarVor = nachbarn.huelleVor?.let { skala(it, hoeheFuer(it)) } ?: 1f
        val platziert = messbare.mapIndexed { i, m ->
            val k = kinder[i]
            val u = k.u
            // Der Inhalt ist in der Zielgroesse aufgebaut und wird nur skaliert und verschoben
            val d = when {
                u?.nach != null -> u.nach!!.r * sNach * 2
                u?.von != null -> u.von!!.r * sVon * 2
                k.nach != null -> k.nach.r * sNachbarNach * 2
                else -> k.vor!!.r * sNachbarVor * 2
            }.roundToInt().coerceAtLeast(1)
            val basis = u?.bei(t.toDouble())?.takeIf { it.r > 1e-6 }
            val b = if (v == 0.0) basis else Statistics.versetzt(basis, if (v > 0) k.nach else k.vor, p)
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
private fun KreisInhalt(
    k: Kind,
    z: BlasenZustand,
    nachbarn: Nachbarn,
    versatz: () -> Float,
    label: (Statistics.Node) -> String,
    onTap: (Statistics.Node) -> Unit,
) {
    val node = k.knoten
    val c = z.farben[k.id] ?: nachbarn.farben[k.id] ?: StatColors.forId(k.id)
    // Betraege als Text: im gezeigten Zeitraum (vorher/nachher bei laufendem Wechsel) und in den Nachbarzeitraeumen
    val tapNach = verdecktCompactEuro((k.u?.nach ?: k.u?.von ?: k.nach ?: k.vor!!).node.amount)
    val tapVon = k.u?.von?.let { verdecktCompactEuro(it.node.amount) } ?: tapNach
    val basisText = k.u?.nach?.let { verdecktCompactEuro(it.node.amount) }
    val vorText = k.vor?.let { verdecktCompactEuro(it.node.amount) }
    val nachText = k.nach?.let { verdecktCompactEuro(it.node.amount) }
    // Wegfallende Kreise sind nicht mehr antippbar
    val tippen = k.u?.nach?.let { n -> Modifier.clickable { onTap(n.node) } } ?: Modifier
    // Zahlen blenden ueber, sie zaehlen nicht hoch: bis zur Haelfte des Wegs der alte Betrag, danach der neue, dazwischen
    // ausgeblendet. Gibt es den Kreis nur auf einer Seite, steht dort sein Betrag ohne Blende.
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
            // Innenrand nach Groesse: Text bleibt innerhalb der Kreissehne und wird eher kleiner als abgeschnitten
            val rand = (r * 0.2f).coerceAtLeast(5.dp)
            if (r.value >= 26) {
                SchrumpfText(
                    zeigt, color = aufFarbe(c),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = (if (big) 20 else 14).sp),
                    modifier = Modifier.padding(horizontal = rand).graphicsLayer { alpha = blende() },
                )
            }
            // Mittlere Kreise bekommen die Beschriftung kleiner, damit kein Kreis namenlos bleibt
            if (r.value >= 30) {
                SchrumpfText(
                    label(node), color = aufFarbe(c),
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
    // Der Balken gleitet beim Zeitraumwechsel; Zahlen blenden ueber, sie zaehlen nicht hoch (seit 0.81)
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
            NamenText(title, style = MaterialTheme.typography.titleSmall)
            Crossfade(verdecktEuro(amount) + (if (count > 0) "  " + S.bookingsCount(count) else ""), animationSpec = blende, label = "betrag") { text ->
                PunktText(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Anteil an der Summe als Balken in der Farbe der Kategorie (wie die Blase darueber)
            LageBalken((anteilZeigt / 100.0).coerceIn(0.0, 1.0), color, Modifier.padding(top = 6.dp))
        }
        Column(horizontalAlignment = Alignment.End) {
            Crossfade(share, animationSpec = blende, label = "anteilText") { a ->
                Text(Fmt.pct(a, 0), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            }
            Crossfade(delta, animationSpec = blende, label = "delta") { d ->
                if (d != null) {
                    // Bei Ausgaben ist ein Anstieg schlecht (rot); Vervielfachungen werden gedeckelt angezeigt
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
        if (onClick != null) { Spacer(Modifier.width(10.dp)); AufklappPfeil(false) }
    }
}

private fun Double.roundTo(d: Int): Double { val f = Math.pow(10.0, d.toDouble()); return (this * f).roundToInt() / f }
