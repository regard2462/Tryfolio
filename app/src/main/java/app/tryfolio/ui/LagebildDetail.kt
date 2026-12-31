package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.Durchbrueche
import app.tryfolio.engine.Enso
import app.tryfolio.engine.GlobusFarbe
import app.tryfolio.engine.GlobusKarte
import app.tryfolio.engine.Imf
import app.tryfolio.engine.Lagebild
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.DiagrammTexte
import app.tryfolio.i18n.S
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// [Situation 0.77] Cards of the situation: one card per topic with a small graphic from the real values (scale with mark, bar,
// history, segment bar) and one or two number rows. [0.78] A tap on a value or a graphic expands the
// matching subsection of the table below; a tap on a country, a chokepoint, an area or a topic
// opens its sheet over the situation. The page only changes via the way at the end of the table (LageTabelle.kt).

// Targets of the cards and tables; karte provides the country names
internal class LageZiele(val tippen: (LageTipp) -> Unit, val karte: GlobusKarte?, val state: app.tryfolio.AppState? = null) {
    // Country sheet of the country (alpha-3) over the situation
    fun countryOf(a3: String): () -> Unit = { tippen(LageTipp.Land(a3)) }
    fun bottleneckColor(id: String) = tippen(LageTipp.Engpass(id))
    fun openTension(id: String) = tippen(LageTipp.Spannung(id))
    fun isBreakthrough(id: String) = tippen(LageTipp.Durchbruch(id))
    // Expand or collapse a subsection of a topic's table
    fun sectionOf(t: Lagebild.Thema, tabelle: String): () -> Unit = { tippen(LageTipp.Abschnitt(LageWege.sectionOf(t, tabelle))) }
    fun countryNameOf(a3: String): String = karte?.landByA3(a3)?.let { shortCountryName(if (I18n.lang == Lang.DE) it.de else it.en) } ?: a3
}

// Scrolls the list to the entry with this key, even if it is not yet built (entry by entry downwards).
internal suspend fun LazyListState.scrollToKey(schluessel: Any) {
    val n = layoutInfo.totalItemsCount
    for (i in 0 until n) {
        scrollToItem(i)
        val da = layoutInfo.visibleItemsInfo.firstOrNull { it.key == schluessel }
        if (da != null) { scrollToItem(da.index); return }
    }
}

private fun dayText(tag: Long): String = Fmt.date(tag * 86_400_000L)

@Composable
internal fun marketPowerColor(stufe: Int): Color = when (stufe) {
    0 -> MaterialTheme.colorScheme.primary
    1 -> LocalSignal.current.warn
    else -> LocalSignal.current.down
}

// Header of a card: dot in the colour of the level, title, as-of date, below it the core statement. unten: the card ends here;
// otherwise the table follows as its own entries of the list (CardSegment).
@Composable
internal fun SituationCard(titel: String, stufe: Int, stand: Long?, unten: Boolean = true, inhalt: @Composable ColumnScope.() -> Unit) {
    val sv = MaterialTheme.colorScheme.onSurfaceVariant
    CardSegment(oben = true, unten = unten) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(marketPowerColor(stufe)))
            Spacer(Modifier.width(10.dp))
            Text(titel, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (stand != null) Text(dayText(stand), style = MaterialTheme.typography.labelSmall, color = sv, maxLines = 1, softWrap = false)
        }
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = if (unten) 14.dp else 10.dp), content = inhalt)
    }
}

// Number row of a card: label on the left, value on the right (never wraps)
@Composable
internal fun SituationValue(label: String, wert: String, farbe: Color = MaterialTheme.colorScheme.onSurface, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.rowClick(onClick = onClick) else Modifier).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(wert, style = MaterialTheme.typography.titleSmall, color = farbe, textAlign = TextAlign.End, softWrap = false, maxLines = 1)
    }
}

// Scale from min to max: fill from basis to wert, dot at the value, ring at the previous year's value, line at the mark (threshold)
@Composable
internal fun SituationScale(
    wert: Double, vorher: Double?, min: Double, max: Double, basis: Double, marke: Double?, farbe: Color, onClick: (() -> Unit)? = null,
) {
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val markeFarbe = LocalSignal.current.warn.takeIf { marke != null && marke != basis } ?: grau
    val messer = rememberTextMeasurer()
    val zahlStil = MaterialTheme.typography.labelSmall.copy(color = grau)
    Canvas(Modifier.fillMaxWidth().height(38.dp).then(if (onClick != null) Modifier.rowClick(onClick = onClick) else Modifier)) {
        val rand = 8.dp.toPx()
        val breit = size.width - 2 * rand
        fun x(v: Double) = rand + breit * ((v.coerceIn(min, max) - min) / (max - min)).toFloat()
        val mitte = 11.dp.toPx()
        // Ends and zero point of the scale as a number below the bar
        run {
            // [0.84] Numbers slightly lower, so the mark's line does not cut through the zero
            val ty = mitte + 11.dp.toPx()
            val a = messer.measure(signedNumber(min, 0).let { if (min == 0.0) "0" else it }, zahlStil)
            val b = messer.measure(Fmt.num(max, 0), zahlStil)
            drawText(a, topLeft = Offset(markerLeftEdge(x(min), a.size.width.toFloat(), size.width), ty))
            drawText(b, topLeft = Offset(markerLeftEdge(x(max), b.size.width.toFloat(), size.width), ty))
            if (min < basis && basis < max) {
                val n = messer.measure(Fmt.num(basis, 0), zahlStil)
                val l = markerLeftEdge(x(basis), n.size.width.toFloat(), size.width)
                if (l > a.size.width + 6.dp.toPx() + markerLeftEdge(x(min), a.size.width.toFloat(), size.width) && l + n.size.width < size.width - b.size.width - 6.dp.toPx()) drawText(n, topLeft = Offset(l, ty))
            }
        }
        val dick = 6.dp.toPx()
        drawRoundRect(bahn, Offset(0f, mitte - dick / 2), Size(size.width, dick), CornerRadius(dick / 2))
        marke?.let { drawLine(markeFarbe, Offset(x(it), 2.dp.toPx()), Offset(x(it), mitte + 6.dp.toPx()), strokeWidth = 1.5.dp.toPx()) }
        val a = x(basis)
        val b = x(wert)
        drawRoundRect(farbe, Offset(min(a, b), mitte - dick / 2), Size(abs(b - a).coerceAtLeast(dick), dick), CornerRadius(dick / 2))
        vorher?.let { drawCircle(grau, 5.dp.toPx(), Offset(x(it), mitte), style = Stroke(1.5.dp.toPx())) }
        drawCircle(farbe, 7.dp.toPx(), Offset(x(wert), mitte))
    }
}

// Ring with text: explains the scale's ring (comparison value)
@Composable
internal fun SituationRingText(text: String?, strich: String? = null, strichFarbe: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        if (text != null) {
            Canvas(Modifier.size(10.dp)) { drawCircle(grau, 4.dp.toPx(), style = Stroke(1.5.dp.toPx())) }
            Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
        }
        // Explains the scale's vertical line (zero line or threshold): on the right, in the colour of the line
        if (strich != null) {
            Spacer(Modifier.weight(1f))
            Text(strich, style = MaterialTheme.typography.labelSmall, color = strichFarbe, maxLines = 1, softWrap = false)
        }
    }
}

// One cell per single value (chokepoint, area): the first `hoch` filled in the warning colour, the rest calm
@Composable
internal fun SituationSegments(gesamt: Int, hoch: Int, farbe: Color, modifier: Modifier = Modifier) {
    if (gesamt <= 0) return
    val ruhig = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    Canvas(modifier.fillMaxWidth().height(10.dp)) {
        val n = gesamt.coerceAtMost(48)
        val luecke = 2.dp.toPx()
        val w = (size.width - luecke * (n - 1)) / n
        for (i in 0 until n) drawRoundRect(if (i < hoch) farbe else ruhig, Offset(i * (w + luecke), 0f), Size(w, size.height), CornerRadius(2.dp.toPx()))
    }
}

// Bar from the left; anteil 0 to 1, optionally a second share (red) in front and a mark
@Composable
internal fun SituationBar(anteil: Double, farbe: Color, modifier: Modifier = Modifier, vorn: Double = 0.0, vornFarbe: Color = farbe, marke: Double? = null) {
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(bahn, cornerRadius = r)
        val w = (size.width * anteil.coerceIn(0.0, 1.0)).toFloat()
        if (w > 0f) drawRoundRect(farbe, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = r)
        val v = (size.width * vorn.coerceIn(0.0, 1.0)).toFloat()
        if (v > 0f) drawRoundRect(vornFarbe, size = Size(v.coerceAtLeast(size.height), size.height), cornerRadius = r)
        marke?.let { drawLine(grau, Offset((size.width * it.coerceIn(0.0, 1.0)).toFloat(), -2.dp.toPx()), Offset((size.width * it.coerceIn(0.0, 1.0)).toFloat(), size.height + 2.dp.toPx()), strokeWidth = 1.5.dp.toPx()) }
    }
}

// Row with name, value and bar; a tap opens what is meant
@Composable
internal fun SituationBarRow(
    name: String, wert: String, anteil: Double, farbe: Color, onClick: (() -> Unit)?, vorn: Double = 0.0, vornFarbe: Color = farbe, marke: Double? = null,
    prozent: String? = null,
    // White icon before the name (topics of the breakthroughs)
    symbol: androidx.compose.ui.graphics.vector.ImageVector? = null,
    balken: @Composable (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.rowClick(onClick = onClick) else Modifier).padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (symbol != null) androidx.compose.material3.Icon(symbol, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
            Text(name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Text(wert, style = MaterialTheme.typography.labelLarge, color = farbe, softWrap = false, maxLines = 1)
            if (prozent != null) PercentColumn(prozent, farbe)
        }
        Spacer(Modifier.height(4.dp))
        if (balken != null) balken() else SituationBar(anteil, farbe, Modifier, vorn, vornFarbe, marke)
    }
}

// Share in its own column, as wide as "100 %": the numbers before it line up even if the share has one digit
@Composable
internal fun PercentColumn(text: String, farbe: Color = Color.Unspecified) {
    val stil = MaterialTheme.typography.labelLarge
    val messer = rememberTextMeasurer()
    val breite = with(androidx.compose.ui.platform.LocalDensity.current) { messer.measure(app.tryfolio.ui.Fmt.pct(100.0, 0), stil).size.width.toDp() }
    Text(
        text, style = stil, color = farbe, softWrap = false, maxLines = 1, textAlign = TextAlign.End,
        modifier = Modifier.widthIn(min = breite),
    )
}

// History from points (x, y): line with dots, values above and names below at the dots, guide lines and bands
internal class LageHilfslinie(val y: Double, val farbe: Color, val text: String)
internal class LageBand(val von: Double, val bis: Double, val farbe: Color, val name: String = "")

@Composable
internal fun SituationHistory(
    xs: List<Double>, ys: List<Double>, oben: List<String>, unten: List<String>, farbe: Color,
    hilfslinien: List<LageHilfslinie> = emptyList(), baender: List<LageBand> = emptyList(), onClick: (() -> Unit)? = null,
) {
    if (xs.size < 2 || xs.size != ys.size) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val messer = rememberTextMeasurer()
    val klein = MaterialTheme.typography.labelSmall
    val hoehe = 112.dp
    Canvas(Modifier.fillMaxWidth().height(hoehe).then(if (onClick != null) Modifier.rowClick(onClick = onClick) else Modifier)) {
        val kopf = 6.dp.toPx()
        val fuss = 32.dp.toPx()
        val rand = 4.dp.toPx()
        val flaeche = size.height - kopf - fuss
        val alle = ys + hilfslinien.map { it.y }
        var lo = alle.min()
        var hi = alle.max()
        if (hi - lo < 1e-6) { lo -= 0.5; hi += 0.5 }
        val pad = (hi - lo) * 0.12
        lo -= pad; hi += pad
        val x0 = xs.min()
        val x1 = xs.max()
        fun px(x: Double) = rand + (size.width - 2 * rand) * (if (x1 > x0) ((x - x0) / (x1 - x0)).toFloat() else 0f)
        fun py(y: Double) = kopf + flaeche * (1f - ((y - lo) / (hi - lo)).toFloat())
        for (b in baender) {
            val a = py(min(max(b.von, b.bis), hi)); val z = py(max(min(b.von, b.bis), lo))
            if (z > a) drawRect(b.farbe, Offset(0f, a), Size(size.width, z - a))
            // Name of the band at the edge inside the band: at the top for a band going upwards, otherwise at the bottom
            if (b.name.isNotEmpty() && z > a) {
                val g = messer.measure(b.name, klein.copy(color = grau))
                if (z - a >= g.size.height + 2.dp.toPx()) {
                    val nachOben = max(b.von, b.bis) >= hi
                    drawText(g, topLeft = Offset(size.width - g.size.width - rand, if (nachOben) a + 1.dp.toPx() else z - g.size.height - 1.dp.toPx()))
                }
            }
        }
        for (h in hilfslinien) {
            drawLine(grau.copy(alpha = 0.7f), Offset(0f, py(h.y)), Offset(size.width, py(h.y)), strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
            if (h.text.isNotEmpty()) {
                val g = messer.measure(h.text, klein.copy(color = grau))
                drawText(g, topLeft = Offset(rand, py(h.y) - g.size.height - 1.dp.toPx()))
            }
        }
        val weg = Path()
        xs.indices.forEach { i -> if (i == 0) weg.moveTo(px(xs[i]), py(ys[i])) else weg.lineTo(px(xs[i]), py(ys[i])) }
        drawPath(weg, farbe, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        xs.indices.forEach { i -> drawCircle(farbe, if (i == xs.lastIndex) 5.dp.toPx() else 3.dp.toPx(), Offset(px(xs[i]), py(ys[i]))) }
        // Labels never overlap: the last and the first point first, then the others from the right
        fun drawRangeLabel(texte: List<String>, oben: Float, f: Color) {
            val gemessen = texte.map { if (it.isEmpty()) null else messer.measure(it, klein.copy(color = f)) }
            val da = gemessen.indices.filter { gemessen[it] != null }
            val vorrang = da.sortedBy { if (it == xs.lastIndex) -2 else if (it == 0) -1 else xs.lastIndex - it }
            val wahl = selectMarkers(
                da.map { px(xs[it]) }, da.map { gemessen[it]!!.size.width.toFloat() }, size.width, emptyList(), 4.dp.toPx(),
                vorrang.map { da.indexOf(it) },
            )
            for (k in wahl) {
                val i = da[k]
                val g = gemessen[i]!!
                drawText(g, topLeft = Offset(markerLeftEdge(px(xs[i]), g.size.width.toFloat(), size.width), oben))
            }
        }
        drawRangeLabel(oben, size.height - fuss + 17.dp.toPx(), farbe)
        drawRangeLabel(unten, size.height - fuss + 2.dp.toPx(), grau)
    }
}

// Horizontal bar around the middle (growth with sign), max = absolute value at the edge
@Composable
private fun SituationCenterBar(wert: Double?, max: Double, hoch: Color, tief: Color, modifier: Modifier = Modifier) {
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val strich = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
    Canvas(modifier.height(8.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(bahn, cornerRadius = r)
        if (wert == null) return@Canvas
        val halb = size.width / 2
        val w = (halb * (abs(wert) / max).coerceIn(0.0, 1.0)).toFloat().coerceAtLeast(2.dp.toPx())
        drawRoundRect(if (wert < 0) tief else hoch, Offset(if (wert < 0) halb - w else halb, 0f), Size(w, size.height), r)
        drawLine(strich, Offset(halb, -1.dp.toPx()), Offset(halb, size.height + 1.dp.toPx()), strokeWidth = 1.dp.toPx())
    }
}

private typealias T = Lagebild.Thema

private fun metricOf(a: Lagebild.Aussage, schluessel: String) = a.kennzahlen.firstOrNull { it.schluessel == schluessel }

private fun shareOf(wert: Double, groesst: Double) = if (groesst > 0) abs(wert) / groesst else 0.0

// Business cycle and inflation: two scales with previous-year ring, below them the largest economies with growth and inflation
@Composable
internal fun EconomyContent(a: Lagebild.Aussage, z: LageZiele) {
    val signal = LocalSignal.current
    val primary = MaterialTheme.colorScheme.primary
    val sv = MaterialTheme.colorScheme.onSurfaceVariant
    val w = metricOf(a, "WACHSTUM")
    val inf = metricOf(a, "INFLATION")
    w?.let {
        val farbe = if (it.wert < 0) signal.down else signal.up
        SituationValue(S.lbName("WACHSTUM", it.zusatz.orEmpty()).trim(), lbValueText(it), farbe, onClick = z.sectionOf(T.KONJUNKTUR, "WACHSTUM_LAND"))
        SituationScale(it.wert, it.vorher, -4.0, 8.0, 0.0, 0.0, farbe, onClick = z.sectionOf(T.KONJUNKTUR, "WACHSTUM_LAND"))
        SituationRingText(it.vorher?.let { v -> S.lbPriorYear(Fmt.pct(v, 1)) })
        Spacer(Modifier.height(10.dp))
    }
    inf?.let {
        val hoch = it.wert >= Imf.SCHWELLE_INFLATION_ERHOEHT
        val farbe = if (hoch) signal.warn else primary
        SituationValue(S.lbName("INFLATION", it.zusatz.orEmpty()).trim(), lbValueText(it), farbe, onClick = z.sectionOf(T.KONJUNKTUR, "INFLATION_LAND"))
        SituationScale(it.wert, it.vorher, 0.0, 10.0, 0.0, Imf.SCHWELLE_INFLATION_ERHOEHT, farbe, onClick = z.sectionOf(T.KONJUNKTUR, "INFLATION_LAND"))
        SituationRingText(it.vorher?.let { v -> S.lbPriorYear(Fmt.pct(v, 1)) }, S.lbElevatedFrom(Fmt.pct(Imf.SCHWELLE_INFLATION_ERHOEHT, 0)), signal.warn)
    }
    val laender = (w?.posten.orEmpty().map { it.name } + inf?.posten.orEmpty().map { it.name }).distinct()
    if (laender.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(44.dp + 8.dp))
            Text(S.globusWachstum, style = MaterialTheme.typography.labelSmall, color = sv, textAlign = TextAlign.End, softWrap = false, maxLines = 1, modifier = Modifier.width(64.dp).wrapContentWidth(Alignment.End, unbounded = true))
            Spacer(Modifier.width(8.dp))
            Text(S.globusInflation, style = MaterialTheme.typography.labelSmall, color = sv, textAlign = TextAlign.End, softWrap = false, maxLines = 1, modifier = Modifier.width(56.dp))
        }
        for (c in laender) {
            val g = w?.posten?.firstOrNull { it.name == c }?.wert
            val i = inf?.posten?.firstOrNull { it.name == c }?.wert
            // A country without both values would only get dashes: the row is dropped
            if (g == null && i == null) continue
            Row(
                Modifier.fillMaxWidth().rowClick(onClick = z.countryOf(c)).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(z.countryNameOf(c), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                SituationCenterBar(g, 8.0, signal.up, signal.down, Modifier.width(44.dp))
                Text(
                    g?.let { Fmt.pct(it, 1) } ?: "–", style = MaterialTheme.typography.labelLarge, color = if (g != null && g < 0) signal.down else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.End, softWrap = false, maxLines = 1, modifier = Modifier.width(64.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    i?.let { Fmt.pct(it, 1) } ?: "–", style = MaterialTheme.typography.labelLarge,
                    color = if (i != null && i >= Imf.SCHWELLE_INFLATION_ERHOEHT) signal.warn else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.End, softWrap = false, maxLines = 1, modifier = Modifier.width(56.dp),
                )
            }
        }
    }
}

// Interest rates: policy rate today, below it the expected rate per month as a history, then the expected step
@Composable
internal fun RatesContent(a: Lagebild.Aussage, z: LageZiele) {
    val primary = MaterialTheme.colorScheme.primary
    val ziel: () -> Unit = { z.tippen(LageWege.pathOf(T.ZINSEN)) }
    val heute = metricOf(a, "ZINS_HEUTE")
    val schritte = metricOf(a, "ZINS_SCHRITTE")
    heute?.let { SituationValue(S.lbName("ZINS_HEUTE", "").trim(), lbValueText(it), onClick = ziel) }
    val pfad = schritte?.posten.orEmpty()
    if (pfad.size >= 2) {
        val monate = pfad.map { it.name.toIntOrNull() ?: 0 }
        Text(
            DiagrammTexte.t("zins.verlauf"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        SituationHistory(
            monate.map { it.toDouble() }, pfad.map { it.wert }, pfad.map { Fmt.pct(it.wert, 2) },
            monate.map { if (it == 0) S.zeHeute else S.zeIn(it) }, primary, onClick = ziel,
        )
    } else heute?.let { SituationScale(it.wert, null, 0.0, 8.0, 0.0, null, primary, onClick = ziel) }
    schritte?.let { SituationValue(S.lbName("ZINS_SCHRITTE", "").trim(), lbValueText(it), if (it.auffaellig) LocalSignal.current.warn else MaterialTheme.colorScheme.onSurface, onClick = ziel) }
}

// Geopolitics: wars per country as bars, tension areas with segment bar and threshold
@Composable
internal fun GeopoliticsContent(a: Lagebild.Aussage, z: LageZiele) {
    val signal = LocalSignal.current
    val primary = MaterialTheme.colorScheme.primary
    metricOf(a, "KRIEGE")?.let { k ->
        SituationValue(S.lbName("KRIEGE", k.zusatz.orEmpty()).trim(), lbValueText(k), if (k.wert > 0) signal.down else primary, onClick = z.sectionOf(T.GEOPOLITIK, "KRIEGE"))
        val groesst = k.posten.maxOfOrNull { it.wert } ?: 1.0
        for (p in k.posten) SituationBarRow(z.countryNameOf(p.name), p.wert.toInt().toString(), shareOf(p.wert, groesst), signal.down, z.countryOf(p.name))
    }
    metricOf(a, "SPANNUNG")?.let { k ->
        Spacer(Modifier.height(8.dp))
        SituationValue(S.lbName("SPANNUNG", "").trim(), lbValueText(k), if (k.auffaellig) signal.warn else primary, onClick = z.sectionOf(T.GEOPOLITIK, "SPANNUNG"))
        SituationSegments(k.zusatz?.toIntOrNull() ?: 0, k.wert.toInt(), signal.warn)
        val skala = max(2.0 * Lagebild.SPANNUNG_HOCH, k.posten.maxOfOrNull { it.wert } ?: 0.0)
        for (p in k.posten) {
            val hoch = p.wert >= Lagebild.SPANNUNG_HOCH
            SituationBarRow(
                S.spName(p.name), Fmt.num(p.wert, 1) + "×", shareOf(p.wert, skala), if (hoch) signal.warn else primary,
                { z.openTension(p.name) }, marke = Lagebild.SPANNUNG_HOCH / skala,
            )
        }
        // The line in the bars is the threshold for elevated tension
        SituationRingText(null, S.lbElevatedFrom(Fmt.num(Lagebild.SPANNUNG_HOCH, 1) + "×"), signal.warn)
    }
}

// Commodities and energy: segment bar of the disrupted chokepoints, the sharpest decline, bars of the largest declines
@Composable
internal fun CommoditiesContent(a: Lagebild.Aussage, z: LageZiele) {
    val signal = LocalSignal.current
    val g = metricOf(a, "ENGPASS_GESTOERT")
    val s = metricOf(a, "ENGPASS_SCHLECHTESTER")
    val posten = s?.posten?.takeIf { it.isNotEmpty() } ?: g?.posten.orEmpty()
    val tabelle = z.sectionOf(T.ROHSTOFFE, "ENGPAESSE")
    g?.let {
        SituationValue(S.lbName("ENGPASS_GESTOERT", "").trim(), lbValueText(it), if (it.auffaellig) signal.down else MaterialTheme.colorScheme.onSurface, onClick = tabelle)
        SituationSegments(it.zusatz?.toIntOrNull() ?: 0, it.wert.toInt(), signal.down)
        Spacer(Modifier.height(6.dp))
    }
    s?.let {
        val farbe = Color(GlobusFarbe.bottleneckColor(it.wert, signal.up.toArgb(), signal.down.toArgb()))
        SituationBarRow(S.engName(it.zusatz.orEmpty()), lbValueText(it), 0.0, farbe, { z.bottleneckColor(it.zusatz.orEmpty()) }) { BottleneckBar(it.wert, farbe) }
    }
    // The worst chokepoint is already at the top as the first bar row, do not show it twice
    for (p in posten.filter { p -> s == null || p.name != s.zusatz }) {
        val farbe = Color(GlobusFarbe.bottleneckColor(p.wert, signal.up.toArgb(), signal.down.toArgb()))
        SituationBarRow(S.engName(p.name), Fmt.signedPct(p.wert, 0), 0.0, farbe, { z.bottleneckColor(p.name) }) { BottleneckBar(p.wert, farbe) }
    }
}

// Climate: ENSO state with history of the index (thresholds dashed, bands for El Nino and La Nina), weather disasters per country
@Composable
internal fun ClimateContent(a: Lagebild.Aussage, z: LageZiele) {
    val signal = LocalSignal.current
    val primary = MaterialTheme.colorScheme.primary
    val enso = z.sectionOf(T.KLIMA, "ENSO")
    metricOf(a, "ENSO_ZUSTAND")?.let { SituationValue(S.lbName("ENSO_ZUSTAND", "").trim(), lbValueText(it), if (it.auffaellig) signal.warn else MaterialTheme.colorScheme.onSurface, onClick = enso) }
    metricOf(a, "ENSO_INDEX")?.let { k ->
        val p = k.posten
        if (p.size >= 2) {
            val s = Enso.SCHWELLE
            val unten = p.indices.map { i -> if (i == 0 || i == p.lastIndex) p[i].name else "" }
            val oben = p.indices.map { i -> if (i == p.lastIndex) lbValueText(k) else "" }
            SituationHistory(
                p.indices.map { it.toDouble() }, p.map { it.wert }, oben, unten, primary,
                hilfslinien = listOf(LageHilfslinie(s, primary, signedNumber(s, 1)), LageHilfslinie(-s, primary, signedNumber(-s, 1))),
                baender = listOf(
                    LageBand(s, 99.0, signal.warn.copy(alpha = 0.16f), DiagrammTexte.t("enso.nino")),
                    LageBand(-99.0, -s, signal.link.copy(alpha = 0.16f), DiagrammTexte.t("enso.nina")),
                ),
                onClick = enso,
            )
        } else {
            SituationValue(S.lbName("ENSO_INDEX", "").trim(), lbValueText(k), onClick = enso)
            SituationScale(k.wert, k.vorher, -3.0, 3.0, 0.0, 0.0, primary, onClick = enso)
        }
    }
    metricOf(a, "KATASTROPHEN")?.let { k ->
        Spacer(Modifier.height(8.dp))
        val rot = k.zusatz?.toIntOrNull() ?: 0
        SituationValue(S.lbName("KATASTROPHEN", "").trim(), lbValueText(k), if (rot > 0) signal.down else primary, onClick = z.sectionOf(T.KLIMA, "KATASTROPHEN_LAND"))
        val groesst = k.posten.maxOfOrNull { it.wert } ?: 1.0
        for (p in k.posten) {
            val r = p.zusatz?.toIntOrNull() ?: 0
            SituationBarRow(
                z.countryNameOf(p.name), if (r > 0) S.lbRed(p.wert.toInt().toString(), r.toString()) else p.wert.toInt().toString(),
                shareOf(p.wert, groesst), signal.warn, z.countryOf(p.name), vorn = shareOf(r.toDouble(), groesst), vornFarbe = signal.down,
            )
        }
        // One event can hit several countries: then the sum over the countries is higher than the number of events
        if (k.posten.sumOf { it.wert } > k.wert + 0.5) Text(
            app.tryfolio.i18n.Runde7eTexte.t("kat.hinweis"), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
    }
    // [0.84] further indicators and the effect on markets
    ClimateNewContent(a, z)
}

// Technology: new breakthrough reports of the week, bar per topic
@Composable
internal fun TechnologyContent(a: Lagebild.Aussage, z: LageZiele) {
    val primary = MaterialTheme.colorScheme.primary
    val ziel = z.sectionOf(T.TECHNIK, "DURCHBRUCH_THEMA")
    metricOf(a, "DURCHBRUCH_NEU")?.let { SituationValue(S.lbName("DURCHBRUCH_NEU", "").trim(), lbValueText(it), onClick = ziel) }
    metricOf(a, "DURCHBRUCH_THEMEN")?.let { k ->
        SituationValue(S.lbName("DURCHBRUCH_THEMEN", "").trim(), lbValueText(k), onClick = ziel)
        val groesst = k.posten.maxOfOrNull { it.wert } ?: 1.0
        // Each topic with a white icon and its own muted colour
        for ((i, p) in k.posten.withIndex()) {
            val name = Durchbrueche.topicOf(p.name)?.let { if (I18n.lang == Lang.DE) it.de else it.en } ?: p.name
            val farbe = DURCHBRUCH_FARBEN[i % DURCHBRUCH_FARBEN.size]
            SituationBarRow(name, p.wert.toInt().toString(), shareOf(p.wert, groesst), farbe, { z.isBreakthrough(p.name) }, symbol = breakthroughIcon(p.name))
        }
    }
}
