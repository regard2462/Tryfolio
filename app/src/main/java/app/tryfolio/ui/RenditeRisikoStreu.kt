package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import app.tryfolio.AppState
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.HeatmapBeschriftung
import app.tryfolio.engine.Performanceanalyse
import app.tryfolio.engine.RisikoDiagramme
import app.tryfolio.engine.Runde14z
import app.tryfolio.i18n.S
import app.tryfolio.market.Portfolioverlauf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

// [0.73] Return-risk scatter plot of the positions: volatility horizontal, return per year vertical, dot size
// by weight in the portfolio; the portfolio and the benchmark index (MSCI World) as separate marks.

private val STREU_INDEX = Portfolioverlauf.MASSSTAEBE.first()
private const val JAHR_MS = 365L * 86_400_000L

private class StreuPunkt(val name: String, val label: String, val schwankung: Double, val rendite: Double, val gewicht: Double?, val art: Art, val zurueck: Boolean = false) {
    enum class Art { POSITION, DEPOT, INDEX }
}

private class StreuDaten(val punkte: List<StreuPunkt>, val fehlend: Int)

@Composable
internal fun ReturnRiskScatter(state: AppState, items: List<ValuedPosition>) {
    ExpandableSection("streuung-rendite-risiko", S.rsTitel, S.rsInfo(STREU_INDEX.name)) { ScatterContent(state, items) }
}

@Composable
private fun ScatterContent(state: AppState, items: List<ValuedPosition>) {
    val fremd = LocalFremdesDepot.current
    val valuation = portfolioValuation(state)
    val account = portfolioAccount(state)
    var jahre by rememberSaveable { mutableStateOf(3) }
    val gruppen = items.filter { !it.position.isDerivative && it.value > 0 }.groupBy { it.position.symbol }
        .map { (s, l) -> Triple(s, l.first().position.name, l.sumOf { it.value }) }.sortedByDescending { it.third }
    if (gruppen.size < 2) { EmptyState(S.rsLeer); return }
    ToolPeriodChoice(S.widgetZeitraum, listOf(1, 3, 5).map { S.toolYearsShort(it) to it }, jahre) { jahre = it }
    val schluessel = gruppen.joinToString("|") { it.first + ":" + it.third.toLong() } + "#" + jahre + "#" + account.transactions.size
    val daten by produceState<StreuDaten?>(null, schluessel) {
        value = null
        val jetzt = System.currentTimeMillis()
        val von = jetzt - jahre * JAHR_MS
        val reihen = coroutineScope { gruppen.map { g -> async { state.positionTotalReturn(g.first) } }.awaitAll() }
        val index = state.dailyCloses(STREU_INDEX.symbol)
        val depot = if (fremd != null) null else runCatching { portfolioValueSeries(state, valuation) }.getOrNull()
        value = withContext(Dispatchers.Default) {
            val gesamt = gruppen.sumOf { it.third }
            val punkte = ArrayList<StreuPunkt>()
            var fehlend = 0
            gruppen.forEachIndexed { i, g ->
                val rr = RisikoDiagramme.returnAndRisk(reihen[i].map { it.t to it.close }, von)
                if (rr == null) fehlend++
                else punkte += StreuPunkt(g.second, scatterPointName(g.first, g.second), rr.schwankung, rr.rendite, g.third / gesamt, StreuPunkt.Art.POSITION)
            }
            depot?.let { d ->
                Performanceanalyse.calculate(d, account.transactions, account.cash, von, jetzt, marktkurs = takeoverPrices(state, account.transactions))?.takeIf { it.risikoZahlenSichtbar }?.let { e ->
                    val v = e.volatilitaet
                    val r = e.ttwrorJahr
                    if (v != null && r != null) punkte += StreuPunkt(S.ptYourDepot, S.ptYourDepot, v, r, null, StreuPunkt.Art.DEPOT)
                }
            }
            // If the portfolio is younger than the period, its current mix, calculated back, stands as a mark
            if (fremd == null && punkte.none { it.art == StreuPunkt.Art.DEPOT }) {
                val mit = gruppen.indices.filter { i -> reihen[i].isNotEmpty() }
                val reihe = app.tryfolio.engine.Runde13b.blendedSeries(mit.map { i -> reihen[i].map { it.t to it.close } }, mit.map { i -> gruppen[i].third }, von)
                RisikoDiagramme.returnAndRisk(reihe, von)?.let { rr ->
                    punkte += StreuPunkt(S.ptYourDepot, S.ptYourDepot, rr.schwankung, rr.rendite, null, StreuPunkt.Art.DEPOT, zurueck = true)
                }
            }
            RisikoDiagramme.returnAndRisk(index.map { it.t to it.close }, von)?.let {
                punkte += StreuPunkt(STREU_INDEX.name, STREU_INDEX.name, it.schwankung, it.rendite, null, StreuPunkt.Art.INDEX)
            }
            StreuDaten(punkte, fehlend)
        }
    }
    val d = daten
    if (d == null) { EmptyState(S.toolLoading); return }
    if (d.punkte.count { it.art == StreuPunkt.Art.POSITION } < 2) { EmptyState(S.rsLeer); return }
    ScatterDiagram(d.punkte, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    if (d.fehlend > 0) EmptyState(S.rsWithoutHistory(d.fehlend))
}

// Tickers without exchange suffix and prefix, as in the correlation table; for a numeric ticker the name.
private fun scatterPointName(symbol: String, name: String) =
    HeatmapBeschriftung.displayLabel(symbol, name)?.removePrefix("^") ?: name

// Position of the drawing area: space on the left for the axis values, at the top for the axis title, at the bottom for values and title.
// innen: distance of the dots from the axes, so that a large bubble at zero does not lie on the axis values.
private class Rahmen(val groesse: Size, val links: Float, val oben: Float, val unten: Float, val xMax: Double, val yMin: Double, val yMax: Double, val innen: Float = 0f) {
    val breite get() = groesse.width - links
    val hoehe get() = groesse.height - oben - unten
    fun x(v: Double) = links + innen + (v / xMax).toFloat() * (breite - 2 * innen)
    fun y(v: Double) = oben + innen + ((yMax - v) / (yMax - yMin)).toFloat() * (hoehe - 2 * innen)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ScatterDiagram(punkte: List<StreuPunkt>, modifier: Modifier = Modifier) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val text = MaterialTheme.colorScheme.onSurface
    val akzent = MaterialTheme.colorScheme.primary
    val hintergrund = MaterialTheme.colorScheme.background
    val stil = MaterialTheme.typography.labelSmall.copy(color = grau)
    val beschriftung = MaterialTheme.typography.labelSmall.copy(color = text)
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    val sortiert = remember(punkte) { punkte.sortedWith(compareBy({ it.art != StreuPunkt.Art.POSITION }, { -(it.gewicht ?: 0.0) })) }
    val standard = sortiert.indexOfFirst { it.art == StreuPunkt.Art.DEPOT }.takeIf { it >= 0 } ?: 0
    var gewaehlt by remember(sortiert) { mutableStateOf<Int?>(null) }
    val gezeigt = sortiert[gewaehlt ?: standard]

    val xMax = (sortiert.maxOf { it.schwankung } * 1.1).coerceAtLeast(0.05)
    val yLo = minOf(0.0, sortiert.minOf { it.rendite }) * 1.1
    val yHi = maxOf(0.0, sortiert.maxOf { it.rendite }) * 1.1
    val spanne = (yHi - yLo).coerceAtLeast(0.1)
    val yMax = if (yHi - yLo < 0.1) yLo + spanne else yHi
    val yTicks = remember(yLo, yMax) { listOf(yMax, 0.0, yLo).distinctBy { Math.round(it * 1000) } }
    val yTexte = remember(yTicks, stil) { yTicks.map { messer.measure(Fmt.signedPct(it * 100, 0), stil) } }
    val xTicks = listOf(0.0, xMax / 2, xMax)
    val xTexte = remember(xMax, stil) { xTicks.map { messer.measure(Fmt.pct(it * 100, 0), stil) } }
    val links = yTexte.maxOf { it.size.width } + with(dichte) { 8.dp.toPx() }
    val kopf = with(dichte) { 16.dp.toPx() }
    val fuss = with(dichte) { 34.dp.toPx() }
    val rMin = with(dichte) { 7.dp.toPx() }
    val rMax = with(dichte) { 16.dp.toPx() }
    val rMarke = with(dichte) { 7.dp.toPx() }
    val wMax = sortiert.mapNotNull { it.gewicht }.maxOrNull()?.coerceAtLeast(1e-9) ?: 1.0
    val labels = remember(sortiert, beschriftung) { sortiert.map { messer.measure(it.label, beschriftung) } }
    val prioritaet = remember(sortiert) {
        val besondere = sortiert.indices.filter { sortiert[it].art != StreuPunkt.Art.POSITION }
        besondere + sortiert.indices.filter { sortiert[it].art == StreuPunkt.Art.POSITION }
    }

    fun frameOf(g: Size) = Rahmen(g, links, kopf, fuss, xMax, yLo, yMax, rMax)
    fun marksOf(r: Rahmen) = sortiert.mapIndexed { i, p ->
        val radius = if (p.gewicht == null) rMarke else rMin + (rMax - rMin) * sqrt(p.gewicht / wMax).toFloat()
        RisikoDiagramme.Marke(r.x(p.schwankung), r.y(p.rendite), radius, labels[i].size.width.toFloat() to labels[i].size.height.toFloat())
    }

    // Each position carries a name at the dot (fine line if it is further away). Where there is no space at all, there is
    // a number in the bubble and the name in the numbered list below.
    var breitePx by remember { mutableStateOf(0) }
    val hoehePx = with(dichte) { 260.dp.toPx() }
    val abstandPx = with(dichte) { 3.dp.toPx() }
    val fernPx = with(dichte) { listOf(10.dp.toPx(), 20.dp.toPx(), 32.dp.toPx(), 46.dp.toPx()) }
    val mk = remember(sortiert, breitePx, links, labels) { if (breitePx == 0) emptyList() else marksOf(frameOf(Size(breitePx.toFloat(), hoehePx))) }
    val plaetze = remember(mk) {
        if (mk.isEmpty()) emptyMap()
        else RisikoDiagramme.placeLabels(mk, prioritaet, RisikoDiagramme.Rechteck(links, kopf, breitePx.toFloat(), hoehePx - fuss), abstand = abstandPx, fern = fernPx)
    }
    val nummern = remember(mk, plaetze) {
        if (mk.isEmpty()) emptyMap()
        else Runde14z.markerNumbers(sortiert.indices.filter { sortiert[it].art == StreuPunkt.Art.POSITION }, plaetze.keys)
    }
    val nummerStil = MaterialTheme.typography.labelSmall.copy(color = text, fontSize = 9.sp)
    val nummerTexte = remember(nummern, nummerStil) { nummern.mapValues { (_, n) -> messer.measure(n.toString(), nummerStil) } }

    Column(modifier) {
        Text(gezeigt.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 4.dp))
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            ValueColumn(S.pvMetric("schwankung"), Fmt.pct(gezeigt.schwankung * 100, 1), text)
            ValueColumn(S.rsRendite, Fmt.signedPct(gezeigt.rendite * 100, 1), signal.forChange(gezeigt.rendite))
            ValueColumn(S.rskGewicht, gezeigt.gewicht?.let { Fmt.pct(it * 100, 1) } ?: "–", text)
        }
        Canvas(
            Modifier.fillMaxWidth().height(260.dp).onSizeChanged { breitePx = it.width }.pointerInput(sortiert, links) {
                detectTapGestures { p ->
                    gewaehlt = RisikoDiagramme.nextOne(marksOf(frameOf(size.toSize())), p.x, p.y, 22.dp.toPx())
                }
            },
        ) {
            val r = frameOf(size)
            val boden = size.height - fuss
            yTicks.forEachIndexed { i, tk ->
                drawLine(grau.copy(alpha = if (tk == 0.0) 0.45f else 0.15f), Offset(links, r.y(tk)), Offset(size.width, r.y(tk)), strokeWidth = 1.dp.toPx())
                val t = yTexte[i]
                drawText(t, topLeft = Offset(links - 4.dp.toPx() - t.size.width, (r.y(tk) - t.size.height / 2f).coerceIn(0f, boden - t.size.height)))
            }
            drawLine(grau.copy(alpha = 0.45f), Offset(links, boden), Offset(size.width, boden), strokeWidth = 1.dp.toPx())
            xTicks.forEachIndexed { i, tk ->
                val t = xTexte[i]
                drawText(t, topLeft = Offset((r.x(tk) - t.size.width / 2f).coerceIn(links, size.width - t.size.width), boden + 3.dp.toPx()))
            }
            val xt = messer.measure(S.toolVolatility, stil)
            drawText(xt, topLeft = Offset(size.width - xt.size.width, size.height - xt.size.height))
            drawText(messer.measure(S.rsRendite, stil), topLeft = Offset(links, 0f))

            if (mk.isEmpty()) return@Canvas
            // Large ones first, so that small dots are not covered
            val reihenfolge = sortiert.indices.sortedByDescending { mk[it].radius }
            for (i in reihenfolge) {
                val p = sortiert[i]
                val m = mk[i]
                val c = Offset(m.x, m.y)
                when (p.art) {
                    StreuPunkt.Art.POSITION -> {
                        val f = signal.forChange(p.rendite)
                        drawCircle(f.copy(alpha = 0.55f), m.radius, c)
                        drawCircle(f, m.radius, c, style = Stroke(1.dp.toPx()))
                    }
                    StreuPunkt.Art.DEPOT -> {
                        val d = Path().apply { moveTo(c.x, c.y - m.radius); lineTo(c.x + m.radius, c.y); lineTo(c.x, c.y + m.radius); lineTo(c.x - m.radius, c.y); close() }
                        drawPath(d, akzent)
                        drawPath(d, hintergrund, style = Stroke(1.dp.toPx()))
                    }
                    StreuPunkt.Art.INDEX -> {
                        drawCircle(hintergrund, m.radius, c)
                        drawCircle(text, m.radius, c, style = Stroke(2.dp.toPx()))
                    }
                }
                if (gewaehlt == i) drawCircle(text, m.radius + 3.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
            }
            // Number in the bubble where the name has no space
            nummerTexte.forEach { (i, t) -> drawText(t, topLeft = Offset(mk[i].x - t.size.width / 2f, mk[i].y - t.size.height / 2f)) }
            plaetze.forEach { (i, o) ->
                val m = mk[i]
                val lw = labels[i].size.width
                val lh = labels[i].size.height
                val nx = m.x.coerceIn(o.first, o.first + lw)
                val ny = m.y.coerceIn(o.second, o.second + lh)
                val dx = nx - m.x
                val dy = ny - m.y
                val dist = sqrt(dx * dx + dy * dy)
                if (dist > m.radius + 8.dp.toPx()) {
                    drawLine(grau.copy(alpha = 0.6f), Offset(m.x + dx / dist * m.radius, m.y + dy / dist * m.radius), Offset(nx, ny), strokeWidth = 1.dp.toPx())
                }
                drawText(labels[i], topLeft = Offset(o.first, o.second))
            }
        }
        // The portfolio (diamond) and the index (ring) often have no label in the chart because they overlap with
        // dots: the legend names them
        LegendBar(
            listOfNotNull(
                sortiert.firstOrNull { it.art == StreuPunkt.Art.DEPOT }?.let { LegendeEintrag(it.name, akzent, LegendeForm.RAUTE) },
                sortiert.firstOrNull { it.art == StreuPunkt.Art.INDEX }?.let { LegendeEintrag(it.name, text, LegendeForm.PUNKT) },
            ),
            Modifier.padding(top = 6.dp), MaterialTheme.typography.labelSmall,
        )
        if (nummern.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            nummern.entries.sortedBy { it.value }.forEach { (i, n) ->
                Text("$n  ${sortiert[i].name}", style = MaterialTheme.typography.labelSmall, color = grau)
            }
        }
        if (sortiert.any { it.art == StreuPunkt.Art.DEPOT && it.zurueck }) {
            Text(app.tryfolio.i18n.Runde13bTexte.t("rs.zurueck"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun ValueColumn(label: String, wert: String, farbe: androidx.compose.ui.graphics.Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        Text(wert, style = MaterialTheme.typography.bodyMedium, color = farbe, maxLines = 1, softWrap = false)
    }
}
