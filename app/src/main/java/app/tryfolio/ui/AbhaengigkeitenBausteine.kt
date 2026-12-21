package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Einflussverzeichnis.Art
import app.tryfolio.engine.Rohstoffmengen
import app.tryfolio.i18n.S

// [0.76] Building blocks of the card "Abhaengigkeiten und Risiken": calm rows with a small mark for the type of statement
// (reported, measured, derived), bars for shares and points, details to expand directly on the page.

// Small mark for the type: full dot reported, half dot measured, ring derived. Without a type the spot stays free,
// so that the labels line up below each other.
@Composable
internal fun KindBadge(art: Art?, modifier: Modifier = Modifier) {
    val farbe = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
    val m = if (art == null) modifier else modifier.semantics { contentDescription = S.abhKind(art.name) }
    Canvas(m.size(8.dp)) {
        if (art == null) return@Canvas
        val r = size.minDimension / 2f
        val strich = 1.4.dp.toPx()
        when (art) {
            Art.GEMELDET -> drawCircle(farbe, radius = r)
            Art.ABGELEITET -> drawCircle(farbe, radius = r - strich / 2f, style = Stroke(strich))
            Art.GEMESSEN -> {
                drawCircle(farbe, radius = r - strich / 2f, style = Stroke(strich))
                drawArc(farbe, startAngle = 90f, sweepAngle = 180f, useCenter = true, size = Size(r * 2f, r * 2f))
            }
        }
    }
}

// Horizontal bar at full width; anteil 0 to 1
@Composable
internal fun CardShareBar(anteil: Float, farbe: Color, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(anteil.coerceIn(0.02f, 1f)).fillMaxHeight().barFor(farbe))
    }
}

// Row of the card: mark, label on the left, value on the right (never wraps, long labels run into the next line),
// optional second line and bar. With details, a tap expands the details directly below.
@Composable
internal fun DependencyCardRow(
    label: String,
    wert: String = "",
    art: Art? = null,
    unter: String? = null,
    anteil: Float? = null,
    balkenFarbe: Color = MaterialTheme.colorScheme.primary,
    marke: (@Composable () -> Unit)? = null,
    grau: Boolean = false,
    startOffen: Boolean = false,
    // Without mark space: label, subline, bar and details start flush at 20 dp like other sub-lists
    ohneMarke: Boolean = false,
    details: (@Composable ColumnScope.() -> Unit)? = null,
    // [0.84] A tap on the whole row opens an explanation (sheet) instead of expanding details
    onTipp: (() -> Unit)? = null,
) {
    val einzug = if (ohneMarke) 0.dp else 18.dp
    var offen by rememberSaveable(label, unter) { mutableStateOf(startOffen) }
    val sv = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().alpha(if (grau) 0.55f else 1f)
            .then(if (details != null) Modifier.clickable { offen = !offen } else if (onTipp != null) Modifier.clickable(onClick = onTipp) else Modifier)
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!ohneMarke) {
                KindBadge(art)
                Spacer(Modifier.width(10.dp))
            }
            if (marke != null) { marke(); Spacer(Modifier.width(6.dp)) }
            if (wert.isNotEmpty()) LabelAndValue(label, wert, Modifier.weight(1f))
            else Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (details != null) {
                Spacer(Modifier.width(10.dp))
                ExpandArrow(offen)
            }
        }
        unter?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = sv, modifier = Modifier.padding(start = einzug, top = 1.dp))
        }
        if (anteil != null) CardShareBar(anteil, balkenFarbe, Modifier.padding(start = einzug, top = 6.dp))
        if (offen && details != null) Column(Modifier.padding(start = einzug, top = 6.dp)) { details() }
    }
}

// Label left, value right in one line (shared rule ZeilenLayout): if both do not fit side by side, the
// label on the left wraps and the value stays on the right. Only a value over two thirds of the width goes below; the card
// does not output such values (short country names). The value never wraps, the font stays the same.
@Composable
private fun LabelAndValue(label: String, wert: String, modifier: Modifier) {
    val stil = MaterialTheme.typography.bodyMedium
    androidx.compose.ui.layout.Layout(
        content = {
            Text(label, style = stil)
            Text(wert, style = stil, textAlign = TextAlign.End, softWrap = false, maxLines = 1)
        },
        modifier = modifier,
    ) { teile, c ->
        val abstand = 12.dp.roundToPx()
        val breite = c.maxWidth
        val w = teile[1].measure(androidx.compose.ui.unit.Constraints(maxWidth = breite))
        val ganz = teile[0].maxIntrinsicWidth(androidx.compose.ui.unit.Constraints.Infinity)
        if (app.tryfolio.engine.ZeilenLayout.kindFor(ganz, w.width, breite, abstand) != app.tryfolio.engine.ZeilenLayout.Art.WERT_DARUNTER) {
            val l = teile[0].measure(androidx.compose.ui.unit.Constraints(maxWidth = (breite - w.width - abstand).coerceAtLeast(0)))
            val h = maxOf(l.height, w.height)
            layout(breite, h) { l.place(0, (h - l.height) / 2); w.place(breite - w.width, (h - w.height) / 2) }
        } else {
            val l = teile[0].measure(androidx.compose.ui.unit.Constraints(maxWidth = breite))
            layout(breite, l.height + w.height) { l.place(0, 0); w.place(breite - w.width, l.height) }
        }
    }
}

// Detail under an expanded row
@Composable
internal fun DependencyDetailText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp))
}

// Detail with value on the right
@Composable
internal fun DependencyDetailRow(label: String, wert: String) {
    Row(Modifier.fillMaxWidth().padding(top = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(wert, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, softWrap = false, maxLines = 1, textAlign = TextAlign.End)
    }
}

// One country with share as a small bar (production of a commodity)
@Composable
internal fun CountryBar(name: String, prozent: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        CardShareBar(prozent / 100f, AnteilsFarben.sequenceOf(0), Modifier.width(84.dp))
        Spacer(Modifier.width(8.dp))
        Text(Fmt.pct(prozent.toDouble(), 0), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 40.dp))
    }
}

// [0.76] One row of the country table of a commodity: name, quantity, share and value (null: no price)
internal class MengenZeile(val name: String, val menge: String, val anteil: String, val wert: String?)

// Share in percent: under 0.01 percent "< 0,01 %", otherwise two decimals under 1 percent and one above
internal fun sharePercentText(anteil: Double): String =
    if (Rohstoffmengen.isShareSmall(anteil)) "< " + Fmt.pct(Rohstoffmengen.ANTEIL_KLEIN, 2) else Fmt.pct(anteil, if (anteil < 1.0) 2 else 1)

// The table fits if besides the number columns at least nameMin remains for the name (all dimensions in pixels);
// otherwise the name with the share is on top and quantity and value below.
internal fun fitsAsColumns(breite: Int, zahlenBreite: Int, nameMin: Int): Boolean = breite - zahlenBreite >= nameMin

// Countries of a commodity as a table with header row: name on the left (long names run into the next line), quantity, share and
// value right-aligned, never wrapped. If there is too little room for the name next to the numbers, the layout changes: name and share
// in one line, quantity and value below. The font stays the same.
@Composable
internal fun QuantityTable(kopf: MengenZeile, zeilen: List<MengenZeile>) {
    val stil = MaterialTheme.typography.bodySmall
    val sv = MaterialTheme.colorScheme.onSurfaceVariant
    val mitWert = zeilen.any { it.wert != null }
    val alle = listOf(kopf) + zeilen
    androidx.compose.ui.layout.Layout(
        content = {
            alle.forEachIndexed { i, z ->
                val farbe = if (i == 0) sv else MaterialTheme.colorScheme.onSurface
                Text(z.name, style = stil, color = farbe)
                Text(z.menge, style = stil, color = farbe, softWrap = false, maxLines = 1)
                Text(z.anteil, style = stil, color = farbe, softWrap = false, maxLines = 1)
                if (mitWert) Text(z.wert.orEmpty(), style = stil, color = farbe, softWrap = false, maxLines = 1)
            }
        },
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    ) { teile, c ->
        val je = if (mitWert) 4 else 3
        val inf = androidx.compose.ui.unit.Constraints()
        val abstand = 12.dp.roundToPx()
        val nameMin = 110.dp.roundToPx()
        val breite = c.maxWidth
        val zeilenAnzahl = teile.size / je
        // Every cell is measured only once; the number cells at full width, the name only once the width is fixed
        val zahlenZellen = (0 until zeilenAnzahl).map { z -> (1 until je).map { s -> teile[z * je + s].measure(inf) } }
        val zahlen = (0 until je - 1).map { s -> zahlenZellen.maxOf { it[s].width } }
        val zahlenBreite = zahlen.sum() + abstand * (je - 1)
        val spalten = fitsAsColumns(breite, zahlenBreite, nameMin)
        val nameBreite = if (spalten) breite - zahlenBreite else (breite - zahlen[1] - abstand).coerceAtLeast(0)
        // If the longest word of a name does not fit into the name column, the name stands alone over the full width and the
        // numbers below; so a word is never split in the middle
        val eigeneZeile = BooleanArray(zeilenAnzahl) { z -> teile[z * je].minIntrinsicWidth(Int.MAX_VALUE) > nameBreite }
        val namen = (0 until zeilenAnzahl).map { z ->
            teile[z * je].measure(androidx.compose.ui.unit.Constraints(maxWidth = if (eigeneZeile[z]) breite else nameBreite))
        }
        val hoehen = IntArray(zeilenAnzahl) { z ->
            if (eigeneZeile[z]) namen[z].height + (if (spalten) zahlenZellen[z].maxOf { it.height }
                else zahlenZellen[z][1].height + maxOf(zahlenZellen[z][0].height, zahlenZellen[z].getOrNull(2)?.height ?: 0)) + 6.dp.roundToPx()
            else if (spalten) maxOf(namen[z].height, zahlenZellen[z].maxOf { it.height }) + 4.dp.roundToPx()
            else maxOf(namen[z].height, zahlenZellen[z][1].height) + maxOf(zahlenZellen[z][0].height, zahlenZellen[z].getOrNull(2)?.height ?: 0) + 6.dp.roundToPx()
        }
        layout(breite, hoehen.sum()) {
            var y = 0
            for (z in 0 until zeilenAnzahl) {
                val n = namen[z]
                val zz = zahlenZellen[z]
                if (eigeneZeile[z]) {
                    n.place(0, y)
                    val y1 = y + n.height
                    if (spalten) {
                        var xEnde = breite
                        for (s in je - 2 downTo 0) { zz[s].place(xEnde - zz[s].width, y1); xEnde -= zahlen[s] + abstand }
                    } else {
                        zz[1].place(breite - zz[1].width, y1)
                        val y2 = y1 + zz[1].height
                        zz[0].place(0, y2)
                        if (zz.size > 2) zz[2].place(breite - zz[2].width, y2)
                    }
                } else if (spalten) {
                    n.place(0, y)
                    var xEnde = breite
                    for (s in je - 2 downTo 0) { zz[s].place(xEnde - zz[s].width, y); xEnde -= zahlen[s] + abstand }
                } else {
                    n.place(0, y); zz[1].place(breite - zz[1].width, y)
                    val y2 = y + maxOf(n.height, zz[1].height)
                    zz[0].place(0, y2)
                    if (zz.size > 2) zz[2].place(breite - zz[2].width, y2)
                }
                y += hoehen[z]
            }
        }
    }
}

// Title of a subsection; below it, if present, a small line (state, period)
@Composable
internal fun DependencySectionHeader(titel: String, zusatz: String?, erklaerung: (() -> String)? = null) {
    // [0.84] With an explanation, a tap on title and additional line explains
    var offen by rememberSheetOpen("AbhaengigkeitenBausteine:offen#1")
    Column(Modifier.fillMaxWidth().then(if (erklaerung != null) Modifier.clickable { offen = true } else Modifier)) {
        IntermediateHeading(titel)
        zusatz?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f), modifier = Modifier.padding(horizontal = 20.dp))
        }
    }
    if (offen && erklaerung != null) MarketInfoSheet(titel, erklaerung()) { offen = false }
}

// Key statements on the company: short sentences with a dot
@Composable
internal fun KeyStatementsBlock(saetze: List<String>) {
    if (saetze.isEmpty()) return
    IntermediateHeading(S.abhKernTitel)
    saetze.forEach {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
            Box(Modifier.padding(top = 7.dp).size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            Spacer(Modifier.width(12.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
    }
}

// The three marks with their words, once for the whole card; a tap explains them
@Composable
internal fun LegendeZeile() {
    var offen by rememberSheetOpen("AbhaengigkeitenBausteine:offen#2")
    val sv = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().clickable { offen = true }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(Art.GEMELDET, Art.GEMESSEN, Art.ABGELEITET).forEach {
            KindBadge(it)
            Spacer(Modifier.width(5.dp))
            Text(S.abhKind(it.name), style = MaterialTheme.typography.labelSmall, color = sv, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(14.dp))
        }
    }
    if (offen) MarketInfoSheet(S.abhTitel, S.abhInfo) { offen = false }
}

// Unobtrusive row with arrow, e.g. the way to the impact network at the end of the card
@Composable
internal fun QuietLink(titel: String, untertitel: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (untertitel.isNotBlank()) Text(untertitel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f))
        }
        ChevronRight()
    }
}

// Small grey line without a value, e.g. a gap
@Composable
internal fun QuietLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
}
