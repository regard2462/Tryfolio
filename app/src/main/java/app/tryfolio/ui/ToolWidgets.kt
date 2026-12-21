package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import app.tryfolio.plattform.horizontalMouseScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.outlined.Info
import app.tryfolio.i18n.S
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.tryfolio.engine.PortfolioTools
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

// Building blocks of the tools in Analytics: slider with value display, line chart with several
// lines, fan chart for simulations, share bars and the co-movement table.

// Slider with label on the left and the value on the right above it.
@Composable
fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp)) {
        WrappingRow(Modifier.fillMaxWidth(), minAbstand = 12.dp) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueText, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
        }
        val steps = if (step > 0f) (((range.endInclusive - range.start) / step).roundToInt() - 1).coerceAtLeast(0) else 0
        ToolSlider(
            value = value,
            onChange = { v -> onChange(if (step > 0f) (Math.round(v / step) * step).coerceIn(range.start, range.endInclusive) else v) },
            range = range,
            steps = steps,
        )
    }
}

// Slider for a money amount: range, step and display are in the display currency (100 $, not 110 $ for a
// slider at 100 euros); storage is in euros as elsewhere in the app (Fmt.eurosFromInput, Fmt.eurosToInput).
@Composable
fun MoneySliderRow(label: String, euro: Float, range: ClosedFloatingPointRange<Float>, step: Float, onEuro: (Float) -> Unit) {
    val anzeige = Fmt.eurosToInput(euro.toDouble()).toFloat().coerceIn(range.start, range.endInclusive)
    SliderRow(label, Fmt.rounded(anzeige.toDouble(), 0), anzeige, range, step) { v -> onEuro(Fmt.eurosFromInput(v.toDouble()).toFloat()) }
}

// Start value of a money slider in euros: the same round number in the display currency (500 $ instead of 549 $), rounded to schritt.
fun moneySliderStart(anzeigeWert: Double, schritt: Double = 1.0): Float =
    Fmt.eurosFromInput(app.tryfolio.engine.Runde9bLogik.snapToStep(anzeigeWert, schritt)).toFloat()

// Start value from a euro amount (value of the securities, sum of the savings plans): rounded to schritt in the display currency.
fun moneySliderFromEuro(euro: Double, schritt: Double, hoechstens: Double): Float =
    Fmt.eurosFromInput(app.tryfolio.engine.Runde9bLogik.snapToStep(Fmt.eurosToInput(euro), schritt).coerceIn(0.0, hoechstens)).toFloat()

// Slider like the calculators in the financial knowledge section: thin track, round knob in the text color.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolSlider(value: Float, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, modifier: Modifier = Modifier, steps: Int = 0) {
    val active = MaterialTheme.colorScheme.onSurface
    val inactive = MaterialTheme.colorScheme.surfaceContainerHighest
    Slider(
        value = value.coerceIn(range.start, range.endInclusive),
        onValueChange = onChange,
        modifier = modifier,
        steps = steps,
        valueRange = range,
        thumb = { Box(Modifier.size(22.dp).shadow(2.dp, CircleShape).background(active, CircleShape)) },
        track = { st ->
            val span = (st.valueRange.endInclusive - st.valueRange.start).takeIf { it > 0f } ?: 1f
            val f = ((st.value - st.valueRange.start) / span).coerceIn(0f, 1f)
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                val r = CornerRadius(size.height / 2, size.height / 2)
                drawRoundRect(inactive, cornerRadius = r)
                if (f > 0f) drawRoundRect(active, size = Size(size.width * f, size.height), cornerRadius = r)
            }
        },
    )
}

// Period in a tool, as a timeline like with the chart.
@Composable
fun <T> ToolPeriodChoice(label: String, options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp))
    TimeBar(options.map { it.first }, selected = options.indexOfFirst { it.second == selected },
        onSelect = { onSelect(options[it].second) }, modifier = Modifier.padding(horizontal = 12.dp))
}

// Selection from pills with a label above (horizontally scrollable, wrapping with few wide buttons).
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun <T> ToolChoice(label: String?, options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    if (label != null) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 6.dp))
    }
    // Few buttons that do not fit on one line: wrapping row instead of horizontal scrolling (button cut off at the edge)
    if (PortfolioTools.isSelectionTooWide(options.map { it.first })) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = if (label == null) 8.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (l, v) -> Chip(l, v == selected) { onSelect(v) } }
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = if (label == null) 8.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (l, v) -> Chip(l, v == selected) { onSelect(v) } }
    }
}

// Selection in equally wide fields without scrolling, spalten per row; the label may wrap onto two lines.
@Composable
fun <T> ToolGrid(label: String?, options: List<Pair<String, T>>, selected: T, spalten: Int = 3, innen: androidx.compose.ui.unit.Dp = 8.dp, onSelect: (T) -> Unit) {
    if (label != null) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 6.dp))
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = if (label == null) 8.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Equally wide fields; with a large system font fewer columns so that no word and no amount wraps
        AdaptiveGrid(spalten.coerceAtLeast(1), Modifier.fillMaxWidth(), abstandX = 8.dp, abstandY = 8.dp, gleicheHoehe = true) {
            options.forEach { (l, v) ->
                val aktiv = v == selected
                Box(
                    Modifier.fillMaxHeight().selectionChip(aktiv, horizontal = innen) { onSelect(v) },
                    contentAlignment = Alignment.Center,
                ) {
                    // If an amount is on the second line, it stays one word
                    val text = if ('\n' in l) l.substringBeforeLast('\n') + "\n" + l.substringAfterLast('\n').nonBreaking() else l
                    Text(text, style = MaterialTheme.typography.labelLarge, color = selectionChipTextColor(aktiv), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
fun ToolNote(text: String, flaeche: Color = areaOf()) {
    ExpandableText(text, Modifier.padding(horizontal = 20.dp, vertical = 10.dp), flaeche = flaeche)
}

// Legend with dots; entries move to the next line as a whole. Other marks (line, band, box,
// triangle) via LegendBar (ui/DiagrammRand.kt).
@Composable
fun ChartLegend(items: List<Pair<String, Color>>) = LegendBar(items.map { (t, c) -> LegendeEintrag(t, c) })

// Several lines over the same points (evenly distributed like the portfolio curve), plus a
// dotted zero line. Dragging with the finger selects a point (selected, reported via onScrub).
@Composable
fun LinesChart(
    lines: List<Pair<List<Double>, Color>>,
    modifier: Modifier = Modifier,
    selected: Int? = null,
    onScrub: (Int?) -> Unit = {},
    baseline: Double? = 0.0,
    scrubben: Boolean = true,
    // Time range (since 0.81): text below the start and end of the lines, and with wertText highest and lowest value on the left
    startLabel: String? = null,
    endLabel: String? = null,
    wertText: ((Double) -> String)? = null,
) {
    val report by rememberUpdatedState(onScrub)
    val messer = rememberTextMeasurer()
    val labelStil = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val n = lines.maxOfOrNull { it.first.size } ?: 0
    // The gesture reads the number of points via a state: new data does not abort the drag.
    val count by rememberUpdatedState(n)
    val dotColor = MaterialTheme.colorScheme.onSurfaceVariant
    val background = MaterialTheme.colorScheme.background
    if (n < 2) { Box(modifier); return }
    val all = lines.flatMap { it.first }.filter { it.isFinite() }
    if (all.isEmpty()) { Box(modifier); return }
    var min = all.min()
    var max = all.max()
    if (baseline != null) { min = minOf(min, baseline); max = maxOf(max, baseline) }
    if (max - min < 1e-9) { max += 1.0; min -= 1.0 }
    val lo = min
    val span = max - min
    Canvas(
        modifier.then(if (scrubben) Modifier.pointerInput(Unit) {
            fun index(x: Float) = ((x / size.width.coerceAtLeast(1)) * (count - 1)).roundToInt().coerceIn(0, (count - 1).coerceAtLeast(0))
            detectHorizontalDragGestures(
                onDragStart = { report(index(it.x)) },
                onDragEnd = { report(null) },
                onDragCancel = { report(null) },
                onHorizontalDrag = { change, _ -> report(index(change.position.x)) },
            )
        } else Modifier),
    ) {
        val randH = if (startLabel != null || endLabel != null) 16.dp.toPx() else 0f
        val hoehe = size.height - randH
        val padV = hoehe * 0.08f
        fun x(i: Int) = size.width * i / (n - 1).toFloat()
        fun y(v: Double) = (padV + (hoehe - 2 * padV) * (1.0 - (v - lo) / span)).toFloat()
        if (baseline != null) {
            val yb = y(baseline)
            // Solid and subtle
            drawLine(dotColor.copy(alpha = 0.45f), Offset(0f, yb), Offset(size.width, yb), strokeWidth = 1.dp.toPx())
        }
        if (randH > 0f) {
            startLabel?.let { drawText(messer.measure(it, labelStil), topLeft = Offset(0f, hoehe + 2.dp.toPx())) }
            endLabel?.let { val t = messer.measure(it, labelStil); drawText(t, topLeft = Offset(size.width - t.size.width, hoehe + 2.dp.toPx())) }
        }
        for ((idx, eintrag) in lines.withIndex().reversed()) {
            val (values, color) = eintrag
            if (values.size < 2) continue
            val path = Path()
            var started = false
            values.forEachIndexed { i, v ->
                if (!v.isFinite()) return@forEachIndexed
                if (!started) { path.moveTo(x(i), y(v)); started = true } else path.lineTo(x(i), y(v))
            }
            drawPath(
                path, color,
                style = Stroke(
                    width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round,
                ),
            )
        }
        if (wertText != null) for ((v, oben) in listOf(max to true, min to false)) {
            val t = messer.measure(wertText(v), labelStil)
            val ty = if (oben) 0f else hoehe - t.size.height
            drawRect(background.copy(alpha = 0.6f), Offset(0f, ty), Size(t.size.width.toFloat(), t.size.height.toFloat()))
            drawText(t, topLeft = Offset(0f, ty))
        }
        if (selected != null && selected in 0 until n) {
            val xs = x(selected)
            drawLine(dotColor.copy(alpha = 0.5f), Offset(xs, 0f), Offset(xs, hoehe), strokeWidth = 1.dp.toPx())
            for ((values, color) in lines) {
                val v = values.getOrNull(selected) ?: continue
                if (!v.isFinite()) continue
                drawCircle(background, radius = 6.dp.toPx(), center = Offset(xs, y(v)))
                drawCircle(color, radius = 4.dp.toPx(), center = Offset(xs, y(v)))
            }
        }
    }
}

// Fan chart of a simulation per year: outside the range outer (e.g. 10 to 90 %), inside
// inner (25 to 75 %), plus the middle line and reference (amount paid in).
// Top left is the highest value of the axis, at the bottom start and end of the time axis.
@Composable
fun FanChart(
    median: DoubleArray,
    outer: Pair<DoubleArray, DoubleArray>?,
    inner: Pair<DoubleArray, DoubleArray>?,
    reference: DoubleArray?,
    color: Color,
    startLabel: String,
    endLabel: String,
    modifier: Modifier = Modifier,
    selected: Int? = null,
    onScrub: (Int?) -> Unit = {},
    yMax: Double? = null,
) {
    val report by rememberUpdatedState(onScrub)
    val n = median.size
    val count by rememberUpdatedState(n)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val refColor = MaterialTheme.colorScheme.onSurfaceVariant
    val background = MaterialTheme.colorScheme.background
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = labelColor)
    if (n < 2) { Box(modifier); return }
    val top = (yMax ?: maxOf(
        outer?.second?.maxOrNull() ?: 0.0, median.maxOrNull() ?: 0.0, reference?.maxOrNull() ?: 0.0, 1.0,
    )) * 1.05
    Canvas(
        modifier.pointerInput(Unit) {
            fun index(x: Float) = ((x / size.width.coerceAtLeast(1)) * (count - 1)).roundToInt().coerceIn(0, (count - 1).coerceAtLeast(0))
            detectHorizontalDragGestures(
                onDragStart = { report(index(it.x)) },
                onDragEnd = { report(null) },
                onDragCancel = { report(null) },
                onHorizontalDrag = { change, _ -> report(index(change.position.x)) },
            )
        },
    ) {
        val labelH = 18.dp.toPx()
        val h = size.height - labelH
        fun x(i: Int) = size.width * i / (n - 1).toFloat()
        fun y(v: Double) = (h - (v.coerceIn(0.0, top) / top) * (h - 4.dp.toPx())).toFloat()
        fun band(lowV: DoubleArray, highV: DoubleArray, alpha: Float) {
            val p = Path()
            p.moveTo(x(0), y(highV[0]))
            for (i in 1 until n) p.lineTo(x(i), y(highV[i]))
            for (i in n - 1 downTo 0) p.lineTo(x(i), y(lowV[i]))
            p.close()
            drawPath(p, color.copy(alpha = alpha))
        }
        // Without an inner range the outer one carries alone and may be bolder
        outer?.let { band(it.first, it.second, if (inner == null) 0.30f else 0.20f) }
        inner?.let { band(it.first, it.second, 0.30f) }
        reference?.let { r ->
            val p = Path()
            p.moveTo(x(0), y(r[0]))
            for (i in 1 until n) p.lineTo(x(i), y(r[i]))
            drawPath(p, refColor, style = Stroke(width = 1.5.dp.toPx()))
        }
        val line = Path()
        line.moveTo(x(0), y(median[0]))
        for (i in 1 until n) line.lineTo(x(i), y(median[i]))
        drawPath(line, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(labelColor.copy(alpha = 0.4f), Offset(0f, h), Offset(size.width, h), strokeWidth = 1.dp.toPx())
        val topText = measurer.measure(Fmt.compactEuro(top / 1.05), labelStyle)
        drawText(topText, topLeft = Offset(0f, 0f))
        val a = measurer.measure(startLabel, labelStyle)
        drawText(a, topLeft = Offset(0f, h + 2.dp.toPx()))
        val b = measurer.measure(endLabel, labelStyle)
        drawText(b, topLeft = Offset(size.width - b.size.width, h + 2.dp.toPx()))
        if (selected != null && selected in 0 until n) {
            val xs = x(selected)
            drawLine(labelColor.copy(alpha = 0.5f), Offset(xs, 0f), Offset(xs, h), strokeWidth = 1.dp.toPx())
            drawCircle(background, radius = 6.dp.toPx(), center = Offset(xs, y(median[selected])))
            drawCircle(color, radius = 4.dp.toPx(), center = Offset(xs, y(median[selected])))
        }
    }
}

// Row with label, value and a share bar below (share from 0 to 1).
@Composable
fun ShareBar(label: String, value: String, share: Double, color: Color, zusatz: String? = null, onClick: (() -> Unit)? = null) {
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clip(RoundedCornerShape(Radius.card)).clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // The addition (such as „2× im Jahr“) is a gray block of non-breaking spaces: it only wraps as a whole,
            // the name before it may wrap, the value on the right never.
            val grau = MaterialTheme.colorScheme.onSurfaceVariant
            Text(
                if (zusatz == null) androidx.compose.ui.text.AnnotatedString(label) else androidx.compose.ui.text.buildAnnotatedString {
                    append(label); append(" ")
                    withStyle(androidx.compose.ui.text.SpanStyle(color = grau)) { append(undivided(zusatz)) }
                },
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
        Canvas(Modifier.fillMaxWidth().padding(top = 5.dp).height(6.dp)) {
            val r = CornerRadius(size.height / 2, size.height / 2)
            drawRoundRect(track, cornerRadius = r)
            val w = (size.width * share.coerceIn(0.0, 1.0)).toFloat()
            if (w > 0f) drawRoundRect(color, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = r)
        }
    }
}

// Co-movement table: per pair the correlation as number and color (ocher = moving together, blue =
// moving opposite, gray = no relation). Deliberately without green and red because this is not a gain or loss.
// labels are on the left and at the top.
@Composable
fun CorrelationGrid(labels: List<String>, value: (Int, Int) -> Double?, modifier: Modifier = Modifier) {
    val signal = LocalSignal.current
    val empty = MaterialTheme.colorScheme.surfaceContainerHigh
    val textColor = MaterialTheme.colorScheme.onSurface
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val measurer = rememberTextMeasurer()
    val cellStyle = MaterialTheme.typography.labelSmall.copy(color = textColor)
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = labelColor)
    val n = labels.size
    if (n < 2) return
    Canvas(modifier) {
        // Names are shown in full: the name column follows the longest name, a column header only if it fits into its column
        val gemessen = labels.map { measurer.measure(it, labelStyle, maxLines = 1, softWrap = false) }
        val labelW = (gemessen.maxOf { it.size.width } + 6.dp.toPx()).coerceAtMost(size.width * 0.4f)
        val labelH = 20.dp.toPx()
        val cell = minOf((size.width - labelW) / n, (size.height - labelH) / n)
        val gap = 2.dp.toPx()
        for (j in 0 until n) {
            val t = gemessen[j]
            if (t.size.width <= cell) drawText(t, topLeft = Offset(labelW + j * cell + (cell - t.size.width) / 2, 0f))
        }
        for (i in 0 until n) {
            val t = gemessen[i]
            drawText(t, topLeft = Offset(0f, labelH + i * cell + (cell - t.size.height) / 2))
            for (j in 0 until n) {
                val left = labelW + j * cell
                val topY = labelH + i * cell
                val c = if (i == j) null else value(i, j)
                val fill = when {
                    c == null -> empty
                    c >= 0 -> lerp(empty, Kategorie.ocker, c.toFloat().coerceIn(0f, 1f) * 0.85f)
                    else -> lerp(empty, Kategorie.blau, (-c).toFloat().coerceIn(0f, 1f) * 0.85f)
                }
                drawRoundRect(fill, topLeft = Offset(left + gap / 2, topY + gap / 2), size = Size(cell - gap, cell - gap),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()))
                if (c != null) {
                    val text = measurer.measure(Fmt.num(c, 1), cellStyle.copy(color = contentColorOn(fill)))
                    drawText(text, topLeft = Offset(left + (cell - text.size.width) / 2, topY + (cell - text.size.height) / 2))
                }
            }
        }
    }
}

// Two horizontal bars for losses or gains (share, -1 to +1), longest bar at full.
@Composable
fun ChangeBar(label: String, change: Double, valueText: String, color: Color, full: Double = 0.8) {
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
        Canvas(Modifier.weight(1f).height(10.dp)) {
            val r = CornerRadius(size.height / 2, size.height / 2)
            drawRoundRect(track, cornerRadius = r)
            val w = (size.width * (abs(change) / full).coerceIn(0.0, 1.0)).toFloat()
            if (w > 0f) drawRoundRect(color, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = r)
        }
        Spacer(Modifier.width(10.dp))
        Text(valueText, style = MaterialTheme.typography.titleSmall, color = color, modifier = Modifier.width(72.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

// Short one-line note (optional) with an info icon on the right; the method is only in the sheet behind it.
@Composable
fun InfoRow(kurz: String?, titel: String, info: String, modifier: Modifier = Modifier) {
    var offen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { offen = true }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Without short text the title is shown; tapping the row opens the explanation
        Text(kurz ?: titel, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.weight(1f))
    }
    if (offen) MarketInfoSheet(titel, info) { offen = false }
}
