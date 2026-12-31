package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.engine.HeatmapBeschriftung
import app.tryfolio.engine.HeatmapZoomLage
import app.tryfolio.engine.Treemap
import app.tryfolio.i18n.DiagrammTexte
import app.tryfolio.i18n.Runde7Texte
import app.tryfolio.i18n.S

// A company of the company heatmap. kuerzel: exchange ticker or null (then only the name is shown where it fits completely);
// name: full name, never truncated; kgv: null without a value or with a loss.
internal class FirmaKachel(val kuerzel: String?, val name: String, val wert: Double, val aenderung: Double?, val kgv: Double?, val onClick: (() -> Unit)?)

private const val FIRMEN_VOLL = 3.0
private const val FIRMEN_MAX_ZOOM = 8f
private val FIRMEN_STUFEN = listOf(1f, 1.5f, 2f, 3f, 4f, 6f, 8f)

private class FirmenText(val titel: TextLayoutResult?, val prozent: TextLayoutResult?, val kgv: TextLayoutResult?)

// Company heatmap of a country: area by market value, color by daily change (gain and loss via
// LocalSignal). Each tile shows the full name where it fits completely, otherwise the ticker, otherwise nothing; below it the
// change and the P/E, each only complete. Two fingers zoom and pan (on a computer the mouse wheel with Ctrl), a
// double tap resets, a tap opens the security. One finger at zoom 1 keeps scrolling the page.
@Composable
internal fun CompanyTreemap(kacheln: List<FirmaKachel>, hoehe: Dp = 220.dp, flaecheText: String? = null) {
    if (kacheln.size < 2) return
    val signal = LocalSignal.current
    val heat = heatColors()
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    val beschreibung = kacheln.joinToString(", ") { it.name }
    // The zoom depends on the companies shown, not on their prices
    val schluessel = remember(kacheln) { kacheln.map { it.name } }
    val kz = remember(schluessel) { KartenZoom() }
    androidx.compose.foundation.layout.Column {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(hoehe).clip(RoundedCornerShape(10.dp)).semantics { contentDescription = beschreibung }) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val rechtecke = remember(schluessel, kacheln.map { it.wert }, w, h) { Treemap.arrange(kacheln.map { it.wert }, w, h) }
        val titelStil = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        val namensBlock = titelStil.copy(textAlign = TextAlign.Center, lineHeight = 14.sp, hyphens = Hyphens.None)
        val prozentStil = TextStyle(fontSize = 11.sp)
        val stufe = HeatmapZoomLage.levelOf(kz.zoom, FIRMEN_STUFEN)
        val innen = with(dichte) { 8.dp.toPx() }
        // Labels per zoom level: when zooming in, small tiles get their lines as soon as they fit completely
        val texte = remember(kacheln, rechtecke, stufe, dichte) {
            fun zeile(stil: TextStyle, t: String) = messer.measure(t, stil, maxLines = 1, softWrap = false)
            fun measureLabel(l: TextLayoutResult) = HeatmapBeschriftung.Text(l.size.width.toFloat(), l.size.height.toFloat())
            // [0.84] If nothing fits in normal font, the font is reduced in two steps so that more tiles carry a name (request 29.11.)
            val skalen = listOf(1f, 0.82f, 0.68f)
            val bezuege = skalen.map { s ->
                zeile(titelStil.copy(fontSize = titelStil.fontSize * s), HeatmapBeschriftung.BEZUG_KUERZEL).size.width.toFloat() to
                    zeile(prozentStil.copy(fontSize = prozentStil.fontSize * s), Fmt.signedPct(1.0, 1)).size.width.toFloat()
            }
            kacheln.mapIndexed { i, k ->
                val r = rechtecke[i]
                val bw = r.w * stufe; val bh = r.h * stufe
                val platz = (bw - innen).toInt()
                if (platz <= 0 || bh <= innen) return@mapIndexed FirmenText(null, null, null)
                var ergebnis = FirmenText(null, null, null)
                for ((si, s) in skalen.withIndex()) {
                    val ts = titelStil.copy(fontSize = titelStil.fontSize * s)
                    val nb = namensBlock.copy(fontSize = namensBlock.fontSize * s, lineHeight = namensBlock.lineHeight * s)
                    val ps = prozentStil.copy(fontSize = prozentStil.fontSize * s)
                    // Full name on at most three lines, no word split, nothing cut off
                    val name = messer.measure(k.name, nb, maxLines = 3, constraints = Constraints(maxWidth = platz))
                        .takeIf { l -> !l.hasVisualOverflow && k.name.split(' ').filter { it.isNotBlank() }.all { zeile(ts, it).size.width <= platz } }
                    val kuerzel = k.kuerzel?.takeIf { it.isNotBlank() }?.let { zeile(ts, it) }
                    val prozent = k.aenderung?.let { zeile(ps, Fmt.signedPct(it, 1)) }
                    val kgv = HeatmapBeschriftung.validPe(k.kgv)?.let { zeile(ps, S.heatmapPe(Fmt.num(it, 1))) }
                    val (bk, bp) = bezuege[si]
                    val z = HeatmapBeschriftung.companyTileLines(bw, bh, innen, name?.let { measureLabel(it) }, kuerzel?.let { measureLabel(it) }, prozent?.let { measureLabel(it) }, kgv?.let { measureLabel(it) }, bk, bp)
                    val titel = when (z.titel) {
                        HeatmapBeschriftung.Titel.NAME -> name
                        HeatmapBeschriftung.Titel.KUERZEL -> kuerzel
                        HeatmapBeschriftung.Titel.NICHTS -> null
                    }
                    if (titel != null) { ergebnis = FirmenText(titel, prozent.takeIf { z.prozent }, kgv.takeIf { z.kgv }); break }
                }
                ergebnis
            }
        }
        fun situationOf(r: Treemap.Rechteck) = Treemap.Rechteck(r.x * kz.zoom + kz.versatz.x, r.y * kz.zoom + kz.versatz.y, r.w * kz.zoom, r.h * kz.zoom)
        val vergroessert = kz.vergroessert
        val aktuell by rememberUpdatedState(kacheln)
        Canvas(
            Modifier.fillMaxSize().mapZoom(kz, FIRMEN_MAX_ZOOM)
                // The double tap only counts when zoomed in; otherwise the tap opens without delay
                .pointerInput(rechtecke, vergroessert) {
                    detectTapGestures(onDoubleTap = if (vergroessert) ({ kz.navigateBack() }) else null) { p ->
                        val i = rechtecke.indexOfFirst { r -> r.w > 0f && (p.x to p.y) in situationOf(r) }
                        if (i >= 0) aktuell.getOrNull(i)?.onClick?.invoke()
                    }
                },
        ) {
            val luecke = 1f * density
            rechtecke.forEachIndexed { i, basis ->
                val r = situationOf(basis)
                if (r.w <= 2 * luecke || r.h <= 2 * luecke) return@forEachIndexed
                if (r.x > size.width || r.y > size.height || r.x + r.w < 0 || r.y + r.h < 0) return@forEachIndexed
                val farbe = Color(HeatmapBeschriftung.colorFor(kacheln[i].aenderung, FIRMEN_VOLL, heat.hoch.toArgb(), heat.runter.toArgb(), heat.neutral.toArgb()))
                drawRoundRect(farbe, Offset(r.x + luecke, r.y + luecke), Size(r.w - 2 * luecke, r.h - 2 * luecke), CornerRadius(3f * density))
                val t = texte.getOrNull(i) ?: return@forEachIndexed
                val titel = t.titel ?: return@forEachIndexed
                val schrift = contentColorOn(farbe)
                val gesamt = titel.size.height + (t.prozent?.size?.height ?: 0) + (t.kgv?.size?.height ?: 0)
                var y = r.y + (r.h - gesamt) / 2
                drawText(titel, color = schrift, topLeft = Offset(r.x + (r.w - titel.size.width) / 2, y))
                y += titel.size.height
                t.prozent?.let { drawText(it, color = schrift.copy(alpha = 0.9f), topLeft = Offset(r.x + (r.w - it.size.width) / 2, y)); y += it.size.height }
                t.kgv?.let { drawText(it, color = schrift.copy(alpha = 0.75f), topLeft = Offset(r.x + (r.w - it.size.width) / 2, y)) }
            }
        }
        if (vergroessert) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(Radius.chip))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f))
                    .clickable(role = Role.Button) { kz.navigateBack() }.padding(horizontal = 12.dp, vertical = 6.dp),
            ) { Text(S.heatmapZoomZurueck, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false) }
        }
    }
    // Legend (since 0.81, for every heatmap of this kind): area, color with scale and reference to today
    val prozent = Fmt.num(FIRMEN_VOLL, 0) + " %"
    LegendBar(
        listOf(
            LegendeEintrag(flaecheText ?: DiagrammTexte.t("tm.flaeche"), MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), LegendeForm.FLAECHE),
            LegendeEintrag(DiagrammTexte.t("tm.heute", "\u2212$prozent"), heat.runter, LegendeForm.FLAECHE),
            LegendeEintrag(DiagrammTexte.t("tm.heute", "+$prozent"), heat.hoch, LegendeForm.FLAECHE),
        ) + (if (kacheln.any { it.aenderung == null }) listOf(LegendeEintrag(Runde7Texte.t("hm.legendeGrau"), heat.neutral, LegendeForm.FLAECHE)) else emptyList()),
        Modifier.padding(horizontal = 20.dp).padding(top = 4.dp),
    )
    }
}
