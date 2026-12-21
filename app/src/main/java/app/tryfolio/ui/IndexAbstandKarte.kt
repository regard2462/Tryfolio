package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.Alter
import app.tryfolio.engine.IndexAbstand
import app.tryfolio.i18n.AbstandTexte
import app.tryfolio.i18n.I18n
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.YearMonth
import kotlin.math.abs

// Distance to the index (0.78): what US index funds of the SEC report per fiscal year (engine/IndexAbstand.kt). On the page
// of a US ETF the core figure with bars per year and the comparison with the costs, in the „Markt schlagen“ (Beat the market) tool the
// distribution over all index funds.

private fun at(key: String, vararg w: String): String = AbstandTexte.text(I18n.lang == Lang.DE, key, w.toList())

// Percentage points with sign, two decimals
private fun pointsOf(v: Double): String = (if (v > 0.004) "+" else if (v < -0.004) "−" else "") + Fmt.num(abs(v), 2)

// The file read once, valid for all pages
internal object AbstandLader {
    @Volatile private var stand: IndexAbstand.Datei? = null
    @Volatile private var versucht = false

    fun storedValue(): IndexAbstand.Datei? = stand

    suspend fun loadFrom(): IndexAbstand.Datei? {
        if (versucht) return stand
        val d = withContext(Dispatchers.Default) {
            runCatching { IndexAbstand.readFrom(app.tryfolio.market.Daten.text(IndexAbstand.DATEI)) }.getOrNull()
        }
        stand = d
        versucht = true
        return d
    }
}

// Section on the page of an ETF. Without a filing for this ticker it is omitted.
@Composable
internal fun EtfGapCard(state: AppState, symbol: String) {
    var datei by remember { mutableStateOf(AbstandLader.storedValue()) }
    LaunchedEffect(Unit) { if (datei == null) datei = AbstandLader.loadFrom() }
    val d = datei ?: return
    val f = remember(d, symbol) { IndexAbstand.forItem(d, symbol) } ?: return
    val kern = remember(f) { IndexAbstand.coreOf(f) }
    val voll = remember(d) { IndexAbstand.fullYearDistribution(d) }
    var ter by remember(symbol) { mutableStateOf<Double?>(null) }
    LaunchedEffect(symbol) { ter = runCatching { state.etfHoldings(symbol)?.ter }.getOrNull() }
    var info by remember { mutableStateOf(false) }
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    fun colorFor(v: Double) = if (v < -0.004) signal.down else if (v > 0.004) signal.up else grau

    ReportSources(QuelleLink(at("quelle"), IndexAbstand.ADRESSE))
    SectionHeader(at("titel"), onClick = { info = true })
    Column(Modifier.fillMaxWidth().clickable { info = true }.padding(horizontal = 20.dp)) {
        Text(at("kern", pointsOf(kern.mittel)), style = MaterialTheme.typography.headlineSmall, color = colorFor(kern.mittel), maxLines = 1, softWrap = false)
        Text(
            if (kern.jahre > 1) at("kern.unter", kern.von.toString(), kern.bis.toString()) else at("kern.unter.ein", kern.bis.toString()),
            style = MaterialTheme.typography.bodySmall, color = grau,
        )
    }
    if (f.jahre.size > 1) GapBars(f.jahre.map { it.jahr to it.nach }, at("balken"), ::colorFor)
    kern.mittelVor?.let { KeyValueRow(at("vor"), at("punkte", pointsOf(it))) }
    kern.kosten?.let { KeyValueRow(at("kosten"), at("punkte", Fmt.num(it, 2))) }
    ter?.takeIf { it > 0 }?.let { KeyValueRow(at("ter"), Fmt.pct(it, 2)) }
    KeyValueRow(at("median", voll.jahr.toString()), at("punkte", pointsOf(voll.median)))
    if (info) {
        val letztes = Fmt.monthShortYear(YearMonth.of(kern.bis, f.monat))
        val stand = Alter.dayOf(d.stand)?.let { Fmt.date(it * 86_400_000L) } ?: d.stand
        MarketInfoSheet(at("titel"), at("info", letztes, f.name, stand)) { info = false }
    }
}

// Bar per fiscal year with the value at the bar and the year below. The scale follows the largest
// amount; a single outlier (more than six times the mean amount) is capped and carries its value.
@Composable
private fun GapBars(reihe: List<Pair<Int, Double>>, beschreibung: String, farbeFuer: (Double) -> Color) {
    val messer = rememberTextMeasurer()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val linie = MaterialTheme.colorScheme.outlineVariant
    val schrift = MaterialTheme.colorScheme.onSurface
    val kappMarke = MaterialTheme.colorScheme.background
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 4.dp)) {
        Text(beschreibung, style = MaterialTheme.typography.labelLarge, color = grau)
        Canvas(Modifier.fillMaxWidth().height(128.dp).padding(top = 4.dp).semantics { contentDescription = beschreibung }) {
            val d = density
            val n = reihe.size
            val rand = 14f * d // Room for the value above and below the bar
            val unten = 16f * d
            val betraege = reihe.map { abs(it.second) }.sorted()
            val kappe = maxOf(betraege[betraege.size / 2] * 6.0, 0.05)
            val hi = maxOf(reihe.maxOf { it.second }.coerceAtMost(kappe), 0.0)
            val lo = minOf(reihe.minOf { it.second }.coerceAtLeast(-kappe), 0.0)
            val spanne = (hi - lo).coerceAtLeast(0.02)
            val h = size.height - unten - 2 * rand
            fun y(v: Double) = rand + h * (1f - ((v.coerceIn(lo, hi) - lo) / spanne).toFloat())
            val y0 = y(0.0)
            val breite = size.width / n
            val balken = minOf(breite * 0.64f, 34f * d)
            val jahrStil = TextStyle(fontSize = 10.sp, color = grau)
            val wertStil = TextStyle(fontSize = 10.sp, color = schrift)
            drawLine(linie, Offset(0f, y0), Offset(size.width, y0), strokeWidth = 1f * d)
            // Values only if the widest fits into its column
            val werte = reihe.map { messer.measure(pointsOf(it.second), wertStil, maxLines = 1, softWrap = false) }
            val mitWert = werte.maxOf { it.size.width } <= breite - 2f * d
            for (i in 0 until n) {
                val (jahr, v) = reihe[i]
                val x = i * breite + (breite - balken) / 2
                val spitze = y(v)
                val oberkante = minOf(spitze, y0)
                val hoehe = maxOf(abs(spitze - y0), 1.5f * d)
                drawRoundRect(farbeFuer(v), Offset(x, oberkante), Size(balken, hoehe), CornerRadius(1.5f * d))
                if (v > hi || v < lo) {
                    val ky = if (v > hi) spitze + 5f * d else spitze - 5f * d
                    drawLine(kappMarke, Offset(x, ky), Offset(x + balken, ky), strokeWidth = 1.5f * d)
                }
                if (mitWert) {
                    val t = werte[i]
                    val ty = if (v >= 0) oberkante - t.size.height - 1f * d else oberkante + hoehe + 1f * d
                    drawText(t, topLeft = Offset(i * breite + (breite - t.size.width) / 2, ty))
                }
                val j = messer.measure(if (n > 6) (jahr % 100).toString().padStart(2, '0') else jahr.toString(), jahrStil, maxLines = 1, softWrap = false)
                drawText(j, topLeft = Offset(i * breite + (breite - j.size.width) / 2, size.height - unten + 3f * d))
            }
        }
    }
}

// Block in the „Markt schlagen“ tool: share of index funds behind their index and the distribution of the distance
// in the latest complete year. Without the file it is omitted.
@Composable
internal fun IndexGapBlock() {
    var datei by remember { mutableStateOf(AbstandLader.storedValue()) }
    LaunchedEffect(Unit) { if (datei == null) datei = AbstandLader.loadFrom() }
    val d = datei ?: return
    val v = remember(d) { IndexAbstand.fullYearDistribution(d) }
    val anteil = remember(d, v) { IndexAbstand.shareBehind(d, v) }
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
        Text(at("tool.titel"), style = MaterialTheme.typography.titleSmall)
        Text(Fmt.pct(anteil * 100, 0), style = MaterialTheme.typography.headlineSmall, color = signal.down, maxLines = 1, softWrap = false)
        Text(
            at("tool.satz", v.jahr.toString(), Fmt.num(v.anzahl.toDouble(), 0), pointsOf(v.median), v.medianVor?.let { pointsOf(it) } ?: "0"),
            style = MaterialTheme.typography.bodySmall, color = grau,
        )
        Spacer(Modifier.height(10.dp))
        GapDistribution(d.grenzen, v, signal.down, Kategorie.blau)
        Text(at("tool.achse"), style = MaterialTheme.typography.labelSmall, color = grau)
    }
    SeparatorLine()
}

// Source for the tool's appendix; null without the file
internal fun indexGapSource(): QuelleLink? = AbstandLader.storedValue()?.let { QuelleLink(at("quelle"), IndexAbstand.ADRESSE) }

// Columns per class of the distance, share of funds above the column, the class boundaries at the column edges below.
// Classes below zero in the „behind“ color, the others in the reference color.
@Composable
private fun GapDistribution(grenzen: List<Double>, v: IndexAbstand.Verteilung, dahinter: Color, davor: Color) {
    val messer = rememberTextMeasurer()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val schrift = MaterialTheme.colorScheme.onSurface
    val beschreibung = at("tool.bild")
    Canvas(Modifier.fillMaxWidth().height(132.dp).semantics { contentDescription = beschreibung }) {
        val d = density
        val n = v.klassen.size
        val oben = 14f * d
        val unten = 16f * d
        val h = size.height - oben - unten
        val max = v.klassen.max().coerceAtLeast(1)
        val breite = size.width / n
        val klein = TextStyle(fontSize = 9.sp, color = grau)
        val wertStil = TextStyle(fontSize = 9.sp, color = schrift)
        for (i in 0 until n) {
            val hoehe = maxOf(h * v.klassen[i] / max, 1.5f * d)
            val farbe = if (i < grenzen.size && grenzen[i] <= 0.0) dahinter else davor
            drawRoundRect(farbe, Offset(i * breite + 1.5f * d, oben + h - hoehe), Size(breite - 3f * d, hoehe), CornerRadius(1.5f * d))
            val t = messer.measure(Fmt.pct(v.klassen[i] * 100.0 / v.anzahl, 0), wertStil, maxLines = 1, softWrap = false)
            if (t.size.width <= breite) drawText(t, topLeft = Offset(i * breite + (breite - t.size.width) / 2, oben + h - hoehe - t.size.height - 1f * d))
        }
        drawLine(grau.copy(alpha = 0.6f), Offset(0f, oben + h), Offset(size.width, oben + h), strokeWidth = 1f * d)
        var letzte = -1e9f
        for (i in grenzen.indices) {
            val g = grenzen[i]
            val text = (if (g < 0) "−" else "") + Fmt.num(abs(g), if (abs(g) >= 1 || g == 0.0) 0 else if (abs(g * 10 - Math.round(g * 10)) < 1e-9) 1 else 2)
            val t = messer.measure(text, klein, maxLines = 1, softWrap = false)
            val x = ((i + 1) * breite - t.size.width / 2)
            if (x - letzte > 2f * d) { drawText(t, topLeft = Offset(x, oben + h + 3f * d)); letzte = x + t.size.width }
        }
    }
}
