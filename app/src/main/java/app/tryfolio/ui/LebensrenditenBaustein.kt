package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.engine.Lebensrenditen

// Building block in „Markt schlagen“ (beating the market) (0.78): lifetime returns of US stocks since 1926 as a distribution.
// The headline number is the share of stocks with a loss; below it the classes as columns and three rows on the wealth created
// per company.

// Bundled tally, read once; null if the file is missing or unreadable (then the building block is dropped)
internal val lebensrenditenDatei: Lebensrenditen.Datei? by lazy {
    runCatching { Lebensrenditen.readFrom(app.tryfolio.market.Daten.text(Lebensrenditen.DATEI)) }.getOrNull()
}

@Composable
internal fun LifetimeReturnsBlock(d: Lebensrenditen.Datei) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val anteile = remember(d) { Lebensrenditen.sharesOf(d) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
        MarketTitle(beatMarketText("leben.titel"), beatMarketText("leben.info"))
        Text(Fmt.pct(Lebensrenditen.negativeShare(d), 1), style = MaterialTheme.typography.headlineSmall, color = signal.down, maxLines = 1, softWrap = false)
        Text(
            beatMarketText("leben.satz", d.von.toString(), d.bis.toString(), Fmt.num(d.aktien.toDouble(), 0)),
            style = MaterialTheme.typography.bodySmall, color = grau,
        )
        Spacer(Modifier.height(10.dp))
        LifetimeColumns(d, anteile, signal.down, signal.up, beatMarketText("leben.grafik"))
        Text(beatMarketText("leben.grafik"), style = MaterialTheme.typography.labelSmall, color = grau)
        Spacer(Modifier.height(6.dp))
        SituationBarRow(beatMarketText("leben.median"), Fmt.signedPct(d.median, 1), 0.0, if (d.median < 0) signal.down else signal.up, null, balken = {})
        val unter = Lebensrenditen.belowBillsShare(d)
        SituationBarRow(beatMarketText("leben.schatz"), Fmt.pct(unter, 1), unter / 100, signal.down, null, marke = 0.5)
        val alles = Lebensrenditen.totalWealthShare(d)
        SituationBarRow(beatMarketText("leben.alles"), Fmt.pct(alles, 1), alles / 100, signal.up, null)
        val haelfte = Lebensrenditen.halfWealthShare(d)
        SituationBarRow(beatMarketText("leben.haelfte", Fmt.num(d.haelfte.toDouble(), 0)), Fmt.pct(haelfte, 2), haelfte / 100, signal.up, null)
    }
}

// Boundary of a class as an axis label: "−75", "0", "+500"
private fun percentLimitText(prozent: Int): String = when {
    prozent < 0 -> "−" + Fmt.num(-prozent.toDouble(), 0)
    prozent > 0 -> "+" + Fmt.num(prozent.toDouble(), 0)
    else -> "0"
}

// Columns per class, loss and gain in the signal colours. Above each column its share, below the edges the boundaries
// of the classes in percent (the first edge is total loss, the last class is open upwards).
@Composable
private fun LifetimeColumns(d: Lebensrenditen.Datei, anteile: List<Double>, verlust: Color, gewinn: Color, beschreibung: String) {
    val messer = rememberTextMeasurer()
    val klein = TextStyle(fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val max = anteile.maxOrNull()?.takeIf { it > 0 } ?: return
    val oben = remember(anteile) { anteile.map { Fmt.pct(it, 0) } }
    val kanten = remember(d) { d.klassen.map { percentLimitText(it.von) } }
    Canvas(Modifier.fillMaxWidth().height(132.dp).semantics { contentDescription = beschreibung }) {
        val n = anteile.size
        val kopf = 16.dp.toPx()
        val fuss = 16.dp.toPx()
        val luecke = 3.dp.toPx()
        val breite = size.width / n
        val hoehe = size.height - kopf - fuss
        val ecke = CornerRadius(2.dp.toPx())
        for (i in 0 until n) {
            val h = (hoehe * (anteile[i] / max)).toFloat().coerceAtLeast(1.dp.toPx())
            val x = i * breite
            val farbe = if ((d.klassen[i].bis ?: 1) <= 0) verlust else gewinn
            drawRoundRect(farbe, Offset(x + luecke / 2, kopf + hoehe - h), Size(breite - luecke, h), ecke)
            val wert = messer.measure(oben[i], klein.copy(color = farbe), maxLines = 1, softWrap = false)
            drawText(wert, topLeft = Offset(x + (breite - wert.size.width) / 2f, kopf + hoehe - h - wert.size.height - 1.dp.toPx()))
            val kante = messer.measure(kanten[i], klein, maxLines = 1, softWrap = false)
            // The first boundary is left-aligned, all others centred below their edge
            val kx = if (i == 0) 0f else x - kante.size.width / 2f
            drawText(kante, topLeft = Offset(kx, size.height - fuss + 2.dp.toPx()))
        }
    }
}
