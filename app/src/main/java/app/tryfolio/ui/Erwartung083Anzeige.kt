package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Kursfaktoren
import app.tryfolio.engine.Revisionen
import app.tryfolio.i18n.Erwartung083Texte as T
import app.tryfolio.market.MarketApi

// [0.83] Estimate revisions in the analyst sheet: one line per year with direction and percent over 90 days, below it the
// revisions of the last 30 days. A tap expands the history (90, 60, 30, 7 days, today) with the numbers of both windows.
// Without data nothing appears.
@Composable
internal fun RevisionsSection(profile: MarketApi.Profile?) {
    val zeilen = remember(profile?.revisionen) { Revisionen.allOf(profile?.revisionen.orEmpty()) }
    if (zeilen.isEmpty()) return
    SectionHeader(T.t("rev.titel"))
    zeilen.forEachIndexed { i, z -> WithDivider(i > 0) { RevisionRow(z) } }
}

private fun revisionDirectionValue(r: Revisionen.Richtung?): Double = when (r) {
    Revisionen.Richtung.STEIGEND -> 1.0
    Revisionen.Richtung.FALLEND -> -1.0
    else -> 0.0
}

private fun revisionDirectionText(z: Revisionen.Zeile): String {
    val p = z.prozent90?.let { Fmt.signedPct(it, 1) }.orEmpty()
    return when (z.richtung) {
        Revisionen.Richtung.STEIGEND -> T.t("rev.steigend", p).trim()
        Revisionen.Richtung.FALLEND -> T.t("rev.fallend", p).trim()
        Revisionen.Richtung.UNVERAENDERT -> if (p.isBlank()) T.t("rev.gleich") else T.t("rev.gleichMit", p)
        null -> ""
    }
}

@Composable
private fun RevisionRow(z: Revisionen.Zeile) {
    var offen by rememberSaveable(z.periode) { mutableStateOf(false) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    Column(Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(T.t(if (z.laufendesJahr) "rev.0y" else "rev.1y"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            if (z.richtung != null) {
                ChangeValue(revisionDirectionValue(z.richtung), revisionDirectionText(z), style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(upDownCountText(z.hoch30, z.runter30) ?: upDownCountText(z.hoch7, z.runter7).orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
            }
        }
        if (z.richtung != null && z.hoch30 != null && z.runter30 != null) {
            DotSeparatedText(T.t("rev.hint", z.hoch30.toString(), z.runter30.toString()))
        }
        if (offen) {
            Spacer(Modifier.height(8.dp))
            Text(
                if (z.jahr != null) T.t("rev.verlauf", z.jahr.toString()) else T.t("rev.verlaufOhneJahr"),
                style = MaterialTheme.typography.titleSmall,
            )
            if (z.verlauf.size >= 2) {
                HistorySparkline(z.verlauf.map { it.second }, if (z.richtung == Revisionen.Richtung.FALLEND) signal.down else if (z.richtung == Revisionen.Richtung.STEIGEND) signal.up else grau)
                z.verlauf.forEach { (tage, v) ->
                    Row(Modifier.padding(top = 4.dp)) {
                        Text(if (tage == 0) T.t("rev.heute") else T.t("rev.vor", tage.toString()), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.weight(1f))
                        Text(
                            Fmt.num(v, 2) + z.waehrung.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty(),
                            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End, maxLines = 1, softWrap = false,
                        )
                    }
                }
            }
            val z7 = upDownCountText(z.hoch7, z.runter7)
            val z30 = upDownCountText(z.hoch30, z.runter30)
            if (z7 != null || z30 != null) {
                Spacer(Modifier.height(6.dp))
                z7?.let { CountRow(T.t("rev.z7"), it, z.hoch7 ?: 0, z.runter7 ?: 0) }
                z30?.let { CountRow(T.t("rev.z30"), it, z.hoch30 ?: 0, z.runter30 ?: 0) }
            }
            z.analysten?.takeIf { it > 0 }?.let {
                Text(T.t("rev.analysten", it.toString()), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 6.dp))
            }
            Text(T.t("rev.erkl"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

private fun upDownCountText(hoch: Int?, runter: Int?): String? =
    if (hoch != null && runter != null) T.t("rev.zahl", hoch.toString(), runter.toString()) else null

@Composable
private fun CountRow(titel: String, text: String, hoch: Int, runter: Int) {
    val signal = LocalSignal.current
    Row(Modifier.padding(top = 4.dp)) {
        Text(titel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(
            text, style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false,
            color = if (hoch > runter) signal.up else if (runter > hoch) signal.down else MaterialTheme.colorScheme.onSurface,
        )
    }
}

// Line through the points of the estimate, oldest on the left
@Composable
private fun HistorySparkline(werte: List<Double>, farbe: Color) {
    Canvas(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp).height(40.dp)) {
        val lo = werte.min(); val hi = werte.max()
        val pad = 5.dp.toPx()
        fun x(i: Int) = i * size.width / (werte.size - 1).coerceAtLeast(1)
        fun y(v: Double) = if (hi - lo < 1e-12) size.height / 2f else pad + (1f - ((v - lo) / (hi - lo)).toFloat()) * (size.height - 2 * pad)
        for (i in 0 until werte.size - 1) drawLine(farbe, Offset(x(i), y(werte[i])), Offset(x(i + 1), y(werte[i + 1])), 2.dp.toPx(), StrokeCap.Round)
        drawCircle(farbe, 3.5.dp.toPx(), Offset(x(werte.size - 1), y(werte.last())))
    }
}

// [0.83] Price factors in "Rendite und Risiko" (Return and risk): beta to the benchmark index, interest rate sensitivity,
// beta to the dollar and oil price from daily returns.
// Per line, label on the left, value on the right, R² in the secondary line. A tap explains the line. If there is no result, nothing is shown.
internal fun priceFactorRows(e: Kursfaktoren.Ergebnis?): List<ZeilenDaten> {
    if (e == null) return emptyList()
    // The beta to the index is shown only here (with R² and explanation); above it the correlation remains, the metrics' beta
    // appears there only if the price factors have no result (so a second, differently computed beta is never shown next to it)
    val rest = e.betas
    if (rest.isEmpty()) return emptyList()
    return listOf(ZeilenDaten("kf/kopf") { IntermediateHeading(T.t("kf.titel")) }) + rest.map { b ->
        ZeilenDaten("kf/" + b.faktor.name) { PriceFactorRow(e, b) }
    }
}

@Composable
private fun PriceFactorRow(e: Kursfaktoren.Ergebnis, b: Kursfaktoren.Beta) {
    var info by remember { mutableStateOf(false) }
    val wirkung = Kursfaktoren.effectPercent(b)
    val titel = when (b.faktor) {
        Kursfaktoren.Faktor.INDEX -> T.t("kf.index", e.index)
        Kursfaktoren.Faktor.ZINS -> T.t("kf.zins")
        Kursfaktoren.Faktor.DOLLAR -> T.t("kf.dollar")
        Kursfaktoren.Faktor.OEL -> T.t("kf.oel")
    }
    val wert = if (b.faktor == Kursfaktoren.Faktor.ZINS) T.t("kf.zinsWert", Fmt.num(wirkung, 1)) else Fmt.num(b.beta, 2)
    KeyValueRow(titel, wert, onClick = { info = true }, hint = T.t("kf.hint", Fmt.num(b.r2, 2)))
    if (info) {
        val erkl = when (b.faktor) {
            Kursfaktoren.Faktor.INDEX -> T.t("kf.erkl.index", e.index, Fmt.num(wirkung, 2))
            Kursfaktoren.Faktor.ZINS -> T.t("kf.erkl.zins", Fmt.num(wirkung, 1))
            Kursfaktoren.Faktor.DOLLAR -> T.t("kf.erkl.dollar", Fmt.num(wirkung, 2))
            Kursfaktoren.Faktor.OEL -> T.t("kf.erkl.oel", Fmt.num(wirkung, 2))
        }
        val kraft = T.t("kf.kraft." + Kursfaktoren.explanatoryStrength(b.r2).name.lowercase())
        MarketInfoSheet(titel, erkl + " " + T.t("kf.erkl.rest", Fmt.num(b.r2, 2), kraft, b.renditen.toString())) { info = false }
    }
}
