package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tryfolio.i18n.DiagrammTexte
import app.tryfolio.i18n.S

// Common components for labeling charts (package F, 0.81): time margin below the line, legend bar
// with drawn signs, selection of edge marks without overlap.

// ---- Pure helpers (with test) ----

// Which marks (center and width in pixels) may be placed without touching: from left to right, a mark
// is dropped if it touches a blocked stretch (for example the edge texts) or the last selected mark closer than
// luecke. The mark is kept within 0..gesamt; if it does not fit inside, it is dropped. Returns indices.
internal fun markenAuswahl(
    mitte: List<Float>, breite: List<Float>, gesamt: Float, gesperrt: List<Pair<Float, Float>>, luecke: Float,
    // Order of checking (most important mark first); if not given, from left to right
    vorrang: List<Int>? = null,
): List<Int> {
    val belegt = gesperrt.toMutableList()
    val gewaehlt = ArrayList<Int>()
    val ordnung = vorrang ?: mitte.indices.sortedBy { mitte[it] }
    for (i in ordnung) {
        if (breite[i] > gesamt) continue
        val a = (mitte[i] - breite[i] / 2f).coerceIn(0f, gesamt - breite[i])
        val b = a + breite[i]
        if (belegt.any { (x0, x1) -> a < x1 + luecke && b > x0 - luecke }) continue
        belegt.add(a to b)
        gewaehlt.add(i)
    }
    return gewaehlt
}

// Number with its own sign (plus or minus sign) without unit, zero without sign
internal fun vorzeichenZahl(v: Double, stellen: Int): String {
    val gerundet = Math.round(Math.abs(v) * Math.pow(10.0, stellen.toDouble())) == 0L
    return (if (gerundet) "" else if (v > 0) "+" else "\u2212") + Fmt.num(Math.abs(v), stellen)
}

// Left edge of the mark with center mitte and width breite, kept within 0..gesamt (as in markenAuswahl).
internal fun markenLinks(mitte: Float, breite: Float, gesamt: Float): Float =
    (mitte - breite / 2f).coerceIn(0f, (gesamt - breite).coerceAtLeast(0f))

// Texts for left and right edge: for day charts (intraday) two times if both are on the same day (less than
// 36 hours), otherwise dates. If the text of both edges is the same, it is shown only on the right.
internal fun zeitRandTexte(von: Long, bis: Long, intraday: Boolean, datum: (Long) -> String, uhr: (Long) -> String): Pair<String, String> {
    val f = if (intraday && bis - von < 36L * 3_600_000L) uhr else datum
    val a = f(von)
    val b = f(bis)
    return (if (a == b) "" else a) to b
}

// Index of high and low (first position in case of a tie); null without values or if both coincide.
internal fun hochTiefIndizes(werte: List<Double>): Pair<Int, Int>? {
    if (werte.size < 2) return null
    var hi = 0
    var lo = 0
    for (i in werte.indices) {
        if (werte[i] > werte[hi]) hi = i
        if (werte[i] < werte[lo]) lo = i
    }
    return if (hi == lo) null else hi to lo
}

// High and low of the shown period from the candles: high price and low price where the candle carries them (high never below
// the close, low never above it), otherwise the close. First candle in case of a tie; null without two candles or if both
// coincide.
internal class HochTief(val indexHoch: Int, val hoch: Double, val indexTief: Int, val tief: Double)

internal fun hochTiefAusKerzen(kerzen: List<app.tryfolio.data.Candle>): HochTief? {
    if (kerzen.size < 2) return null
    var ih = 0
    var il = 0
    var hi = Double.NEGATIVE_INFINITY
    var lo = Double.POSITIVE_INFINITY
    for (i in kerzen.indices) {
        val k = kerzen[i]
        val h = k.high.takeIf { it.isFinite() && it >= k.close } ?: k.close
        val l = k.low.takeIf { it.isFinite() && it > 0.0 && it <= k.close } ?: k.close
        if (h > hi) { hi = h; ih = i }
        if (l < lo) { lo = l; il = i }
    }
    return if (hi - lo < 1e-12) null else HochTief(ih, hi, il, lo)
}

internal fun jahrVonMs(ms: Long): Int = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).year

// ---- Time margin ----

// A line below the history: left the first, right the last date; in between own marks as far as there is room (xZeit maps a time to a position of width breite, the same mapping as in the
// chart above). Nothing overlaps: what does not fit is left out.
@Composable
internal fun ZeitRandZeile(
    von: Long, bis: Long, links: String, rechts: String, modifier: Modifier = Modifier,
    xZeit: ((Long, Float) -> Float)? = null,
    inset: Dp = 0.dp,
    // Own intermediate marks (time, text), for example full hours in the day chart; what does not fit is left out
    zwischen: List<Pair<Long, String>> = emptyList(),
) {
    val messer = rememberTextMeasurer()
    val schrift = MaterialTheme.colorScheme.onSurfaceVariant
    val stil = MaterialTheme.typography.labelSmall.copy(color = schrift)
    val anfaenge = if (xZeit != null) zwischen else emptyList()
    if (anfaenge.isEmpty()) {
        Row(modifier.fillMaxWidth().padding(horizontal = inset), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(links, style = stil, maxLines = 1, softWrap = false)
            Text(rechts, style = stil, maxLines = 1, softWrap = false)
        }
        return
    }
    val hoehe = with(androidx.compose.ui.platform.LocalDensity.current) { (MaterialTheme.typography.labelSmall.lineHeight.takeIf { it.isSp }?.toDp() ?: 14.dp) }
    Canvas(modifier.fillMaxWidth().height(hoehe)) {
        zeitRandZeichnen(messer, stil, links, rechts, anfaenge, xZeit!!, inset.toPx())
    }
}

private fun DrawScope.zeitRandZeichnen(
    messer: TextMeasurer, stil: TextStyle, links: String, rechts: String, anfaenge: List<Pair<Long, String>>, xZeit: (Long, Float) -> Float,
    inset: Float,
) {
    val w = size.width
    val a = messer.measure(links, stil)
    val b = messer.measure(rechts, stil)
    if (links.isNotEmpty()) drawText(a, topLeft = Offset(inset, 0f))
    drawText(b, topLeft = Offset(w - inset - b.size.width, 0f))
    val luecke = 8.dp.toPx()
    val texte = anfaenge.map { messer.measure(it.second, stil) }
    val mitten = anfaenge.map { xZeit(it.first, w) }
    val gesperrt = listOfNotNull(if (links.isNotEmpty()) 0f to (inset + a.size.width) else null, (w - inset - b.size.width) to w)
    for (i in markenAuswahl(mitten, texte.map { it.size.width.toFloat() }, w, gesperrt, luecke)) {
        drawText(texte[i], topLeft = Offset(markenLinks(mitten[i], texte[i].size.width.toFloat(), w), 0f))
    }
}

// Time margin for a series of points in time (ms) without recessions.
@Composable
internal fun ZeitRandKurz(von: Long, bis: Long, zeitText: (Long) -> String, modifier: Modifier = Modifier) {
    val (a, b) = zeitRandTexte(von, bis, false, zeitText, zeitText)
    ZeitRandZeile(von, bis, a, b, modifier)
}

// Time margin from two finished texts (season, month, year) if the history has no ms times.
@Composable
internal fun RandZeile(links: String, rechts: String, modifier: Modifier = Modifier) {
    val stil = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(links, style = stil, maxLines = 1, softWrap = false)
        Text(rechts, style = stil, maxLines = 1, softWrap = false)
    }
}

// ---- Legend ----

internal enum class LegendeForm { PUNKT, LINIE, GESTRICHELT, FLAECHE, BAND, KASTEN, DREIECK_HOCH, DREIECK_RUNTER, RAUTE }

internal class LegendeEintrag(val text: String, val farbe: Color, val form: LegendeForm = LegendeForm.PUNKT)

// Sign of a legend entry in a box of 16 by 10 dp.
internal fun DrawScope.legendeZeichen(form: LegendeForm, farbe: Color, kontur: Color) {
    val w = size.width
    val h = size.height
    when (form) {
        LegendeForm.PUNKT -> drawCircle(farbe, h * 0.4f, Offset(w / 2f, h / 2f))
        LegendeForm.LINIE -> drawLine(farbe, Offset(0f, h / 2f), Offset(w, h / 2f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        LegendeForm.GESTRICHELT -> drawLine(
            farbe, Offset(0f, h / 2f), Offset(w, h / 2f), strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())),
        )
        LegendeForm.FLAECHE -> drawRoundRect(farbe, Offset(0f, h * 0.1f), Size(w, h * 0.8f), CornerRadius(2.dp.toPx()))
        LegendeForm.BAND -> {
            drawRoundRect(farbe, Offset(w * 0.2f, 0f), Size(w * 0.6f, h), CornerRadius(1.dp.toPx()))
            drawRoundRect(kontur, Offset(w * 0.2f, 0f), Size(w * 0.6f, h), CornerRadius(1.dp.toPx()), style = Stroke(width = 1.dp.toPx()))
        }
        LegendeForm.KASTEN -> {
            drawRoundRect(farbe, Offset(w * 0.15f, h * 0.15f), Size(w * 0.7f, h * 0.7f), CornerRadius(2.dp.toPx()))
            drawLine(kontur, Offset(w / 2f, 0f), Offset(w / 2f, h), strokeWidth = 2.dp.toPx())
        }
        LegendeForm.RAUTE -> {
            val r = h * 0.45f
            drawPath(
                androidx.compose.ui.graphics.Path().apply {
                    moveTo(w / 2f, h / 2f - r); lineTo(w / 2f + r, h / 2f); lineTo(w / 2f, h / 2f + r); lineTo(w / 2f - r, h / 2f); close()
                },
                farbe,
            )
        }
        LegendeForm.DREIECK_HOCH, LegendeForm.DREIECK_RUNTER -> {
            val b = h * 0.9f
            richtungsDreieck((w - b) / 2f, (h - b * 0.7778f) / 2f, b, form == LegendeForm.DREIECK_HOCH, farbe)
        }
    }
}

// Legend below a chart: per entry a drawn sign with a short word; entries slide as a whole into
// the next line.
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LegendeLeiste(
    eintraege: List<LegendeEintrag>,
    modifier: Modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    stil: TextStyle = MaterialTheme.typography.bodySmall,
) {
    if (eintraege.isEmpty()) return
    val kontur = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (e in eintraege) Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(16.dp, 10.dp)) { legendeZeichen(e.form, e.farbe, kontur) }
            Spacer(Modifier.width(6.dp))
            Text(e.text, style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
    }
}

// Short form for a legend without page margin, to insert directly below a chart.
@Composable
internal fun LegendeUnterChart(eintraege: List<LegendeEintrag>, modifier: Modifier = Modifier) =
    LegendeLeiste(eintraege, modifier.padding(top = 2.dp), MaterialTheme.typography.labelSmall)

internal fun legendeText(key: String, vararg w: String): String = DiagrammTexte.t(key, *w)

// Legend for ranges (line from worst to best, box with a mark at the median); in neutral grey, the color
// of the rows above stays with the rows
@Composable
internal fun SpannenLegende(modifier: Modifier = Modifier.padding(top = 4.dp)) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    LegendeLeiste(
        listOf(
            LegendeEintrag(DiagrammTexte.t("sp.minmax"), grau, LegendeForm.LINIE),
            LegendeEintrag(DiagrammTexte.t("sp.kasten"), grau.copy(alpha = 0.45f), LegendeForm.KASTEN),
        ),
        modifier, MaterialTheme.typography.labelSmall,
    )
}

// Legend for the stripes of the random paths: band 5 to 95 %, core 25 to 75 % with a mark at the median, dot = actual course
@Composable
internal fun StreifenLegende(farbe: Color, modifier: Modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp)) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    LegendeLeiste(
        listOf(
            LegendeEintrag(DiagrammTexte.t("st.band"), grau.copy(alpha = 0.3f), LegendeForm.FLAECHE),
            LegendeEintrag(DiagrammTexte.t("st.kern"), grau.copy(alpha = 0.45f), LegendeForm.KASTEN),
            LegendeEintrag(DiagrammTexte.t("st.echt"), farbe, LegendeForm.PUNKT),
        ),
        modifier, MaterialTheme.typography.labelSmall,
    )
}
