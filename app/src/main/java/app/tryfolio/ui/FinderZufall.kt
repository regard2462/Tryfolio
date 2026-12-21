package app.tryfolio.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.FinderRueckblickMessung
import app.tryfolio.engine.Zufallsdepots
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.i18n.FinderZufallTexte
import kotlin.math.max
import kotlin.math.min

// Random portfolios in the stock finder's look back (rewritten 0.81): heading with the years of the file, core line
// with finder after costs and comparison index per year, below it the share of drawn portfolios that the finder has
// beaten after costs, and the distribution of these portfolios with the finder's mark. The numbers are in the
// bundled summary; the share after costs is, as long as the file does not have it, filled in from the steps of the
// distribution (Zufallsdepots.anteilUnter).

private fun randomTestText(key: String, vararg w: String): String = FinderZufallTexte.text(I18n.lang == Lang.DE, key, w.toList())

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun FinderRandomSection(r: FinderRueckblickMessung.Datei) {
    val v = r.zufall
    if (v == null || v.quantile.size < 3) return
    // Finder after costs: from the distribution, otherwise from the monthly reshuffling of the file
    val netto = v.auswahlNetto ?: r.strategie?.top20Netto ?: return
    val anteil = v.netPercentile(netto) ?: return
    val genaehert = v.besserAlsNetto == null
    // Comparison: S&P 500; with a different universe the average of its securities that the file has
    val vergleich = r.strategie?.let { s -> if (r.universum.isEmpty()) "S&P 500" to s.spx else randomTestText("uniNdx") to s.universum }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val normal = MaterialTheme.colorScheme.onSurface
    var info by rememberSheetOpen("FinderZufall:info#1")
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { info = true }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(randomTestText("kopf", r.von.take(4), r.bis.take(4)), style = MaterialTheme.typography.titleMedium, color = normal, modifier = Modifier.weight(1f))
        }
        // Core line: each item as a whole, moving to the next line when space is short
        FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RandomTestValue(randomTestText("finderNetto"), Fmt.signedPct(netto * 100, 1), normal)
            if (vergleich != null) RandomTestValue(vergleich.first, Fmt.signedPct(vergleich.second * 100, 1), normal)
        }
        Text(
            randomTestText("kern", Fmt.pct(anteil * 100, 0), Fmt.num(v.anzahl.toDouble(), 0), v.groesse.toString()),
            style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 8.dp),
        )
        // The comparison with the index is in plain text next to the share: ahead of most random portfolios, but behind the index
        if (vergleich != null) {
            val diff = (netto - vergleich.second) * 100.0
            Text(
                randomTestText(if (diff >= 0) "gegenUeber" else "gegenUnter", vergleich.first, Fmt.num(kotlin.math.abs(diff), 1)),
                style = MaterialTheme.typography.bodySmall, color = if (diff >= 0) LocalSignal.current.up else LocalSignal.current.down,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        RandomDistribution(v, netto, normal, vergleich?.let { randomTestText("indexMarke", it.first, Fmt.signedPct(it.second * 100, 1)) to it.second })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            val klein = MaterialTheme.typography.labelSmall
            Text(Fmt.signedPct(v.quantile.first() * 100, 1), style = klein, color = grau, maxLines = 1, softWrap = false)
            Text(randomTestText("mitte", Fmt.signedPct(v.median * 100, 1)), style = klein, color = grau, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            Text(Fmt.signedPct(v.quantile.last() * 100, 1), style = klein, color = grau, maxLines = 1, softWrap = false)
        }
    }
    if (info) MarketInfoSheet(
        randomTestText("titel"),
        randomTestText("info", Fmt.num(v.anzahl.toDouble(), 0), v.groesse.toString(), v.monate.toString(), Fmt.signedPct(v.quantileOfSorted(0.05) * 100, 1), Fmt.signedPct(v.quantileOfSorted(0.95) * 100, 1)) +
            if (genaehert) "\n\n" + randomTestText("infoNaeherung") else "",
    ) { info = false }
}

// One value of the core line: label small above, number with "pro Jahr" (per year) on one line.
@Composable
private fun RandomTestValue(bezeichnung: String, wert: String, farbe: androidx.compose.ui.graphics.Color) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        Text(bezeichnung, style = MaterialTheme.typography.labelSmall, color = grau)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(wert, style = MaterialTheme.typography.titleMedium, color = farbe, maxLines = 1, softWrap = false)
            Text(" " + randomTestText("proJahr"), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.padding(bottom = 2.dp))
        }
    }
}

// Distribution from the steps: the same number of random portfolios per step, narrow steps are high (dense). The finder after
// costs as a vertical mark with label.
@Composable
private fun RandomDistribution(v: Zufallsdepots.Verteilung, auswahl: Double, farbe: androidx.compose.ui.graphics.Color, index: Pair<String, Double>? = null) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val saeule = Kategorie.blau.copy(alpha = 0.55f)
    val messer = rememberTextMeasurer()
    val stil = MaterialTheme.typography.labelSmall.copy(color = farbe)
    val marke = randomTestText("finder", Fmt.signedPct(auswahl * 100, 1))
    val indexFarbe = Kategorie.ocker
    // Second mark for the comparison index: its own line above the columns so that the labels do not overlap
    Canvas(Modifier.fillMaxWidth().height(if (index != null) 102.dp else 86.dp).padding(top = 6.dp)) {
        val q = v.quantile
        val lo = q.first()
        val hi = q.last()
        val spanne = (hi - lo).takeIf { it > 1e-9 } ?: return@Canvas
        val kopf = if (index != null) 34.dp.toPx() else 18.dp.toPx()
        val boden = size.height - 1.dp.toPx()
        val hoehe = boden - kopf
        fun x(r: Double) = ((r - lo) / spanne).coerceIn(0.0, 1.0).toFloat() * size.width
        // Density per step; the outermost steps are long and flat
        val dichte = (1 until q.size).map { i -> 1.0 / max(q[i] - q[i - 1], spanne / 400) }
        val hoechste = dichte.max()
        for (i in 1 until q.size) {
            val a = x(q[i - 1])
            val b = x(q[i])
            val h = (dichte[i - 1] / hoechste).toFloat() * hoehe
            drawRect(saeule, Offset(a, boden - h), Size(max(b - a - 0.5.dp.toPx(), 0.5.dp.toPx()), h))
        }
        drawLine(grau.copy(alpha = 0.6f), Offset(0f, boden), Offset(size.width, boden), strokeWidth = 1.dp.toPx())
        // Mark of the finder after costs
        val mx = x(auswahl)
        drawLine(farbe, Offset(mx, kopf - 2.dp.toPx()), Offset(mx, boden), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        val text = messer.measure(marke, stil, maxLines = 1, softWrap = false)
        val tx = min(max(mx - text.size.width / 2f, 0f), max(size.width - text.size.width, 0f))
        drawText(text, topLeft = Offset(tx, 0f))
        // Mark of the comparison index (S&P 500 or average of the universe): dashed, in another color, label one line lower
        if (index != null) {
            val ix = x(index.second)
            drawLine(
                indexFarbe, Offset(ix, kopf - 2.dp.toPx()), Offset(ix, boden), strokeWidth = 2.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
            )
            val t2 = messer.measure(index.first, stil.copy(color = indexFarbe), maxLines = 1, softWrap = false)
            val tx2 = min(max(ix - t2.size.width / 2f, 0f), max(size.width - t2.size.width, 0f))
            drawText(t2, topLeft = Offset(tx2, text.size.height + 1.dp.toPx()))
        }
    }
}
