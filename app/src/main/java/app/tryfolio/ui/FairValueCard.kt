package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Quote
import app.tryfolio.engine.Bewertungsmodelle
import app.tryfolio.engine.GrowthFade
import app.tryfolio.engine.ValuationBacktestStats
import app.tryfolio.engine.ValuationFamilies
import app.tryfolio.i18n.Bewertung086Texte
import app.tryfolio.i18n.FairValueTexts
import app.tryfolio.market.MarketApi
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Fair value at a glance, near the top of a stock's page: the price against the combined model value, the middle half of the models, the model families and
// the analysts' target on one scale, below it the growth the price assumes next to the expected and the usual one. All numbers come from the same
// calculation as the models section further down (rememberModelState); nothing is computed anew except the growth in the price.

private fun fv(key: String, vararg w: String) = FairValueTexts.t(key, *w)

// Line with uncertainty level, number of models and families; null without a verdict
internal fun uncertaintyText(g: Bewertungsmodelle.Gesamt): String? {
    val c = g.combined ?: return null
    return ValuationFamilies.uncertainty(g.anzahl, c.families.size, c.spread)?.let { fv("u." + it.name, g.anzahl.toString(), c.families.size.toString()) }
}

@Composable
internal fun FairValueCard(stand: ModellStand, quote: Quote?, p: MarketApi.Profile, seite: SeitenWaehrung, onOpen: () -> Unit) {
    val total = stand.gesamt ?: return
    val combined = total.combined ?: return
    val price = stand.lage.eingabe.kurs?.takeIf { it > 0.0 } ?: return
    val currency = stand.lage.bericht
    fun money(v: Double) = seite.amountFor(v, currency)
    // The targets are in the trading currency: converted with the ratio of the two prices
    val factor = quote?.nativePrice?.takeIf { it > 0.0 }?.let { price / it }
    fun target(v: Double) = if (factor != null && v > 0.0) v * factor else null
    val target = target(p.targetPrice)
    val gap = (price / total.median - 1.0) * 100.0
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    val side = Modifier.padding(horizontal = 20.dp)

    Column(Modifier.fillMaxWidth()) {
        SectionHeader(fv("title"), onClick = onOpen)
        Text(
            when {
                abs(gap) < 0.5 -> fv("head.at", money(total.median))
                gap < 0 -> fv("head.below", money(total.median), Fmt.pct(-gap, 0))
                else -> fv("head.above", money(total.median), Fmt.pct(gap, 0), Fmt.pct(Bewertungsmodelle.USUAL_ABOVE, 0))
            },
            style = MaterialTheme.typography.bodyLarge, modifier = side,
        )
        val label = if (stand.uneinheitlich) Bewertung086Texte.t("ein.uneinheitlich") else total.einordnung?.let { bmText("ein." + it.name) }
        if (label != null) {
            val color = when {
                stand.uneinheitlich -> signal.warn
                total.einordnung == Bewertungsmodelle.Einordnung.UNTERBEWERTET -> signal.up
                total.einordnung == Bewertungsmodelle.Einordnung.UEBERBEWERTET -> signal.down
                else -> signal.warn
            }
            Row(side.padding(top = 6.dp)) { RatingPill(label, color) }
        }
        FairValueScale(
            price, total, combined, target, fv("chart", money(price), money(total.median), money(total.unten), money(total.oben)),
        )
        Text(fv("band", money(total.unten), money(total.oben)), style = MaterialTheme.typography.bodySmall, color = grey, modifier = side.padding(bottom = 4.dp))

        combined.families.forEach { f ->
            ValueRow(fv("f." + f.family.name), if (f.models == 1) fv("n.1") else fv("n.n", f.models.toString()), money(f.value), (f.value / price - 1.0) * 100.0, onOpen)
        }
        target?.let { t ->
            SeparatorLine()
            val low = target(p.targetLow)
            val high = target(p.targetHigh)
            ValueRow(
                fv("analysts.row"),
                if (low != null && high != null) fv("analysts.hint", p.analystCount.toString(), money(low), money(high)) else fv("analysts.hintShort", p.analystCount.toString()),
                money(t), (t / price - 1.0) * 100.0, null,
            )
        }
        val growth = remember(stand) { impliedGrowthText(stand.lage.eingabe) }
        if (growth != null) Text(growth, style = MaterialTheme.typography.bodyMedium, modifier = side.padding(top = 8.dp))
        val edge = combined.cappedLow + combined.cappedHigh
        val notes = listOfNotNull(uncertaintyText(total), if (edge == 0) null else if (edge == 1) fv("edge.1") else fv("edge.n", edge.toString()), fv("note"))
        notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = grey, modifier = side.padding(top = 4.dp)) }
        VALUATION_BACKTEST?.let { BacktestSection(it) }
        Text("", Modifier.height(8.dp))
    }
}

// Result of the look back at the models (bundled, only metrics), read once
private val VALUATION_BACKTEST: ValuationBacktestStats.Report? by lazy {
    runCatching { ValuationBacktestStats.read(app.tryfolio.plattform.Plattform.asset(ValuationBacktestStats.FILE).decodeToString()) }.getOrNull()
}

// What the valuation was worth in the past: also if it was worth nothing
@Composable
internal fun BacktestSection(r: ValuationBacktestStats.Report) {
    var open by rememberSaveable("valuation-backtest") { mutableStateOf(false) }
    val verdict = ValuationBacktestStats.verdict(r)
    ExpandRow(fv("b.title"), fv("b.sub." + verdict.name), open) { open = !open }
    if (!open) return
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    val side = Modifier.padding(horizontal = 20.dp)
    Text(
        fv("b.method", r.days.toString(), r.from.take(4), r.to.take(4)) + " " + fv("b." + verdict.name), style = MaterialTheme.typography.bodyMedium, modifier = side,
    )
    val short = ValuationBacktestStats.HORIZONS.first()
    val long = ValuationBacktestStats.HORIZONS.last()
    val rows = Bewertungsmodelle.Einstufung.entries.mapNotNull { e ->
        val a = r.rating(e.name, short) ?: return@mapNotNull null
        val b = r.rating(e.name, long) ?: return@mapNotNull null
        bmText("stufe." + e.name) to Fmt.pct(a.ahead * 100.0, 0) + " / " + Fmt.pct(b.ahead * 100.0, 0)
    }
    if (rows.isNotEmpty()) {
        Text(fv("b.table"), style = MaterialTheme.typography.bodySmall, color = grey, modifier = side.padding(top = 8.dp))
        rows.forEach { (name, value) -> KeyValueRow(name, value, hint = fv("b.after", (short / 12).toString(), (long / 12).toString())) }
    }
    val level = r.level
    val shares = Bewertungsmodelle.Einstufung.entries.mapNotNull { r.shares[it.name] }
    if (level != null && level > 0.0 && level < 1.0 && shares.size == Bewertungsmodelle.Einstufung.entries.size) {
        val texts = shares.map { Fmt.pct(it * 100.0, 0) }
        Text(fv("b.level", Fmt.pct((1.0 / level - 1.0) * 100.0, 0), texts[0], texts[1], texts[2]), style = MaterialTheme.typography.bodyMedium, modifier = side.padding(top = 4.dp))
    }
    Text(
        fv("b.limits", r.measured.toString(), r.members.toString(), isoDate(r.created) ?: r.created), style = MaterialTheme.typography.bodySmall, color = grey, modifier = side.padding(top = 4.dp),
    )
}

// Growth in the price next to the expected and the usual one; null if the model cannot answer (see GrowthFade.implied)
internal fun impliedGrowthText(e: Bewertungsmodelle.Eingabe): String? {
    val i = GrowthFade.implied(e) ?: return null
    val inputs = GrowthFade.inputs(e).first ?: return null
    val first = when (i.bound) {
        1 -> fv("implied.over", Fmt.pct(GrowthFade.GROWTH_MAX, 0))
        -1 -> fv("implied.under")
        else -> if (i.growth <= 0.0) fv("implied.under") else fv("implied", Fmt.pct(i.growth, 0))
    }
    return listOfNotNull(
        first, inputs.expectedGrowth?.let { fv("implied.expected", Fmt.pct(it, 0)) }, inputs.usualGrowth?.let { fv("implied.usual", Fmt.pct(it, 0)) },
    ).joinToString(" ")
}

// Name with a small addition, on the right the value and its distance from the price
@Composable
private fun ValueRow(name: String, hint: String, value: String, distance: Double, onClick: (() -> Unit)?) {
    val signal = LocalSignal.current
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.rowClick(onClick = onClick) else Modifier).heightIn(min = 44.dp).padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(value, style = MaterialTheme.typography.bodyMedium, softWrap = false)
            Text(
                Fmt.signedPct(distance, 0), style = MaterialTheme.typography.labelMedium, softWrap = false,
                color = if (distance >= 0.5) signal.up else if (distance <= -0.5) signal.down else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// Scale: middle half of the models as a band, families as dots, combined value and price as marks, the analysts' target as a ring
@Composable
private fun FairValueScale(
    price: Double, total: Bewertungsmodelle.Gesamt, combined: ValuationFamilies.Combined, target: Double?, description: String,
) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val primary = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurface
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    val surface = MaterialTheme.colorScheme.surface
    val measurer = rememberTextMeasurer()
    val small = MaterialTheme.typography.labelSmall
    val models = fv("models")
    val priceLabel = fv("price")
    val analysts = fv("analysts")
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp).height(64.dp).semantics { contentDescription = description }) {
        val all = combined.families.map { it.value } + listOfNotNull(price, total.unten, total.oben, target)
        val low = all.min()
        val high = all.max()
        val edge = ((high - low) * 0.05).takeIf { it > 0.0 } ?: 1.0
        fun x(v: Double) = (((v - low + edge) / (high - low + 2 * edge)).toFloat() * size.width).coerceIn(0f, size.width)
        val y = size.height / 2f
        val h = 10.dp.toPx()
        drawRoundRect(track, Offset(0f, y - h / 2), Size(size.width, h), CornerRadius(h / 2))
        val from = x(total.unten)
        drawRoundRect(primary.copy(alpha = 0.35f), Offset(from, y - h / 2), Size(max(x(total.oben) - from, h), h), CornerRadius(h / 2))
        combined.families.forEach { drawCircle(grey, 3.dp.toPx(), Offset(x(it.value), y)) }
        drawLine(primary, Offset(x(total.median), y - 11.dp.toPx()), Offset(x(total.median), y + 11.dp.toPx()), 2.5.dp.toPx())
        target?.let {
            drawCircle(surface, 5.5.dp.toPx(), Offset(x(it), y))
            drawCircle(ink, 5.5.dp.toPx(), Offset(x(it), y), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        }
        drawLine(ink, Offset(x(price), y - 13.dp.toPx()), Offset(x(price), y + 13.dp.toPx()), 2.5.dp.toPx())
        fun place(text: String, center: Float, color: androidx.compose.ui.graphics.Color, top: Boolean, not: ClosedFloatingPointRange<Float>? = null): ClosedFloatingPointRange<Float>? {
            val l = measurer.measure(text, small.copy(color = color))
            val left = (center - l.size.width / 2f).coerceIn(0f, max(0f, size.width - l.size.width))
            val span = left..(left + l.size.width)
            // A label that would cover another one on the same side is left out; the row below names the value
            if (not != null && min(span.endInclusive, not.endInclusive) + 4.dp.toPx() > max(span.start, not.start)) return null
            drawText(l, topLeft = Offset(left, if (top) 0f else size.height - l.size.height))
            return span
        }
        val top = place(models, x(total.median), primary, true)
        place(priceLabel, x(price), ink, false)
        target?.let { place(analysts, x(it), grey, true, top) }
    }
}
