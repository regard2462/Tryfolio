package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import app.tryfolio.engine.ChartLayout
import app.tryfolio.engine.ChartZeichnungen
import app.tryfolio.engine.ZeichenGeometrie
import app.tryfolio.engine.Zeichnung
import app.tryfolio.i18n.ChartZusatzTexte
import app.tryfolio.i18n.S
import app.tryfolio.plattform.horizontalScrollMaus
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

// Werkzeugleiste und Zeichnung des Fibonacci-Retracements im erweiterten Chart (0.81). Die Rechnung steht in
// engine/ZeichenGeometrie.kt, hier nur Bedienleiste, Symbole und Zeichnen.

private val WERKZEUGE = listOf(
    ChartZeichnungen.LINIE, ChartZeichnungen.WAAGERECHT, ChartZeichnungen.FIBONACCI, ChartZeichnungen.ELLIOTT, ChartZeichnungen.NOTIZ, ChartZeichnungen.EMOJI,
)

// Eine Pille je Werkzeug mit gezeichnetem Symbol und Namen, dahinter Rueckgaengig, Auswahl loeschen (nur mit gewaehlter
// Zeichnung) und Alle loeschen (mit Rueckfrage im Aufrufer). aktiv ist der Schluessel des gewaehlten Werkzeugs.
@Composable
internal fun ZeichenLeiste(
    aktiv: String,
    hatZeichnungen: Boolean,
    hatAuswahl: Boolean,
    onWerkzeug: (String) -> Unit,
    onZurueck: () -> Unit,
    onAuswahlLoeschen: () -> Unit,
    onAlleLoeschen: () -> Unit,
) {
    ChipFluss {
        WERKZEUGE.forEach { key ->
            SymbolPille(key, if (key == ChartZeichnungen.ELLIOTT) ChartZusatzTexte.t("ew.name") else S.pcWerkzeug(key), key == aktiv) { onWerkzeug(key) }
        }
        if (hatZeichnungen) {
            SymbolPille("zurueck", S.chartWerkzeug("zurueck"), false, onZurueck)
            if (hatAuswahl) SymbolPille("loeschen", S.chartWerkzeug("auswahl"), false, onAuswahlLoeschen)
            SymbolPille("loeschen", S.chartWerkzeug("loeschen"), false, onAlleLoeschen)
        }
    }
}

@Composable
private fun SymbolPille(key: String, name: String, aktiv: Boolean, onClick: () -> Unit) {
    val schrift = auswahlChipSchrift(aktiv)
    Row(
        Modifier.auswahlChip(aktiv, horizontal = 12.dp, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = name },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(18.dp)) { werkzeugSymbol(key, schrift) }
        Spacer(Modifier.width(7.dp))
        Text(name, style = MaterialTheme.typography.labelLarge, color = schrift, maxLines = 1, softWrap = false)
    }
}

// Mini-Abbild des Werkzeugs im Feld von 18 dp.
private fun DrawScope.werkzeugSymbol(key: String, farbe: Color) {
    val w = size.width
    val h = size.height
    val st = 1.6.dp.toPx()
    val punkt = 1.9.dp.toPx()
    when (key) {
        ChartZeichnungen.LINIE -> {
            drawLine(farbe, Offset(w * 0.18f, h * 0.8f), Offset(w * 0.82f, h * 0.22f), st, StrokeCap.Round)
            drawCircle(farbe, punkt, Offset(w * 0.18f, h * 0.8f)); drawCircle(farbe, punkt, Offset(w * 0.82f, h * 0.22f))
        }
        ChartZeichnungen.WAAGERECHT -> {
            drawLine(farbe, Offset(0f, h / 2f), Offset(w * 0.72f, h / 2f), st, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())))
            drawRoundRect(farbe, Offset(w * 0.68f, h * 0.3f), Size(w * 0.32f, h * 0.4f), CornerRadius(1.5.dp.toPx()))
        }
        ChartZeichnungen.FIBONACCI -> {
            listOf(0.15f to 1f, 0.38f to 0.78f, 0.62f to 0.78f, 0.85f to 1f).forEach { (y, l) ->
                drawLine(farbe, Offset(w * (1f - l), h * y), Offset(w, h * y), st * 0.8f, StrokeCap.Round)
            }
            drawLine(farbe.copy(alpha = 0.55f), Offset(w * 0.12f, h * 0.88f), Offset(w * 0.88f, h * 0.12f), st * 0.7f, StrokeCap.Round)
        }
        ChartZeichnungen.ELLIOTT -> {
            // Impuls aus fuenf Wellen als Linienzug
            val pfad = Path().apply {
                moveTo(w * 0.04f, h * 0.9f); lineTo(w * 0.24f, h * 0.45f); lineTo(w * 0.38f, h * 0.68f)
                lineTo(w * 0.66f, h * 0.12f); lineTo(w * 0.8f, h * 0.4f); lineTo(w * 0.96f, h * 0.06f)
            }
            drawPath(pfad, farbe, style = Stroke(st, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
        ChartZeichnungen.NOTIZ -> {
            drawRoundRect(farbe, Offset(w * 0.08f, h * 0.12f), Size(w * 0.84f, h * 0.62f), CornerRadius(2.dp.toPx()), style = Stroke(st))
            drawPath(Path().apply { moveTo(w * 0.3f, h * 0.74f); lineTo(w * 0.3f, h * 0.94f); lineTo(w * 0.5f, h * 0.74f); close() }, farbe)
            drawLine(farbe, Offset(w * 0.25f, h * 0.36f), Offset(w * 0.75f, h * 0.36f), st * 0.8f, StrokeCap.Round)
        }
        ChartZeichnungen.EMOJI -> {
            val x = w * 0.28f
            drawLine(farbe, Offset(x, h * 0.92f), Offset(x, h * 0.08f), st, StrokeCap.Round)
            drawPath(Path().apply { moveTo(x, h * 0.08f); lineTo(w * 0.9f, h * 0.3f); lineTo(x, h * 0.55f); close() }, farbe)
        }
        "zurueck" -> {
            drawArc(farbe, 200f, 250f, false, Offset(w * 0.18f, h * 0.28f), Size(w * 0.7f, h * 0.62f), style = Stroke(st, cap = StrokeCap.Round))
            drawPath(Path().apply { moveTo(w * 0.04f, h * 0.2f); lineTo(w * 0.42f, h * 0.2f); lineTo(w * 0.2f, h * 0.52f); close() }, farbe)
        }
        else -> {
            drawLine(farbe, Offset(w * 0.2f, h * 0.2f), Offset(w * 0.8f, h * 0.8f), st, StrokeCap.Round)
            drawLine(farbe, Offset(w * 0.8f, h * 0.2f), Offset(w * 0.2f, h * 0.8f), st, StrokeCap.Round)
        }
    }
}

// Stufe als Text: ganze Prozent ohne Nachkommastelle (0, 50, 100), sonst eine (23,6).
internal fun fibStufeText(stufe: Double): String {
    val p = ZeichenGeometrie.stufeProzent(stufe)
    return Fmt.pct(p, if (abs(p - p.roundToInt()) < 1e-9) 0 else 1)
}

// Fibonacci-Retracement: Stufenlinien vom linken Anker bis zum rechten Rand, Band zwischen 38,2 und 61,8 leicht
// getoent, an jeder sichtbaren Stufe rechts Prozent und Kurs auf Flaechenfarbe. Anker ausserhalb des Bildes oder Stufen
// ausserhalb der Skala werden vom Clip des Aufrufers abgeschnitten, die Beschriftung nur bei sichtbaren Stufen gesetzt.
internal fun DrawScope.fibonacciZeichnen(
    z: Zeichnung,
    x1: Float,
    x2: Float,
    yVon: (Double) -> Float,
    breite: Float,
    hoehe: Float,
    farbe: Color,
    grund: Color,
    messer: TextMeasurer,
    kursText: (Double) -> String,
) {
    val d = density
    val links = min(x1, x2)
    val stufen = ZeichenGeometrie.fibKurse(z.p1, z.p2)
    val band1 = yVon(ZeichenGeometrie.fibKurs(z.p1, z.p2, 0.382))
    val band2 = yVon(ZeichenGeometrie.fibKurs(z.p1, z.p2, 0.618))
    if (breite > links) drawRect(farbe.copy(alpha = 0.1f), Offset(links, min(band1, band2)), Size(breite - links, abs(band2 - band1)))
    stufen.forEach { (s, kurs) ->
        val y = yVon(kurs)
        val rand = s == 0.0 || s == 1.0
        drawLine(farbe.copy(alpha = if (rand) 0.95f else 0.7f), Offset(links, y), Offset(breite, y), strokeWidth = (if (rand) 1.5f else 1f) * d)
    }
    drawLine(
        farbe.copy(alpha = 0.6f), Offset(x1, yVon(z.p1)), Offset(x2, yVon(z.p2)),
        strokeWidth = 1f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * d, 4 * d)),
    )
    drawCircle(farbe, 3f * d, Offset(x1, yVon(z.p1))); drawCircle(farbe, 3f * d, Offset(x2, yVon(z.p2)))

    val sichtbar = stufen.filter { (_, kurs) -> yVon(kurs) in 0f..hoehe }
    if (sichtbar.isEmpty()) return
    val stil = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    val texte = sichtbar.map { (s, kurs) -> messer.measure(fibStufeText(s) + "  " + kursText(kurs), stil) }
    val breiteMax = texte.maxOf { it.size.width }.toFloat()
    val pad = 3 * d
    val boxX = breite - breiteMax - 2 * pad - 2 * d
    // Kein Platz neben dem Anker: ohne Beschriftung, die Linien bleiben
    if (boxX < links + 4 * d) return
    val boxH = texte.maxOf { it.size.height } + 2 * pad
    val ys = ChartLayout.markenMitten(sichtbar.map { yVon(it.second) }, boxH, hoehe)
    texte.forEachIndexed { i, t ->
        val oben = ys[i] - boxH / 2f
        drawRoundRect(grund.copy(alpha = 0.88f), Offset(boxX, oben), Size(breiteMax + 2 * pad, boxH), CornerRadius(3 * d))
        drawText(t, color = farbe, topLeft = Offset(boxX + pad, ys[i] - t.size.height / 2f))
    }
}

// Hervorhebung der angetippten Zeichnung: Ringe an den Ankern, breiter Schein auf den Linien.
internal fun DrawScope.zeichnungMarkieren(
    z: Zeichnung,
    xVon: (Long) -> Float,
    yVon: (Double) -> Float,
    breite: Float,
    farbe: Color,
) {
    val d = density
    val schein = farbe.copy(alpha = 0.28f)
    val a = Offset(xVon(z.t1), yVon(z.p1))
    val ring = { p: Offset -> drawCircle(farbe, 8f * d, p, style = Stroke(2f * d)) }
    when (z.art) {
        ChartZeichnungen.WAAGERECHT -> drawLine(schein, Offset(0f, a.y), Offset(breite, a.y), strokeWidth = 8f * d)
        ChartZeichnungen.LINIE -> {
            val b = Offset(xVon(z.t2), yVon(z.p2))
            drawLine(schein, a, b, strokeWidth = 8f * d, cap = StrokeCap.Round)
            ring(a); ring(b)
        }
        ChartZeichnungen.FIBONACCI -> {
            val b = Offset(xVon(z.t2), yVon(z.p2))
            val links = min(a.x, b.x)
            drawLine(schein, Offset(links, a.y), Offset(breite, a.y), strokeWidth = 8f * d)
            drawLine(schein, Offset(links, b.y), Offset(breite, b.y), strokeWidth = 8f * d)
            ring(a); ring(b)
        }
        ChartZeichnungen.ELLIOTT -> {
            val alle = app.tryfolio.engine.ElliottWellen.punkte(z).map { Offset(xVon(it.t), yVon(it.p)) }
            alle.zipWithNext().forEach { (p, q) -> drawLine(schein, p, q, strokeWidth = 8f * d, cap = StrokeCap.Round) }
            alle.forEach { ring(it) }
        }
        else -> ring(a)
    }
}
