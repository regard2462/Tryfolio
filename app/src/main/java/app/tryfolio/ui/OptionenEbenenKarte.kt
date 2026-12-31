package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Range
import app.tryfolio.engine.IvHistorie
import app.tryfolio.engine.NasdaqGriechen
import app.tryfolio.engine.OptionsEbenen
import app.tryfolio.engine.OptionsVola
import app.tryfolio.engine.Optionsanalyse.Kontrakt
import app.tryfolio.i18n.S
import kotlin.math.abs

// Option levels and volatility map below the options card of the security page (0.76).

@Composable
private fun WertZeile(
    titel: String, wert: String, schluessel: String? = null, farbe: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
    // Share from 0 to 1 as a bar below the row (rank and percentile)
    anteil: Float? = null,
) {
    var auf by remember { mutableStateOf(false) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().then(if (schluessel != null) Modifier.clickable { auf = !auf } else Modifier).padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(titel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(wert, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = farbe, maxLines = 1, softWrap = false)
            if (schluessel != null) {
                Spacer(Modifier.width(6.dp))
                ExpandArrow(auf)
            }
        }
        anteil?.let { a ->
            Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                Box(Modifier.fillMaxWidth(a.coerceIn(0.02f, 1f)).fillMaxHeight().barFor(Kategorie.blau))
            }
        }
        if (schluessel != null && auf) BulletText(S.opExplanation(schluessel), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
    }
}

// Put/call ratio as a split bar: puts red on the left, calls green on the right, the shares at the ends, the ratio
// to the right of the label.
@Composable
internal fun PcrBar(titel: String, verhaeltnis: Double) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val puts = (verhaeltnis / (1.0 + verhaeltnis)).toFloat().coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(titel, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.weight(1f))
            Text(Fmt.num(verhaeltnis, 2), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
        Row(Modifier.padding(top = 4.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))) {
            if (puts > 0f) Box(Modifier.weight(puts).fillMaxHeight().background(signal.down))
            if (puts < 1f) Box(Modifier.weight(1f - puts).fillMaxHeight().background(signal.up))
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(S.short + " " + Fmt.pct(puts * 100.0, 0), style = MaterialTheme.typography.labelSmall, color = signal.down, maxLines = 1, softWrap = false)
            Text(S.long + " " + Fmt.pct((1f - puts) * 100.0, 0), style = MaterialTheme.typography.labelSmall, color = signal.up, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun SubtitleLine(text: String, rechts: String? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        rechts?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false) }
    }
}

// Open interest per strike as mirrored bars, puts left, calls right; put and call wall, max pain and
// the gamma exposure approximation with cumulative net line and zero point.
@Composable
internal fun OptionsLevelsBlock(
    kurs: Double, kontrakte: List<Kontrakt>, maxPain: Double?, waehrung: String,
    nasdaq: Map<NasdaqGriechen.Schluessel, Double> = emptyMap(),
) {
    val jetztS = remember(kontrakte) { System.currentTimeMillis() / 1000 }
    val e = remember(kurs, kontrakte, nasdaq) { OptionsEbenen.calculate(kurs, kontrakte, jetztS, maxPain, nasdaq) } ?: return
    val zeilen = remember(e) { OptionsEbenen.rowsForDisplay(e, kurs) }
    if (zeilen.isEmpty()) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    fun priceFor(v: Double) = Fmt.price(v, waehrung)
    val calls = LocalSignal.current.up
    val puts = LocalSignal.current.down
    SubtitleLine(S.opEbenen)
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(S.opLegendePuts, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = puts)
        Text(S.opLegendeCalls, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = calls)
    }
    val groesst = zeilen.maxOf { maxOf(it.calls, it.puts) }.coerceAtLeast(1L).toFloat()
    val naechster = zeilen.minByOrNull { abs(it.strike - kurs) }
    Column(Modifier.padding(vertical = 4.dp)) {
        zeilen.forEach { z ->
            val markiert = z === naechster
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Box(Modifier.fillMaxWidth((z.puts / groesst).coerceIn(0f, 1f)).height(9.dp).barFor(puts))
                }
                Text(
                    priceFor(z.strike), modifier = Modifier.width(88.dp), textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (markiert) FontWeight.Bold else FontWeight.Normal,
                    color = if (markiert) MaterialTheme.colorScheme.onSurface else grau,
                )
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    Box(Modifier.fillMaxWidth((z.calls / groesst).coerceIn(0f, 1f)).height(9.dp).barFor(calls))
                }
            }
        }
    }
    e.putWand?.let { WertZeile(S.opPutWand, priceFor(it), "wand", puts) }
    e.callWand?.let { WertZeile(S.opCallWand, priceFor(it), "wand", calls) }

    if (e.strikes.size >= 3 && e.strikes.any { it.gexNetto != 0.0 }) {
        val echt = e.strikesEcht
        val naeher = e.strikesNaeherung
        SubtitleLine(S.opNettoGex, when { echt == 0 -> S.opNaeherung; naeher == 0 -> S.opNasdaqGamma; else -> S.opGexMix(echt, naeher) })
        val kursIndex = e.strikes.indices.minByOrNull { abs(e.strikes[it].strike - kurs) }
        LinesChart(
            listOf(e.kumuliert to MaterialTheme.colorScheme.primary),
            Modifier.fillMaxWidth().height(110.dp).padding(horizontal = 20.dp, vertical = 6.dp),
            selected = kursIndex, scrubben = false, baseline = 0.0,
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(priceFor(e.strikes.first().strike), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
            Text(S.opKurs + " " + priceFor(kurs), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
            Text(priceFor(e.strikes.last().strike), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
        }
        WertZeile(S.opNettoGex, Fmt.compactDollar(e.nettoGex), "gex")
        e.nullpunkt?.let { WertZeile(S.opNullpunkt, priceFor(it), "nullpunkt") }
    }
}

// IV30 against realized volatility, put skew, term structure as well as rank and percentile from the locally
// stored daily values.
@Composable
internal fun OptionsVolatilityBlock(state: AppState, symbol: String, kurs: Double, kontrakte: List<Kontrakt>) {
    val jetztS = remember(kontrakte) { System.currentTimeMillis() / 1000 }
    var schluesse by remember(symbol) { mutableStateOf<List<Double>>(emptyList()) }
    LaunchedEffect(symbol) {
        schluesse = runCatching { state.candles(symbol, Range.Y1).map { it.close } }.getOrDefault(emptyList())
    }
    val v = remember(kurs, kontrakte, schluesse) { OptionsVola.calculate(kurs, kontrakte, schluesse, jetztS) } ?: return
    var lage by remember(symbol) { mutableStateOf<IvHistorie.Lage?>(null) }
    val iv30 = v.iv30
    LaunchedEffect(symbol, iv30) {
        if (iv30 == null) return@LaunchedEffect
        val alt = state.market.ivHistory(symbol)
        val neu = IvHistorie.rememberIt(alt, (jetztS / 86_400L).toInt(), iv30)
        if (neu != alt) state.market.saveIvHistory(symbol, neu)
        lage = IvHistorie.situationOf(IvHistorie.readFrom(neu), iv30)
    }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.volatilityCard(symbol), Modifier.fillMaxWidth()) { SubtitleLine(S.opVola) }
    val groesst = maxOf(v.iv30 ?: 0.0, v.rv30 ?: 0.0).coerceAtLeast(0.01).toFloat()
    @Composable
    fun WithBar(titel: String, wert: Double, farbe: androidx.compose.ui.graphics.Color) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(titel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(Fmt.pct(wert * 100, 1), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }
            Box(Modifier.padding(top = 4.dp).fillMaxWidth((wert.toFloat() / groesst).coerceIn(0.02f, 1f)).height(6.dp).barFor(farbe))
        }
    }
    v.iv30?.let { WithBar(S.opIv30, it, Kategorie.blau) }
    v.rv30?.let { WithBar(S.opRv30, it, Kategorie.ocker) }
    v.verhaeltnis?.let { WertZeile(S.opIvZuRv, Fmt.num(it, 2), "ivrv") }
    v.putAufschlag?.let { WertZeile(S.opPutAufschlag, Fmt.signedPct(it * 100, 1), "skew") }
    lage?.let { l ->
        if (l.rang != null && l.perzentil != null) {
            WertZeile(S.opIvRang, Fmt.pct(l.rang * 100, 0), "ivrang", anteil = l.rang.toFloat())
            WertZeile(S.opIvPerzentil, Fmt.pct(l.perzentil * 100, 0), "ivperz", anteil = l.perzentil.toFloat())
        } else {
            Text(S.opIvSince(Fmt.dayMonthNum(l.seit * 86_400_000L)), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
    }
    if (v.struktur.size >= 2) {
        SubtitleLine(S.opLaufzeit)
        LinesChart(
            listOf(v.struktur.map { it.iv } to MaterialTheme.colorScheme.primary),
            Modifier.fillMaxWidth().height(90.dp).padding(horizontal = 20.dp, vertical = 6.dp),
            // Scale from zero: small differences between the terms do not look like jumps
            scrubben = false, baseline = 0.0,
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            val a = v.struktur.first()
            val b = v.struktur.last()
            Text(Fmt.pct(a.iv * 100, 0) + " (" + S.opDays(a.tage) + ")", style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
            Text(Fmt.pct(b.iv * 100, 0) + " (" + S.opDays(b.tage) + ")", style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
        }
    }
    VolatilityConeCard(schluesse, v.iv30, v.struktur)
}
