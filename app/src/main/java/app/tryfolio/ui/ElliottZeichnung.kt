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

// Wellenzaehlung im erweiterten Chart (Rechnung in engine/ElliottWellen.kt): Linienzug durch die gesetzten Punkte mit ihren
// Namen, dazu die Hilfslinien der naechsten Welle. Gezaehlt wird nicht automatisch, die Punkte setzt der Nutzer.

// Linienzug, Punkte und Namen. Der Name steht ueber einem Hoch und unter einem Tief. Die Hilfslinien der naechsten Welle
// laufen vom letzten Punkt nach rechts, gestrichelt und blass, mit Name der Welle, Anteil und Kurs am rechten Rand.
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

    // Hilfslinien unter dem Linienzug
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
            // Kein Platz rechts vom letzten Punkt: die Linie bleibt ohne Beschriftung
            if (boxX < start + 4 * d) return@forEachIndexed
            val oben = ys[i] - boxH / 2f
            drawRoundRect(grund.copy(alpha = 0.88f), Offset(boxX, oben), Size(t.size.width + 2 * pad, boxH), CornerRadius(3 * d))
            drawText(t, color = farbe.copy(alpha = 0.9f), topLeft = Offset(boxX + pad, ys[i] - t.size.height / 2f))
        }
    }

    // Linienzug
    if (pkt.size >= 2) {
        val pfad = Path().apply { pkt.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
        drawPath(pfad, farbe, style = Stroke(width = 2f * d, join = StrokeJoin.Round))
    }
    pkt.forEach { drawCircle(farbe, 3f * d, it) }

    // Namen der Punkte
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

// Verstoesse gegen die drei Grundregeln als kleiner Text unter dem Chart, ohne Symbol. Ohne Verstoss steht nichts da.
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

// Kurzer Hinweis beim Werkzeug: eigene Deutung, kein Signal.
@Composable
internal fun ElliottHinweis() {
    Text(
        ChartZusatzTexte.t("ew.hinweis"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
    )
}
