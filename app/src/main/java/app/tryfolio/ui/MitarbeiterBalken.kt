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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.MitarbeiterAnsicht
import app.tryfolio.engine.MitarbeiterReihe

// Employee count per year as bars on a scale from zero and a true year axis (one slot per year, missing
// years remain a gap, at most the last 15 years): first and last year below the bars, in between as many
// year numbers as fit without touching; first and last value on the bar, the latest bar in the accent colour.
// A tap or drag shows year and value of the bar under the finger, as in the histories of the neighbouring cards.
@Composable
internal fun EmployeeBars(alle: List<MitarbeiterReihe.Punkt>) {
    val reihe = remember(alle) { MitarbeiterAnsicht.lastOne(alle) }
    val n = reihe.size
    if (n < 2) return
    val plaetze = remember(reihe) { MitarbeiterAnsicht.indexPlacements(reihe) }
    val plaetzeJe = remember(reihe) { reihe.map { MitarbeiterAnsicht.placeFor(reihe, it.jahr) } }
    val akzent = MaterialTheme.colorScheme.primary
    val blass = akzent.copy(alpha = 0.35f)
    val grund = MaterialTheme.colorScheme.outlineVariant
    val schrift = MaterialTheme.colorScheme.onSurfaceVariant
    val text = MaterialTheme.colorScheme.onSurface
    val klein = MaterialTheme.typography.labelSmall
    val messer = rememberTextMeasurer()
    var gewaehlt by remember(reihe) { mutableStateOf<Int?>(null) }
    val hoechster = remember(reihe) { reihe.maxOf { it.anzahl }.toDouble().coerceAtLeast(1.0) }
    Canvas(
        Modifier.fillMaxWidth().height(132.dp).padding(vertical = 4.dp).fingerScrub(reihe) { p, groesse ->
            gewaehlt = p?.let { plaetzeJe.indexOf((it.x / (groesse.width.toFloat() / plaetze)).toInt().coerceIn(0, plaetze - 1)).takeIf { i -> i >= 0 } }
        },
    ) {
        val oben = 18.dp.toPx()
        val unten = 18.dp.toPx()
        val boden = size.height - unten
        val spalte = size.width / plaetze
        val breite = (spalte * 0.62f).coerceAtMost(30.dp.toPx())
        fun y(v: Long) = boden - (boden - oben) * (v / hoechster).toFloat()
        fun middleOf(i: Int) = spalte * plaetzeJe[i] + spalte / 2
        reihe.forEachIndexed { i, pt ->
            val yv = minOf(y(pt.anzahl), boden - 2.dp.toPx())
            val farbe = when {
                i == gewaehlt -> if (i == n - 1) akzent else akzent.copy(alpha = 0.75f)
                i == n - 1 -> akzent
                else -> blass
            }
            drawRoundRect(farbe, Offset(middleOf(i) - breite / 2, yv), Size(breite, boden - yv), CornerRadius(2.dp.toPx(), 2.dp.toPx()))
        }
        drawLine(grund, Offset(0f, boden), Offset(size.width, boden), strokeWidth = 1.dp.toPx())
        val markeBreite = messer.measure("0000", klein).size.width.toFloat()
        MitarbeiterAnsicht.marksOf(plaetze, spalte, markeBreite).forEach { platz ->
            val jahr = reihe.first().jahr + platz
            drawRangeLabel(messer, jahr.toString(), klein.copy(color = if (platz == plaetze - 1) text else schrift), spalte * platz + spalte / 2, boden + 3.dp.toPx())
        }
        val g = gewaehlt
        if (g == null) {
            for (i in listOf(0, n - 1)) {
                val pt = reihe[i]
                drawRangeLabel(messer, Fmt.num(pt.anzahl.toDouble(), 0), klein.copy(color = text), middleOf(i), y(pt.anzahl) - 17.dp.toPx())
            }
        } else {
            val pt = reihe[g]
            drawLine(schrift, Offset(middleOf(g), oben), Offset(middleOf(g), boden), strokeWidth = 1f)
            drawRangeLabel(messer, pt.jahr.toString() + "  " + Fmt.num(pt.anzahl.toDouble(), 0), klein.copy(color = schrift), middleOf(g), 0f)
        }
    }
}

// Text around the center, never beyond the edge of the drawing area
private fun DrawScope.drawRangeLabel(messer: TextMeasurer, text: String, stil: TextStyle, mitteX: Float, oben: Float) {
    val m = messer.measure(text, stil)
    drawText(m, topLeft = Offset((mitteX - m.size.width / 2).coerceIn(0f, (size.width - m.size.width).coerceAtLeast(0f)), oben))
}
