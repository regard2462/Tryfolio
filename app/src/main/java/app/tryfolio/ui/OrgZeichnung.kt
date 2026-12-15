package app.tryfolio.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Constraints
import app.tryfolio.engine.OrgGrafik
import app.tryfolio.engine.OrgGrafik.KnotenArt
import kotlin.math.max
import kotlin.math.min

// Zeichnung des Organigramms (0.80) im Stil des Netzes: Kaesten mit Schatten, Rand und dem ganzen Namen, Pfade mit gezeichneter
// Pfeilspitze, Beschriftung klein mit Flaeche dahinter. Die Formen (SvgForm) entstehen einmal aus Modell und Anordnung und dienen
// dem Bildschirm und dem SVG-Export gleichermassen; nur der Text kommt am Bildschirm aus dem gemessenen TextLayoutResult.

internal enum class OrgRolle { TITEL, UNTER, ZEILE, ZEILE_UNTER, LABEL }

// x, y: oben links relativ zum Kasten. zeilen: die Zeilen des Textes mit Anfang und Grundlinie relativ zu (x, y).
internal class OrgTextEl(
    val x: Float, val y: Float, val layout: TextLayoutResult?, val zeilen: List<SvgZeile>, val groesse: Float, val gewicht: Int, val rolle: OrgRolle,
)

// Tippflaeche einer Zeile im Kasten (y relativ zum Kasten)
internal class OrgTreffer(val y: Float, val h: Float, val ziel: OrgGrafik.Ziel)

internal class OrgInhalt(val b: Float, val h: Float, val texte: List<OrgTextEl>, val treffer: List<OrgTreffer> = emptyList())

internal class OrgSchrift(
    val messer: TextMeasurer, val titel: TextStyle, val hervor: TextStyle, val unter: TextStyle, val zeile: TextStyle, val kante: TextStyle, val dichte: Float,
)

// Groesste Breite eines Kastens in dp; breiter wird nur ein einzelnes langes Wort
private const val KASTEN_MAX_DP = 200f
private const val KASTEN_MIN_DP = 90f

// Text messen: bricht an Wortgrenzen um, nie abgeschnitten; ein einzelnes Wort bleibt ganz
private fun mess(s: OrgSchrift, text: String, stil: TextStyle, maxInnen: Float): TextLayoutResult {
    val wort = text.split(' ').filter { it.isNotEmpty() }.maxOfOrNull { s.messer.measure(it, stil).size.width } ?: 0
    return s.messer.measure(text, stil, constraints = Constraints(maxWidth = max(maxInnen.toInt(), wort)))
}

private fun element(r: TextLayoutResult, x: Float, y: Float, rolle: OrgRolle): OrgTextEl {
    val t = textBlock(r, 0f, 0f, Color.Black, null)
    return OrgTextEl(x, y, r, t?.zeilen.orEmpty(), t?.groesse ?: 0f, t?.gewicht ?: 400, rolle)
}

internal fun messeOrgKasten(s: OrgSchrift, k: OrgGrafik.Knoten): OrgInhalt {
    val d = s.dichte
    val px = 10f * d
    val py = 7f * d
    // rechts bleibt Platz fuer das Plus oder Minus einer Gruppe
    val reserve = if (k.art == KnotenArt.GRUPPE) 26f * d else 0f
    val maxInnen = KASTEN_MAX_DP * d - 2f * px - reserve
    val texte = ArrayList<OrgTextEl>()
    val treffer = ArrayList<OrgTreffer>()
    var y = py
    var breit = 0f
    fun add(text: String, stil: TextStyle, rolle: OrgRolle): Float {
        val r = mess(s, text, stil, maxInnen)
        texte += element(r, px, y, rolle)
        breit = max(breit, px + r.size.width)
        return r.size.height.toFloat()
    }
    y += add(k.titel, if (k.art == KnotenArt.HERVOR) s.hervor else s.titel, OrgRolle.TITEL)
    k.unter?.takeIf { it.isNotBlank() }?.let { y += 1f * d; y += add(it, s.unter, OrgRolle.UNTER) }
    if (k.zeilen.isNotEmpty()) {
        y += 5f * d
        k.zeilen.forEachIndexed { i, z ->
            if (i > 0) y += 4f * d
            val von = y
            y += add(z.text, s.zeile, OrgRolle.ZEILE)
            z.unter?.takeIf { it.isNotBlank() }?.let { y += add(it, s.unter, OrgRolle.ZEILE_UNTER) }
            if (z.ziel != null) treffer += OrgTreffer(von - 2f * d, y - von + 4f * d, z.ziel)
        }
    }
    return OrgInhalt(max(breit + px + reserve, KASTEN_MIN_DP * d), y + py, texte, treffer)
}

internal fun messeOrgLabel(s: OrgSchrift, text: String): OrgInhalt {
    val r = s.messer.measure(text, s.kante)
    val pad = 5f * s.dichte
    val pv = 3f * s.dichte
    return OrgInhalt(r.size.width + 2f * pad, r.size.height + 2f * pv, listOf(element(r, pad, pv, OrgRolle.LABEL)))
}

internal class OrgTextStelle(val layout: TextLayoutResult, val pos: Offset, val farbe: Color)

// formen in der Reihenfolge des Zeichnens und des SVG; texte: dieselben Texte als Layout fuer den Bildschirm
internal class OrgFormen(val formen: List<SvgForm>, val texte: List<OrgTextStelle>)

internal fun orgKantenFarbe(art: OrgGrafik.KantenArt, f: ZFarben): Color = when (art) {
    OrgGrafik.KantenArt.FUEHRT -> f.text.copy(alpha = 0.75f)
    OrgGrafik.KantenArt.WAEHLT -> f.start
    OrgGrafik.KantenArt.KONTROLLIERT -> f.gutB
    OrgGrafik.KantenArt.GEHOERT -> f.rand.copy(alpha = 0.9f)
    OrgGrafik.KantenArt.ANTEIL -> f.grau
}

internal fun orgFormen(
    m: OrgGrafik.Modell, an: OrgGrafik.Anordnung, inhalt: Map<String, OrgInhalt>, labels: Map<Int, OrgInhalt>, f: ZFarben, dichte: Float,
): OrgFormen {
    val formen = ArrayList<SvgForm>()
    val texte = ArrayList<OrgTextStelle>()
    fun text(el: OrgTextEl, ox: Float, oy: Float, farbe: Color, klasse: String) {
        if (el.zeilen.isNotEmpty()) {
            formen += SvgText(el.zeilen.map { SvgZeile(it.text, ox + el.x + it.x, oy + el.y + it.basis) }, el.groesse, el.gewicht, farbe, klasse = klasse)
        }
        el.layout?.let { texte += OrgTextStelle(it, Offset(ox + el.x, oy + el.y), farbe) }
    }

    // Pfade zuerst, die Kaesten liegen darueber
    val strich = 1.6f * dichte
    for (p in an.pfade) {
        val c = orgKantenFarbe(p.kante.art, f)
        val st = if (p.kante.art.gestrichelt) SvgStrich(8f * dichte, 6f * dichte) else null
        for (i in 0 until p.punkte.size - 1) {
            val a = p.punkte[i]
            val b = p.punkte[i + 1]
            formen += SvgLinie(a.x, a.y, b.x, b.y, c, strich, st, "kante")
        }
        if (p.kante.art.pfeil && p.punkte.size >= 2) {
            val z = p.punkte.last()
            val v = p.punkte[p.punkte.size - 2]
            formen += pfeilForm(z.x, z.y, v.x, v.y, c, 10f * dichte)
        }
    }

    for (n in m.knoten.distinctBy { it.id }) {
        val k = an.kaesten[n.id] ?: continue
        val inh = inhalt[n.id] ?: continue
        val hervor = n.art == KnotenArt.HERVOR
        val rad = min(14f * dichte, k.h / 2f)
        formen += SvgRechteck(k.x - 1f * dichte, k.y + 1.5f * dichte, k.b + 2f * dichte, k.h + 3f * dichte, rad + dichte, Color.Black.copy(alpha = 0.06f))
        formen += SvgRechteck(k.x, k.y + 1.5f * dichte, k.b, k.h, rad, Color.Black.copy(alpha = 0.10f))
        val gestrichelt = n.art == KnotenArt.GRUPPE || n.art == KnotenArt.WEITERE
        formen += SvgRechteck(
            k.x, k.y, k.b, k.h, rad, if (hervor) f.start else f.knoten,
            rand = if (n.warnung) f.gutB else if (hervor) null else f.rand.copy(alpha = 0.7f),
            randBreite = (if (n.warnung) 1.8f else 1.2f) * dichte,
            randStrich = if (gestrichelt) SvgStrich(5f * dichte, 4f * dichte) else null, klasse = "kasten",
        )
        for (el in inh.texte) {
            val farbe = when (el.rolle) {
                OrgRolle.TITEL, OrgRolle.ZEILE -> if (hervor) f.aufStart else if (n.art == KnotenArt.WEITERE) f.grau else f.text
                OrgRolle.UNTER, OrgRolle.ZEILE_UNTER -> if (hervor) f.aufStart.copy(alpha = 0.85f) else f.grau
                OrgRolle.LABEL -> f.text
            }
            val klasse = when (el.rolle) {
                OrgRolle.TITEL -> "name"
                OrgRolle.UNTER -> "unter"
                OrgRolle.ZEILE -> "zeile"
                OrgRolle.ZEILE_UNTER -> "zeile-unter"
                OrgRolle.LABEL -> "beschriftung"
            }
            text(el, k.x, k.y, farbe, klasse)
        }
        if (n.art == KnotenArt.GRUPPE) {
            // Plus (zu) oder Minus (offen) am rechten Rand, wie das Plus der Knoten im Netz
            val rr = 8f * dichte
            val cx = k.x + k.b - 10f * dichte - rr
            val cy = k.cy
            formen += SvgKreis(cx, cy, rr + 1.8f * dichte, f.ring, "plus")
            formen += SvgKreis(cx, cy, rr, f.start, "plus")
            formen += SvgLinie(cx - rr * 0.5f, cy, cx + rr * 0.5f, cy, f.aufStart, 1.8f * dichte, klasse = "plus")
            if (!n.offen) formen += SvgLinie(cx, cy - rr * 0.5f, cx, cy + rr * 0.5f, f.aufStart, 1.8f * dichte, klasse = "plus")
        }
    }

    for (p in an.pfade) {
        if (!p.beschriftet) continue
        val inh = labels[p.index] ?: continue
        val tx = p.lx - p.lb / 2f
        val ty = p.ly - p.lh / 2f
        formen += SvgRechteck(
            tx, ty, p.lb, p.lh, 6f * dichte, f.flaeche.copy(alpha = 0.95f),
            rand = orgKantenFarbe(p.kante.art, f).copy(alpha = 0.7f), randBreite = 1f * dichte, klasse = "marke",
        )
        for (el in inh.texte) text(el, tx, ty, f.text, "beschriftung")
    }
    return OrgFormen(formen, texte)
}

// Ziel eines Tipps an (x, y) in Zeichnungskoordinaten: die Zeile im Kasten, sonst der Kasten
internal fun orgZielAn(m: OrgGrafik.Modell, an: OrgGrafik.Anordnung, inhalt: Map<String, OrgInhalt>, x: Float, y: Float): OrgGrafik.Ziel? {
    val k = an.kastenAn(x, y) ?: return null
    inhalt[k.id]?.treffer?.firstOrNull { y >= k.y + it.y && y <= k.y + it.y + it.h }?.let { return it.ziel }
    return m.knoten.firstOrNull { it.id == k.id }?.ziel
}

internal fun DrawScope.zeichneForm(f: SvgForm) {
    when (f) {
        is SvgLinie -> drawLine(
            f.farbe, Offset(f.x1, f.y1), Offset(f.x2, f.y2), strokeWidth = f.breite,
            pathEffect = f.strich?.let { PathEffect.dashPathEffect(floatArrayOf(it.an, it.aus)) },
        )
        is SvgRechteck -> {
            val tl = Offset(f.x, f.y)
            val gr = Size(f.b, f.h)
            val r = CornerRadius(f.rundung)
            f.fuellung?.let { drawRoundRect(it, tl, gr, r) }
            f.rand?.let { drawRoundRect(it, tl, gr, r, style = Stroke(f.randBreite, pathEffect = f.randStrich?.let { s -> PathEffect.dashPathEffect(floatArrayOf(s.an, s.aus)) })) }
        }
        is SvgKreis -> drawCircle(f.farbe, f.r, Offset(f.cx, f.cy))
        is SvgDreieck -> drawPath(
            Path().apply { moveTo(f.x1, f.y1); lineTo(f.x2, f.y2); lineTo(f.x3, f.y3); close() }, f.farbe,
        )
        is SvgText, is SvgBild -> {}
    }
}

internal fun DrawScope.zeichneOrg(o: OrgFormen) {
    for (f in o.formen) zeichneForm(f)
    for (t in o.texte) drawText(t.layout, color = t.farbe, topLeft = t.pos)
}

// Das ganze Organigramm als SVG-Text, unabhaengig vom Zoom
internal fun orgSvg(o: OrgFormen, an: OrgGrafik.Anordnung, f: ZFarben, dichte: Float, rahmen: SvgRahmen? = null): String =
    SvgNetz(an.links, an.oben, an.rechts, an.unten, dichte, f.ring, o.formen).let { svgSchreiben(if (rahmen == null) it else svgMitRahmen(it, rahmen)) }
