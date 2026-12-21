package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import app.tryfolio.i18n.S
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.MarktSchlagen
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.MarktTexte

// „Markt schlagen“ (beating the market) tool (0.78): per building block a headline number, a sentence and a graphic; figures and calculations from
// engine/MarktSchlagen.kt, sources collected at the end of the page.

internal fun beatMarketText(key: String, vararg w: String): String = MarktTexte.text(I18n.lang == Lang.DE, key, w.toList())

// Columns of the dot grid; 100 dots give five rows
private const val PUNKT_SPALTEN = 20

@Composable
internal fun BeatTheMarketTool(onOpen: (String) -> Unit) {
    val signal = LocalSignal.current
    val bezug = Kategorie.blau
    val m = MarktSchlagen

    // Active equity funds versus passive funds and ETFs
    MarketBlock(MarktSchlagen.Baustein.FONDS, beatMarketText("punkte", Fmt.num(m.fundGap(), 1)), signal.down) {
        val max = m.FONDS_ETF.wert
        SituationBarRow(beatMarketText("fonds.etf"), Fmt.pct(m.FONDS_ETF.wert, 1), m.FONDS_ETF.wert / max, bezug, null)
        SituationBarRow(beatMarketText("fonds.passiv"), Fmt.pct(m.FONDS_PASSIV.wert, 1), m.FONDS_PASSIV.wert / max, bezug, null)
        SituationBarRow(beatMarketText("fonds.aktiv"), Fmt.pct(m.FONDS_AKTIV.wert, 1), m.FONDS_AKTIV.wert / max, signal.down, null)
    }
    SeparatorLine()

    // Index funds versus their index: the funds' filings with the SEC
    IndexGapBlock()

    // Costs over the years: two histories from the same investment
    // The example amount is round in the display currency (10.000 $ instead of 11.020 $ from 10.000 EUR)
    val start = Fmt.eurosFromInput(m.RECHNUNG_START)
    val etf = remember(start) { m.costCurve(m.KOSTEN_ETF.wert, start = start) }
    val aktiv = remember(start) { m.costCurve(m.KOSTEN_AKTIV.wert, start = start) }
    MarketBlock(
        MarktSchlagen.Baustein.KOSTEN, Fmt.parseEuroAmount(m.costGap() * start / m.RECHNUNG_START, 0), signal.down,
        titelWerte = listOf(Fmt.num(m.RECHNUNG_JAHRE.toDouble(), 0)),
        satzWerte = listOf(Fmt.pct(m.KOSTEN_AKTIV.wert, 2), Fmt.pct(m.KOSTEN_ETF.wert, 2), Fmt.parseEuroAmount(start, 0), Fmt.pct(m.RECHNUNG_BRUTTO, 0)),
    ) {
        MarketHistory(etf, aktiv, bezug, signal.down)
        Spacer(Modifier.height(6.dp))
        SituationBarRow(beatMarketText("kosten.etf"), Fmt.parseEuroAmount(etf.last(), 0), 1.0, bezug, null)
        SituationBarRow(beatMarketText("kosten.aktiv"), Fmt.parseEuroAmount(aktiv.last(), 0), aktiv.last() / etf.last(), signal.down, null)
    }
    SeparatorLine()

    // Few companies explain the excess return
    MarketBlock(MarktSchlagen.Baustein.WENIGE, Fmt.pct(m.WENIGE_USA.wert, 0), signal.up) {
        MarketDots(m.pointsOf(m.WENIGE_USA.wert), signal.up)
    }
    SeparatorLine()

    // Majority of stocks behind short-term government bonds
    MarketBlock(MarktSchlagen.Baustein.SCHATZ, Fmt.pct(m.SCHATZ_WELT.wert, 1), signal.down) {
        SituationBarRow(beatMarketText("schatz.welt"), Fmt.pct(m.SCHATZ_WELT.wert, 1), m.SCHATZ_WELT.wert / 100, signal.down, null, marke = 0.5)
        SituationBarRow(beatMarketText("schatz.usa"), Fmt.pct(m.SCHATZ_USA.wert, 1), m.SCHATZ_USA.wert / 100, signal.down, null, marke = 0.5)
    }
    SeparatorLine()

    // Lifetime returns of US stocks as a distribution (bundled tally)
    val leben = lebensrenditenDatei
    if (leben != null) {
        LifetimeReturnsBlock(leben)
        SeparatorLine()
    }

    // Return patterns from research before and after their publication (ui/MarktAnomalien.kt)
    MarketAnomalies()

    // Households by trading frequency
    MarketBlock(
        MarktSchlagen.Baustein.HAUSHALTE, beatMarketText("punkte", Fmt.num(m.householdGap(), 1)), signal.down,
        satzWerte = listOf(Fmt.num(m.HAUSHALTE_ANZAHL.wert, 0)),
    ) {
        val max = m.HAUSHALTE_MARKT.wert
        SituationBarRow(beatMarketText("haushalte.markt"), Fmt.pct(m.HAUSHALTE_MARKT.wert, 1), 1.0, bezug, null)
        SituationBarRow(beatMarketText("haushalte.schnitt"), Fmt.pct(m.HAUSHALTE_SCHNITT.wert, 1), m.HAUSHALTE_SCHNITT.wert / max, MaterialTheme.colorScheme.onSurface, null)
        SituationBarRow(beatMarketText("haushalte.viel"), Fmt.pct(m.HAUSHALTE_VIEL.wert, 1), m.HAUSHALTE_VIEL.wert / max, signal.down, null)
    }
    SeparatorLine()

    // Day traders in Taiwan: at most one dot in a hundred
    MarketBlock(MarktSchlagen.Baustein.TAIWAN, beatMarketText("unter", Fmt.pct(m.TAIWAN_GRENZE.wert, 0)), signal.up) {
        MarketDots(m.pointsOf(m.TAIWAN_GRENZE.wert), signal.up)
    }
    SeparatorLine()

    // Day traders in Brazil
    val tage = Fmt.num(m.BRASILIEN_TAGE.wert, 0)
    MarketBlock(
        MarktSchlagen.Baustein.BRASILIEN, Fmt.pct(m.BRASILIEN_VERLUST.wert, 0), signal.down, titelWerte = listOf(tage), satzWerte = listOf(tage),
    ) {
        MarketDots(m.pointsOf(m.BRASILIEN_VERLUST.wert), signal.down)
    }
    SeparatorLine()

    // What the figures do not say: behind the info icon, no open block of text
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
        MarketTitle(
            beatMarketText("einordnung.titel"),
            listOf(
                beatMarketText("einordnung.anleihen", Fmt.pct(m.ANLEIHEN_AKTIV.wert, 1), Fmt.pct(m.ANLEIHEN_PASSIV.wert, 1)),
                beatMarketText("einordnung.taiwan", Fmt.num(m.TAIWAN_BESTE_ANZAHL.wert, 0), Fmt.pct(m.TAIWAN_BESTE.wert / 100.0, 2)),
                beatMarketText("einordnung.zeitraum"),
            ).joinToString("\n\n"),
        )
    }
    SeparatorLine()
    NavRow(beatMarketText("depot.titel"), beatMarketText("depot.unter")) { onOpen(SEITEN_PRAEFIX + "depotverlauf") }
    SourcesAppendix(
        m.QUELLEN.map { QuelleLink(it.name, it.url) } +
            listOfNotNull(
                leben?.let { QuelleLink(app.tryfolio.engine.Lebensrenditen.QUELLE_NAME, app.tryfolio.engine.Lebensrenditen.QUELLE_ADRESSE) },
                indexGapSource(),
            ),
    )
}

// Title of a building block; with an explanation the info icon follows it.
@Composable
internal fun MarketTitle(titel: String, info: String) {
    var offen by rememberSheetOpen("MarktSchlagenTool:offen#1")
    Row(
        Modifier.fillMaxWidth().then(if (info.isNotEmpty()) Modifier.clickable { offen = true } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(titel, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f, fill = false))
    }
    if (offen) MarketInfoSheet(titel, info) { offen = false }
}

// A building block: statement, headline number (one line), a sentence, below it the graphic.
@Composable
internal fun MarketBlock(
    baustein: MarktSchlagen.Baustein, kernzahl: String, farbe: Color, titelWerte: List<String> = emptyList(), satzWerte: List<String> = emptyList(), infoWerte: List<String> = emptyList(),
    grafik: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
        MarketTitle(
            beatMarketText(baustein.name + ".titel", *titelWerte.toTypedArray()),
            beatMarketText(baustein.name.lowercase() + ".info", *infoWerte.toTypedArray()),
        )
        Text(kernzahl, style = MaterialTheme.typography.headlineSmall, color = farbe, maxLines = 1, softWrap = false)
        Text(
            beatMarketText(baustein.name + ".satz", *satzWerte.toTypedArray()), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        grafik()
    }
}

// Grid of 100 dots: the first fully strong, then up to blassBis pale, the rest in the colour of the track.
@Composable
private fun MarketDots(voll: Int, farbe: Color, blassBis: Int = voll) {
    val leer = MaterialTheme.colorScheme.surfaceContainerHighest
    val zeilen = MarktSchlagen.RASTER / PUNKT_SPALTEN
    Canvas(Modifier.fillMaxWidth().aspectRatio(PUNKT_SPALTEN.toFloat() / zeilen)) {
        val zelle = size.width / PUNKT_SPALTEN
        val radius = zelle * 0.34f
        for (i in 0 until MarktSchlagen.RASTER) {
            val mitte = Offset((i % PUNKT_SPALTEN + 0.5f) * zelle, (i / PUNKT_SPALTEN + 0.5f) * zelle)
            drawCircle(if (i < voll) farbe else if (i < blassBis) farbe.copy(alpha = 0.4f) else leer, radius, mitte)
        }
    }
}

// Two histories of the same investment on one scale from zero, each with an end point; the values are in the rows below.
@Composable
private fun MarketHistory(oben: List<Double>, unten: List<Double>, farbeOben: Color, farbeUnten: Color) {
    if (oben.size < 2 || unten.size != oben.size) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.fillMaxWidth().height(96.dp)) {
        val rand = 4.dp.toPx()
        val max = maxOf(oben.max(), unten.max()).takeIf { it > 0 } ?: return@Canvas
        val breite = size.width - 2 * rand
        val hoehe = size.height - 2 * rand
        fun pointOf(i: Int, v: Double) = Offset(rand + breite * i / (oben.size - 1), rand + hoehe * (1f - (v / max).toFloat()))
        fun pathFor(werte: List<Double>) = Path().apply {
            werte.forEachIndexed { i, v -> pointOf(i, v).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
        }
        drawLine(grau.copy(alpha = 0.6f), Offset(rand, size.height - rand), Offset(size.width - rand, size.height - rand), strokeWidth = 1.dp.toPx())
        val strich = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(pathFor(unten), farbeUnten, style = strich)
        drawPath(pathFor(oben), farbeOben, style = strich)
        drawCircle(farbeUnten, 3.dp.toPx(), pointOf(unten.size - 1, unten.last()))
        drawCircle(farbeOben, 3.dp.toPx(), pointOf(oben.size - 1, oben.last()))
    }
}
