package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Grid of columns of equal width. If the longest indivisible word of an entry does not fit into the column width (large
// system font), the entries move into fewer columns, finally one below the other. So no word or value ever breaks within
// the word, and the font stays the same size. With normal font it looks like a row with weight(1f).
// ganzeBreite: the entry never wraps (single-line label), then its full width counts instead of the longest word.
// gleicheHoehe: entries of a row are equally high (for columns that align their value at the bottom).
@Composable
internal fun AdaptivRaster(
    spalten: Int,
    modifier: Modifier = Modifier,
    abstandX: Dp = 12.dp,
    abstandY: Dp = 0.dp,
    gleicheHoehe: Boolean = false,
    ganzeBreite: Boolean = false,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { teile, c ->
        val gx = abstandX.roundToPx()
        val gy = abstandY.roundToPx()
        val breite = if (c.hasBoundedWidth) c.maxWidth else (teile.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0)
        if (teile.isEmpty()) return@Layout layout(breite, 0) {}
        val mins = teile.map { if (ganzeBreite) it.maxIntrinsicWidth(Constraints.Infinity) else it.minIntrinsicWidth(Constraints.Infinity) }
        var n = spalten.coerceIn(1, teile.size)
        while (n > 1 && !mins.all { it <= (breite - gx * (n - 1)) / n }) n--
        val cw = ((breite - gx * (n - 1)) / n).coerceAtLeast(0)
        val zeilen = teile.chunked(n)
        val platzierte = ArrayList<Pair<Int, List<androidx.compose.ui.layout.Placeable>>>()
        var y = 0
        for ((zi, z) in zeilen.withIndex()) {
            val m: List<androidx.compose.ui.layout.Placeable>
            val h: Int
            if (n > 1 && gleicheHoehe) {
                h = z.maxOf { it.minIntrinsicHeight(cw) }
                m = z.map { it.measure(Constraints(minWidth = cw, maxWidth = cw, minHeight = h, maxHeight = h)) }
            } else {
                m = z.map { it.measure(Constraints(minWidth = cw, maxWidth = cw)) }
                h = m.maxOf { it.height }
            }
            if (zi > 0) y += gy
            platzierte += y to m
            y += h
        }
        layout(breite, y) {
            for ((zy, m) in platzierte) m.forEachIndexed { i, p -> p.placeRelative(i * (cw + gx), zy) }
        }
    }
}

// Name for screen readers on a control that has no text itself (switch, checkbox). Changes nothing on screen.
internal fun Modifier.beschreibung(text: String): Modifier = this.semantics { contentDescription = text }

// Number with unit as one word: no line break separates amount and currency symbol.
internal fun String.ohneUmbruch(): String = replace(' ', ' ')

// Row of individual parts, flush left and right, equal gaps (like a Row with equally weighted spacers).
// If the parts no longer fit side by side with a large system font, they move as a whole into a second line without any
// text wrapping or shrinking. With normal font it looks like the plain Row.
@Composable
internal fun ZeileMitUmbruch(modifier: Modifier = Modifier, minAbstand: Dp = 0.dp, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { teile, c ->
        val breite = if (c.hasBoundedWidth) c.maxWidth else teile.sumOf { it.maxIntrinsicWidth(Constraints.Infinity) }
        if (teile.isEmpty()) return@Layout layout(breite, 0) {}
        val lose = Constraints(maxWidth = breite)
        val minLuecke = minAbstand.roundToPx()
        val m = teile.map { it.measure(lose) }
        val zeilen = ArrayList<List<androidx.compose.ui.layout.Placeable>>()
        var aktuell = ArrayList<androidx.compose.ui.layout.Placeable>()
        var summe = 0
        for (p in m) {
            if (aktuell.isNotEmpty() && summe + p.width + minLuecke * aktuell.size > breite) { zeilen += aktuell; aktuell = ArrayList(); summe = 0 }
            aktuell += p
            summe += p.width
        }
        if (aktuell.isNotEmpty()) zeilen += aktuell
        val hoehen = zeilen.map { z -> z.maxOf { it.height } }
        layout(breite, hoehen.sum()) {
            var y = 0
            for ((zi, z) in zeilen.withIndex()) {
                val luecken = z.size - 1
                var rest = breite - z.sumOf { it.width }
                val basis = if (luecken > 0) Math.round(rest.toFloat() / luecken) else 0
                var uebrig = if (luecken > 0) rest - basis * luecken else 0
                var x = 0
                for ((i, p) in z.withIndex()) {
                    p.placeRelative(x, y + Math.round((hoehen[zi] - p.height) / 2f))
                    x += p.width
                    if (i < luecken) {
                        val extra = if (uebrig > 0) 1 else if (uebrig < 0) -1 else 0
                        uebrig -= extra
                        x += basis + extra
                    }
                }
                y += hoehen[zi]
            }
        }
    }
}
