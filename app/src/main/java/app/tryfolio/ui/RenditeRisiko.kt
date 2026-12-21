package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.drawText
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.RegelTexte
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle
import app.tryfolio.engine.Aktienkennzahlen
import app.tryfolio.engine.Analysis
import app.tryfolio.engine.Kursfaktoren
import app.tryfolio.factorsOfPrice
import app.tryfolio.i18n.S
import app.tryfolio.market.Symbols
import kotlin.math.abs

// How far can it fall: first the maximum drawdown and how long it took to get back to the
// old high, so that it is clear which dry spell you would have to endure with the security. Below it return per year
// over 1, 5 and 10 years, beta and correlation with the home exchange index. Each term has a short explanation
// as a subline. Without Sharpe ratio and similar metrics that promise more for a single security than they deliver.
// Collapsed as a row under Werkzeuge (tools) (5.93): the prices are loaded only on expanding. Volatility is in the metrics.
@Composable
internal fun RenditeRisiko(state: AppState, symbol: String, land: String?, merker: SeitenMerker) {
    val offenZustand = merker.zustand("rr/offen") { false }
    val offen = offenZustand.value
    val kopf: @Composable () -> Unit = { ExpandRow(S.rrTitel, app.tryfolio.i18n.Runde8cTexte.t("rr.unter"), offen) { offenZustand.value = !offenZustand.value } }
    if (!offen) {
        ReportModel(merker, "rr", ListenModell(titel = "", gross = true, kern = null, zeilen = emptyList(), kopf = kopf, immerOffen = true))
        return
    }
    // Result and prices in the page's cache: nothing is fetched and computed again when scrolling back
    var ergebnis by remembered<Pair<Aktienkennzahlen.Ergebnis?, String?>?>(merker, "rr/ergebnis") { null }
    var kurse by remembered<List<Candle>>(merker, "rr/kurse") { emptyList() }
    var faktoren by remembered<Kursfaktoren.Ergebnis?>(merker, "rr/faktoren") { null }
    var faktorenFertig by remembered<Boolean>(merker, "rr/faktorenFertig") { false }
    LaunchedEffect(symbol, land) {
        if (ergebnis != null) return@LaunchedEffect
        val erg = runCatching { state.stockMetrics(symbol, land) }.getOrDefault(null to null)
        val k = state.dailyTotalReturn(symbol)
        kurse = k
        ergebnis = erg
        // [0.83] Price factors afterwards, so that the page does not wait for the prices of rates, dollar and oil
        faktoren = runCatching { state.factorsOfPrice(symbol) }.getOrNull()
        faktorenFertig = true
    }
    val geladen = ergebnis
    val e = geladen?.first
    val rows = ArrayList<ZeilenDaten>()
    if (e == null) {
        rows.add(ZeilenDaten("status") {
            Text(if (geladen == null) S.rrLaedt else S.rrKeine, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        })
    } else {
        // Maximum drawdown over all prices and the time from the low back to the old high
        val tage = if (Symbols.typeOf(symbol) == AssetType.CRYPTO) 365 else 252
        val r = merker.computed("rr/risiko", listOf(Ident(kurse), tage)) { kurse.firstOrNull()?.let { Analysis.risk(kurse, it.t, tage) } }
        if (r != null) {
            // Maximum drawdown: percent large, period small below, the price history with marked high and low
            rows.add(ZeilenDaten("drawdown") { DrawdownBlock(r, kurse) })
            rows.add(ZeilenDaten("erholung") { KeyValueRow(S.rrErholung, r.recoveredAt?.let { S.rrDuration((it - r.troughAt) / 86_400_000L) } ?: S.rrNochNicht) })
        } else {
            rows.add(ZeilenDaten("drawdown") { KeyValueRow(S.copyMaxDrawdown, Fmt.signedPct(e.maxRueckgang * 100, 1) + " (" + Fmt.date(e.maxRueckgangTag) + ")", LocalSignal.current.down) })
        }
        rows.add(ZeilenDaten("laengster") { KeyValueRow(S.rrLaengster, S.rrDuration(e.laengsterRueckgangTage) + if (e.laufend) " " + S.rrLaeuft else "") })
        // Return per year as bars side by side, missing periods are dropped
        val renditen = listOf(1 to e.rendite1, 5 to e.rendite5, 10 to e.rendite10).mapNotNull { (j, v) -> v?.let { j to it } }
        if (renditen.isNotEmpty()) rows.add(ZeilenDaten("renditen") { ReturnBars(renditen) })
        val index = geladen.second
        // The beta is at "Was bewegt den Kurs" (what moves the price); here only if the price factors are done and have no beta to the index
        val betaHier = faktorenFertig && faktoren?.von(Kursfaktoren.Faktor.INDEX) == null
        if (index != null && e.beta != null && betaHier) rows.add(ZeilenDaten("beta") { ScaleRow(S.rrBeta(index), Fmt.num(e.beta, 2), e.beta, 0.0, 2.0, 1.0) })
        if (index != null && e.korrelation != null) rows.add(ZeilenDaten("korrelation") { ScaleRow(S.rrCorrelation(index), Fmt.num(e.korrelation, 2), e.korrelation, -1.0, 1.0, 0.0) })
        rows.addAll(priceFactorRows(faktoren))
        // Method and price source behind the info icon
        rows.add(ZeilenDaten("hinweis") { InfoRow(null, S.rrTitel, S.rrNote(Fmt.date(e.ab), index, e.beta?.let { Fmt.num(it, 2) })) })
        // [0.73] Underwater chart, return distribution and rolling values, closed on opening
        val reihe = merker.computed("rr/reihe", listOf(Ident(kurse))) { kurse.map { it.t to it.close } }
        rows.add(ZeilenDaten("abschnitte") { RiskSections("wert-$symbol", reihe, tage.toDouble()) { RiskTool(state, symbol, kompakt = true) } })
    }
    ReportModel(merker, "rr", ListenModell(titel = "", gross = true, kern = null, zeilen = rows, kopf = kopf, immerOffen = true))
}

internal fun LazyListScope.returnRiskSection(merker: SeitenMerker) {
    listSection(merker, "rr")
}

// Maximum drawdown: label and period on the left, percent large on the right in one line; below it the price history with
// the drawdown in red, a dot at the high and at the low.
@Composable
private fun DrawdownBlock(r: Analysis.Risk, kurse: List<Candle>) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(S.copyMaxDrawdown, style = MaterialTheme.typography.titleSmall)
                Text(S.rrFromTo(Fmt.date(r.peakAt), Fmt.date(r.troughAt)), style = MaterialTheme.typography.bodySmall, color = grau)
            }
            Spacer(Modifier.width(12.dp))
            Text("−" + Fmt.pct(abs(r.maxDrawdown), 1), style = MaterialTheme.typography.titleLarge, color = signal.down, maxLines = 1, softWrap = false)
        }
        val punkte = remember(kurse) {
            val k = kurse.filter { it.close.isFinite() && it.close > 0 }.sortedBy { it.t }
            val schritt = (k.size / 160).coerceAtLeast(1)
            k.filterIndexed { i, _ -> i % schritt == 0 || i == k.size - 1 }
        }
        if (punkte.size >= 2) {
            val linie = grau.copy(alpha = 0.55f)
            Canvas(Modifier.fillMaxWidth().padding(top = 8.dp).height(64.dp)) {
                val t0 = punkte.first().t.toDouble(); val t1 = punkte.last().t.toDouble()
                val lo = punkte.minOf { it.close }; val hi = punkte.maxOf { it.close }
                val pad = 6.dp.toPx()
                fun x(t: Long) = ((t - t0) / (t1 - t0).coerceAtLeast(1.0)).toFloat() * size.width
                fun y(c: Double) = pad + (1f - ((c - lo) / (hi - lo).coerceAtLeast(1e-9)).toFloat()) * (size.height - 2 * pad)
                fun pathFor(von: Long, bis: Long) = Path().apply {
                    var erster = true
                    punkte.filter { it.t in von..bis }.forEach { c -> if (erster) { moveTo(x(c.t), y(c.close)); erster = false } else lineTo(x(c.t), y(c.close)) }
                }
                drawPath(pathFor(Long.MIN_VALUE, Long.MAX_VALUE), linie, style = Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Round))
                drawPath(pathFor(r.peakAt, r.troughAt), signal.down, style = Stroke(width = 2.5.dp.toPx(), join = StrokeJoin.Round))
                val hoch = punkte.minByOrNull { abs(it.t - r.peakAt) }; val tief = punkte.minByOrNull { abs(it.t - r.troughAt) }
                if (hoch != null) drawCircle(linie, 3.5.dp.toPx(), Offset(x(hoch.t), y(hoch.close)))
                if (tief != null) drawCircle(signal.down, 4.dp.toPx(), Offset(x(tief.t), y(tief.close)))
            }
        }
    }
}

// Return per year over 1, 5 and 10 years as bars side by side: number on the bar, period below.
@Composable
private fun ReturnBars(werte: List<Pair<Int, Double>>) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val gross = werte.maxOf { abs(it.second) }.coerceAtLeast(1e-9)
    val ruecklauf = werte.any { it.second < 0 }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(RegelTexte.text(I18n.lang == Lang.DE, "rendite"), style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            werte.forEach { (j, v) ->
                val farbe = if (v >= 0) signal.up else signal.down
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(Fmt.signedPct(v * 100, 1), style = MaterialTheme.typography.bodyMedium, color = farbe, maxLines = 1, softWrap = false)
                    Canvas(Modifier.fillMaxWidth().padding(top = 4.dp).height(56.dp)) {
                        val nullLinie = if (ruecklauf) size.height / 2f else size.height
                        val hoehe = (abs(v) / gross).toFloat() * nullLinie
                        val breite = size.width * 0.5f
                        val links = (size.width - breite) / 2f
                        drawRoundRect(
                            farbe.copy(alpha = 0.85f), Offset(links, if (v >= 0) nullLinie - hoehe else nullLinie), Size(breite, hoehe.coerceAtLeast(2f)),
                            CornerRadius(3.dp.toPx()),
                        )
                        if (ruecklauf) drawLine(grau.copy(alpha = 0.4f), Offset(0f, nullLinie), Offset(size.width, nullLinie), 1.dp.toPx())
                    }
                    Text(S.toolYearsShort(j), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

// Metric in one line (label left, value right) with a small scale below: dot at the position of the
// value, fine mark at the middle or the normal value.
@Composable
private fun ScaleRow(titel: String, wert: String, v: Double, von: Double, bis: Double, marke: Double) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val punkt = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(titel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(wert, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
        }
        val messer = androidx.compose.ui.text.rememberTextMeasurer()
        val zahlStil = MaterialTheme.typography.labelSmall.copy(color = grau)
        Canvas(Modifier.fillMaxWidth().padding(top = 6.dp).height(30.dp)) {
            val mitte = 6.dp.toPx()
            drawRoundRect(bahn, Offset(0f, mitte - 2.dp.toPx()), Size(size.width, 4.dp.toPx()), CornerRadius(2.dp.toPx()))
            val mx = (((marke - von) / (bis - von)).toFloat()).coerceIn(0f, 1f) * size.width
            drawLine(grau.copy(alpha = 0.6f), Offset(mx, mitte - 5.dp.toPx()), Offset(mx, mitte + 5.dp.toPx()), 1.5.dp.toPx())
            val px = (((v - von) / (bis - von)).toFloat()).coerceIn(0f, 1f) * size.width
            drawCircle(punkt, 5.dp.toPx(), Offset(px, mitte))
            // Number at the ends and at the mark; what would touch is left out (ends first)
            fun numberFrom(x: Double) = Fmt.num(x, if (x % 1.0 == 0.0) 0 else 1)
            val texte = listOf(von to 0f, bis to size.width, marke to mx).map { (w, x) -> messer.measure(numberFrom(w), zahlStil) to x }
            val wahl = selectMarkers(texte.map { it.second }, texte.map { it.first.size.width.toFloat() }, size.width, emptyList(), 6.dp.toPx(), vorrang = listOf(0, 1, 2))
            for (i in wahl) drawText(texte[i].first, topLeft = Offset(markerLeftEdge(texte[i].second, texte[i].first.size.width.toFloat(), size.width), mitte + 9.dp.toPx()))
        }
    }
}
