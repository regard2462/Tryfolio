package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import app.tryfolio.engine.BewegungsSkala
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Zahlenreaktion
import app.tryfolio.i18n.S
import app.tryfolio.market.Quartalsblick
import app.tryfolio.market.Quartalszahlen
import app.tryfolio.market.rethrowCancellation
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val NY: ZoneId = ZoneId.of("America/New_York")

// Move on the figures (0.76, 0.77): result large, one common scale for the usual range and the actual
// (or expected) move, the earnings line and the deviation of the last quarters as columns. tag: day of the event (days since 1970), null = last event according to
// Nasdaq. vergangen: the event is behind us, then there is the actual move, before that the expected one.
// nach: figures after market close (the move comes on the following day). Without data the section stays empty.
@Composable
internal fun EarningsReactionCard(
    state: AppState,
    symbol: String,
    tag: Long?,
    nach: Boolean,
    vergangen: Boolean,
    verlauf: List<Quartalsblick.Quartal>,
    epsAbweichung: Double? = null,
    umsatzAbweichung: Double? = null,
    // [0812] Revenue of the last quarter against the same quarter of the previous year in percent; null without a comparison quarter
    umsatzVorjahr: Double? = null,
    // [0812] Reason why revenue against the same quarter of the previous year is missing when the SEC is paused
    secHinweis: String? = null,
    epsText: (Double) -> String = { Fmt.num(it, 2) },
    // On the security page the result stays in memory: when scrolling back nothing is fetched and computed again
    merker: SeitenMerker? = null,
) {
    var ein by remembered<Zahlenreaktion.Einordnung?>(merker, "zr/$symbol/$tag/$vergangen/$nach") { null }
    var folge by remembered<app.tryfolio.engine.KursNachZahlen.Folge?>(merker, "zrf/$symbol/$tag/$vergangen/$nach") { null }
    LaunchedEffect(symbol, tag, vergangen, nach) {
        if (ein != null) return@LaunchedEffect
        // If the first fetch yields nothing (network, rate limit), ask once more after a short pause before the result is remembered
        var kerzen = state.earningsCandles(symbol)
        if (kerzen.isEmpty()) { kotlinx.coroutines.delay(6_000L); kerzen = state.earningsCandles(symbol) }
        val zeile = rethrowCancellation { state.nasdaqSurprise(symbol) }.getOrNull().orEmpty()
        val zone = if ('.' in symbol) Quartalszahlen.placeFor(symbol)?.zone ?: NY else NY
        val enden = verlauf.mapNotNull { q -> runCatching { LocalDate.parse(q.ende).toEpochDay() }.getOrNull() }
        // Outside the USA the Nasdaq knows no day: there the app's remembered, confirmed events count
        val tage = zeile.map { it.tag } + state.earningsDays(symbol)
        val reaktionen = Zahlenreaktion.earningsReactions(kerzen, tage, enden, zone)
        val heute = LocalDate.now(zone).toEpochDay()
        // Without an event the last known one, if still fresh, otherwise the latest recognized reaction (volume jump of the candles)
        val termin = tag ?: tage.maxOrNull()?.takeIf { heute - it in 0..120 } ?: reaktionen.firstOrNull()?.tag?.takeIf { heute - it in 0..120 }
        var erwartet: Zahlenreaktion.Erwartet? = null
        if (!vergangen && termin != null) {
            val kette = rethrowCancellation { state.market.optionChain(symbol) }.getOrNull()
            if (kette != null) erwartet = Zahlenreaktion.expectedOnes(kette.first, kette.second, termin + if (nach) 1 else 0, System.currentTimeMillis() / 1000)
        }
        // [0812] Sequence of the reaction (opening gap, 7 and 30 days) only for an event behind us
        if (vergangen || tag == null) {
            val t0 = termin ?: heute
            reaktionen.filter { it.tag - t0 in 0..3 }.minByOrNull { it.tag }?.let { r -> folge = app.tryfolio.engine.KursNachZahlen.sequenceOf(kerzen, r.tag, heute, zone) }
        }
        ein = Zahlenreaktion.classify(termin ?: heute, erwartet, reaktionen, vergangen || tag == null)
    }
    val e = ein ?: return
    val mitReihe = verlauf.count { it.ist != null && it.erwartet != null } >= 2
    if (e.erwartet == null && e.ueblich == null && e.tatsaechlich == null && !mitReihe) return

    MarketInfoHeader(S.zrTitel, S.zrInfo)
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val signal = LocalSignal.current
    val tat = e.tatsaechlich
    // Result: actual move, before the event the expected one, otherwise the usual one
    val spitze = tat?.let { S.zrKursNach to Fmt.signedPct(it, 1) }
        ?: e.erwartet?.let { S.zrExpected(it.art == Zahlenreaktion.Art.STRADDLE) to "±" + Fmt.pct(it.prozent, 1) }
        ?: e.ueblich?.let { S.zrUeblichBand.replaceFirstChar { c -> c.uppercase() } to "±" + Fmt.pct(it, 1) }
    if (spitze != null) {
        val farbe = tat?.let { if (it >= 0) signal.up else signal.down } ?: MaterialTheme.colorScheme.onSurface
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(spitze.first, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Text(spitze.second, style = MaterialTheme.typography.headlineSmall, color = farbe, maxLines = 1, softWrap = false)
            }
            if (e.ueblich != null && (tat != null || e.erwartet != null)) {
                Text(S.zrTypicalLine("±" + Fmt.pct(e.ueblich, 1)), style = MaterialTheme.typography.bodySmall, color = grau, maxLines = 1, softWrap = false)
            }
        }
    }
    val breit = max(e.ueblich ?: 0.0, e.erwartet?.prozent ?: 0.0)
    if (breit > 0.0) {
        MoveAxis(BewegungsSkala.scaleFor(breit, tat), e.ueblich, e.erwartet?.prozent, tat)
    }
    // Profit against estimate and revenue
    val letztes = verlauf.lastOrNull { it.ist != null && it.erwartet != null }
    if (epsAbweichung != null) {
        if (letztes != null) {
            val ist = letztes.ist!!
            val erw = letztes.erwartet!!
            // Different units: no line. Change of sign or expectation near zero: difference instead of percent
            if (app.tryfolio.engine.Gewinnueberraschung.isComparable(ist, erw)) {
                val abw = if (app.tryfolio.engine.Gewinnueberraschung.isPercentMeaningful(ist, erw)) Fmt.signedPct(epsAbweichung, 1)
                    else app.tryfolio.ui.EreignisAnzeige.surpriseTextFrom(ist, erw, epsText) ?: Fmt.signedPct(epsAbweichung, 1)
                EpsZeile(epsText(ist), epsText(erw), epsAbweichung, abw)
            }
        } else if (kotlin.math.abs(epsAbweichung) <= app.tryfolio.engine.Gewinnueberraschung.MAX_PROZENT) {
            KeyValueRow(S.zrEpsUeberraschung, Fmt.signedPct(epsAbweichung, 1), valueColor = deviationPercentColor(epsAbweichung))
        }
    }
    umsatzAbweichung?.let { KeyValueRow(S.zrUmsatzUeberraschung, Fmt.signedPct(it, 1), valueColor = deviationPercentColor(it)) }
    if (tat != null) PriceAfterEarningsRows(folge, umsatzVorjahr, secHinweis)
    if (mitReihe) EpsColumns(verlauf.filter { it.ist != null && it.erwartet != null && it.erwartet != 0.0 }.takeLast(6), epsText)
}

@Composable
private fun deviationPercentColor(p: Double): Color? = when {
    p > app.tryfolio.engine.Gewinnueberraschung.SCHWELLE -> LocalSignal.current.up
    p < -app.tryfolio.engine.Gewinnueberraschung.SCHWELLE -> LocalSignal.current.down
    else -> null
}

// Common axis: 0 in the middle, gray band for the usual range (outline for the priced-in one), mark for the
// actual move. Label at the band (bottom) and at the mark (top). Dashed beyond the band when compressed.
@Composable
private fun MoveAxis(skala: BewegungsSkala.Skala, ueblich: Double?, erwartet: Double?, marke: Double?) {
    val messer = rememberTextMeasurer()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val linie = MaterialTheme.colorScheme.outline
    val stil = MaterialTheme.typography.bodySmall.copy(color = grau)
    val markeStil = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface)
    val signal = LocalSignal.current
    val markeFarbe = if ((marke ?: 0.0) >= 0) signal.up else signal.down
    val bandText = S.zrUeblichBand
    val erwartetText = S.zrEingepreistBand
    val markeText = marke?.let { Fmt.signedPct(it, 1) }
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).height(72.dp)) {
        val rand = 8.dp.toPx()
        val breite = size.width - 2 * rand
        val mitte = size.width / 2f
        val y = 34.dp.toPx()
        fun x(w: Double) = mitte + (breite / 2f) * skala.situationOf(w).toFloat()
        // Axis: solid within the band, dashed beyond it when compressed
        val bandL = x(-skala.band)
        val bandR = x(skala.band)
        val strich = 1.5.dp.toPx()
        if (skala.gestaucht) {
            val gestrichelt = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            drawLine(linie, Offset(rand, y), Offset(bandL, y), strokeWidth = strich, pathEffect = gestrichelt)
            drawLine(linie, Offset(bandR, y), Offset(size.width - rand, y), strokeWidth = strich, pathEffect = gestrichelt)
            drawLine(linie, Offset(bandL, y), Offset(bandR, y), strokeWidth = strich)
        } else {
            drawLine(linie, Offset(rand, y), Offset(size.width - rand, y), strokeWidth = strich)
        }
        // Band of the usual range
        val bh = 18.dp.toPx()
        ueblich?.let { u ->
            val l = x(-u)
            val r = x(u)
            drawRoundRect(grau.copy(alpha = 0.35f), Offset(l, y - bh / 2), androidx.compose.ui.geometry.Size(r - l, bh), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
        }
        erwartet?.let { u ->
            val l = x(-u)
            val r = x(u)
            drawRoundRect(grau, Offset(l, y - bh / 2), androidx.compose.ui.geometry.Size(r - l, bh), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()), style = Stroke(width = 1.5.dp.toPx()))
        }
        // Zero mark
        drawLine(grau, Offset(mitte, y - 12.dp.toPx()), Offset(mitte, y + 12.dp.toPx()), strokeWidth = 1.dp.toPx())
        // Label below the band and, with a priced-in range without a usual one, likewise
        val unten = messer.measure(if (ueblich != null) bandText else erwartetText, stil)
        drawText(unten, topLeft = Offset(mitte - unten.size.width / 2f, y + bh / 2 + 6.dp.toPx()))
        // Second range (priced in beside usual) at the top
        if (ueblich != null && erwartet != null) {
            val oben = messer.measure(erwartetText, stil)
            drawText(oben, topLeft = Offset(mitte - oben.size.width / 2f, y - bh / 2 - 6.dp.toPx() - oben.size.height))
        }
        // Mark with value above it
        if (marke != null && markeText != null) {
            val mx = x(marke)
            drawLine(markeFarbe, Offset(mx, y - 16.dp.toPx()), Offset(mx, y + 16.dp.toPx()), strokeWidth = 3.dp.toPx())
            drawCircle(markeFarbe, radius = 7.dp.toPx(), center = Offset(mx, y))
            val t = messer.measure(markeText, markeStil)
            drawText(t, topLeft = Offset((mx - t.size.width / 2f).coerceIn(0f, size.width - t.size.width), y - 16.dp.toPx() - 4.dp.toPx() - t.size.height))
        }
    }
}

// EPS on the left, on the right actual instead of estimate and the deviation; if it does not fit side by side, the label wraps
@Composable
private fun EpsZeile(ist: String, schaetzung: String, abweichung: Double, abw: String) {
    val stil = MaterialTheme.typography.bodyMedium
    val messer = rememberTextMeasurer()
    val statt = S.zrEpsInsteadOf(ist, schaetzung)
    val farbe = deviationPercentColor(abweichung) ?: MaterialTheme.colorScheme.onSurface
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        val breite = constraints.maxWidth
        val abstand = with(androidx.compose.ui.platform.LocalDensity.current) { 12.dp.roundToPx() }
        val art = remember(statt, abw, breite, stil) {
            fun w(t: String) = messer.measure(t, stil, maxLines = 1, softWrap = false).size.width
            app.tryfolio.engine.ZeilenLayout.kindFor(w(S.zrEpsReihe), w(statt) + abstand / 2 + w(abw), breite, abstand)
        }
        val nebeneinander = art != app.tryfolio.engine.ZeilenLayout.Art.WERT_DARUNTER
        val eineZeile = art == app.tryfolio.engine.ZeilenLayout.Art.NEBEN
        val wert = @Composable {
            Text(statt, style = stil, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(6.dp))
            Text(abw, style = stil, color = farbe, maxLines = 1, softWrap = false)
        }
        if (nebeneinander) Row(Modifier.fillMaxWidth(), verticalAlignment = if (eineZeile) Alignment.CenterVertically else Alignment.Top) {
            Text(S.zrEpsReihe, style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (eineZeile) 1 else 3, softWrap = !eineZeile, modifier = Modifier.weight(1f).padding(end = 12.dp))
            wert()
        } else Column(Modifier.fillMaxWidth()) {
            Text(S.zrEpsReihe, style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { wert() }
        }
    }
}

// Deviation of earnings from expected per quarter as columns: green above, red below the zero line, percent at the column,
// quarter below. A tap on a column shows actual and estimate of the quarter.
@Composable
private fun EpsColumns(q: List<Quartalsblick.Quartal>, epsText: (Double) -> String) {
    if (q.size < 2) return
    val hoch = LocalSignal.current.up
    val tief = LocalSignal.current.down
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val linie = MaterialTheme.colorScheme.outline
    val messer = rememberTextMeasurer()
    val stil = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface)
    val abw = q.map { BewegungsSkala.deviationFromEstimate(it.ist!!, it.erwartet!!) ?: 0.0 }
    val texte = abw.map { Fmt.signedPct(it, if (abs(it) < 10) 1 else 0) }
    var gewaehlt by remember(q) { mutableStateOf<Int?>(null) }
    val hi = max(abw.max(), 0.0)
    val lo = min(abw.min(), 0.0)
    val spanne = max(hi - lo, 1.0)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(app.tryfolio.i18n.DiagrammTexte.t("eps.titel"), style = MaterialTheme.typography.bodySmall, color = grau)
        Canvas(
            Modifier.fillMaxWidth().height(116.dp).padding(top = 4.dp)
                .pointerInput(q) { detectTapGestures { p -> val i = (p.x / (size.width / q.size)).toInt().coerceIn(0, q.size - 1); gewaehlt = if (gewaehlt == i) null else i } },
        ) {
            val n = q.size
            val slot = size.width / n
            val breite = min(slot * 0.5f, 28.dp.toPx())
            val oben = 18.dp.toPx()
            val unten = size.height - 18.dp.toPx()
            val null0 = oben + (unten - oben) * (hi / spanne).toFloat()
            drawLine(linie, Offset(0f, null0), Offset(size.width, null0), strokeWidth = 1.dp.toPx())
            abw.forEachIndexed { i, v ->
                val mitte = slot * (i + 0.5f)
                val h = ((unten - oben) * (abs(v) / spanne).toFloat()).coerceAtLeast(2.dp.toPx())
                val farbe = (when (app.tryfolio.engine.Gewinnueberraschung.verdictOf(v)) {
                    app.tryfolio.engine.Gewinnueberraschung.Urteil.UEBERTROFFEN -> hoch
                    app.tryfolio.engine.Gewinnueberraschung.Urteil.VERFEHLT -> tief
                    app.tryfolio.engine.Gewinnueberraschung.Urteil.WIE_ERWARTET -> grau
                }).copy(alpha = if (gewaehlt == null || gewaehlt == i) 1f else 0.45f)
                val top = if (v >= 0) null0 - h else null0
                drawRoundRect(farbe, Offset(mitte - breite / 2, top), androidx.compose.ui.geometry.Size(breite, h), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
                val t = messer.measure(texte[i], stil)
                val ty = if (v >= 0) top - t.size.height - 2.dp.toPx() else top + h + 2.dp.toPx()
                drawText(t, topLeft = Offset((mitte - t.size.width / 2f).coerceIn(0f, size.width - t.size.width), ty))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            q.forEach { p ->
                val ende = runCatching { LocalDate.parse(p.ende) }.getOrNull()
                Text(
                    ende?.let { z -> z.monthValue.toString().padStart(2, '0') + "/" + (z.year % 100).toString().padStart(2, '0') } ?: p.ende,
                    style = MaterialTheme.typography.labelSmall, color = grau, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f), maxLines = 1, softWrap = false,
                )
            }
        }
    }
    LegendBar(
        listOf(
            LegendeEintrag(app.tryfolio.i18n.DiagrammTexte.t("eps.ueber"), hoch, LegendeForm.FLAECHE),
            LegendeEintrag(app.tryfolio.i18n.DiagrammTexte.t("eps.verfehlt"), tief, LegendeForm.FLAECHE),
        ),
        Modifier.padding(horizontal = 20.dp), MaterialTheme.typography.labelSmall,
    )
    gewaehlt?.let { i ->
        val p = q[i]
        val ende = runCatching { LocalDate.parse(p.ende) }.getOrNull()
        val titel = ende?.let { z -> z.monthValue.toString().padStart(2, '0') + "/" + (z.year % 100).toString().padStart(2, '0') } ?: p.ende
        KeyValueRow(titel, S.zrColumn(epsText(p.ist!!), epsText(p.erwartet!!)))
    }
}

// Day of a point in time in New York
internal fun newYorkEpochDay(ms: Long): Long = Instant.ofEpochMilli(ms).atZone(NY).toLocalDate().toEpochDay()

// Hour of a point in time in New York
internal fun newYorkHourOf(ms: Long): Int = Instant.ofEpochMilli(ms).atZone(NY).hour
