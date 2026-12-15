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
import app.tryfolio.plattform.horizontalScrollMaus

// Sankey-Diagramm (5.94): Knoten als schmale Balken, Baender halb durchsichtig in der Farbe ihres Ziels (Gewinne
// gruen, Kosten und Verluste rot, sonst grau). Beschriftung aussen: die erste Spalte links, die letzte rechts, die
// Spalten dazwischen rechts neben dem Knoten. Die Raender richten sich nach den Beschriftungen, die Spalten stehen so
// weit auseinander, dass jeder Name ganz neben seinen Knoten passt. Reicht die Breite dafuer nicht, laesst sich das
// Diagramm waagerecht schieben; Namen werden weder gekuerzt noch kleiner.
@Composable
internal fun SankeyDiagramm(
    d: Sankey.Diagramm, name: (Sankey.Knoten) -> String, betrag: (Double) -> String,
    modifier: Modifier = Modifier, hoehe: Dp = 260.dp,
) {
    val signal = LocalSignal.current
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    val schrift = MaterialTheme.colorScheme.onSurface
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    fun farbe(a: Sankey.Art): Color = when (a) {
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
        // Spalten und Werte haengen nicht von der Breite ab: einmal anordnen, Namen und Betraege ungekuerzt messen
        val vorab = remember(d, h) { Sankey.anordnen(d, 1_000f, h, knotenBreite, luecke) }
        val namen = vorab.plaetze.map { name(it.knoten) }
        val betraege = vorab.plaetze.map { betrag(it.wert) }
        // Namen brechen an Wortgrenzen um (nie mitten im Wort, nie gekuerzt); ein einzelnes Wort bleibt ganz
        val kappe = remember(namen, namensStil, messer, dichte) {
            val wort = namen.flatMap { it.split(' ') }.maxOfOrNull { w -> messer.measure(w, namensStil, maxLines = 1).size.width } ?: 0
            kotlin.math.ceil(maxOf(wort.toFloat(), 84f * dichte.density)).toInt()
        }
        val texte: Map<String, Pair<TextLayoutResult, TextLayoutResult>> = remember(vorab, namen, betraege, namensStil, zahlStil, messer, kappe) {
            vorab.plaetze.mapIndexed { i, p ->
                p.knoten.id to (messer.measure(namen[i], namensStil, constraints = Constraints(maxWidth = kappe)) to messer.measure(betraege[i], zahlStil, maxLines = 1))
            }.toMap()
        }
        fun zeilenBreite(t: TextLayoutResult): Float = (0 until t.lineCount).maxOfOrNull { t.getLineRight(it) } ?: 0f
        fun textBreite(id: String): Float = texte[id]?.let { maxOf(zeilenBreite(it.first), it.second.size.width.toFloat()) } ?: 0f
        val spalten = vorab.plaetze.map { it.knoten.spalte }.distinct().sorted()
        val erste = spalten.firstOrNull() ?: 0
        val letzte = spalten.lastOrNull() ?: 0
        fun spaltenText(sp: Int): Float = vorab.plaetze.filter { it.knoten.spalte == sp }.maxOfOrNull { textBreite(it.knoten.id) } ?: 0f
        val links = spaltenText(erste) + abstand + 2 * dichte.density
        val rechts = (if (letzte != erste) spaltenText(letzte) else 0f) + abstand + 2 * dichte.density
        val n = spalten.size
        // Abstand der Spalten: Zwischen zwei Spalten steht nur der Name der linken (ausser der ersten, deren Name links
        // steht). So braucht jede Luecke genau die Breite ihres eigenen Namens, nicht die des breitesten Namens.
        val luecken = spalten.dropLast(1).mapIndexed { i, sp ->
            if (n < 3) 60 * dichte.density
            else if (i == 0) 20 * dichte.density
            else abstand + spaltenText(sp) + 8 * dichte.density
        }
        val xMin = FloatArray(n)
        for (i in 1 until n) xMin[i] = xMin[i - 1] + knotenBreite + luecken[i - 1]
        val innenMin = if (n >= 2) xMin[n - 1] + knotenBreite else knotenBreite
        val gesamt = maxOf(verfuegbar, 2 * aussen + links + rechts + innenMin)
        val innen = gesamt - 2 * aussen - links - rechts
        // Freier Platz verteilt sich gleichmaessig auf die Luecken
        val extra = if (n >= 2) (innen - innenMin) / (n - 1) else 0f
        val spaltenX = List(n) { xMin[it] + it * extra }
        val lage = remember(d, innen, h, spaltenX) { Sankey.anordnen(d, innen, h, knotenBreite, luecke, spaltenX) }
        // Rechter Rand der am weitesten rechts stehenden Beschriftung; ragt eine ueber die Breite hinaus, wird das Diagramm
        // so breit, dass sie ganz drauf steht, und laesst sich schieben (nie rechts abgeschnitten)
        val rechterRand = lage.plaetze.maxOfOrNull { p ->
            val kante = aussen + links + p.x + knotenBreite
            if (p.knoten.spalte == erste) kante else kante + abstand + textBreite(p.knoten.id)
        } ?: 0f
        val breite = maxOf(gesamt, rechterRand + aussen)
        val schieben = breite > verfuegbar + 0.5f
        val breiteDp = with(dichte) { breite.toDp() }
        val scroll = rememberScrollState()
        // Das senkrechte Mausrad bleibt bei der Seite, geschoben wird mit Ziehen oder waagerechtem Rad
        Box(if (schieben) Modifier.fillMaxWidth().rechtsAusblenden(scroll).nestedScroll(WischenBehalten).horizontalScrollMaus(scroll, senkrechtesRad = false) else Modifier) {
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
                    drawPath(pfad, farbe(ziel).copy(alpha = 0.28f))
                }
                // Beschriftungen je Spalte von oben nach unten, ohne Ueberlappung
                val unten = HashMap<Int, Float>()
                for (p in lage.plaetze) {
                    drawRoundRect(farbe(p.knoten.art), Offset(x0 + p.x, p.y), Size(knotenBreite, p.h.coerceAtLeast(1.5f)), CornerRadius(2 * density))
                    val (nt, zt) = texte[p.knoten.id] ?: continue
                    val th = nt.size.height + zt.size.height.toFloat()
                    var ty = (p.y + p.h / 2 - th / 2).coerceAtLeast(unten[p.knoten.spalte] ?: 0f)
                    if (ty + th > size.height) ty = size.height - th
                    if (ty < (unten[p.knoten.spalte] ?: 0f) - 1f) continue
                    unten[p.knoten.spalte] = ty + th + 2 * density
                    // Linke Spalte rechtsbuendig an den Knoten, alle anderen rechts daneben
                    val linksBuendig = p.knoten.spalte == erste
                    val nx = if (linksBuendig) x0 + p.x - abstand - zeilenBreite(nt) else x0 + p.x + knotenBreite + abstand
                    val zx = if (linksBuendig) x0 + p.x - abstand - zt.size.width else nx
                    drawText(nt, topLeft = Offset(nx, ty))
                    drawText(zt, topLeft = Offset(zx, ty + nt.size.height))
                }
            }
        }
    }
}
