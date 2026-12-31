package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.Levermann
import app.tryfolio.i18n.S

// Sheet of the Levermann points (0.79): header with score and bar up to the number of criteria, the method's threshold
// marked; below it the criteria in four groups (quality, valuation, sentiment, price), per group the sum. Each
// criterion is in one row: name on the left, value and point on the right in signal colour, below it a small scale with
// the zones bad, neutral and good and the value as a mark. The thresholds are those of the calculation (engine/Levermann).

// Zones of a scale: from gut on there is a point, below schlecht a deduction (or the reverse if lower is better).
internal class LevSkala(
    val von: Double, val bis: Double, val schlecht: Double, val gut: Double, val gutOben: Boolean, val text: (Double) -> String,
)

private fun signPrefix(v: Double): String = if (v > 0) "+${Fmt.num(v, 0)}" else if (v < 0) "−${Fmt.num(-v, 0)}" else "0"

internal fun levermannScaleFor(k: Levermann.Kriterium, variante: Boolean): LevSkala? = when (k) {
    Levermann.Kriterium.EK_RENDITE -> LevSkala(0.0, 40.0, Levermann.EK_RENDITE_SCHLECHT, Levermann.EK_RENDITE_GUT, true) { Fmt.pct(it, 0) }
    Levermann.Kriterium.EBIT_MARGE -> LevSkala(0.0, 24.0, Levermann.EBIT_MARGE_SCHLECHT, Levermann.EBIT_MARGE_GUT, true) { Fmt.pct(it, 0) }
    Levermann.Kriterium.EK_QUOTE ->
        if (variante) LevSkala(0.0, 20.0, Levermann.EK_QUOTE_FINANZ_SCHLECHT, Levermann.EK_QUOTE_FINANZ_GUT, true) { Fmt.pct(it, 0) }
        else LevSkala(0.0, 50.0, Levermann.EK_QUOTE_SCHLECHT, Levermann.EK_QUOTE_GUT, true) { Fmt.pct(it, 0) }
    Levermann.Kriterium.KGV, Levermann.Kriterium.KGV_SCHNITT ->
        LevSkala(0.0, 30.0, Levermann.KGV_SCHLECHT, Levermann.KGV_GUT, false) { Fmt.num(it, 0) }
    // Contrary indicator: a bad rating gives the point; with few analysts in mid and small caps the reverse
    Levermann.Kriterium.ANALYSTEN ->
        LevSkala(1.0, 5.0, Levermann.NOTE_KAUFEN, Levermann.NOTE_VERKAUFEN, !variante) { Fmt.num(it, 1) }
    Levermann.Kriterium.ZAHLEN -> LevSkala(-5.0, 5.0, -Levermann.ZAHLEN_SCHWELLE, Levermann.ZAHLEN_SCHWELLE, true) { signPrefix(it) }
    Levermann.Kriterium.REVISIONEN -> LevSkala(-15.0, 15.0, -Levermann.SCHWELLE, Levermann.SCHWELLE, true) { Fmt.signedPct(it, 0) }
    Levermann.Kriterium.KURS6, Levermann.Kriterium.KURS12 ->
        LevSkala(-20.0, 20.0, -Levermann.SCHWELLE, Levermann.SCHWELLE, true) { Fmt.signedPct(it, 0) }
    Levermann.Kriterium.GEWINNWACHSTUM -> LevSkala(-20.0, 20.0, -Levermann.SCHWELLE, Levermann.SCHWELLE, true) { Fmt.signedPct(it, 0) }
    Levermann.Kriterium.MOMENTUM, Levermann.Kriterium.UMKEHR -> null
}

private enum class LevGruppe(val kriterien: List<Levermann.Kriterium>) {
    QUALITAET(listOf(Levermann.Kriterium.EK_RENDITE, Levermann.Kriterium.EBIT_MARGE, Levermann.Kriterium.EK_QUOTE)),
    BEWERTUNG(listOf(Levermann.Kriterium.KGV, Levermann.Kriterium.KGV_SCHNITT)),
    STIMMUNG(listOf(Levermann.Kriterium.ANALYSTEN, Levermann.Kriterium.ZAHLEN, Levermann.Kriterium.REVISIONEN, Levermann.Kriterium.GEWINNWACHSTUM)),
    KURS(listOf(Levermann.Kriterium.KURS6, Levermann.Kriterium.KURS12, Levermann.Kriterium.MOMENTUM, Levermann.Kriterium.UMKEHR)),
}

@Composable
private fun scoreLevelColor(punkte: Int?): Color {
    val signal = LocalSignal.current
    return when {
        punkte == null -> MaterialTheme.colorScheme.onSurfaceVariant
        punkte > 0 -> signal.up
        punkte < 0 -> signal.down
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
internal fun LevermannSheet(name: String, e: Levermann.Ergebnis, analysten: Int, onDismiss: () -> Unit) {
    ValuationDetailSheet(S.levTitel, name, onDismiss) {
        // [0.83] First the points, below them the fact sheet of the system (it replaces the former explanation line)
        LevermannHeader(e)
        AnalysisProfileSheet("levermann", Modifier.padding(top = 10.dp), mitName = false)
        val klein = e.groesse == Levermann.Groesse.MITTEL_KLEIN
        for (g in LevGruppe.entries) {
            val zeilen = e.zeilen.filter { it.kriterium in g.kriterien }
            if (zeilen.isEmpty()) continue
            val summe = zeilen.sumOf { it.punkte ?: 0 }
            val bewertet = zeilen.any { it.punkte != null }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(S.levGroup(g.name), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (bewertet) Text(
                    scorePointsText(summe), style = MaterialTheme.typography.titleSmall, color = scoreLevelColor(summe), maxLines = 1, softWrap = false,
                )
            }
            zeilen.forEachIndexed { i, z ->
                if (i > 0) SeparatorLine(Modifier.padding(horizontal = 20.dp), thickness = 1.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                val variante = when (z.kriterium) {
                    Levermann.Kriterium.EK_QUOTE -> e.moeglich < Levermann.Kriterium.entries.size
                    Levermann.Kriterium.ANALYSTEN -> klein && analysten <= Levermann.WENIG_ANALYSTEN
                    Levermann.Kriterium.UMKEHR -> klein
                    else -> false
                }
                LevCriterion(z, variante)
            }
        }
    }
}

// Score large, bar from 0 to the number of possible points, the method's threshold as a line with number.
@Composable
private fun LevermannHeader(e: Levermann.Ergebnis) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val farbe = when (Levermann.trafficLightOf(e)) {
        Bewertungsblick.Ampel.GRUEN -> signal.up
        Bewertungsblick.Ampel.ROT -> signal.down
        Bewertungsblick.Ampel.GELB -> signal.warn
        null -> grau
    }
    val unter = listOfNotNull(
        levermannIncompleteText(e),
        e.kaufAb?.let { S.levBuyFrom(it, e.groesse == Levermann.Groesse.GROSS) },
        S.levFinanz.takeIf { e.moeglich < Levermann.Kriterium.entries.size },
    ).joinToString(PUNKT).ifEmpty { null }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(scorePointsText(e.punkte), style = MaterialTheme.typography.displaySmall, color = farbe, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(8.dp))
            Text(
                S.levOf(e.moeglich),
                style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.padding(bottom = 6.dp), maxLines = 1, softWrap = false,
            )
        }
        val spur = grau.copy(alpha = 0.18f)
        val strich = MaterialTheme.colorScheme.onSurface
        val schwelle = e.kaufAb
        Canvas(Modifier.fillMaxWidth().padding(top = 8.dp).height(14.dp)) {
            val h = 8.dp.toPx()
            val y = (size.height - h) / 2f
            val r = CornerRadius(h / 2f, h / 2f)
            drawRoundRect(spur, Offset(0f, y), Size(size.width, h), r)
            val anteil = (e.punkte.coerceAtLeast(0).toFloat() / e.moeglich).coerceIn(0f, 1f)
            if (anteil > 0f) drawRoundRect(farbe, Offset(0f, y), Size(size.width * anteil, h), r)
            if (schwelle != null) {
                val x = size.width * (schwelle.toFloat() / e.moeglich).coerceIn(0f, 1f)
                drawRect(strich, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
            }
        }
        if (schwelle != null) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val x = (maxWidth * (schwelle.toFloat() / e.moeglich) - 20.dp).coerceIn(0.dp, maxWidth - 40.dp)
                Text(
                    schwelle.toString(), style = MaterialTheme.typography.labelSmall, color = grau, textAlign = TextAlign.Center,
                    modifier = Modifier.offset(x = x).width(40.dp),
                )
            }
        }
        if (unter != null) Text(unter, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 6.dp))
    }
}

// One row per criterion: name on the left, value and point on the right, below it the scale or a short description.
@Composable
private fun LevCriterion(z: Levermann.Zeile, variante: Boolean) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val w = z.wert
    val punkte = z.punkte
    val wert: String? = if (punkte == null) null else if (w == null) {
        if (z.kriterium == Levermann.Kriterium.MOMENTUM || z.kriterium == Levermann.Kriterium.UMKEHR) S.levValue(z.kriterium.name, punkte, variante) else null
    } else when (z.kriterium) {
        Levermann.Kriterium.EK_RENDITE, Levermann.Kriterium.EBIT_MARGE, Levermann.Kriterium.EK_QUOTE -> Fmt.pct(w, 1)
        Levermann.Kriterium.KGV, Levermann.Kriterium.KGV_SCHNITT -> if (w > 0) "${Fmt.num(w, 2)}×" else null
        Levermann.Kriterium.ANALYSTEN -> Fmt.num(w, 1)
        Levermann.Kriterium.ZAHLEN -> Fmt.signedPoints(w, 1)
        else -> Fmt.signedPct(w, 1)
    }
    val skala = levermannScaleFor(z.kriterium, variante)
    // Without an average P/E the reason is shown (too few fiscal years or a loss on average)
    val kurz = S.levShort(if (z.kriterium == Levermann.Kriterium.KGV_SCHNITT && punkte == null) "KGV_SCHNITT_KEINE" else z.kriterium.name, variante).ifEmpty { null }
    // [UI-35] A value without a number (momentum, reversal) is a whole sentence and is below the name, not to its right
    val wertUnten = w == null && wert != null
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Text(S.levName(z.kriterium.name), style = MaterialTheme.typography.bodyMedium, color = grau, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(
                (if (wertUnten) null else wert) ?: if (punkte == null) S.levKeine else "", style = MaterialTheme.typography.bodyMedium,
                color = if (wert == null) grau else MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false,
            )
            Spacer(Modifier.width(10.dp))
            ScoreBadge(punkte)
        }
        if (wertUnten && wert != null) Text(wert, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
        // A loss P/E has no value on the scale and is not shown as a number in the value; the scale then shows no mark
        if (skala != null && punkte != null) LevScaleGraphic(skala, w?.takeIf { z.kriterium != Levermann.Kriterium.KGV && z.kriterium != Levermann.Kriterium.KGV_SCHNITT || it > 0 }, Modifier.padding(top = 6.dp))
        if (kurz != null) Text(kurz, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 2.dp))
    }
}

// Point in signal colour: circle and number at a fixed width, so all rows end in one column.
@Composable
private fun ScoreBadge(punkte: Int?) {
    val farbe = scoreLevelColor(punkte)
    Row(Modifier.width(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
        if (punkte != null) {
            Canvas(Modifier.size(8.dp)) { drawCircle(farbe) }
            Spacer(Modifier.width(6.dp))
            Text(scorePointsText(punkte), style = MaterialTheme.typography.bodyMedium, color = farbe, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
    }
}

// Bar with three zones (bad, neutral, good) in subtle signal colours, the value as a mark, the threshold numbers small
// at the boundaries. A mark outside the bar sits at the edge.
@Composable
private fun LevScaleGraphic(s: LevSkala, wert: Double?, modifier: Modifier = Modifier) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val marke = MaterialTheme.colorScheme.onSurface
    val grund = MaterialTheme.colorScheme.background
    fun shareOf(v: Double): Float = ((v - s.von) / (s.bis - s.von)).coerceIn(0.0, 1.0).toFloat()
    val unten = minOf(s.schlecht, s.gut)
    val oben = maxOf(s.schlecht, s.gut)
    val a1 = shareOf(unten)
    val a2 = shareOf(oben)
    val links = (if (s.gutOben) signal.down else signal.up).copy(alpha = 0.3f)
    val rechts = (if (s.gutOben) signal.up else signal.down).copy(alpha = 0.3f)
    val mitte = grau.copy(alpha = 0.16f)
    Column(modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
            val h = 6.dp.toPx()
            val y = (size.height - h) / 2f
            val form = Path().apply { addRoundRect(RoundRect(0f, y, size.width, y + h, CornerRadius(h / 2f, h / 2f))) }
            clipPath(form) {
                drawRect(links, Offset(0f, y), Size(size.width * a1, h))
                drawRect(mitte, Offset(size.width * a1, y), Size(size.width * (a2 - a1), h))
                drawRect(rechts, Offset(size.width * a2, y), Size(size.width * (1f - a2), h))
            }
            if (wert != null) {
                val x = size.width * shareOf(wert)
                drawCircle(grund, radius = 6.dp.toPx(), center = Offset(x, size.height / 2f))
                drawCircle(marke, radius = 4.dp.toPx(), center = Offset(x, size.height / 2f))
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            fun situationOf(a: Float): Dp = (maxWidth * a - 24.dp).coerceIn(0.dp, maxWidth - 48.dp)
            for ((a, v) in listOf(a1 to unten, a2 to oben)) {
                Text(
                    s.text(v), style = MaterialTheme.typography.labelSmall, color = grau, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
                    modifier = Modifier.offset(x = situationOf(a)).width(48.dp),
                )
            }
            // Room for the line of numbers, so the box has height
            Spacer(Modifier.height(16.dp))
        }
    }
}

