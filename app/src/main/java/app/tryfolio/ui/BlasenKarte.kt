package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.Blasen
import app.tryfolio.engine.Ersatzquellen
import app.tryfolio.engine.Fruehwarnung.Ampel
import app.tryfolio.engine.WarnRueckblick
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs

// [0.78] Card per bubble sign as a sheet: header with traffic light, value and date, a sentence on what the sign measures, the scale with
// the zones from Blasen.SCHWELLEN (the same thresholds as the traffic light) and the comparison points from Blasen.VERGLEICHE,
// the history with the thresholds as lines where the source delivers a series, three bullet points and the links.
// Opened from the overall outlook (bubble signs on red) and from the bubble detector. zumDetektor: jump to the
// bubble detector in the outlook, null in the detector itself.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BubbleIndicatorSheet(
    state: AppState, i: Blasen.Indikator, lage: AppState.BlasenLage?, oeffnen: (String) -> Unit,
    zumDetektor: (() -> Unit)?, onDismiss: () -> Unit,
) {
    val k = i.schluessel
    val verlauf = lage?.verlaeufe?.get(k).orEmpty()
    val punkte = remember(k, verlauf) { Blasen.comparisonPoints(k, verlauf) }
    var glossar by remember { mutableStateOf<Pair<String, String>?>(null) }
    var rueckblick by rememberSheetOpen("BlasenKarte:rueckblick#1")
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = localSheetState(),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().scrollWithSavedPosition().padding(bottom = 32.dp)) {
            // Header: traffic light and name, below it the value large with assessment and date
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                TrafficLightDot(earlyWarningLightSymbol(i.ampel), earlyWarningLightColor(i.ampel))
                Spacer(Modifier.width(12.dp))
                Text(bubbleNameAll(k), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            }
            Row(Modifier.padding(horizontal = 20.dp).padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(bubbleValueText(i), style = MaterialTheme.typography.headlineMedium, maxLines = 1, softWrap = false)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    val lageText = bubbleSituationAll(k, i.ampel.ordinal)
                    if (lageText.isNotBlank()) Text(lageText, style = MaterialTheme.typography.bodyMedium)
                    bubbleAsOfText(i, lage)?.let { Text(S.blkAsOf(it), style = MaterialTheme.typography.labelSmall, color = grau) }
                }
            }
            if (k == Blasen.CAPE) i.zusatz?.let {
                Text(S.blkRank(Fmt.pct(it, 0)), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
            }
            // [0.83] Profile card for CAPE and Buffett indicator, its sources go into the appendix of the sheet
            val steckbrief = if (k == Blasen.CAPE) "blasen_cape" else if (k == Blasen.BUFFETT) "blasen_buffett" else null
            if (steckbrief != null) AnalysisProfileSheet(steckbrief, Modifier.padding(top = 10.dp), mitName = false, mitQuellen = false, ohneGrafik = true)
            val kern = S.blkCore(k)
            if (steckbrief == null && kern.isNotBlank()) Text(kern, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 14.dp))

            // Scale with zones, value and comparison points; the values of the points as a list below
            BubbleScale(k, i.wert, bubbleValueText(i), punkte, Modifier.padding(horizontal = 20.dp).padding(top = 16.dp))
            if (punkte.isNotEmpty()) DotSeparatedText(
                punkte.joinToString(PUNKT) { bubblePointLabel(it) + " " + bubbleNumberText(k, it.wert) },
                modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp),
            )

            // Strength of the sign in words (full bars: measured, outline: set)
            bubbleStrength(k).let { KeyValueRow(S.blkStaerke, S.blkStrengthValue(it.stufe, it.gemessen)) }

            // Numbers that only individual signs have
            if (k == Blasen.MARGIN) i.zusatz?.let { KeyValueRow(S.blkKredite, S.ersBillionDollars(Fmt.num(it, 0))) }
            if (k == Blasen.BUFFETT) {
                val bip = i.stand?.let { bubbleQuarterLabel(it) } ?: lage?.bipJahr?.toString()
                if (bip != null) KeyValueRow(S.blkBip, bip, hint = S.quelleWeltbank.takeIf { i.stand == null })
            }

            // History with the thresholds as horizontal lines
            if (verlauf.size >= 2) {
                val signal = LocalSignal.current
                val linien = Blasen.SCHWELLEN[k]?.let { listOf(it.gelb to signal.warn, it.rot to signal.down) }.orEmpty()
                IntermediateHeading(S.blkVerlauf, Modifier.padding(top = 8.dp))
                HistoryDiagram(
                    verlauf, MaterialTheme.colorScheme.onSurface, { bubbleNumberText(k, it) }, Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    lueckeMs = remember(verlauf) { bubbleMaxGap(verlauf) }, linien = linien,
                )
            }

            // From when yellow and red in one line; why it warns and the weakness behind the info icon
            val warum = listOf(S.blkWhy(k), S.blkWeakness(k)).filter { it.isNotBlank() }
            val schwellen = bubbleThresholdText(k)
            if (warum.isNotEmpty() || schwellen != null) {
                InfoRow(schwellen, bubbleNameAll(k), warum.joinToString("\n") { STICHPUNKT + it }, Modifier.padding(top = 12.dp))
            }

            // Links: bubble detector, review, sentiment, term in financial knowledge, FINRA
            zumDetektor?.let { NavRow(S.blTitel) { it() } }
            val bilanz = remember(k) { bubbleReviewText(k)?.let { WarnRueckblick.balanceOf(WarnRueckblick.datei, "sp500", it) } }
            if (bilanz != null) NavRow(S.wrTitel, S.wrShortLine(bilanz.treffer, bilanz.auswertbar, bilanz.fehlalarme)) { rueckblick = true }
            if (k == Blasen.STIMMUNG) NavRow(S.widgetStimmung, S.sbCnn) { oeffnen("maerkte/stimmung") }
            val begriff = S.blkTerm(k)
            val begriffText by produceState<String?>(null, begriff) {
                value = begriff?.let { b -> withContext(Dispatchers.Default) { bubbleGlossaryText(b) } }
            }
            begriffText?.let { t -> begriff?.let { b -> NavRow(b, S.knowledge) { glossar = b to t } } }
            if (k == Blasen.MARGIN) FinraLink()

            SourcesAppendix(
                (steckbrief?.let { id -> app.tryfolio.engine.Steckbriefe.von(id)?.let { profileSheetSources(it, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE) } }.orEmpty()) + listOfNotNull(
                    QuelleLink("Robert Shiller", Ersatzquellen.SHILLER_SEITE).takeIf { k == Blasen.CAPE },
                    fredSourceLink(Ersatzquellen.MARGIN_REIHE).takeIf { k == Blasen.MARGIN },
                    fredSourceLink("GDP").takeIf { k == Blasen.BUFFETT && i.stand != null },
                    QuelleLink(S.quelleWeltbank, "https://data.worldbank.org").takeIf { k == Blasen.BUFFETT && i.stand == null && lage?.bipJahr != null },
                ),
                Modifier.padding(top = 8.dp),
            )
        }
    }
    glossar?.let { (b, t) -> MarketInfoSheet(b, t) { glossar = null } }
    if (rueckblick) WarningReviewSheet(state) { rueckblick = false }
}

// Data as of: month for CAPE, quarter for margin debt, otherwise the day of the query.
private fun bubbleAsOfText(i: Blasen.Indikator, lage: AppState.BlasenLage?): String? = when {
    i.stand != null && i.schluessel == Blasen.CAPE -> fallbackMonthText(i.stand)
    i.stand != null && i.schluessel == Blasen.MARGIN -> bubbleQuarterLabel(i.stand)
    lage != null && lage.stand > 0 -> Fmt.date(lage.stand)
    else -> null
}

private fun bubbleQuarterLabel(tag: Long): String {
    val d = java.time.LocalDate.ofEpochDay(tag)
    return S.ersQuarter((d.monthValue - 1) / 3 + 1, d.year)
}

private fun bubblePointLabel(p: Blasen.Punkt): String = if (p.marke == Blasen.SCHNITT) S.blkSchnitt else p.marke

// „Gelb ab 22, Rot ab 30“ from Blasen.SCHWELLEN; null without thresholds.
internal fun bubbleThresholdText(k: String): String? = Blasen.SCHWELLEN[k]?.let {
    S.blkThresholds(bubbleNumberText(k, it.gelb), bubbleNumberText(k, it.rot), it.richtung == Blasen.Richtung.FAELLT, it.rotUeber)
}

// Number in the sign's unit for scale, comparison points and history (real minus sign, without plus).
internal fun bubbleNumberText(k: String, v: Double): String {
    val prozent = k in setOf(Blasen.MARGIN, Blasen.BUFFETT, Blasen.TREND, Blasen.KONZENTRATION, Blasen.IPO, Blasen.GEWINN)
    val ganz = abs(v - Math.round(v)) < 0.05 || (prozent && abs(v) >= 10)
    val stellen = if (ganz) 0 else 1
    val minus = if (v < 0 && Math.round(abs(v) * if (ganz) 1.0 else 10.0) > 0) "−" else ""
    return when {
        prozent -> minus + Fmt.pct(abs(v), stellen)
        k == Blasen.PRAEMIE || k == Blasen.BREITE -> minus + Fmt.num(abs(v), stellen) + " " + S.fwPunkte
        else -> minus + Fmt.num(abs(v), stellen)
    }
}

// Gap from which the line breaks off: three times the usual distance of the points, at least 14 days.
private fun bubbleMaxGap(r: List<Pair<Long, Double>>): Long {
    val abstaende = r.zipWithNext { a, b -> b.first - a.first }.sorted()
    val ueblich = abstaende.getOrNull(abstaende.size / 2) ?: 0L
    return maxOf(14 * 86_400_000L, ueblich * 3)
}

// Signs in the review „Haette man es sehen koennen?“ (could one have seen it?)
private fun bubbleReviewText(k: String): String? = when (k) {
    Blasen.CAPE -> WarnRueckblick.CAPE
    Blasen.KGV -> WarnRueckblick.KGV
    Blasen.PRAEMIE -> WarnRueckblick.PRAEMIE
    Blasen.MARGIN -> WarnRueckblick.MARGIN
    Blasen.BUFFETT -> WarnRueckblick.BUFFETT
    Blasen.TREND -> WarnRueckblick.HITZE
    else -> null
}

// Glossary of the financial knowledge (assets/finanzwissen, one file per language), read once per file.
private val glossarSpeicher = HashMap<String, Map<String, String>>()

internal fun bubbleGlossaryText(begriff: String): String? {
    val datei = if (I18n.lang == Lang.DE) "finanzwissen/data/glossar.json" else "finanzwissen/data/en/glossar.json"
    val m = synchronized(glossarSpeicher) { glossarSpeicher[datei] }
        ?: runCatching { parseBubbleGlossary(app.tryfolio.plattform.Plattform.asset(datei).decodeToString()) }.getOrNull()
            ?.also { synchronized(glossarSpeicher) { glossarSpeicher[datei] = it } }
        ?: return null
    return m[begriff]?.takeIf { it.isNotBlank() }
}

// Term and text per entry; links [[Begriff|Anzeige]] and bold text become plain text.
internal fun parseBubbleGlossary(text: String): Map<String, String> = runCatching {
    val liste = Json.parseToJsonElement(text) as? JsonArray ?: return emptyMap()
    liste.mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        val b = (o["begriff"] as? JsonPrimitive)?.content ?: return@mapNotNull null
        val t = (o["text"] as? JsonPrimitive)?.content ?: return@mapNotNull null
        b to t.replace(Regex("""\[\[(?:[^\]|]+\|)?([^\]]+)\]\]"""), "$1").replace("**", "")
    }.toMap()
}.getOrDefault(emptyMap())

// Track (0, 1, ...) per label in the given order: the first track in which it touches no already placed one
// (with abstand in between); null if none of the maxSpuren is free.
internal fun bubbleLabelTracks(bereiche: List<Pair<Float, Float>>, maxSpuren: Int, abstand: Float): List<Int?> {
    val belegt = List(maxSpuren) { ArrayList<Pair<Float, Float>>() }
    return bereiche.map { (a, b) ->
        val spur = (0 until maxSpuren).firstOrNull { s -> belegt[s].none { (c, d) -> a < d + abstand && c < b + abstand } }
        spur?.also { belegt[it] += a to b }
    }
}

private class SkalaMarke(val x: Float, val links: Float, val text: TextLayoutResult, val vergleich: Boolean, val spur: Int)

// Horizontal scale: zones green, yellow, red per Blasen.SCHWELLEN, above it the marker at the current value with the value,
// below it the thresholds and comparison points. Labels that overlap slide into a second or
// third line; whatever has no room there either is only in the list below the scale. Without thresholds no scale.
@Composable
private fun BubbleScale(k: String, wert: Double, wertText: String, punkte: List<Blasen.Punkt>, modifier: Modifier) {
    val s = Blasen.SCHWELLEN[k] ?: return
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val vorn = MaterialTheme.colorScheme.onSurface
    val flaeche = MaterialTheme.colorScheme.surfaceContainer
    val klein = MaterialTheme.typography.labelSmall.copy(color = grau)
    val gross = MaterialTheme.typography.labelLarge.copy(color = vorn, fontWeight = FontWeight.SemiBold)
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    val (lo, hi) = remember(k, wert, punkte) { Blasen.scaleFor(k, wert, punkte.map { it.wert }) }
    val zonen = remember(k, lo, hi) { Blasen.indicatorZones(k, lo, hi) }
    val schnitt = S.blkSchnitt
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val breite = constraints.maxWidth.toFloat()
        fun x(v: Double): Float = ((v - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f) * breite
        val wertLayout = remember(wertText, gross) { messer.measure(wertText, gross, maxLines = 1, softWrap = false) }
        // First the thresholds, then the comparison points: when space is tight the thresholds keep their place in the first line
        val unten = remember(k, lo, hi, punkte, breite, klein, schnitt) {
            val roh = listOf(s.gelb, s.rot).map { Triple(it, bubbleNumberText(k, it), false) } +
                punkte.map { Triple(it.wert, if (it.marke == Blasen.SCHNITT) schnitt else it.marke, true) }
            val gemessen = roh.map { (v, t, vergleich) ->
                val l = messer.measure(t, klein, maxLines = 1, softWrap = false)
                val px = x(v)
                Triple(px, (px - l.size.width / 2f).coerceIn(0f, (breite - l.size.width).coerceAtLeast(0f)), l) to vergleich
            }
            val abstand = with(dichte) { 6.dp.toPx() }
            val spuren = bubbleLabelTracks(gemessen.map { (g, _) -> g.second to g.second + g.third.size.width }, 3, abstand)
            gemessen.mapIndexedNotNull { n, (g, vergleich) -> spuren[n]?.let { SkalaMarke(g.first, g.second, g.third, vergleich, it) } }
        }
        val spurZahl = (unten.maxOfOrNull { it.spur } ?: -1) + 1
        val zeile = remember(klein) { messer.measure("0", klein, maxLines = 1).size.height.toFloat() }
        val obenPx = wertLayout.size.height + with(dichte) { 6.dp.toPx() }
        val bahnPx = with(dichte) { 12.dp.toPx() }
        val stichPx = with(dichte) { 5.dp.toPx() }
        val hoehePx = obenPx + bahnPx + stichPx + spurZahl * (zeile + with(dichte) { 2.dp.toPx() })
        Canvas(Modifier.fillMaxWidth().height(with(dichte) { hoehePx.toDp() })) {
            val bahnOben = obenPx
            val bahnUnten = obenPx + bahnPx
            // Zones in the rounded track
            val bahn = Path().apply { addRoundRect(RoundRect(0f, bahnOben, size.width, bahnUnten, CornerRadius(bahnPx / 2))) }
            clipPath(bahn) {
                for (z in zonen) {
                    val farbe = when (z.ampel) { Ampel.GRUEN -> signal.up; Ampel.GELB -> signal.warn; Ampel.ROT -> signal.down }
                    drawRect(farbe.copy(alpha = 0.85f), Offset(x(z.von), bahnOben), Size(x(z.bis) - x(z.von), bahnPx))
                }
            }
            // Labels below the track with a leader line to the spot; first all lines, then the text on its own surface,
            // so that a line to the second row does not cross any text of the first
            fun oben(b: SkalaMarke) = bahnUnten + stichPx + b.spur * (zeile + 2.dp.toPx())
            for (b in unten) drawLine(
                if (b.vergleich) vorn.copy(alpha = 0.7f) else grau.copy(alpha = 0.6f),
                Offset(b.x, if (b.vergleich) bahnOben else bahnUnten), Offset(b.x, oben(b)), strokeWidth = 1.dp.toPx(),
            )
            for (b in unten) {
                drawRect(flaeche, Offset(b.links - 2.dp.toPx(), oben(b)), Size(b.text.size.width + 4.dp.toPx(), b.text.size.height.toFloat()))
                drawText(b.text, topLeft = Offset(b.links, oben(b)))
            }
            // Marker at the current value: circle on the track, the value above it
            val xw = x(wert)
            val mitte = (bahnOben + bahnUnten) / 2
            drawCircle(flaeche, radius = 8.dp.toPx(), center = Offset(xw, mitte))
            drawCircle(vorn, radius = 5.5.dp.toPx(), center = Offset(xw, mitte))
            val links = (xw - wertLayout.size.width / 2f).coerceIn(0f, (size.width - wertLayout.size.width).coerceAtLeast(0f))
            drawText(wertLayout, topLeft = Offset(links, 0f))
        }
    }
}
