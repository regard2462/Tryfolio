package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.engine.Sankey
import app.tryfolio.plattform.horizontalMouseScroll

// Sankey diagram (5.94): nodes as narrow bars, bands semi-transparent in the color of their target (gains
// green, costs and losses red, otherwise gray). Labels outside: the first column on the left, the last on the right, the
// columns in between to the right of the node. The margins follow the labels, the columns are spaced far
// enough apart that every name fits completely next to its node. If the width is not enough for that, the
// diagram can be panned horizontally; names are neither shortened nor made smaller.
@Composable
internal fun SankeyChart(
    d: Sankey.Diagramm, name: (Sankey.Knoten) -> String, betrag: (Double) -> String,
    modifier: Modifier = Modifier, hoehe: Dp = 260.dp,
) {
    val signal = LocalSignal.current
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    val schrift = MaterialTheme.colorScheme.onSurface
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    fun colorFor(a: Sankey.Art): Color = when (a) {
        Sankey.Art.PLUS -> signal.up
        Sankey.Art.MINUS -> signal.down
        Sankey.Art.NEUTRAL -> neutral
    }
    BoxWithConstraints(modifier.fillMaxWidth().height(hoehe)) {
        val verfuegbar = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val aussen = with(dichte) { 6.dp.toPx() }
        val abstand = with(dichte) { 4.dp.toPx() }
        val knotenBreite = with(dichte) { 8.dp.toPx() }
        val luecke = with(dichte) { 10.dp.toPx() }
        val namensStil = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = schrift)
        val zahlStil = TextStyle(fontSize = 10.sp, color = neutral)
        // Columns and values do not depend on the width: arrange once, measure names and amounts unshortened
        val vorab = remember(d, h) { Sankey.arrange(d, 1_000f, h, knotenBreite, luecke) }
        val namen = vorab.plaetze.map { name(it.knoten) }
        val betraege = vorab.plaetze.map { betrag(it.wert) }
        // Names wrap at word boundaries (never in the middle of a word, never shortened); a single word stays whole
        val kappe = remember(namen, namensStil, messer, dichte) {
            val wort = namen.flatMap { it.split(' ') }.maxOfOrNull { w -> messer.measure(w, namensStil, maxLines = 1).size.width } ?: 0
            kotlin.math.ceil(maxOf(wort.toFloat(), 84f * dichte.density)).toInt()
        }
        val texte: Map<String, Pair<TextLayoutResult, TextLayoutResult>> = remember(vorab, namen, betraege, namensStil, zahlStil, messer, kappe) {
            vorab.plaetze.mapIndexed { i, p ->
                p.knoten.id to (messer.measure(namen[i], namensStil, constraints = Constraints(maxWidth = kappe)) to messer.measure(betraege[i], zahlStil, maxLines = 1))
            }.toMap()
        }
        fun widestLineWidth(t: TextLayoutResult): Float = (0 until t.lineCount).maxOfOrNull { t.getLineRight(it) } ?: 0f
        fun textWidth(id: String): Float = texte[id]?.let { maxOf(widestLineWidth(it.first), it.second.size.width.toFloat()) } ?: 0f
        val spalten = vorab.plaetze.map { it.knoten.spalte }.distinct().sorted()
        val erste = spalten.firstOrNull() ?: 0
        val letzte = spalten.lastOrNull() ?: 0
        fun sankeyColumnTextWidth(sp: Int): Float = vorab.plaetze.filter { it.knoten.spalte == sp }.maxOfOrNull { textWidth(it.knoten.id) } ?: 0f
        val links = sankeyColumnTextWidth(erste) + abstand + 2 * dichte.density
        val rechts = (if (letzte != erste) sankeyColumnTextWidth(letzte) else 0f) + abstand + 2 * dichte.density
        val n = spalten.size
        // Column spacing: between two columns there is only the name of the left one (except the first, whose name is on the
        // left). So each gap needs exactly the width of its own name, not that of the widest name.
        val luecken = spalten.dropLast(1).mapIndexed { i, sp ->
            if (n < 3) 60 * dichte.density
            else if (i == 0) 20 * dichte.density
            else abstand + sankeyColumnTextWidth(sp) + 8 * dichte.density
        }
        val xMin = FloatArray(n)
        for (i in 1 until n) xMin[i] = xMin[i - 1] + knotenBreite + luecken[i - 1]
        val innenMin = if (n >= 2) xMin[n - 1] + knotenBreite else knotenBreite
        val gesamt = maxOf(verfuegbar, 2 * aussen + links + rechts + innenMin)
        val innen = gesamt - 2 * aussen - links - rechts
        // Free space is distributed evenly over the gaps
        val extra = if (n >= 2) (innen - innenMin) / (n - 1) else 0f
        val spaltenX = List(n) { xMin[it] + it * extra }
        val lage = remember(d, innen, h, spaltenX) { Sankey.arrange(d, innen, h, knotenBreite, luecke, spaltenX) }
        // Right edge of the rightmost label; if one extends beyond the width, the diagram becomes
        // wide enough for it to fit completely and can be panned (never cut off on the right)
        val rechterRand = lage.plaetze.maxOfOrNull { p ->
            val kante = aussen + links + p.x + knotenBreite
            if (p.knoten.spalte == erste) kante else kante + abstand + textWidth(p.knoten.id)
        } ?: 0f
        val breite = maxOf(gesamt, rechterRand + aussen)
        val schieben = breite > verfuegbar + 0.5f
        val breiteDp = with(dichte) { breite.toDp() }
        val scroll = rememberScrollState()
        // The vertical mouse wheel stays with the page, panning is done by dragging or with the horizontal wheel
        Box(if (schieben) Modifier.fillMaxWidth().fadeRight(scroll).nestedScroll(WischenBehalten).horizontalMouseScroll(scroll, senkrechtesRad = false) else Modifier) {
            Canvas(Modifier.width(breiteDp).height(hoehe)) {
                val x0 = aussen + links
                for (b in lage.baender) {
                    val ziel = if (b.nach.knoten.art != Sankey.Art.NEUTRAL) b.nach.knoten.art else b.von.knoten.art
                    val xa = x0 + b.von.x + knotenBreite
                    val xb = x0 + b.nach.x
                    val m = (xa + xb) / 2
                    val pfad = Path().apply {
                        moveTo(xa, b.y0)
                        cubicTo(m, b.y0, m, b.z0, xb, b.z0)
                        lineTo(xb, b.z1)
                        cubicTo(m, b.z1, m, b.y1, xa, b.y1)
                        close()
                    }
                    drawPath(pfad, colorFor(ziel).copy(alpha = 0.28f))
                }
                // Labels per column from top to bottom, without overlap
                val unten = HashMap<Int, Float>()
                for (p in lage.plaetze) {
                    drawRoundRect(colorFor(p.knoten.art), Offset(x0 + p.x, p.y), Size(knotenBreite, p.h.coerceAtLeast(1.5f)), CornerRadius(2 * density))
                    val (nt, zt) = texte[p.knoten.id] ?: continue
                    val th = nt.size.height + zt.size.height.toFloat()
                    var ty = (p.y + p.h / 2 - th / 2).coerceAtLeast(unten[p.knoten.spalte] ?: 0f)
                    if (ty + th > size.height) ty = size.height - th
                    if (ty < (unten[p.knoten.spalte] ?: 0f) - 1f) continue
                    unten[p.knoten.spalte] = ty + th + 2 * density
                    // Left column right-aligned at the nodes, all others to their right
                    val linksBuendig = p.knoten.spalte == erste
                    val nx = if (linksBuendig) x0 + p.x - abstand - widestLineWidth(nt) else x0 + p.x + knotenBreite + abstand
                    val zx = if (linksBuendig) x0 + p.x - abstand - zt.size.width else nx
                    drawText(nt, topLeft = Offset(nx, ty))
                    drawText(zt, topLeft = Offset(zx, ty + nt.size.height))
                }
            }
        }
    }
}
