package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.FinderTop20
import app.tryfolio.engine.FinderTop20Ansicht
import app.tryfolio.engine.Vergleichsrechnung
import app.tryfolio.i18n.FinderTop20Texte
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.horizontalMouseScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.abs

// Tab „Rueckblick Top 20“ (Look back Top 20) in the stock finder (0.84): key message with the numbers from the file, grid years by months
// (color by the difference to the S&P 500) or list with mini history, per reference date a sheet with line, the 20 securities and the
// comparison with freely chosen stocks and ETFs. Grid and list show the state at the end of the data in the file; the sheet recomputes
// the prices of the 20 securities and the indices from the app's price fetches and thus carries the portfolios forward to today.

private fun tx(k: String, vararg w: String): String = FinderTop20Texte.text(I18n.lang == Lang.DE, k, w.toList())

internal fun finderTop20Title(): String = tx("chip")

// File read and choice of comparison securities, kept as long as the app runs.
private object Top20 {
    // roh: as in the file (without comparison indices); datei: supplemented with S&P 500 and MSCI World from the price fetches
    @Volatile var roh: FinderTop20.Datei? = null
    @Volatile var datei: FinderTop20.Datei? = null
    var ziele by mutableStateOf(emptyList<String>())

    suspend fun readFrom(): FinderTop20.Datei? = roh ?: withContext(Dispatchers.Default) {
        runCatching { FinderTop20.readFrom(app.tryfolio.plattform.Plattform.asset("indikatoren/finder_top20.json").decodeToString()) }.getOrNull()
    }?.also { roh = it }

    // File with the comparison indices; null as long as neither of the two series can be loaded
    suspend fun supplemented(state: AppState): FinderTop20.Datei? {
        datei?.let { return it }
        val r = readFrom() ?: return null
        val spx = r.kopf.vergleich["spx"]?.let { runCatching { seriesOf(state, "i:$it").reihe }.getOrNull() }
        val msci = r.kopf.vergleich["msci"]?.let { runCatching { seriesOf(state, "a:$it").reihe }.getOrNull() }
        if (spx == null && msci == null) return null
        val e = withContext(Dispatchers.Default) { FinderTop20.addIndexSeries(r, spx, msci) }
        if (spx != null && msci != null) datei = e
        return e
    }

    // Total return series of a security or a comparison line from the app's price fetches (the file contains no prices):
    // "a:" stock or ETF with reinvested dividends, "i:" index that is itself total return (S&P 500 TR)
    suspend fun seriesOf(state: AppState, schluessel: String): VergleichZiele.Daten =
        if (schluessel.startsWith("i:")) {
            val k = state.market.totalReturnHistory(schluessel.substringAfter(':')).map { it.t to it.close }
            VergleichZiele.Daten(k.takeIf { it.size >= 2 })
        } else VergleichZiele.totalDollarData(state, schluessel)
}

// Line colors: Top 20 blue, S&P 500 grey, MSCI World olive; freely chosen securities take Kategorie.farbe(1) to (4)
private val FARBE_DEPOT: Color get() = Kategorie.colorFor(0)
private val FARBE_SPX: Color get() = Kategorie.colorFor(6)
private val FARBE_MSCI: Color get() = Kategorie.colorFor(5)

private fun dateOf(tag: Long): String = Fmt.date(FinderTop20Ansicht.ms(tag))

@Composable
internal fun FinderTop20Ansicht(state: AppState, onOpen: (String) -> Unit) {
    val datei by produceState(Top20.datei ?: Top20.roh) {
        if (value == null) value = Top20.readFrom()
        Top20.supplemented(state)?.let { value = it }
    }
    val d = datei ?: return
    val heute = remember(d) { FinderTop20Ansicht.heute(d, emptyMap()) }
    val ende = d.kopf.bis
    val kern = remember(d, heute, ende) { FinderTop20Ansicht.coreOf(d.stichtage, heute, ende) }
    var liste by rememberSaveable { mutableStateOf(false) }
    var proJahr by rememberSaveable { mutableStateOf(false) }
    var offen by rememberSaveable { mutableStateOf<String?>(null) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current

    // Key message: one sentence with the numbers, below it a bar (green ahead of the S&P 500, red behind) and the file's as-of date
    val seit = d.stichtage.firstOrNull()?.t?.take(4).orEmpty()
    val satz = if (kern.mittelProJahr != null) tx("kern", kern.schlagen.toString(), kern.anzahl.toString(), Fmt.signedPoints(kern.mittelProJahr * 100, 1), seit)
        else tx("kernOhne", kern.schlagen.toString(), kern.anzahl.toString(), "", seit)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 20.dp)) {
        Text(satz, style = MaterialTheme.typography.titleMedium)
        if (kern.anzahl > 0) {
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))) {
                if (kern.schlagen > 0) Box(Modifier.weight(kern.schlagen.toFloat()).fillMaxSize().background(signal.up))
                if (kern.anzahl > kern.schlagen) Box(Modifier.weight((kern.anzahl - kern.schlagen).toFloat()).fillMaxSize().background(signal.down))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(tx("stand", Fmt.date(FinderTop20Ansicht.ms(LocalDate.parse(d.kopf.stand).toEpochDay()))), style = MaterialTheme.typography.labelMedium, color = grau)
    }

    // Grid or list, measure of the color
    ChipFlow(Modifier.padding(top = 8.dp)) {
        Chip(tx("raster"), active = !liste) { liste = false }
        Chip(tx("liste"), active = liste) { liste = true }
        Chip(tx("seitKauf"), active = !proJahr) { proJahr = false }
        Chip(tx("proJahr"), active = proJahr) { proJahr = true }
    }

    if (!liste) Top20GridView(d, heute, ende, proJahr) { offen = it }
    else Top20ListView(d, heute, ende, proJahr, false) { offen = it }

    ToolNote(tx("hinweis"))

    val s = offen?.let { t -> d.stichtage.firstOrNull { it.t == t } }
    if (s != null) ReturnableSheet("top20-" + s.t) { w ->
        Top20Sheet(state, d, s, heute, ende, onOpen = { w.leave(); onOpen(it) }, onDismiss = { offen = null })
    }
}

// Color of a cell: neutral at level 0, towards green or red by the level (-1 to +1)
@Composable
private fun cellColor(stufe: Double): Color {
    val s = LocalSignal.current
    val neutral = MaterialTheme.colorScheme.surfaceContainerHigh
    return lerp(neutral, if (stufe >= 0) s.up else s.down, abs(stufe).coerceIn(0.0, 1.0).toFloat())
}

// Color level of a reference date by the chosen measure; null without value (less than one year holding period for per year)
private fun levelOf(s: FinderTop20.Stichtag, h: FinderTop20Ansicht.Heute?, bis: String, proJahr: Boolean): Double? {
    h ?: return null
    return if (proJahr) FinderTop20Ansicht.differencePerYear(s, h, bis)?.let { FinderTop20Ansicht.colorStepPerYear(it) }
    else h.diff?.let { FinderTop20Ansicht.colorStepSincePurchase(it) }
}

private val MONATE = listOf("J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D")

@Composable
private fun Top20GridView(d: FinderTop20.Datei, heute: Map<String, FinderTop20Ansicht.Heute>, ende: String, proJahr: Boolean, onZelle: (String) -> Unit) {
    val r = remember(d) { FinderTop20Ansicht.returnGrid(d.stichtage) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val leer = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.35f)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(44.dp))
            MONATE.forEach { m -> Text(m, style = MaterialTheme.typography.labelSmall, color = grau, textAlign = TextAlign.Center, modifier = Modifier.weight(1f), maxLines = 1, softWrap = false) }
        }
        r.jahre.forEach { jahr ->
            Row(Modifier.fillMaxWidth().padding(top = 3.dp).height(30.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(jahr.toString(), style = MaterialTheme.typography.labelMedium, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.width(44.dp))
                for (m in 1..12) {
                    val s = r.cellOf(jahr, m)
                    val st = if (s == null) null else levelOf(s, heute[s.t], ende, proJahr)
                    val farbe = when {
                        s == null -> leer
                        st == null -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f)
                        else -> cellColor(st)
                    }
                    Box(
                        Modifier.weight(1f).fillMaxSize().padding(horizontal = 1.5.dp).clip(RoundedCornerShape(5.dp)).background(farbe)
                            .then(if (s != null) Modifier.clickable { onZelle(s.t) } else Modifier),
                    )
                }
            }
        }
        Skala(proJahr)
    }
}

// Scale below the grid: color boxes with example values in points
@Composable
private fun Skala(proJahr: Boolean) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // Difference in fractions: since purchase 100 points equal 1.0, per year 8 points equal 0.08
    val proben = if (proJahr) listOf(-0.08, -0.04, 0.0, 0.04, 0.08) else listOf(-1.0, -0.3, 0.0, 0.3, 1.0, 3.0)
    fun captionFor(x: Double): String {
        val p = Math.round(abs(x) * 100).toString().let { if (abs(x) >= 1.0) Fmt.num(abs(x) * 100, 0) else it }
        return if (x > 0) "+$p" else if (x < 0) "−$p" else "0"
    }
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            proben.forEach { x ->
                val st = if (proJahr) FinderTop20Ansicht.colorStepPerYear(x) else FinderTop20Ansicht.colorStepSincePurchase(x)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(4.dp)).background(cellColor(st)))
                    Text(captionFor(x), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
        Text(tx(if (proJahr) "skalaJahr" else "skalaKauf"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 6.dp))
    }
}

// Month and year of a reference date, for example „Mär 2015“
private fun monthAndYear(s: FinderTop20.Stichtag): String {
    val tag = LocalDate.parse(s.t).toEpochDay()
    return Fmt.monthShort(FinderTop20Ansicht.ms(tag)) + " " + s.t.take(4)
}

@Composable
private fun Top20ListView(d: FinderTop20.Datei, heute: Map<String, FinderTop20Ansicht.Heute>, ende: String, proJahr: Boolean, live: Boolean, onZeile: (String) -> Unit) {
    val jahre = remember(d) { d.stichtage.map { it.t.take(4) }.distinct().sortedDescending() }
    var jahr by rememberSaveable { mutableStateOf("") }
    var zeigen by rememberSaveable { mutableIntStateOf(24) }
    val gewaehlt = if (jahr in jahre) jahr else ""
    val zeilen = remember(d, gewaehlt) { d.stichtage.filter { gewaehlt.isEmpty() || it.t.startsWith(gewaehlt) }.sortedByDescending { it.t } }
    val roll = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().edgeFade(roll).horizontalMouseScroll(roll).padding(horizontal = 20.dp).padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Chip(tx("alle"), active = gewaehlt.isEmpty()) { jahr = ""; zeigen = 24 }
        jahre.forEach { j -> Chip(j, active = gewaehlt == j) { jahr = j; zeigen = 24 } }
    }
    val jetzt = System.currentTimeMillis()
    val signal = LocalSignal.current
    val messer = rememberTextMeasurer()
    val stil = MaterialTheme.typography.bodyMedium
    val dichte = LocalDensity.current
    // Per line two values on the right: return of the portfolio and difference to the S&P 500; the column is as wide as the widest value
    val texte = remember(zeilen, heute, proJahr, ende) {
        zeilen.map { s ->
            val h = heute[s.t]
            if (proJahr) {
                val r = h?.depot?.let { FinderTop20.perYear(it - 1.0, FinderTop20.yearsOf(s, ende)) }
                val df = h?.let { FinderTop20Ansicht.differencePerYear(s, it, ende) }
                Triple(r?.let { Fmt.signedPct(it * 100, 1) } ?: "–", df?.let { Fmt.signedPoints(it * 100, 1) } ?: "–", df)
            } else {
                val rendite = h?.depot?.let { Fmt.signedPct((it - 1.0) * 100, 0) } ?: "–"
                val diff = h?.diff?.let { Fmt.signedPoints(it * 100, 0) } ?: "–"
                Triple(rendite, diff, h?.diff)
            }
        }
    }
    val breite = remember(texte, stil) {
        val px = texte.maxOfOrNull { (a, b, _) -> maxOf(messer.measure(a, stil, maxLines = 1, softWrap = false).size.width, messer.measure(b, stil, maxLines = 1, softWrap = false).size.width) } ?: 0
        with(dichte) { px.toDp() }
    }
    Column(Modifier.padding(top = 8.dp)) {
        zeilen.take(zeigen).forEachIndexed { i, s ->
            if (i > 0) SeparatorLine()
            val h = heute[s.t]
            val (rText, dText, diffWert) = texte[i]
            val farbe = diffWert?.let { signal.forChange(it) } ?: MaterialTheme.colorScheme.onSurface
            Row(
                Modifier.fillMaxWidth().clickable { onZeile(s.t) }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(monthAndYear(s), style = stil, maxLines = 1, softWrap = false, modifier = Modifier.width(84.dp))
                MiniVerlauf(
                    FinderTop20Ansicht.lineFor(s, d.kopf.bis, s.qp, h?.depot.takeIf { live }, jetzt), FinderTop20Ansicht.lineFor(s, d.kopf.bis, s.qs, h?.spx.takeIf { live }, jetzt),
                    Modifier.weight(1f).padding(horizontal = 8.dp).height(34.dp),
                )
                Column(Modifier.width(breite), horizontalAlignment = Alignment.End) {
                    Text(rText, style = stil, color = farbe, maxLines = 1, softWrap = false)
                    Text(dText, style = stil, color = farbe, maxLines = 1, softWrap = false)
                }
            }
        }
        if (zeilen.size > zeigen) ActionLineWide(tx("mehr")) { zeigen += 36 }
    }
}

// Small history: portfolio versus S&P 500 from the purchase day, shared height, only two lines without axes
@Composable
private fun MiniVerlauf(depot: List<Pair<Long, Double>>, spx: List<Pair<Long, Double>>, modifier: Modifier) {
    val cd = FARBE_DEPOT
    val cs = FARBE_SPX
    Canvas(modifier) {
        val alle = depot + spx
        if (alle.size < 2) return@Canvas
        val t0 = alle.minOf { it.first }
        val t1 = alle.maxOf { it.first }.coerceAtLeast(t0 + 1)
        val lo = alle.minOf { it.second }
        val hi = alle.maxOf { it.second }.coerceAtLeast(lo + 1e-6)
        fun pathFor(l: List<Pair<Long, Double>>): Path {
            val p = Path()
            l.forEachIndexed { i, (t, v) ->
                val x = ((t - t0).toDouble() / (t1 - t0) * size.width).toFloat()
                val y = (size.height - (v - lo) / (hi - lo) * size.height).toFloat()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            return p
        }
        val strich = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        if (spx.size >= 2) drawPath(pathFor(spx), cs, style = strich)
        if (depot.size >= 2) drawPath(pathFor(depot), cd, style = strich)
    }
}

// Sheet of a reference date: return of portfolio and indices, line, freely chosen comparison securities, the 20 securities
@Composable
private fun Top20Sheet(
    state: AppState, d: FinderTop20.Datei, s: FinderTop20.Stichtag, heute: Map<String, FinderTop20Ansicht.Heute>, endeDatei: String,
    onOpen: (String) -> Unit, onDismiss: () -> Unit,
) {
    val signal = LocalSignal.current
    val jetzt = System.currentTimeMillis()
    // Prices of the 20 securities and the comparison indices from the app's price fetches; until all are there, the state at the end of the data is shown
    val schluessel = remember(s) {
        s.k.map { "a:$it" } + listOfNotNull(d.kopf.vergleich["spx"]?.let { "i:$it" }, d.kopf.vergleich["msci"]?.let { "a:$it" })
    }
    val geladen = rememberComparisonData(state, schluessel, null) { st, k, _ -> Top20.seriesOf(st, k) }
    val fertig = schluessel.all { it in geladen }
    val lauf = if (!fertig) null else remember(s.t, fertig) {
        FinderTop20Ansicht.durationOf(d, s, schluessel.associate { k -> k.substringAfter(':') to geladen[k]?.reihe })
    }
    val live = lauf != null
    val h = lauf?.heute ?: heute[s.t]
    val ende = lauf?.let { LocalDate.ofEpochDay(it.ende).toString() }?.takeIf { it > endeDatei } ?: endeDatei
    var vergleichOffen by rememberSaveable { mutableStateOf(false) }
    val ziele = Top20.ziele
    val daten = rememberComparisonData(state, ziele, null) { st, k, _ -> VergleichZiele.totalDollarData(st, k) }
    ValuationDetailSheet(tx("blattTitel", dateOf(LocalDate.parse(s.t).toEpochDay())), tx("blattKauf", dateOf(s.kaufTag)), onDismiss) {
        Column {
            val rd = h?.depot?.minus(1.0)
            val rs = h?.spx?.minus(1.0)
            val rm = h?.msci?.minus(1.0)
            fun pct(x: Double?) = x?.let { Fmt.signedPct(it * 100, 1) } ?: "–"
            Spacer(Modifier.height(8.dp))
            TargetRow(FARBE_DEPOT, tx("depot"), pct(rd), rd?.let { signal.forChange(it) })
            TargetRow(FARBE_SPX, tx("spx"), pct(rs), rs?.let { signal.forChange(it) })
            TargetRow(FARBE_MSCI, tx("msci"), pct(rm), rm?.let { signal.forChange(it) })
            h?.diff?.let { KeyValueRow(tx("differenz"), Fmt.signedPoints(it * 100, 1), valueColor = signal.forChange(it)) }
            h?.let { FinderTop20Ansicht.differencePerYear(s, it, ende) }?.let {
                KeyValueRow(tx("proJahrZeile"), Fmt.signedPoints(it * 100, 1), valueColor = signal.forChange(it))
            }

            // Lines: portfolio from the file (carried forward to today), S&P 500 and MSCI World from runtime price series
            // (if qs/qm are not in the file), plus the chosen securities
            val kaufTag = s.kaufTag
            val ziel = ziele.mapIndexedNotNull { i, k ->
                val r = daten[k]?.reihe ?: return@mapIndexedNotNull null
                val n = FinderTop20Ansicht.normalizeSeries(r, kaufTag) ?: return@mapIndexedNotNull null
                Triple(k, i, n)
            }
            val endeMs = lauf?.ende?.takeIf { it > 0L }?.let { FinderTop20Ansicht.ms(it) } ?: jetzt
            val spxLinie = FinderTop20Ansicht.lineFor(s, d.kopf.bis, s.qs, h?.spx.takeIf { live }, endeMs).ifEmpty {
                d.kopf.vergleich["spx"]?.let { sym -> geladen["i:$sym"]?.reihe }?.let { FinderTop20Ansicht.normalizeSeries(it, kaufTag) }.orEmpty()
            }
            val msciLinie = FinderTop20Ansicht.lineFor(s, d.kopf.bis, s.qm, h?.msci.takeIf { live }, endeMs).ifEmpty {
                d.kopf.vergleich["msci"]?.let { sym -> geladen["a:$sym"]?.reihe }?.let { FinderTop20Ansicht.normalizeSeries(it, kaufTag) }.orEmpty()
            }
            val linien = listOf(
                Linie(tx("depot"), FinderTop20Ansicht.lineFor(s, d.kopf.bis, s.qp, h?.depot.takeIf { live }, endeMs), FARBE_DEPOT),
                Linie(tx("spx"), spxLinie, FARBE_SPX),
                Linie(tx("msci"), msciLinie, FARBE_MSCI),
            ) + ziel.map { (k, i, n) -> Linie(VergleichZiele.name(state, k), n, Kategorie.colorFor(i + 1)) }
            Spacer(Modifier.height(8.dp))
            ComparisonChart(
                linien = linien, format = { Fmt.signedPct(it - 100.0, 0) }, hoehe = 200.dp, nullLinie = 100.0,
                wertText = { Fmt.signedPct(it - 100.0, 1) },
            )
            TargetChips(state, ziele, daten, { Top20.ziele = Top20.ziele - it }, { vergleichOffen = true })
            ziele.forEachIndexed { i, k ->
                val dat = daten[k]
                val n = ziel.firstOrNull { it.first == k }?.third
                val text = when {
                    dat == null -> app.tryfolio.i18n.S.vgLaedt
                    n != null -> FinderTop20Ansicht.finalReturn(n)?.let { pct(it) } ?: "–"
                    dat.reihe == null -> app.tryfolio.i18n.S.vgKeineDaten
                    else -> app.tryfolio.i18n.S.vgZuKurz
                }
                val wert = n?.let { FinderTop20Ansicht.finalReturn(it) }
                TargetRow(Kategorie.colorFor(i + 1), VergleichZiele.name(state, k), text, wert?.let { signal.forChange(it) })
            }

            // The 20 securities with weight, return since purchase and difference to the S&P 500
            SectionHeader(tx("werte"))
            val zeilen = lauf?.zeilen ?: FinderTop20Ansicht.holdingRows(s, emptyMap(), d.kopf.bis, emptyMap(), null)
            if (!fertig) Text(tx("laedt", schluessel.count { it in geladen }.toString(), schluessel.size.toString()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            val beste = zeilen.filter { it.rendite != null }.maxByOrNull { it.rendite!! }?.symbol
            val schlechteste = zeilen.filter { it.rendite != null }.minByOrNull { it.rendite!! }?.symbol
            ComparisonTable(
                listOf(VergleichSpalte(tx("spalteGewicht")), VergleichSpalte(tx("spalteRendite")), VergleichSpalte(tx("spalteDifferenz"))),
                zeilen.map { z ->
                    VergleichZeile(
                        label = Symbols.name(z.symbol),
                        hint = z.symbol,
                        werte = listOf(
                            z.gewicht?.let { Fmt.pct(it * 100, 1) } ?: "–",
                            z.rendite?.let { Fmt.signedPct(it * 100, 0) } ?: "–",
                            z.differenz?.let { Fmt.signedPoints(it * 100, 0) } ?: "–",
                        ),
                        farben = listOf(null, z.rendite?.let { signal.forChange(it) }, z.differenz?.let { signal.forChange(it) }),
                        onClick = { onOpen(z.symbol) },
                        fett = z.symbol == beste || z.symbol == schlechteste,
                    )
                },
            )
            ToolNote(tx("hinweis"))
        }
    }
    if (vergleichOffen) ComparisonTargetSheet(
        state, ziele, emptySet(), max = Vergleichsrechnung.MAX_ZIELE, laborSymbol = null, onDismiss = { vergleichOffen = false }, nurAktien = true,
        onToggle = { k -> Top20.ziele = if (k in ziele) ziele - k else if (ziele.size >= Vergleichsrechnung.MAX_ZIELE) ziele else ziele + k },
    )
}
