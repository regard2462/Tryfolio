package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import app.tryfolio.engine.ChartEreignisse
import app.tryfolio.engine.Kursspanne
import app.tryfolio.engine.PreisSkala
import app.tryfolio.i18n.LogSkalaTexte
import app.tryfolio.engine.Handelspausen
import app.tryfolio.engine.TagesAchse
import app.tryfolio.engine.Ticks
import app.tryfolio.i18n.S
import kotlin.math.abs

// Position of a point on the time axis. With domain (the day's trading window) the point is placed by its time of day,
// without domain evenly spread. startFraction lets the line begin later (portfolio curve from the first purchase).
private fun xAt(candles: List<Candle>, i: Int, width: Float, startFraction: Float, domain: TagesAchse?): Float {
    val n = candles.size
    if (domain != null && domain.second > domain.first) {
        return domain.shareOf(candles[i].t) * width * (1f - RAND_RECHTS)
    }
    // The line ends with some distance before the right edge, also on the day view (market close)
    val ende = width * (1f - RAND_RECHTS)
    val x0 = width * startFraction.coerceIn(0f, 0.9f)
    return if (n == 1) ende else x0 + (ende - x0) * i / (n - 1).toFloat()
}

// Share of the width the line leaves free on the right.
private const val RAND_RECHTS = 0.07f

internal fun xPositions(candles: List<Candle>, width: Float, startFraction: Float, domain: TagesAchse?): FloatArray =
    FloatArray(candles.size) { xAt(candles, it, width, startFraction, domain) }

// Time axis of the day chart from the first price of the day to the end of the trading window. The axis does not depend on the
// time of composition, otherwise every point under the finger would shift with every frame and dragging would break off.
// If the prices lie entirely outside the window (Yahoo already reports the next trading day), the points are
// spread evenly.
// [29.11.] With jetzt (time of composition) the axis of a finished trading day (window over, market closed, weekend) ends at the last price
// instead of the window end (1 a.m. for US stocks): the line then fills the width. While the window is running it stays at the window end;
// the axis changes only once, when the window expires. Without jetzt (0) the window end always applies.
fun dayAxis(range: Range, dayStart: Long, dayEnd: Long, candles: List<Candle>, jetzt: Long = 0L, symbol: String? = null): TagesAchse? {
    if (range != Range.D1 || dayStart <= 0L || dayEnd <= dayStart || candles.size < 2) return null
    if (candles.last().t < dayStart || candles.first().t > dayEnd) return null
    val start = maxOf(dayStart, candles.first().t)
    // [0.86] Lunch breaks of the exchange (Tokyo, Hong Kong, Shanghai, Singapore ...) take up no width
    val boerse = Handelspausen.tradingPauses(symbol, start, dayEnd, candles)
    // [0.88] plus the gaps without volume between two prices (home market closed, German venues not yet open)
    val pausen = (boerse + Handelspausen.dataGaps(candles, start, dayEnd, boerse)).sortedBy { it.first }
    val ohnePause = TagesAchse(start, dayEnd, pausen)
    // Last contiguous section with at least two prices (gaps measured without break time); individual stragglers after it are at the right edge (xAt limits them)
    val ende = if (jetzt > dayEnd) {
        val a = Ticks.comexSections(candles.map { ohnePause.compressTime(it.t) }).lastOrNull { candles[it.last].t > candles[it.first].t }
        minOf(candles[(a?.last ?: candles.lastIndex)].t, dayEnd)
    } else dayEnd
    if (ende <= start) return null
    return TagesAchse(start, ende, pausen.filter { it.second <= ende })
}

// Index of the point whose x position is closest to x (xs ascending); -1 without points.
internal fun nearestX(xs: FloatArray, x: Float): Int {
    val n = xs.size
    if (n == 0) return -1
    var lo = 0
    var hi = n
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (xs[mid] < x) lo = mid + 1 else hi = mid
    }
    if (lo == n) return n - 1
    if (lo == 0) return 0
    return if (x - xs[lo - 1] <= xs[lo] - x) lo - 1 else lo
}

// Index of the point closest in time to t (points sorted by time); -1 without points.
internal fun nearestIndex(candles: List<Candle>, t: Long): Int {
    val n = candles.size
    if (n == 0) return -1
    var lo = 0
    var hi = n
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (candles[mid].t < t) lo = mid + 1 else hi = mid
    }
    if (lo == n) return n - 1
    if (lo == 0) return 0
    return if (t - candles[lo - 1].t <= candles[lo].t - t) lo - 1 else lo
}

// Gap between two prices in the day chart from which the line is drawn as a step.
private const val LUECKE_MS = 20 * 60_000L

// Remembers the x positions of the points as long as data, width and axis stay the same.
private class XCache {
    private var list: List<Candle>? = null
    private var width = -1f
    private var start = 0f
    private var domain: TagesAchse? = null
    private var xs = FloatArray(0)

    fun get(candles: List<Candle>, w: Float, startFraction: Float, d: TagesAchse?): FloatArray {
        if (candles !== list || w != width || startFraction != start || d != domain) {
            xs = xPositions(candles, w, startFraction, d)
            list = candles; width = w; start = startFraction; domain = d
        }
        return xs
    }
}

// Horizontal line in the price chart (since 5.91), for example cost basis, limit or KO threshold, with a short label.
data class KursLinie(val preis: Double, val text: String, val farbe: Color, val name: String = "")

// Mark on the price line (since 5.91): richtung 1 = buy, -1 = sell, 0 = dividend (all three as a ring on the price,
// only the color differs), KREUZ = diamond on the price (golden or death cross). kurs is the booked price,
// 0 if unknown.
data class KursMarke(val t: Long, val farbe: Color, val richtung: Int, val kurs: Double = 0.0) {
    companion object { const val KREUZ = 2 }
}


// 1T: minimum span of the y-axis around the previous day's close (plus minus 1 %)
internal const val TAGES_MINDEST_ANTEIL = 0.01

// Share of the width on the right for the expected price range while it is shown.
const val SPANNE_ANTEIL = 0.22f

// Value range of the price chart: prices, reference line, indicators and price range, plus lines lying at most a third
// of the price range outside (since 5.92 so that they do not compress the price); ones farther away are only shown as a
// note at the edge.
// mindestAnteil (1T only): the range covers at least the reference line plus minus this share so that noise on quiet days
// does not look oversized. Larger moves scale as before.
internal fun priceAxisRange(values: List<Double>, base: Double, extra: List<Double>, linien: List<KursLinie>, spanne: Kursspanne.Spanne?, mindestAnteil: Double = 0.0): Pair<Double, Double> {
    var lo = minOf(values.min(), base, extra.minOrNull() ?: base)
    var hi = maxOf(values.max(), base, extra.maxOrNull() ?: base)
    if (spanne != null) { lo = minOf(lo, spanne.unten); hi = maxOf(hi, spanne.oben) }
    if (mindestAnteil > 0.0 && base > 0.0) { lo = minOf(lo, base * (1.0 - mindestAnteil)); hi = maxOf(hi, base * (1.0 + mindestAnteil)) }
    val weite = maxOf((hi - lo) / 3, abs(hi) * 0.01)
    val nah = linien.map { it.preis }.filter { it >= lo - weite && it <= hi + weite }
    lo = minOf(lo, nah.minOrNull() ?: lo)
    hi = maxOf(hi, nah.maxOrNull() ?: hi)
    val flatPadding = if (hi - lo < 1e-9) maxOf(abs(hi) * 0.01, 1.0) else 0.0
    return lo - flatPadding to hi + flatPadding
}

// What a chart shows: with at least two points the line; without points while loading only a placeholder,
// „Kein Verlauf verfuegbar“ (no history available) only after a completed fetch without data.
internal enum class ChartInhalt { PLATZHALTER, KEIN_VERLAUF, CHART }

internal fun chartContentState(punkte: Int, laedt: Boolean): ChartInhalt = when {
    punkte >= 2 -> ChartInhalt.CHART
    laedt -> ChartInhalt.PLATZHALTER
    else -> ChartInhalt.KEIN_VERLAUF
}

// Price chart: line without area fill, plus a dotted zero line at the
// start value. When dragging with the finger a crosshair moves along; the selected point goes up via
// onScrub so that the header can display it.
@Composable
fun PriceChart(
    candles: List<Candle>,
    modifier: Modifier = Modifier,
    lineColor: Color? = null,
    baseline: Double? = null,
    onScrub: (Candle?) -> Unit = {},
    emptyLabel: String? = null,
    // true as long as the prices are still loading: then a quiet placeholder without text is shown
    laedt: Boolean = false,
    startFraction: Float = 0f,
    domain: TagesAchse? = null,
    strokeWidth: Dp = 3.dp,
    // Further lines below the price, one value or null per price point.
    overlays: List<Pair<List<Double?>, Color>> = emptyList(),
    // Individual points instead of a line (Parabolic SAR): one value or null per price point; without a value there is no point there.
    punkte: List<Pair<List<Double?>, Color>> = emptyList(),
    // Since 5.91: horizontal lines (cost basis, orders, alerts, KO), marks of own trades and the expected
    // price range to the right of the last price with its label.
    linien: List<KursLinie> = emptyList(),
    marken: List<KursMarke> = emptyList(),
    spanne: Kursspanne.Spanne? = null,
    spanneText: String = "",
    // High and low of the shown period as marks with numbers (null: without marks, for example with hidden amounts)
    preisText: ((Double) -> String)? = null,
    // [0.83] Free margin above the curve instead of the default values (10 % of the height), for example when the distance to the period bar should be tight
    padOben: Dp? = null,
    // [1T] Minimum span of the y-axis as a share of the reference price (TAGES_MINDEST_ANTEIL), 0 = as before
    mindestAnteil: Double = 0.0,
    // [0.86] Logarithmic price axis (period Max from about 10 years); onLogTipp: tap on the "log." label
    logSkala: Boolean = false,
    onLogTipp: (() -> Unit)? = null,
    // Event markers (switch of the advanced chart) per candle index as points at the bottom edge of the curve; null = off, then without effect and without space.
    // onEreignisTipp: a tap on a point reports the candle indices.
    ereignisse: Map<Int, List<ChartEreignisse.Ereignis>>? = null,
    onEreignisTipp: (List<Int>) -> Unit = {},
) {
    val reportScrub by rememberUpdatedState(onScrub)
    val currentEreignisse by rememberUpdatedState(ereignisse)
    val currentEreignisTipp by rememberUpdatedState(onEreignisTipp)
    val currentLog by rememberUpdatedState(logSkala)
    val currentLogTipp by rememberUpdatedState(onLogTipp)
    // The gesture reads prices and axis via these states. With the data as keys it would start over with every new
    // price and the crosshair would stop in the middle of dragging.
    val currentCandles by rememberUpdatedState(candles)
    val currentStart by rememberUpdatedState(startFraction)
    val currentDomain by rememberUpdatedState(domain)
    val currentFrei by rememberUpdatedState(if (spanne != null) SPANNE_ANTEIL else 0f)
    val signal = LocalSignal.current
    val values = remember(candles) { candles.map { it.close } }
    val abschnitte = remember(candles, domain) { if (domain != null) Ticks.comexSections(candles.map { domain.compressTime(it.t) }) else listOf(candles.indices) }
    val color = lineColor ?: signal.line
    val base = baseline ?: values.firstOrNull() ?: 0.0
    val dotColor = MaterialTheme.colorScheme.onSurfaceVariant
    val messer = rememberTextMeasurer()
    val beschriftung = MaterialTheme.typography.labelSmall
    val grund = MaterialTheme.colorScheme.background

    val inhalt = chartContentState(values.size, laedt)
    if (inhalt == ChartInhalt.PLATZHALTER) {
        // Same height as the chart, only a pale center line, so that nothing jumps when the prices arrive
        val linie = dotColor.copy(alpha = 0.18f)
        Canvas(modifier) {
            val y = size.height / 2f
            drawLine(linie, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx(), cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 2.dp.toPx())))
        }
        return
    }
    if (inhalt == ChartInhalt.KEIN_VERLAUF) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(
                emptyLabel ?: S.noHistory,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    // High and low of the marks: where the candles carry high and low prices, it is these (like the day high and 52-week high of the
    // metrics), otherwise the closing prices
    // No more marks for high and low (22.11.)
    val hochTief = remember(candles, preisText != null) { highLowFromCandles(candles).takeIf { false } }
    val extra = remember(overlays, punkte, hochTief) { (overlays + punkte).flatMap { o -> o.first.filterNotNull() } + listOfNotNull(hochTief?.hoch, hochTief?.tief) }
    val (min, max) = priceAxisRange(values, base, extra, linien, spanne, mindestAnteil)
    val skala = remember(logSkala, values) { PreisSkala.von(logSkala, values) }
    val achseMin = skala.valueFor(min)
    val span = (skala.valueFor(max) - achseMin).let { if (it > 1e-12) it else 1.0 }
    val logMarke = if (skala.log) LogSkalaTexte.t("marke") else ""

    // If the chart disappears (new data, page closed), dragging ends too.
    DisposableEffect(Unit) { onDispose { reportScrub(null) } }

    // A tap on a mark shows that day's price like dragging the crosshair (with quantity and price of the trade)
    val currentMarken by rememberUpdatedState(marken)
    val tippScope = rememberCoroutineScope()
    val tippJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }

    Canvas(
        modifier = modifier.semantics { contentDescription = S.chartBeschreibung }
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    val logTipp = currentLogTipp
                    if (currentLog && logTipp != null && pos.x > size.width - 56.dp.toPx() && pos.y > size.height - 36.dp.toPx()) {
                        logTipp()
                        return@detectTapGestures
                    }
                    // Events: a tap on a point of the track at the bottom edge opens the sheet, otherwise everything applies as before
                    val er = currentEreignisse
                    if (er != null && currentCandles.size >= 2 && size.width > 0 && pos.y >= size.height * 0.90f - 6.dp.toPx()) {
                        val xs0 = xPositions(currentCandles, size.width * (1f - currentFrei), currentStart, currentDomain)
                        val gr = ChartEreignisse.bundle(er, { xs0.getOrElse(it) { 0f } }, 16.dp.toPx())
                        ChartEreignisse.nearestGroup(gr, pos.x, 20.dp.toPx())?.let { currentEreignisTipp(it.indizes); return@detectTapGestures }
                    }
                    val list = currentCandles
                    val ms = currentMarken
                    if (size.width <= 0 || list.size < 2 || ms.isEmpty()) return@detectTapGestures
                    val xs = xPositions(list, size.width * (1f - currentFrei), currentStart, currentDomain)
                    val luecke = maxOf(list[1].t - list[0].t, list.last().t - list[list.size - 2].t)
                    val reichweite = 22.dp.toPx()
                    var beste = -1
                    var abstand = Float.MAX_VALUE
                    for (m in ms) {
                        if (m.richtung == KursMarke.KREUZ || m.richtung == 0) continue
                        if (m.t < list.first().t - luecke || m.t > list.last().t + luecke) continue
                        val i = nearestIndex(list, m.t)
                        if (i < 0 || i >= xs.size) continue
                        val d = kotlin.math.abs(xs[i] - pos.x)
                        if (d < abstand) { abstand = d; beste = i }
                    }
                    if (beste >= 0 && abstand <= reichweite) {
                        reportScrub(list[beste])
                        tippJob[0]?.cancel()
                        tippJob[0] = tippScope.launch { kotlinx.coroutines.delay(3500); reportScrub(null) }
                    }
                }
            }
            .pointerInput(Unit) {
                val cache = XCache()
                fun report(x: Float) {
                    val list = currentCandles
                    if (size.width <= 0 || list.isEmpty()) return
                    val i = nearestX(cache.get(list, size.width * (1f - currentFrei), currentStart, currentDomain), x)
                    if (i >= 0) reportScrub(list[i])
                }
                detectHorizontalDragGestures(
                    onDragStart = { report(it.x) },
                    onDragEnd = { reportScrub(null) },
                    onDragCancel = { reportScrub(null) },
                    onHorizontalDrag = { change, _ -> report(change.position.x) },
                )
            }
    ) {
        val w = size.width
        val h = size.height
        val padV = h * 0.10f
        val padT = padOben?.toPx() ?: padV
        val lw = w * (1f - (if (spanne != null) SPANNE_ANTEIL else 0f))
        val xs = xPositions(candles, lw, startFraction, domain)
        fun yAt(v: Double) = (padT + (h - padT - padV) * (1.0 - (skala.valueFor(v) - achseMin) / span)).toFloat()

        // Share of the 1T trading window that the prices available so far cover (e.g. pre-market)
        val tagesAbdeckung = if (domain != null && domain.second > domain.first && candles.size >= 2) {
            domain.shareOf(candles.last().t)
        } else 1f

        // Dotted zero line at the start value (for 1T: previous day's closing price across the full day width)
        if (base in min..max) {
            val y = yAt(base)
            val strich = if (domain != null) floatArrayOf(3.dp.toPx(), 3.dp.toPx()) else floatArrayOf(1.dp.toPx(), 2.dp.toPx())
            drawLine(
                color = if (domain != null) dotColor.copy(alpha = 0.55f) else dotColor,
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(strich),
            )
            // With an early 1T history, subtly show the previous day's closing price at the right of the reference line
            // [0.84] No price at the line, only the dashed line (request of 29.11.)
            if (false && domain != null && tagesAbdeckung < 0.75f && preisText != null) {
                val refStil = beschriftung.copy(fontSize = beschriftung.fontSize * 0.9f)
                val refText = messer.measure(preisText(base), refStil)
                val rx = (w - refText.size.width - 4.dp.toPx()).coerceAtLeast(0f)
                val ry = (y - refText.size.height - 2.dp.toPx()).let { if (it < 0f) y + 2.dp.toPx() else it }
                    .coerceIn(0f, (h - refText.size.height).coerceAtLeast(0f))
                drawRect(grund.copy(alpha = 0.75f), Offset(rx - 2.dp.toPx(), ry), androidx.compose.ui.geometry.Size(refText.size.width + 4.dp.toPx(), refText.size.height.toFloat()))
                drawText(refText, color = dotColor.copy(alpha = 0.8f), topLeft = Offset(rx, ry))
            }
        }

        // Expected price range: area from the last price to the right, top and bottom the limit of one standard deviation
        if (spanne != null && spanne.punkte.size >= 2) {
            val x0 = xs.last()
            val x1 = w - 2.dp.toPx()
            val n = spanne.punkte.size - 1
            fun xT(i: Int) = x0 + (x1 - x0) * i / n
            val flaeche = Path().apply {
                spanne.punkte.forEachIndexed { i, p -> if (i == 0) moveTo(xT(i), yAt(p.oben)) else lineTo(xT(i), yAt(p.oben)) }
                for (i in n downTo 0) lineTo(xT(i), yAt(spanne.punkte[i].unten))
                close()
            }
            drawPath(flaeche, color.copy(alpha = 0.10f))
            for (oben in listOf(true, false)) {
                val rand = Path()
                spanne.punkte.forEachIndexed { i, p ->
                    val y = yAt(if (oben) p.oben else p.unten)
                    if (i == 0) rand.moveTo(xT(i), y) else rand.lineTo(xT(i), y)
                }
                drawPath(rand, color.copy(alpha = 0.45f), style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
            }
            if (spanneText.isNotEmpty()) {
                val t = messer.measure(spanneText, beschriftung)
                drawText(t, color = dotColor, topLeft = Offset(x1 - t.size.width, (yAt(spanne.unten) + 2.dp.toPx()).coerceAtMost(h - t.size.height.toFloat())))
            }
        }

        // Horizontal lines subtle (since 5.92): thin, semi-transparent, small label on the left; if one lies far
        // outside, only its name with an arrow is at the edge
        val linienSchrift = beschriftung.copy(fontSize = beschriftung.fontSize * 0.9f)
        // Labels stack instead of overlapping (879): at the edge line by line, at the line evading downwards
        var randOben = 0f
        var randUnten = 0f
        val belegt = ArrayList<Pair<Float, Float>>()
        // The numbers of the period's high and low (left, right, top, bottom): line labels evade them (3710)
        val zahlenFlaechen = ArrayList<FloatArray>()
        if (preisText != null) hochTief?.let { ht ->
            for ((i, hoch) in listOf(ht.indexHoch to true, ht.indexTief to false)) {
                if (i !in xs.indices) continue
                val wert = if (hoch) ht.hoch else ht.tief
                val t = messer.measure(preisText(wert), beschriftung)
                val py = yAt(wert)
                val ty = (if (hoch) py - t.size.height - 3.dp.toPx() else py + 3.dp.toPx()).coerceIn(0f, (h - t.size.height).coerceAtLeast(0f))
                val tx = markerLeftEdge(xs[i], t.size.width.toFloat(), lw)
                zahlenFlaechen += floatArrayOf(tx, tx + t.size.width, ty, ty + t.size.height)
            }
        }
        for (l in linien) {
            val text = l.text
            val farbe = l.farbe.copy(alpha = 0.75f)
            if (l.preis < min || l.preis > max) {
                val t = messer.measure(text, linienSchrift)
                val tx = lw - t.size.width - 2.dp.toPx()
                val ty = if (l.preis > max) randOben else h - t.size.height - randUnten
                if (l.preis > max) randOben += t.size.height else randUnten += t.size.height
                val db = t.size.height * 0.6f
                drawText(t, color = farbe, topLeft = Offset(tx, ty))
                drawDirectionTriangle(tx - 3.dp.toPx() - db, ty + (t.size.height - db * 0.7778f) / 2f, db, l.preis > max, farbe)
                continue
            }
            val y = yAt(l.preis)
            drawLine(
                l.farbe.copy(alpha = 0.4f), Offset(0f, y), Offset(lw, y), strokeWidth = 0.8.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())),
            )
            val t = messer.measure(text, linienSchrift)
            var oben = (y - t.size.height - 1.dp.toPx()).let { if (it < 0f) y + 1.dp.toPx() else it }
            var versuche = 0
            while (versuche < 8) {
                val breite = 2.dp.toPx() + t.size.width
                val im = belegt.filter { oben < it.second && oben + t.size.height > it.first }.map { it.second } +
                    zahlenFlaechen.filter { oben < it[3] && oben + t.size.height > it[2] && it[0] < breite && it[1] > 2.dp.toPx() }.map { it[3] }
                if (im.isEmpty()) break
                oben = im.max()
                versuche++
            }
            oben = oben.coerceAtMost(h - t.size.height)
            belegt += oben to oben + t.size.height
            drawRect(grund.copy(alpha = 0.6f), Offset(2.dp.toPx(), oben), androidx.compose.ui.geometry.Size(t.size.width.toFloat(), t.size.height.toFloat()))
            drawText(t, color = farbe, topLeft = Offset(2.dp.toPx(), oben))
        }

        // Indicator lines first so that the price lies on top; gaps (no value yet) interrupt the line
        for ((reihe, farbe) in overlays) {
            val p = Path()
            var offen = false
            for (i in reihe.indices) {
                val v = reihe[i]
                if (v == null || i >= xs.size) { offen = false; continue }
                if (offen) p.lineTo(xs[i], yAt(v)) else { p.moveTo(xs[i], yAt(v)); offen = true }
            }
            drawPath(p, farbe, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        for ((reihe, farbe) in punkte) {
            for (i in reihe.indices) {
                val v = reihe[i] ?: continue
                if (i < xs.size) drawCircle(farbe, 1.8.dp.toPx(), Offset(xs[i], yAt(v)))
            }
        }

        // On the day's time axis the price keeps its value across a trading gap (little volume on the secondary listing after
        // the home market closes) and jumps only at the next trade; a slope over hours
        // drew a course that never existed. MarketRepository.series fills the gaps themselves with the prices
        // of all German trading venues (0.77).
        // No more plateaus across trading gaps (22.11.): MarketRepository.series fills the gaps with the prices
        // of all German trading venues (Frankfurt, Stuttgart, Muenchen, Duesseldorf, Hamburg, Hannover, Berlin, Xetra); where they too
        // have no volume, the gap stays open (since 29.11., see below) instead of drawing a straight line or holding the price flat.
        // [29.11.] On the day axis the line does not connect prices across a trading gap (Ticks.LUECKE_MS): after the close of the
        // home market the German venues often deliver only individual trades at hourly intervals; the straight line between them was a course
        // that never existed. A single price after the gap is shown as a point.
        for ((ai, a) in abschnitte.withIndex()) {
            // [30.11.] A single price is only shown as a point at the end (current price); in the middle of the day or at the start it is a fragment and is left out
            if (candles[a.first].t == candles[a.last].t) {
                if (ai == abschnitte.lastIndex) drawCircle(color, maxOf(strokeWidth.toPx(), 5.dp.toPx()) / 2f, Offset(xs[a.first], yAt(values[a.first])))
                continue
            }
            val line = Path().apply {
                moveTo(xs[a.first], yAt(values[a.first]))
                for (i in a.first + 1..a.last) lineTo(xs[i], yAt(values[i]))
            }
            drawPath(
                line,
                color,
                style = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Bevel),
            )
        }
        // Running 1T trading day: a subtle end point marks the current state on the day axis
        if (domain != null && tagesAbdeckung < 0.92f && xs.isNotEmpty()) {
            val endePunkt = Offset(xs.last(), yAt(values.last()))
            drawCircle(color.copy(alpha = 0.22f), 5.5.dp.toPx(), endePunkt)
            drawCircle(color, 2.8.dp.toPx(), endePunkt)
        }

        // High and low of the period: small point on the line, number above it (high) or below it (low)
        if (preisText != null) hochTief?.let { ht ->
            for ((i, hoch) in listOf(ht.indexHoch to true, ht.indexTief to false)) {
                val wert = if (hoch) ht.hoch else ht.tief
                val t = messer.measure(preisText(wert), beschriftung.copy(color = dotColor))
                val px = xs[i]
                val py = yAt(wert)
                val ty = if (hoch) py - t.size.height - 3.dp.toPx() else py + 3.dp.toPx()
                drawCircle(dotColor, 2.5.dp.toPx(), Offset(px, py))
                drawText(t, topLeft = Offset(markerLeftEdge(px, t.size.width.toFloat(), lw), ty.coerceIn(0f, (h - t.size.height).coerceAtLeast(0f))))
            }
        }

        // Marks of own trades at the price closest to their time, only within the shown period
        if (marken.isNotEmpty() && candles.size >= 2) {
            val luecke = maxOf(candles[1].t - candles[0].t, candles.last().t - candles[candles.size - 2].t)
            val s = 4.5.dp.toPx()
            for (m in marken) {
                if (m.t < candles.first().t - luecke || m.t > candles.last().t + luecke) continue
                val i = nearestIndex(candles, m.t)
                if (i < 0) continue
                val x = xs[i]
                val y = yAt(values[i])
                when {
                    m.richtung == KursMarke.KREUZ -> drawPath(Path().apply { moveTo(x, y - s * 1.3f); lineTo(x + s * 1.3f, y); lineTo(x, y + s * 1.3f); lineTo(x - s * 1.3f, y); close() }, m.farbe)
                    else -> {
                        drawCircle(grund, radius = s, center = Offset(x, y))
                        drawCircle(m.farbe, radius = s * 0.8f, center = Offset(x, y), style = Stroke(width = 1.6.dp.toPx()))
                    }
                }
            }
        }

        // Event markers: small points in the track below the curve (in the free margin at the bottom), nearby days bundled into one point
        if (ereignisse != null && candles.size >= 2) {
            val my = h - padV / 2f
            ChartEreignisse.bundle(ereignisse, { xs.getOrElse(it) { 0f } }, 16.dp.toPx()).forEach { g ->
                val farbe = eventColor(g.art, signal, color, dotColor)
                val cx = g.x.coerceIn(4.dp.toPx(), (lw - 4.dp.toPx()).coerceAtLeast(4.dp.toPx()))
                if (g.mehrere) drawCircle(farbe.copy(alpha = 0.25f), 6.dp.toPx(), Offset(cx, my))
                drawCircle(farbe, 3.dp.toPx(), Offset(cx, my))
            }
        }

        // [0.86] Label of the logarithmic axis at the bottom right, subtle
        if (logMarke.isNotEmpty()) {
            val t = messer.measure(logMarke, beschriftung)
            drawText(t, color = dotColor.copy(alpha = 0.8f), topLeft = Offset(w - t.size.width - 4.dp.toPx(), h - t.size.height - 2.dp.toPx()))
        }
    }
}

// A time between the slots of its neighboring candles mapped onto the width (xs: slots of the candles)
internal fun xOfTime(candles: List<Candle>, xs: FloatArray, t: Long): Float {
    var lo = 0
    var hi = candles.size - 1
    while (hi - lo > 1) { val m = (lo + hi) / 2; if (candles[m].t <= t) lo = m else hi = m }
    val a = candles[lo].t; val b = candles[hi].t
    val f = if (b > a) ((t - a).toFloat() / (b - a)).coerceIn(0f, 1f) else 0f
    return xs[lo] + (xs[hi] - xs[lo]) * f
}

// Time margin below the price chart (since 0.81): left the first, right the last date (times on the day view). Is below the chart, never inside it.
@Composable
fun PriceChartMargin(
    candles: List<Candle>,
    modifier: Modifier = Modifier,
    startFraction: Float = 0f,
    domain: TagesAchse? = null,
) {
    if (candles.size < 2) return
    val von = domain?.first ?: candles.first().t
    val bis = domain?.second ?: candles.last().t
    val (a, b0) = timeEdgeLabels(von, bis, domain != null, { Fmt.date(it) }, { Fmt.time(it) })
    // [0.81] Times carry the device's time zone (the axis spans several trading venues)
    val uhrzeiten = domain != null && bis - von < 36L * 3_600_000L
    val b1 = if (uhrzeiten) b0 + " " + app.tryfolio.engine.LaenderZusatz.utcText(java.time.ZoneId.systemDefault().rules.getOffset(java.time.Instant.ofEpochMilli(bis)).totalSeconds) else b0
    // If the axis ends after midnight (after-hours until 01:00), the date is in front: "01:00" alone read as a night hour at the start (round 8b, 961)
    val b = if (uhrzeiten && app.tryfolio.engine.Runde8bLogik.isDifferentDay(von, bis, java.time.ZoneId.systemDefault())) Fmt.dayMonthNum(bis) + " " + b1 else b1
    Column(modifier) {
        TimeEdgeRow(
            candles.first().t, candles.last().t, a, b, Modifier.fillMaxWidth(1f - RAND_RECHTS), inset = 12.dp,
            // With a trading window every mark is placed by its time of day, like the chart itself (not by the order of the prices)
            xZeit = { t, breite ->
                if (domain != null) domain.shareOf(t) * breite
                else xOfTime(candles, xPositions(candles, breite / (1f - RAND_RECHTS), startFraction, null), t)
            },
            zwischen = if (uhrzeiten) fullHourMarks(von, bis) else emptyList(),
        )
    }
}

// Header of an indicator panel (since 0.81): name left, current value right in the line's color.
@Composable
private fun PanelHeader(titel: String, werte: List<Pair<String, Color>>) {
    val stil = MaterialTheme.typography.labelSmall
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(titel, style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((t, c) in werte) Text(t, style = stil, color = c, maxLines = 1, softWrap = false)
        }
    }
}

// RSI below the price chart: line from 0 to 100 on the same time axis, the limits 30 and 70 dashed, with a number at the
// left end of the limit line.
@Composable
fun RsiPanel(
    candles: List<Candle>,
    rsi: List<Double?>,
    color: Color,
    modifier: Modifier = Modifier,
    startFraction: Float = 0f,
    domain: TagesAchse? = null,
    // Dashed limits (RSI 30 and 70, stochastic 20 and 80).
    grenzen: List<Double> = listOf(30.0, 70.0),
    // Free on the right as in the price chart with price range (share of the width).
    rechtsFrei: Float = 0f,
    // Name in the panel header; null without a header
    titel: String? = null,
) {
    val hilfslinie = MaterialTheme.colorScheme.onSurfaceVariant
    if (candles.size < 2) return
    val messer = rememberTextMeasurer()
    val zahlStil = MaterialTheme.typography.labelSmall.copy(color = hilfslinie)
    Column {
    if (titel != null) PanelHeader(titel, listOfNotNull(rsi.lastOrNull { it != null }?.let { Fmt.num(it, 0) to color }))
    Canvas(modifier.semantics { contentDescription = titel ?: "RSI" }) {
        val w = size.width
        val h = size.height
        val xs = xPositions(candles, w * (1f - rechtsFrei), startFraction, domain)
        fun y(v: Double) = (h * (1.0 - v / 100.0)).toFloat()
        for (g in grenzen) {
            val m = messer.measure(Fmt.num(g, 0), zahlStil)
            drawText(m, topLeft = Offset(0f, y(g) - m.size.height / 2f))
            drawLine(
                hilfslinie, Offset(m.size.width + 3.dp.toPx(), y(g)), Offset(w, y(g)), strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
            )
        }
        val p = Path()
        var offen = false
        for (i in rsi.indices) {
            val v = rsi[i]
            if (v == null || i >= xs.size) { offen = false; continue }
            if (offen) p.lineTo(xs[i], y(v)) else { p.moveTo(xs[i], y(v)); offen = true }
        }
        drawPath(p, color, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    }
}

// Line below the price chart without a fixed scale: from its smallest to its largest value in the
// shown period, on the same time axis as the price.
@Composable
fun LinePanel(
    candles: List<Candle>,
    reihe: List<Double?>,
    color: Color,
    modifier: Modifier = Modifier,
    startFraction: Float = 0f,
    domain: TagesAchse? = null,
    beschreibung: String = "",
    rechtsFrei: Float = 0f,
    // Name in the panel header (null without header) and format of the numbers in it and at the highest and lowest value
    titel: String? = null,
    wertFormat: (Double) -> String = { Fmt.num(it, 2) },
) {
    if (candles.size < 2) return
    val werte = reihe.filterNotNull()
    if (werte.size < 2) return
    val lo = werte.min()
    val hi = werte.max()
    val spanne = (hi - lo).takeIf { it > 0 } ?: 1.0
    val messer = rememberTextMeasurer()
    val zahlStil = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val grund = MaterialTheme.colorScheme.background
    Column {
    if (titel != null) PanelHeader(titel, listOf(wertFormat(werte.last()) to color))
    Canvas(modifier.semantics { contentDescription = beschreibung }) {
        val w = size.width
        val h = size.height
        val xs = xPositions(candles, w * (1f - rechtsFrei), startFraction, domain)
        fun y(v: Double) = (h * (1.0 - (v - lo) / spanne)).toFloat()
        val p = Path()
        var offen = false
        for (i in reihe.indices) {
            val v = reihe[i]
            if (v == null || i >= xs.size) { offen = false; continue }
            if (offen) p.lineTo(xs[i], y(v)) else { p.moveTo(xs[i], y(v)); offen = true }
        }
        drawPath(p, color, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        // Highest and lowest value at the left edge (on a pale background so that the line stays readable)
        if (titel != null) for ((v, oben) in listOf(hi to true, lo to false)) {
            val m = messer.measure(wertFormat(v), zahlStil)
            val ty = if (oben) 0f else h - m.size.height
            drawRect(grund.copy(alpha = 0.6f), Offset(0f, ty), androidx.compose.ui.geometry.Size(m.size.width.toFloat(), m.size.height.toFloat()))
            drawText(m, topLeft = Offset(0f, ty))
        }
    }
    }
}

// MACD below the price chart: zero line, distance to the signal line as bars (green above, red below),
// MACD line and signal line on the same time axis.
@Composable
fun MacdPanel(
    candles: List<Candle>,
    linie: List<Double?>,
    signalLinie: List<Double?>,
    histogramm: List<Double?>,
    modifier: Modifier = Modifier,
    startFraction: Float = 0f,
    domain: TagesAchse? = null,
    rechtsFrei: Float = 0f,
    // Name in the panel header; null without a header
    titel: String? = null,
) {
    val hilfslinie = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    if (candles.size < 2) return
    val alle = (linie + signalLinie + histogramm).filterNotNull()
    if (alle.isEmpty()) return
    val grenze = alle.maxOf { abs(it) }.takeIf { it > 0 } ?: 1.0
    val messer = rememberTextMeasurer()
    val zahlStil = MaterialTheme.typography.labelSmall.copy(color = hilfslinie)
    Column {
    if (titel != null) PanelHeader(titel, listOfNotNull(
        linie.lastOrNull { it != null }?.let { "MACD " + Fmt.num(Fmt.displayOf(it), 2) to themedIndicatorColor(MACD_FARBE, signal.dark) },
        signalLinie.lastOrNull { it != null }?.let { "Signal " + Fmt.num(Fmt.displayOf(it), 2) to themedIndicatorColor(MACD_SIGNAL_FARBE, signal.dark) },
    ))
    Canvas(modifier.semantics { contentDescription = "MACD" }) {
        val w = size.width
        val h = size.height
        val xs = xPositions(candles, w * (1f - rechtsFrei), startFraction, domain)
        fun y(v: Double) = (h / 2 * (1.0 - v / grenze)).toFloat()
        val nullText = messer.measure("0", zahlStil)
        drawText(nullText, topLeft = Offset(0f, y(0.0) - nullText.size.height / 2f))
        drawLine(
            hilfslinie, Offset(nullText.size.width + 3.dp.toPx(), y(0.0)), Offset(w, y(0.0)), strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
        )
        val breite = (w / candles.size * 0.6f).coerceIn(1f, 6.dp.toPx())
        for (i in histogramm.indices) {
            val v = histogramm[i] ?: continue
            if (i >= xs.size) break
            drawLine(
                (if (v >= 0) signal.up else signal.down).copy(alpha = 0.45f),
                Offset(xs[i], y(0.0)), Offset(xs[i], y(v)), strokeWidth = breite,
            )
        }
        for ((reihe, farbe) in listOf(linie to themedIndicatorColor(MACD_FARBE, signal.dark), signalLinie to themedIndicatorColor(MACD_SIGNAL_FARBE, signal.dark))) {
            val p = Path()
            var offen = false
            for (i in reihe.indices) {
                val v = reihe[i]
                if (v == null || i >= xs.size) { offen = false; continue }
                if (offen) p.lineTo(xs[i], y(v)) else { p.moveTo(xs[i], y(v)); offen = true }
            }
            drawPath(p, farbe, style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
    }
}

// Own recomposition scope for everything that follows the crosshair (header number, date, crosshair). If
// content reads the selected point, only this part is rebuilt while dragging and not the whole page.
@Composable
fun FollowsScrub(content: @Composable () -> Unit) = content()

// Crosshair overlay at the selected position.
@Composable
fun ChartCrosshair(
    candles: List<Candle>,
    selected: Candle?,
    color: Color,
    baseline: Double? = null,
    modifier: Modifier = Modifier,
    startFraction: Float = 0f,
    domain: TagesAchse? = null,
    // The same indicator lines as in the chart so that the point sits on the line.
    overlays: List<Pair<List<Double?>, Color>> = emptyList(),
    punkte: List<Pair<List<Double?>, Color>> = emptyList(),
    // The same lines and the same price range as in the chart (since 5.91), they co-determine scale and width.
    linien: List<KursLinie> = emptyList(),
    spanne: Kursspanne.Spanne? = null,
    padOben: Dp? = null,
    // [1T] Minimum span of the y-axis as a share of the reference price (TAGES_MINDEST_ANTEIL), 0 = as before
    mindestAnteil: Double = 0.0,
    // [0.86] The same logarithmic price axis as in the chart
    logSkala: Boolean = false,
) {
    val background = MaterialTheme.colorScheme.background
    if (selected == null || candles.size < 2) return
    val extra = remember(overlays, punkte) { (overlays + punkte).flatMap { o -> o.first.filterNotNull() } }
    val values = remember(candles) { candles.map { it.close } }
    // If new prices arrive while dragging, the selected point may no longer be in the
    // series (the live point then carries a new time): then the closest in time.
    val idx = remember(selected, candles) {
        candles.indexOfFirst { it.t == selected.t }.takeIf { it >= 0 } ?: nearestIndex(candles, selected.t).coerceAtLeast(0)
    }
    val base = baseline ?: values.first()
    val (min, max) = priceAxisRange(values, base, extra, linien, spanne, mindestAnteil)
    val skala = remember(logSkala, values) { PreisSkala.von(logSkala, values) }
    val achseMin = skala.valueFor(min)
    val span = (skala.valueFor(max) - achseMin).let { if (it > 1e-12) it else 1.0 }

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val padV = h * 0.10f
        val padT = padOben?.toPx() ?: padV
        val x = xAt(candles, idx, w * (1f - (if (spanne != null) SPANNE_ANTEIL else 0f)), startFraction, domain)
        val y = (padT + (h - padT - padV) * (1.0 - (skala.valueFor(values[idx]) - achseMin) / span)).toFloat()
        drawLine(color.copy(alpha = 0.4f), Offset(x, 0f), Offset(x, h), strokeWidth = 1.dp.toPx())
        drawCircle(background, radius = 7.dp.toPx(), center = Offset(x, y))
        drawCircle(color, radius = 4.5.dp.toPx(), center = Offset(x, y))
    }
}

// Bar chart for the financials: one bar per period, negative values downwards. negativeColor colors bars
// below zero (such as a loss), otherwise they keep the color of their series.
@Composable
fun BarChart(
    values: List<Double>, labels: List<String>, color: Color, modifier: Modifier = Modifier, secondary: List<Double>? = null,
    secondaryColor: Color = MaterialTheme.colorScheme.onSurfaceVariant, negativeColor: Color? = null,
) {
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val textMeasurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = labelColor)
    Canvas(modifier) {
        val n = values.size
        if (n == 0) return@Canvas
        val all = values + (secondary ?: emptyList())
        val maxV = all.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0
        val minV = all.minOrNull()?.coerceAtMost(0.0) ?: 0.0
        val span = (maxV - minV).takeIf { it > 0 } ?: 1.0
        val labelH = 18.dp.toPx()
        val h = size.height - labelH
        val zeroY = (h * (maxV / span)).toFloat()
        val slot = size.width / n
        val groups = if (secondary != null) 2 else 1
        val barW = slot * 0.6f / groups
        for (i in 0 until n) {
            fun bar(v: Double, k: Int, c: Color) {
                val top = (h * ((maxV - maxOf(v, 0.0)) / span)).toFloat()
                val bottom = (h * ((maxV - minOf(v, 0.0)) / span)).toFloat()
                val x = slot * i + slot * 0.2f + k * barW
                drawRoundRect(if (v < 0 && negativeColor != null) negativeColor else c, Offset(x, top), androidx.compose.ui.geometry.Size(barW - 2.dp.toPx(), (bottom - top).coerceAtLeast(2.dp.toPx())), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
            }
            bar(values[i], 0, color)
            if (secondary != null) bar(secondary.getOrElse(i) { 0.0 }, 1, secondaryColor)
            val label = labels.getOrNull(i) ?: ""
            val measured = textMeasurer.measure(label, style)
            drawText(measured, topLeft = Offset(slot * i + slot / 2 - measured.size.width / 2f, size.height - labelH + 2.dp.toPx()))
        }
        drawLine(labelColor.copy(alpha = 0.5f), Offset(0f, zeroY), Offset(size.width, zeroY), strokeWidth = 1.dp.toPx())
    }
}

// Period selection as labels: the active period white and bold, the others grey.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun RangeSelector(
    ranges: List<Range>,
    selected: Range?,
    onSelect: (Range) -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    // Long press on a period (home page: „Max“ opens the choice of an own period)
    onLongPress: ((Range) -> Unit)? = null,
    // [0.83] Minimum height of the tap area per period (security page: 36 dp so that the distance to the price block stays tight)
    mindestHoehe: Dp = 48.dp,
) {
    val haptik = androidx.compose.ui.platform.LocalHapticFeedback.current
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Equally wide cells; with a large system font in two rows instead of splitting a word in the middle
        AdaptiveGrid(ranges.size, Modifier.weight(1f), abstandX = 0.dp, ganzeBreite = true) {
        ranges.forEach { r ->
            val active = r == selected
            Box(
                Modifier
                    .heightIn(min = mindestHoehe)
                    .then(
                        if (onLongPress == null) Modifier.selectable(active, interactionSource = null, indication = Tippflaeche(TippForm.TEXT), role = Role.Tab) { onSelect(r) }
                        else Modifier
                            .semantics { this.selected = active }
                            .combinedClickable(
                                interactionSource = null, indication = Tippflaeche(TippForm.TEXT), role = Role.Tab,
                                onLongClick = { haptik.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); onLongPress(r) },
                                onClick = { onSelect(r) },
                            ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    S.rangeLabel(r),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        }
        trailing?.invoke()
    }
}

// Timeline in the style of the chart for any periods, the selected label white and bold.
@Composable
fun TimeBar(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        // Only one period to choose: no bar, only what is on the right (such as the calendar)
        if (labels.size <= 1) {
            Spacer(Modifier.weight(1f))
            trailing?.invoke()
            return@Row
        }
        // Equally wide cells; with a large system font in two rows instead of splitting a word in the middle
        AdaptiveGrid(labels.size, Modifier.weight(1f), abstandX = 0.dp, ganzeBreite = true) {
            labels.forEachIndexed { i, l ->
                val active = i == selected
                Box(
                    Modifier.heightIn(min = 48.dp).selectable(active, interactionSource = null, indication = Tippflaeche(TippForm.TEXT), role = Role.Tab) { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        l, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        trailing?.invoke()
    }
}

// Filter pill in the style of the selection chips: active = filled (accent color), otherwise dark grey.
@Composable
fun FilterPill(
    label: String,
    active: Boolean = false,
    trailing: String? = null,
    chevron: Boolean = false,
    accent: Color? = null,
    onClick: () -> Unit,
) {
    val fill = accent ?: MaterialTheme.colorScheme.onSurface
    val content = selectionChipTextColor(active, fill)
    Row(
        Modifier.selectionChip(active, fill, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (trailing != null) "$label  $trailing" else label,
            style = MaterialTheme.typography.labelLarge,
            color = content,
        )
        if (chevron) {
            Spacer(Modifier.width(7.dp))
            ChevronDown(width = 11.dp, color = content)
        }
    }
}

// Intermediate marks of the day chart: full hours (every three hours) in device time, without the ends.
private fun fullHourMarks(von: Long, bis: Long): List<Pair<Long, String>> {
    val zone = java.time.ZoneId.systemDefault()
    val aus = ArrayList<Pair<Long, String>>()
    var t = java.time.Instant.ofEpochMilli(von).atZone(zone).withMinute(0).withSecond(0).withNano(0).plusHours(1)
    while (t.toInstant().toEpochMilli() < bis) {
        if (t.hour % 3 == 0) aus += t.toInstant().toEpochMilli() to String.format("%02d:00", t.hour)
        t = t.plusHours(1)
    }
    return aus
}
