package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tryfolio.data.Lang
import app.tryfolio.engine.Beneish
import app.tryfolio.engine.Blasen
import app.tryfolio.engine.Levermann
import app.tryfolio.engine.Steckbriefe
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Steckbrief083Texte
import app.tryfolio.market.Personenbilder
import kotlin.math.abs

// Profile of an analysis system (0.83), at the top of the system's explainer sheet: developer with portrait or
// initials, what it is for, the structure as a graphic, the explanatory power in three levels with one core number, the limits and
// the sources. Texts in i18n/Steckbrief083Texte, data in engine/Steckbriefe. variante: for Altman 0 for the 1968
// version, 1 for Z''. mitName: the name is omitted where the sheet already carries it as its title. mitQuellen: the sources go to
// the page's appendix (LocalSeitenQuellen), without an appendix they are below the profile. rand: distance to the page edge.
@Composable
internal fun AnalysisProfileSheet(
    id: String, modifier: Modifier = Modifier, mitName: Boolean = true, mitQuellen: Boolean = true, variante: Int = 0, rand: Dp = 20.dp, ohneGrafik: Boolean = false,
) {
    val e = remember(id) { Steckbriefe.von(id) } ?: return
    Column(modifier.fillMaxWidth().padding(horizontal = rand).padding(top = 8.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        SbHeader(e, mitName)
        SbPurpose(e)
        SbStructure(e, variante, ohneGrafik)
        SbMeaning(e)
        SbLimits(e)
    }
    if (mitQuellen) SbSources(e, rand)
}

// Profile in a collapsible section, followed by a divider to the previous content.
@Composable
internal fun ProfileSheetWithDivider(id: String, variante: Int = 0, mitName: Boolean = true, rand: Dp = 16.dp) {
    AnalysisProfileSheet(id, mitName = mitName, variante = variante, rand = rand)
    SeparatorLine(Modifier.padding(horizontal = rand, vertical = 10.dp), thickness = 1.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
}

// Sources of the profile including authors and license of the portraits shown, as the appendix shows them.
internal fun profileSheetSources(e: Steckbriefe.Eintrag, deutsch: Boolean): List<QuelleLink> = buildList {
    e.quellen.forEach { q -> add(QuelleLink(Steckbrief083Texte.text(deutsch, "sb.q." + q.rolle.name) + ": " + q.titel, q.url)) }
    e.personen.take(SB_PERSONEN).forEach { p -> p.portrait?.let { b -> addAll(WikiQuellen.pictureOf(b.urheber, b.lizenz, b.lizenzUrl, b.seite, deutsch)) } }
}

private const val SB_PERSONEN = 3

@Composable
private fun SbSources(e: Steckbriefe.Eintrag, rand: Dp) {
    val deutsch = I18n.lang == Lang.DE
    val liste = remember(e, deutsch) { profileSheetSources(e, deutsch) }
    if (LocalSeitenQuellen.current != null) ReportSources(*liste.toTypedArray()) else SourcesAppendix(liste, rand = rand)
}

private fun t(key: String, vararg w: String): String = Steckbrief083Texte.t(key, *w)

private fun sbPhoto(p: Steckbriefe.Person): Personenbilder.Foto? = p.portrait?.let {
    Personenbilder.Foto(url = it.adresse, autor = it.urheber, lizenz = it.lizenz, quelle = it.seite, lokal = it.lokal)
}

// ---------------------------------------------------------------- Header, purpose, icons

@Composable
private fun SbHeader(e: Steckbriefe.Eintrag, mitName: Boolean) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (mitName) Text(t(e.id + ".name"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        Row(verticalAlignment = Alignment.Top) {
            val zeigen = e.personen.take(SB_PERSONEN)
            if (zeigen.isNotEmpty()) {
                Box(Modifier.width((44 + (zeigen.size - 1) * 36).dp).height(44.dp)) {
                    zeigen.forEachIndexed { i, p -> Box(Modifier.offset(x = (i * 36).dp)) { PersonPicture(sbPhoto(p), p.name, 44, p.initialen) } }
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(t(e.id + ".von"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                if (Steckbrief083Texte.hasEntry(e.id + ".beruf")) {
                    Text(t(e.id + ".beruf"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

@Composable
private fun SbPurpose(e: Steckbriefe.Eintrag) {
    Row(verticalAlignment = Alignment.Top) {
        SbGoalIcon(ziel = true, farbe = Kategorie.blau)
        Spacer(Modifier.width(10.dp))
        Text(t(e.id + ".wozu"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}

// Two small drawn symbols: target for the purpose, circle with a horizontal stroke for a limit.
@Composable
private fun SbGoalIcon(ziel: Boolean, farbe: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.padding(top = 2.dp).size(18.dp)) {
        val st = 1.6.dp.toPx()
        val m = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension / 2f - st
        drawCircle(farbe, r, m, style = Stroke(st))
        if (ziel) {
            drawCircle(farbe, r * 0.45f, m, style = Stroke(st))
            drawCircle(farbe, r * 0.12f + st / 2f, m)
        } else {
            drawLine(farbe, Offset(m.x - r * 0.55f, m.y), Offset(m.x + r * 0.55f, m.y), st * 1.4f, StrokeCap.Round)
        }
    }
}

// ---------------------------------------------------------------- Structure per system

@Composable
private fun SbStructure(e: Steckbriefe.Eintrag, variante: Int, ohneGrafik: Boolean) {
    val hatApp = Steckbrief083Texte.hasEntry(e.id + ".app")
    val grafik = e.id in SB_MIT_GRAFIK && !ohneGrafik
    if (!grafik && !hatApp) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (grafik) when (e.id) {
            "piotroski" -> SbPiotroski()
            "altman" -> SbAltman(variante)
            "beneish" -> SbBeneish()
            "levermann" -> SbLevermann()
            "zinskurve" -> SbYieldCurve()
            "sahm" -> SbSahm()
            "blasen_cape" -> SbCape()
            "blasen_buffett" -> SbBuffett()
            "bullbear" -> SbBalance()
            "finder_graham" -> SbGraham()
            "finder_canslim" -> SbCanSlim()
            else -> SbSchema(e.id)
        }
        if (hatApp) Text(t(e.id + ".app"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

private val SB_MIT_GRAFIK = setOf(
    "piotroski", "altman", "beneish", "levermann", "zinskurve", "sahm", "blasen_cape", "blasen_buffett", "bullbear", "finder_graham",
    "finder_canslim", "dcf", "graham_zahl", "graham_formel", "netnet", "epv", "gordon", "residual", "lynch", "bewertung_eigen",
    "magicformula", "accruals", "sharpe_sortino",
)

// Inputs, computation, result as three boxes with drawn arrows between them.
@Composable
private fun SbSchema(id: String) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        SbBox(t("vis.schema.ein"), t("vis.$id.ein").split("\n"), false)
        SbArrow()
        SbBox(t("vis.schema.rech"), listOf(t("vis.$id.rech")), false)
        SbArrow()
        SbBox(t("vis.schema.erg"), listOf(t("vis.$id.erg")), true)
    }
}

@Composable
private fun SbBox(titel: String, zeilen: List<String>, hervor: Boolean) {
    val onS = MaterialTheme.colorScheme.onSurface
    val grund = if (hervor) Kategorie.blau.copy(alpha = 0.16f) else onS.copy(alpha = 0.06f)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(grund).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(titel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        zeilen.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = onS, fontWeight = if (hervor) FontWeight.SemiBold else null) }
    }
}

@Composable
private fun SbArrow() {
    val farbe = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.padding(vertical = 4.dp).size(width = 16.dp, height = 16.dp)) {
        val st = 1.6.dp.toPx()
        val mx = size.width / 2f
        drawLine(farbe, Offset(mx, 0f), Offset(mx, size.height - st), st, StrokeCap.Round)
        drawLine(farbe, Offset(mx - 5.dp.toPx(), size.height - 6.dp.toPx()), Offset(mx, size.height - st / 2f), st, StrokeCap.Round)
        drawLine(farbe, Offset(mx + 5.dp.toPx(), size.height - 6.dp.toPx()), Offset(mx, size.height - st / 2f), st, StrokeCap.Round)
    }
}

// ---------------------------------------------------------------- Scale with zones and legend

internal class SbZone(val von: Double, val bis: Double, val farbe: Color)

internal class SbLegende(val farbe: Color, val text: String, val strich: Boolean = false)

// Bar from von to bis with zones and ticks, the ends labelled, below it the legend. Each legend entry
// moves to the next line as a whole (FlowRow).
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SbScale(
    von: Double, bis: Double, zonen: List<SbZone>, striche: List<Double> = emptyList(), links: String, rechts: String,
    einheit: String? = null, legende: List<SbLegende> = emptyList(), legendeKopf: String? = null,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val strich = MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth()) {
        if (einheit != null) Text(einheit, style = MaterialTheme.typography.labelMedium, color = grau)
        Canvas(Modifier.fillMaxWidth().padding(top = 6.dp).height(16.dp)) {
            fun x(v: Double): Float = (((v - von) / (bis - von)).coerceIn(0.0, 1.0) * size.width).toFloat()
            val h = 8.dp.toPx()
            val y = (size.height - h) / 2f
            val form = Path().apply { addRoundRect(RoundRect(0f, y, size.width, y + h, CornerRadius(h / 2f, h / 2f))) }
            clipPath(form) { zonen.forEach { z -> drawRect(z.farbe, Offset(x(z.von), y), Size(x(z.bis) - x(z.von), h)) } }
            striche.forEach { drawRect(strich, Offset(x(it) - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height)) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(links, style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
            Text(rechts, style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
        }
        if (legendeKopf != null) Text(legendeKopf, style = MaterialTheme.typography.labelMedium, color = grau, modifier = Modifier.padding(top = 8.dp))
        if (legende.isNotEmpty()) FlowRow(
            Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            legende.forEach { l ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(width = 10.dp, height = 12.dp)) {
                        if (l.strich) drawRect(l.farbe, Offset(size.width / 2f - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
                        else drawRoundRect(l.farbe, Offset(0f, 1.dp.toPx()), Size(size.width, size.height - 2.dp.toPx()), CornerRadius(2.dp.toPx()))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(l.text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

private fun sbNumber(v: Double, stellen: Int): String = (if (v < 0) "−" else "") + Fmt.num(abs(v), stellen)

private fun sbSignedNumber(v: Double, stellen: Int): String = (if (v < 0) "−" else "+") + Fmt.num(abs(v), stellen)

// ---------------------------------------------------------------- Piotroski

@Composable
private fun SbPiotroski() {
    val signal = LocalSignal.current
    val mitte = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        var start = 0
        listOf(4 to "vis.pio.g1", 3 to "vis.pio.g2", 2 to "vis.pio.g3").forEach { (n, key) ->
            val von = start
            start += n
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(t(key), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    Text(t("sb.signale", n.toString()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                }
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in 1..n) SbGridField(von + i)
                }
            }
        }
        // Points 0 to 9 as ten fields, levels of the app as in Qualitaet.stufe
        SbScale(
            0.0, 10.0,
            listOf(SbZone(0.0, 4.0, signal.down.copy(alpha = 0.4f)), SbZone(4.0, 7.0, mitte), SbZone(7.0, 10.0, signal.up.copy(alpha = 0.4f))),
            links = "0", rechts = "9", einheit = t("vis.pio.einheit"),
            legende = listOf(
                SbLegende(signal.down.copy(alpha = 0.6f), t("vis.pio.s1")), SbLegende(mitte, t("vis.pio.s2")), SbLegende(signal.up.copy(alpha = 0.6f), t("vis.pio.s3")),
            ),
        )
    }
}

@Composable
private fun SbGridField(nummer: Int) {
    Box(Modifier.size(30.dp).clip(RoundedCornerShape(7.dp)).background(Kategorie.blau.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) {
        Text(nummer.toString(), style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1, softWrap = false)
    }
}

// ---------------------------------------------------------------- Altman

// Zones of the app as in Qualitaet.zone: manufacturers below 1.81 at risk and above 2.99 safe, Z'' below 1.1 and above 2.6.
internal val SB_ALTMAN_ZONEN = listOf(1.81 to 2.99, 1.1 to 2.6)

@Composable
private fun SbAltman(variante: Int) {
    val signal = LocalSignal.current
    val z2 = variante == 1
    val mitte = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    val gewichte = if (!z2) listOf("vis.alt.x1" to 1.2, "vis.alt.x2" to 1.4, "vis.alt.x3" to 3.3, "vis.alt.x4m" to 0.6, "vis.alt.x5" to 1.0)
    else listOf("vis.alt.x1" to 6.56, "vis.alt.x2" to 3.26, "vis.alt.x3" to 6.72, "vis.alt.x4b" to 1.05)
    val max = gewichte.maxOf { it.second }
    val (unten, oben) = SB_ALTMAN_ZONEN[if (z2) 1 else 0]
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(t(if (z2) "vis.alt.z2" else "vis.alt.z68"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(t("vis.alt.gewicht"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        gewichte.forEach { (k, w) -> SbBarRow(t(k), Fmt.num(w, if (z2) 2 else 1), (w / max).toFloat()) }
        Text(t("vis.alt.je"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        SbScale(
            0.0, 4.0,
            listOf(SbZone(0.0, unten, signal.down.copy(alpha = 0.4f)), SbZone(unten, oben, mitte), SbZone(oben, 4.0, signal.up.copy(alpha = 0.4f))),
            links = "0", rechts = "4",
            legende = listOf(
                SbLegende(signal.down.copy(alpha = 0.6f), t("vis.zone.unter", t("vis.alt.gef"), Fmt.num(unten, 2))),
                SbLegende(mitte, t("vis.zone.von", t("vis.alt.grau"), Fmt.num(unten, 2), Fmt.num(oben, 2))),
                SbLegende(signal.up.copy(alpha = 0.6f), t("vis.zone.ueber", t("vis.alt.sicher"), Fmt.num(oben, 2))),
            ),
        )
    }
}

@Composable
private fun SbBarRow(name: String, wert: String, anteil: Float) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        Row(verticalAlignment = Alignment.Top) {
            Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(wert, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
        }
        Box(Modifier.padding(top = 3.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(grau.copy(alpha = 0.18f))) {
            Box(Modifier.fillMaxWidth(anteil.coerceIn(0.02f, 1f)).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(Kategorie.blau))
        }
    }
}

// ---------------------------------------------------------------- Beneish

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SbBeneish() {
    val signal = LocalSignal.current
    val onS = MaterialTheme.colorScheme.onSurface
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Beneish.Kennzahl.entries.forEach { k ->
                val hebt = k.gewicht > 0
                Row(
                    Modifier.clip(RoundedCornerShape(9.dp)).background(onS.copy(alpha = 0.07f)).padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DirectionTriangle(if (hebt) 1.0 else -1.0, width = 9.dp, color = if (hebt) signal.down else signal.up)
                    Spacer(Modifier.width(7.dp))
                    Text(t("vis.ben." + k.name), style = MaterialTheme.typography.labelLarge, color = onS)
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DirectionTriangle(1.0, width = 9.dp, color = signal.down)
                Spacer(Modifier.width(6.dp))
                Text(t("vis.ben.hebt"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                DirectionTriangle(-1.0, width = 9.dp, color = signal.up)
                Spacer(Modifier.width(6.dp))
                Text(t("vis.ben.senkt"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        SbScale(
            Beneish.SKALA_VON, Beneish.SKALA_BIS,
            listOf(SbZone(Beneish.SKALA_VON, Beneish.SCHWELLE, signal.up.copy(alpha = 0.4f)), SbZone(Beneish.SCHWELLE, Beneish.SKALA_BIS, signal.down.copy(alpha = 0.4f))),
            striche = listOf(Beneish.SCHWELLE), links = sbNumber(Beneish.SKALA_VON, 0), rechts = "0",
            legende = listOf(
                SbLegende(signal.up.copy(alpha = 0.6f), t("vis.ben.un")), SbLegende(signal.down.copy(alpha = 0.6f), t("vis.ben.auf")),
                SbLegende(onS, t("vis.ben.schwelle", beneishScoreText(Beneish.SCHWELLE)), strich = true),
            ),
        )
    }
}

// ---------------------------------------------------------------- Levermann

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SbLevermann() {
    val signal = LocalSignal.current
    val onS = MaterialTheme.colorScheme.onSurface
    val gruppen = listOf("vis.lev.g1" to (1..3), "vis.lev.g2" to (4..5), "vis.lev.g3" to (6..9), "vis.lev.g4" to (10..13))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        gruppen.forEach { (g, ks) ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(t(g), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ks.forEach { k ->
                        Text(
                            t("vis.lev.k$k"), style = MaterialTheme.typography.labelLarge, color = onS,
                            modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(onS.copy(alpha = 0.07f)).padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }
            }
        }
        val gross = Levermann.KAUF_GROSS
        val klein = Levermann.KAUF_MITTEL_KLEIN
        SbScale(
            -13.0, 13.0,
            listOf(
                SbZone(-13.0, 0.0, signal.down.copy(alpha = 0.4f)), SbZone(0.0, gross.toDouble(), signal.warn.copy(alpha = 0.4f)),
                SbZone(gross.toDouble(), 13.0, signal.up.copy(alpha = 0.4f)),
            ),
            striche = listOf(klein.toDouble()), links = "−13", rechts = "13", einheit = t("vis.lev.spanne", "−13", "13"),
            legende = listOf(SbLegende(signal.up.copy(alpha = 0.6f), t("vis.lev.kaufG", gross.toString())), SbLegende(onS, t("vis.lev.kaufK", klein.toString()), strich = true)),
        )
    }
}

// ---------------------------------------------------------------- Scales of the market signals

@Composable
private fun SbYieldCurve() {
    val signal = LocalSignal.current
    val onS = MaterialTheme.colorScheme.onSurface
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    // Probit of Estrella and Mishkin (1996): spread and probability four quarters later
    val punkte = listOf(0.76 to 10.0, -0.82 to 50.0, -2.40 to 90.0)
    SbScale(
        -3.0, 3.0, listOf(SbZone(-3.0, 0.0, signal.warn.copy(alpha = 0.4f)), SbZone(0.0, 3.0, grau.copy(alpha = 0.22f))),
        striche = punkte.map { it.first }, links = sbNumber(-3.0, 0), rechts = "+3", einheit = t("vis.zins.einheit"),
        legende = listOf(SbLegende(signal.warn.copy(alpha = 0.6f), t("vis.zins.invers"))),
    )
    SbTickLegend(t("vis.zins.leg"), punkte.map { (a, p) -> t("vis.zins.p", Fmt.pct(p, 0), sbSignedNumber(a, 2)) }, onS)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SbTickLegend(kopf: String, eintraege: List<String>, strich: Color) {
    Column {
        Text(kopf, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            eintraege.forEach { e ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(width = 10.dp, height = 12.dp)) { drawRect(strich, Offset(size.width / 2f - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height)) }
                    Spacer(Modifier.width(6.dp))
                    Text(e, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
private fun SbSahm() {
    val signal = LocalSignal.current
    // Yellow from 0.3 as in Fruehwarnung.sahmTrafficLight, red from 0.5 is the threshold of the original
    SbScale(
        0.0, 1.0,
        listOf(SbZone(0.0, 0.3, signal.up.copy(alpha = 0.4f)), SbZone(0.3, 0.5, signal.warn.copy(alpha = 0.4f)), SbZone(0.5, 1.0, signal.down.copy(alpha = 0.4f))),
        links = "0", rechts = Fmt.num(1.0, 1), einheit = t("vis.sahm.einheit"),
        legende = listOf(
            SbLegende(signal.warn.copy(alpha = 0.6f), t("vis.sahm.gelb", Fmt.num(0.3, 1))), SbLegende(signal.down.copy(alpha = 0.6f), t("vis.sahm.rot", Fmt.num(0.5, 1))),
        ),
    )
}

@Composable
private fun SbCape() {
    val signal = LocalSignal.current
    val s = Blasen.SCHWELLEN.getValue(Blasen.CAPE)
    SbScale(
        0.0, 50.0,
        listOf(SbZone(0.0, s.gelb, signal.up.copy(alpha = 0.4f)), SbZone(s.gelb, s.rot, signal.warn.copy(alpha = 0.4f)), SbZone(s.rot, 50.0, signal.down.copy(alpha = 0.4f))),
        striche = listOf(17.7, 44.2), links = "0", rechts = "50", einheit = t("vis.cape.einheit"),
        legende = listOf(
            SbLegende(signal.warn.copy(alpha = 0.6f), t("vis.cape.gelb", Fmt.num(s.gelb, 0))), SbLegende(signal.down.copy(alpha = 0.6f), t("vis.cape.rot", Fmt.num(s.rot, 0))),
        ),
    )
    Text(t("vis.cape.fakt"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SbBuffett() {
    val signal = LocalSignal.current
    val s = Blasen.SCHWELLEN.getValue(Blasen.BUFFETT)
    SbScale(
        50.0, 220.0,
        listOf(SbZone(50.0, s.gelb, signal.up.copy(alpha = 0.4f)), SbZone(s.gelb, s.rot, signal.warn.copy(alpha = 0.4f)), SbZone(s.rot, 220.0, signal.down.copy(alpha = 0.4f))),
        striche = listOf(70.0, 80.0, 200.0), links = Fmt.pct(50.0, 0), rechts = Fmt.pct(220.0, 0), einheit = t("vis.buf.einheit"),
        legende = listOf(
            SbLegende(signal.warn.copy(alpha = 0.6f), t("vis.buf.gelb", Fmt.pct(s.gelb, 0))), SbLegende(signal.down.copy(alpha = 0.6f), t("vis.buf.rot", Fmt.pct(s.rot, 0))),
        ),
    )
    Text(t("vis.buf.fakt"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ---------------------------------------------------------------- Balance (Waage)

@Composable
private fun SbBalance() {
    val signal = LocalSignal.current
    val onS = MaterialTheme.colorScheme.onSurface
    val mitte = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 8 topics and 16 metrics in favor, 8 topics and 22 metrics against (engine/BullBear)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SbBalanceSide(true, t("vis.waage.dafuerKopf"), 24, Modifier.weight(1f), onS)
            SbBalanceSide(false, t("vis.waage.dagegenKopf"), 30, Modifier.weight(1f), onS)
        }
        SbScale(
            -100.0, 100.0,
            listOf(
                SbZone(-100.0, -50.0, signal.down.copy(alpha = 0.55f)), SbZone(-50.0, -15.0, signal.down.copy(alpha = 0.25f)), SbZone(-15.0, 15.0, mitte),
                SbZone(15.0, 50.0, signal.up.copy(alpha = 0.25f)), SbZone(50.0, 100.0, signal.up.copy(alpha = 0.55f)),
            ),
            links = sbNumber(-100.0, 0) + " " + t("vis.waage.dagegen"), rechts = t("vis.waage.dafuer") + " +100", einheit = t("vis.waage.einheit"),
            legende = listOf(
                SbLegende(signal.down.copy(alpha = 0.7f), t("vis.waage.s1", "−50")), SbLegende(signal.down.copy(alpha = 0.4f), t("vis.waage.s2", "−15")),
                SbLegende(mitte, t("vis.waage.s3", "15")), SbLegende(signal.up.copy(alpha = 0.4f), t("vis.waage.s4", "50")), SbLegende(signal.up.copy(alpha = 0.7f), t("vis.waage.s5", "50")),
            ),
        )
        Text(t("vis.waage.zaehlt"), style = MaterialTheme.typography.bodySmall, color = onS)
    }
}

@Composable
private fun SbBalanceSide(dafuer: Boolean, kopf: String, n: Int, modifier: Modifier, onS: Color) {
    val signal = LocalSignal.current
    val farbe = if (dafuer) signal.up else signal.down
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(farbe.copy(alpha = 0.14f)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DirectionTriangle(if (dafuer) 1.0 else -1.0, width = 10.dp, color = farbe)
            Spacer(Modifier.width(7.dp))
            Text(kopf, style = MaterialTheme.typography.titleSmall, color = onS)
        }
        Text(t("vis.waage.n", n.toString()), style = MaterialTheme.typography.bodyMedium, color = onS, modifier = Modifier.padding(top = 2.dp))
    }
}

// ---------------------------------------------------------------- Criteria rows (Graham, CAN SLIM)

// stufe: 0 checked by the app, 1 approximated, 2 missing
private class SbKrit(val kuerzel: String, val name: String, val stufe: Int)

@Composable
private fun SbCriteria(kopf: String?, zeilen: List<SbKrit>) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (kopf != null) Text(kopf, style = MaterialTheme.typography.labelMedium, color = grau)
        zeilen.forEach { z ->
            val farbe = when (z.stufe) { 0 -> signal.up; 1 -> signal.warn; else -> grau }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp).clip(RoundedCornerShape(7.dp)).background(farbe.copy(alpha = if (z.stufe == 2) 0.18f else 0.3f)), contentAlignment = Alignment.Center) {
                    Text(z.kuerzel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
                }
                Spacer(Modifier.width(10.dp))
                Text(z.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Text(t(when (z.stufe) { 0 -> "vis.app.prueft"; 1 -> "vis.app.naehert"; else -> "vis.app.fehlt" }), style = MaterialTheme.typography.labelMedium, color = farbe)
            }
        }
    }
}

@Composable
private fun SbGraham() {
    SbCriteria(
        t("vis.gra.ein"),
        listOf(0, 2, 2, 2, 2, 0, 0).mapIndexed { i, s -> SbKrit((i + 1).toString(), t("vis.gra.k${i + 1}"), s) },
    )
}

@Composable
private fun SbCanSlim() {
    val stufen = mapOf("C" to 0, "A" to 2, "N" to 1, "S" to 1, "L" to 1, "I" to 1, "M" to 2)
    SbCriteria(null, "CANSLIM".map { c -> SbKrit(c.toString(), t("vis.can.$c"), stufen.getValue(c.toString())) })
}

// ---------------------------------------------------------------- Explanatory power and limits

@Composable
private fun SbMeaning(e: Steckbriefe.Eintrag) {
    val signal = LocalSignal.current
    val onS = MaterialTheme.colorScheme.onSurface
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(t("sb.aussage"), style = MaterialTheme.typography.titleSmall, color = onS)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            Steckbriefe.Stufe.entries.forEach { s ->
                val an = s == e.stufe
                val farbe = when (s) { Steckbriefe.Stufe.GUT -> signal.up; Steckbriefe.Stufe.TEILWEISE -> signal.warn; Steckbriefe.Stufe.KAUM -> signal.down }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(if (an) farbe else onS.copy(alpha = 0.12f)))
                    Text(
                        t("sb.stufe." + s.name), style = MaterialTheme.typography.labelMedium, color = if (an) onS else grau,
                        fontWeight = if (an) FontWeight.SemiBold else null, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        if (e.hatKernzahl) {
            Text(t(e.id + ".zahl"), style = MaterialTheme.typography.headlineMedium, color = onS, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 4.dp))
            Text(t(e.id + ".kern"), style = MaterialTheme.typography.bodyMedium, color = onS)
            Text(t("sb.kernq", t(e.id + ".kernq")), style = MaterialTheme.typography.labelMedium, color = grau)
        }
        Text(t(e.id + ".stufe"), style = MaterialTheme.typography.bodyMedium, color = onS)
        if (Steckbrief083Texte.hasEntry(e.id + ".gegen")) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = signal.down)) { append(t("sb.gegen") + " ") }
                    append(t(e.id + ".gegen"))
                },
                style = MaterialTheme.typography.bodyMedium, color = onS,
            )
        }
    }
}

@Composable
private fun SbLimits(e: Steckbriefe.Eintrag) {
    val signal = LocalSignal.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(t("sb.grenzen"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        for (i in 1..e.grenzen) {
            Row(verticalAlignment = Alignment.Top) {
                SbGoalIcon(ziel = false, farbe = signal.warn)
                Spacer(Modifier.width(10.dp))
                Text(t(e.id + ".g$i"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            }
        }
    }
}
