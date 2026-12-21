package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

// Bars per period (year or quarter) on a scale from zero, label below the bar, as many as fit without touching;
// the number is above the bar (where it fits into the column, first and last always), the latest in the accent color. A tap or drag shows name and value of the
// bar under the finger. Same design as EmployeeBars, with free labels instead of year numbers.
@Composable
internal fun CompanyBars(werte: List<Pair<String, Double>>, format: (Double) -> String) {
    val n = werte.size
    if (n < 2) return
    val akzent = MaterialTheme.colorScheme.primary
    val blass = akzent.copy(alpha = 0.35f)
    val grund = MaterialTheme.colorScheme.outlineVariant
    val schrift = MaterialTheme.colorScheme.onSurfaceVariant
    val text = MaterialTheme.colorScheme.onSurface
    val klein = MaterialTheme.typography.labelSmall
    val messer = rememberTextMeasurer()
    var gewaehlt by remember(werte) { mutableStateOf<Int?>(null) }
    val hoechster = remember(werte) { werte.maxOf { it.second }.coerceAtLeast(1e-9) }
    Canvas(
        Modifier.fillMaxWidth().height(132.dp).padding(horizontal = 20.dp, vertical = 4.dp).fingerScrub(werte) { p, groesse ->
            gewaehlt = p?.let { (it.x / (groesse.width.toFloat() / n)).toInt().coerceIn(0, n - 1) }
        },
    ) {
        val oben = 18.dp.toPx()
        val unten = 18.dp.toPx()
        val boden = size.height - unten
        val spalte = size.width / n
        val breite = (spalte * 0.62f).coerceAtMost(30.dp.toPx())
        fun y(v: Double) = boden - (boden - oben) * (v / hoechster).toFloat()
        fun middleOf(i: Int) = spalte * i + spalte / 2
        werte.forEachIndexed { i, (_, v) ->
            val yv = minOf(y(v), boden - 2.dp.toPx())
            val farbe = when {
                i == gewaehlt -> if (i == n - 1) akzent else akzent.copy(alpha = 0.75f)
                i == n - 1 -> akzent
                else -> blass
            }
            if (v > 0) drawRoundRect(farbe, Offset(middleOf(i) - breite / 2, yv), Size(breite, boden - yv), CornerRadius(2.dp.toPx(), 2.dp.toPx()))
        }
        drawLine(grund, Offset(0f, boden), Offset(size.width, boden), strokeWidth = 1.dp.toPx())
        // Labels: every k-th, backwards from the last bar, so that the last one is always there
        val bezBreite = werte.maxOf { messer.measure(it.first, klein).size.width } + 6.dp.toPx()
        val schritt = ceil(bezBreite / spalte).toInt().coerceAtLeast(1)
        for (i in n - 1 downTo 0 step schritt) {
            drawRangeLabel(messer, werte[i].first, klein.copy(color = if (i == n - 1) text else schrift), middleOf(i), boden + 3.dp.toPx())
        }
        val g = gewaehlt
        if (g == null) {
            // Number above every bar whose number fits into the column (so neighbors never touch); first and last
            // values are always there, even if the number is wider than the column.
            // A number that is wider than its column (first, last) must not cover a neighboring bar or another
            // number: it slides over the taller neighboring bar, and where there is no room for that, it is dropped (tap shows it).
            val belegt = ArrayList<androidx.compose.ui.geometry.Rect>()
            for (i in 0 until n) {
                val v = werte[i].second
                if (v <= 0) continue
                val t = format(v)
                val m = messer.measure(t, klein)
                val passt = m.size.width <= spalte - 2.dp.toPx()
                if (!passt && i != 0 && i != n - 1) continue
                val links = (middleOf(i) - m.size.width / 2).coerceIn(0f, (size.width - m.size.width).coerceAtLeast(0f))
                var yo = y(v) - 17.dp.toPx()
                if (!passt) {
                    for (j in 0 until n) {
                        if (j == i || werte[j].second <= 0) continue
                        val bx0 = middleOf(j) - breite / 2
                        val bx1 = middleOf(j) + breite / 2
                        if (bx1 > links && bx0 < links + m.size.width) yo = minOf(yo, minOf(y(werte[j].second), boden) - 2.dp.toPx() - m.size.height)
                    }
                }
                val r = androidx.compose.ui.geometry.Rect(links, yo, links + m.size.width, yo + m.size.height)
                if (yo < 0f || belegt.any { it.overlaps(r) }) continue
                belegt.add(r)
                drawRangeLabel(messer, t, klein.copy(color = text), middleOf(i), yo)
            }
        } else {
            drawLine(schrift, Offset(middleOf(g), oben), Offset(middleOf(g), boden), strokeWidth = 1f)
            drawRangeLabel(messer, werte[g].first + "  " + format(werte[g].second), klein.copy(color = schrift), middleOf(g), 0f)
        }
    }
}

// Text around the center, never beyond the edge of the drawing area
private fun DrawScope.drawRangeLabel(messer: TextMeasurer, text: String, stil: TextStyle, mitteX: Float, oben: Float) {
    val m = messer.measure(text, stil)
    drawText(m, topLeft = Offset((mitteX - m.size.width / 2).coerceIn(0f, (size.width - m.size.width).coerceAtLeast(0f)), oben))
}
