package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.engine.ChartLayout
import app.tryfolio.engine.ElliottWellen
import app.tryfolio.engine.Zeichnung
import app.tryfolio.i18n.ChartZusatzTexte
import app.tryfolio.ui.umbruch.Text

// Wave count in the advanced chart (calculation in engine/ElliottWellen.kt): polyline through the set points with their
// names, plus the guide lines of the next wave. Counting is not automatic, the user sets the points.

// Polyline, points and names. The name is above a high and below a low. The guide lines of the next wave
// run from the last point to the right, dashed and pale, with the wave's name, ratio and price at the right edge.
internal fun DrawScope.elliottZeichnen(
    z: Zeichnung,
    xVon: (Long) -> Float,
    yVon: (Double) -> Float,
    breite: Float,
    hoehe: Float,
    farbe: Color,
    grund: Color,
    messer: TextMeasurer,
    kursText: (Double) -> String,
) {
    val d = density
    val alle = ElliottWellen.punkte(z)
    val pkt = alle.map { Offset(xVon(it.t), yVon(it.p)) }
    val stil = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold)

    // Guide lines below the polyline
    val linien = ElliottWellen.hilfslinien(alle.map { it.p })
    val start = pkt.last().x
    linien.forEach { h ->
        val y = yVon(h.kurs)
        drawLine(farbe.copy(alpha = 0.5f), Offset(start, y), Offset(breite, y), strokeWidth = 1f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * d, 4 * d)))
    }
    val sichtbar = linien.filter { yVon(it.kurs) in 0f..hoehe }
    if (sichtbar.isNotEmpty()) {
        val texte = sichtbar.map { h -> messer.measure("W" + h.welle + "  " + fibStufeText(h.anteil) + "  " + kursText(h.kurs), stil) }
        val pad = 3 * d
        val boxH = texte.maxOf { it.size.height } + 2 * pad
        val ys = ChartLayout.markenMitten(sichtbar.map { yVon(it.kurs) }, boxH, hoehe)
        texte.forEachIndexed { i, t ->
            val boxX = breite - t.size.width - 2 * pad - 2 * d
            // No room to the right of the last point: the line stays without a label
            if (boxX < start + 4 * d) return@forEachIndexed
            val oben = ys[i] - boxH / 2f
            drawRoundRect(grund.copy(alpha = 0.88f), Offset(boxX, oben), Size(t.size.width + 2 * pad, boxH), CornerRadius(3 * d))
            drawText(t, color = farbe.copy(alpha = 0.9f), topLeft = Offset(boxX + pad, ys[i] - t.size.height / 2f))
        }
    }

    // Polyline
    if (pkt.size >= 2) {
        val pfad = Path().apply { pkt.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
        drawPath(pfad, farbe, style = Stroke(width = 2f * d, join = StrokeJoin.Round))
    }
    pkt.forEach { drawCircle(farbe, 3f * d, it) }

    // Names of the points
    pkt.forEachIndexed { i, p ->
        val t = messer.measure(ElliottWellen.marke(i), stil)
        val hoch = (i == 0 || alle[i].p >= alle[i - 1].p) && (i == alle.lastIndex || alle[i].p >= alle[i + 1].p)
        val pad = 2 * d
        val ty = (if (hoch) p.y - t.size.height - 6 * d else p.y + 6 * d).coerceIn(0f, (hoehe - t.size.height).coerceAtLeast(0f))
        val tx = (p.x - t.size.width / 2f).coerceIn(pad, (breite - t.size.width - pad).coerceAtLeast(pad))
        drawRoundRect(grund.copy(alpha = 0.8f), Offset(tx - pad, ty - pad / 2), Size(t.size.width + 2 * pad, t.size.height + pad), CornerRadius(3 * d))
        drawText(t, color = farbe, topLeft = Offset(tx, ty))
    }
}

// Violations of the three basic rules as small text below the chart, without an icon. Without a violation nothing is shown.
@Composable
internal fun ElliottRegelText(z: Zeichnung?) {
    val verstoesse = if (z == null) emptyList() else ElliottWellen.pruefen(ElliottWellen.punkte(z).map { it.p })
    if (verstoesse.isEmpty()) return
    val signal = LocalSignal.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        verstoesse.forEach { r ->
            val key = when (r) {
                ElliottWellen.Regel.WELLE2 -> "ew.regel2"
                ElliottWellen.Regel.WELLE3 -> "ew.regel3"
                ElliottWellen.Regel.WELLE4 -> "ew.regel4"
            }
            Text(ChartZusatzTexte.t(key), style = MaterialTheme.typography.bodySmall, color = signal.warn)
        }
    }
}

// Short note on the tool: own interpretation, not a signal.
@Composable
internal fun ElliottHinweis() {
    Text(
        ChartZusatzTexte.t("ew.hinweis"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
    )
}
